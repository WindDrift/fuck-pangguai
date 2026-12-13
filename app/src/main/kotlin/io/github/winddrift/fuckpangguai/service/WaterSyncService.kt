package io.github.winddrift.fuckpangguai.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.winddrift.fuckpangguai.PangguaiApp
import io.github.winddrift.fuckpangguai.diagnostics.DiagSink
import io.github.winddrift.fuckpangguai.diagnostics.WaterTraceTracker
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.diagnostics.model.TraceOutcome
import io.github.winddrift.fuckpangguai.diagnostics.model.WaterTrace
import io.github.winddrift.fuckpangguai.history.BillRepository
import io.github.winddrift.fuckpangguai.history.HistoryRepository
import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterConversion
import io.github.winddrift.fuckpangguai.water.WaterRepository
import io.github.winddrift.fuckpangguai.water.WaterSession
import io.github.winddrift.fuckpangguai.water.WaterSessionManager
import io.github.winddrift.fuckpangguai.water.WaterSessionRunner
import io.github.winddrift.fuckpangguai.water.WaterSessionStore
import io.github.winddrift.fuckpangguai.water.timedOut
import io.github.winddrift.fuckpangguai.water.sessionDeadlineReached
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class WaterSyncService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracker = WaterTraceTracker()
    private lateinit var store: WaterSessionStore
    private lateinit var sessionManager: WaterSessionManager
    private lateinit var repository: WaterRepository
    private lateinit var billRepository: BillRepository
    private lateinit var historyRepository: HistoryRepository
    private lateinit var diagnostics: DiagSink
    private var job: Job? = null
    private var runner: WaterSessionRunner? = null
    private var activeStartedAt: Long? = null
    private var latestStartId = 0
    private var pendingEnd = false
    private var trace: WaterTrace? = null
    private var waterConversion: WaterConversion? = null
    private var lastNotifyAt = 0L
    private var lastNotifyPhase = ""

    override fun onCreate() {
        super.onCreate()
        val graph = (application as PangguaiApp).graph
        store = graph.waterSessionStore
        sessionManager = graph.waterSessionManager
        repository = graph.waterRepository
        billRepository = graph.billRepository
        historyRepository = graph.historyRepository
        diagnostics = graph.diagnostics
        NotificationChannels.ensure(this)
        scope.launch {
            graph.settingsStore.waterConversion.collect { waterConversion = it }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        val end = intent?.action == ACTION_END
        val requestedStart = intent?.getLongExtra(EXTRA_STARTED_AT, 0L)?.takeIf { it > 0L }
        val initial = store.session.value
        if (job?.isActive == true) {
            if (requestedStart == null || requestedStart == activeStartedAt) {
                if (end && requestedStart != null) runner?.requestEnd() ?: run { pendingEnd = true }
                return START_STICKY
            }
            if (requestedStart != initial?.startedAt) return START_STICKY
        }

        startForegroundCompat(initial)
        val previous = job
        activeStartedAt = requestedStart ?: initial?.startedAt
        pendingEnd = end
        runner = null
        trace = null
        job = scope.launch {
            previous?.cancelAndJoin()
            val session = store.session.value ?: store.load()
            if (session == null) {
                stopSelf(latestStartId)
                return@launch
            }
            if (requestedStart != null && requestedStart != session.startedAt) pendingEnd = false
            activeStartedAt = session.startedAt
            if (session != initial) startForegroundCompat(session)
            when {
                session.releaseAfterTimeout -> finish(session)
                session.phase !in SessionPhase.ACTIVE -> stopSelf(latestStartId)
                sessionDeadlineReached(
                    session,
                    System.currentTimeMillis(),
                    SystemClock.elapsedRealtime(),
                    currentBootCount(),
                ) == true -> finish(session.timedOut(System.currentTimeMillis()))
                sessionDeadlineReached(
                    session,
                    System.currentTimeMillis(),
                    SystemClock.elapsedRealtime(),
                    currentBootCount(),
                ) == null -> {
                    finish(session.timedOut(System.currentTimeMillis()).copy(
                        error = "无法确认接水会话时钟基准，请到原 App 核对账单",
                    ))
                }
                else -> {
                    val prepared = withTimeoutOrNull(TRACE_RESTORE_TIMEOUT_MS) { prepareTrace(session) } ?: session
                    val polling = WaterSessionRunner(
                        initial = prepared,
                        repository = repository,
                        loadBill = billRepository::findDetailByOrderNo,
                        loadRecentBills = { since -> billRepository.loadRecentOrders(since, maxPages = 2) },
                        onUpdate = ::save,
                        clock = System::currentTimeMillis,
                        elapsedRealtime = SystemClock::elapsedRealtime,
                        loadBillById = billRepository::findDetailByOrderId,
                        bootCount = ::currentBootCount,
                        diagnostics = diagnostics,
                    )
                    runner = polling
                    if (pendingEnd) polling.requestEnd()
                    pendingEnd = false
                    finish(polling.run())
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @RequiresApi(35)
    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
        val session = store.session.value
        diagnostics.event(DiagLevel.Error, DiagFlow.Water, "service_timeout", traceId = session?.traceId.orEmpty())
        if (session != null && session.startedAt == activeStartedAt) sessionManager.onServiceTimeout(session)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun prepareTrace(initial: WaterSession): WaterSession {
        val existing = diagnostics.findTrace(initial.traceId)
        if (existing != null && existing.outcome == TraceOutcome.Running) {
            trace = existing
            return initial
        }
        val now = System.currentTimeMillis()
        val traceId = when {
            initial.traceId.isBlank() -> "water-${initial.startedAt}"
            existing != null -> "${initial.traceId}-$now"
            else -> initial.traceId
        }
        val fresh = WaterTrace(
            traceId = traceId,
            startedAt = initial.startedAt,
            updatedAt = now,
            source = "接水",
            deviceName = initial.deviceName,
            goodsId = initial.goodsId,
        )
        trace = fresh
        diagnostics.startTrace(fresh)
        return initial.copy(traceId = traceId)
    }

    private suspend fun save(session: WaterSession) {
        store.save(session)
        persistTrace(session)
        val now = SystemClock.elapsedRealtime()
        if (session.phase != lastNotifyPhase || now - lastNotifyAt >= NOTIFY_INTERVAL_MS) {
            lastNotifyAt = now
            lastNotifyPhase = session.phase
            NotificationChannels.notify(this, session, terminal = false, conversion = waterConversion)
        }
    }

    private fun persistTrace(session: WaterSession) {
        val currentTrace = trace ?: return
        val next = tracker.track(currentTrace, session)
        trace = next
        diagnostics.replaceTrace(next)
    }

    private suspend fun finish(session: WaterSession) {
        try {
            if (session.releaseAfterTimeout) {
                sessionManager.releaseTimedOut(session)
            } else {
                historyRepository.save(session)
                store.save(session)
                diagnostics.event(DiagLevel.Info, DiagFlow.Water, "terminal", traceId = session.traceId)
            }
            persistTrace(session)
            NotificationChannels.notify(this, session, terminal = true, conversion = waterConversion)
            NotificationChannels.scheduleSessionCancel(this)
        } finally {
            if (currentCoroutineContext().isActive) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                stopSelf(latestStartId)
            }
        }
    }

    private fun currentBootCount(): Int = runCatching {
        Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)

    private fun startForegroundCompat(session: WaterSession?) {
        val notification = NotificationChannels.build(this, session, conversion = waterConversion)
        ServiceCompat.startForeground(
            this,
            NotificationChannels.SESSION_NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    companion object {
        private const val ACTION_END = "io.github.winddrift.fuckpangguai.action.END_WATER"
        private const val EXTRA_STARTED_AT = "startedAt"
        private const val NOTIFY_INTERVAL_MS = 3_000L
        private const val TRACE_RESTORE_TIMEOUT_MS = 1_000L

        fun start(context: Context, session: WaterSession) {
            val intent = Intent(context, WaterSyncService::class.java).putExtra(EXTRA_STARTED_AT, session.startedAt)
            ContextCompat.startForegroundService(context, intent)
        }

        fun end(context: Context, session: WaterSession) {
            val intent = Intent(context, WaterSyncService::class.java)
                .setAction(ACTION_END)
                .putExtra(EXTRA_STARTED_AT, session.startedAt)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WaterSyncService::class.java))
        }
    }
}
