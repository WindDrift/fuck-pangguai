package io.github.winddrift.fuckpangguai.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import io.github.winddrift.fuckpangguai.AppGraph
import io.github.winddrift.fuckpangguai.MainActivity
import io.github.winddrift.fuckpangguai.PangguaiApp
import io.github.winddrift.fuckpangguai.confirm.HeadlessUnlockResult
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.net.userMessage
import io.github.winddrift.fuckpangguai.nfc.NfcEntryController
import io.github.winddrift.fuckpangguai.nfc.NfcPayload
import io.github.winddrift.fuckpangguai.nfc.NfcPayloadParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 承接超级岛「确认开锁」按钮的前台服务：不打开 App 完成解锁，成功后交接 WaterSyncService。
 *
 * 解锁全程可能超过广播 10s 限制，通知 action 启动前台服务有后台豁免，因此用服务保活。
 */
class HeadlessUnlockService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationChannels.ensure(this)
        NotificationChannels.cancelNfcPrompt(this)
        ServiceCompat.startForeground(
            this,
            NotificationChannels.SESSION_NOTIFICATION_ID,
            NotificationChannels.buildUnlocking(this, null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        // startForeground 的首发通知不会立刻被路由上岛，补发一次 notify 让超级岛即时出现。
        NotificationChannels.notifyUnlocking(this, null)
        if (job?.isActive == true) return START_NOT_STICKY

        val graph = (application as PangguaiApp).graph
        val fromIntent = intent?.getStringExtra(EXTRA_RAW_URL)
            ?.let { raw -> NfcPayloadParser.parse(raw, intent.getStringExtra(EXTRA_UID)) }
        job = scope.launch {
            val payload = fromIntent ?: graph.nfcPendingStore.load()?.toPayload()
            if (payload == null) {
                ServiceCompat.stopForeground(this@HeadlessUnlockService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }
            when (val result = unlock(graph, payload)) {
                is HeadlessUnlockResult.Unlocked -> {
                    graph.nfcPendingStore.clear()
                    // 保留 4101，由 WaterSyncService 用同一 ID 接手取水通知，避免两条通知切换闪断。
                    ServiceCompat.stopForeground(this@HeadlessUnlockService, ServiceCompat.STOP_FOREGROUND_DETACH)
                    stopSelf()
                }

                is HeadlessUnlockResult.DryRun -> simulateDryRun(result.info.deviceName)

                is HeadlessUnlockResult.Fallback -> {
                    graph.diagnostics.event(
                        DiagLevel.Info,
                        DiagFlow.Confirm,
                        "headless_fallback",
                        message = result.reason,
                    )
                    graph.nfcPendingStore.clear()
                    ServiceCompat.stopForeground(this@HeadlessUnlockService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    openApp(payload)
                    stopSelf()
                }

                is HeadlessUnlockResult.Failed -> {
                    graph.diagnostics.event(
                        DiagLevel.Warn,
                        DiagFlow.Confirm,
                        "headless_failed",
                        message = result.message,
                    )
                    graph.nfcPendingStore.clear()
                    ServiceCompat.stopForeground(this@HeadlessUnlockService, ServiceCompat.STOP_FOREGROUND_DETACH)
                    NotificationChannels.notifyUnlockFailed(this@HeadlessUnlockService, result.message)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    /** 先解析设备再解锁，解析完成即可把设备名更新到岛上。 */
    private suspend fun unlock(graph: AppGraph, payload: NfcPayload): HeadlessUnlockResult {
        val prepared = try {
            graph.headlessUnlockController.prepare(payload)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            return HeadlessUnlockResult.Failed(throwable.userMessage())
        }
        if (prepared == null) return HeadlessUnlockResult.Fallback("标签需要先绑定设备")
        NotificationChannels.notifyUnlocking(this, prepared.device.detail.name)
        return graph.headlessUnlockController.runPrepared(prepared)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun simulateDryRun(deviceName: String) {
        val stages = listOf(33 to "解锁中", 66 to "出水中", 100 to "结算中")
        for ((progress, label) in stages) {
            NotificationChannels.notifyDryRunStage(this, progress, label)
            delay(DRY_RUN_STAGE_MS)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        NotificationChannels.notifyDryRunDone(this, deviceName)
        stopSelf()
    }

    private fun openApp(payload: NfcPayload) {
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(NfcEntryController.EXTRA_DIRECT_RAW_URL, payload.rawUrl)
                    .putExtra(NfcEntryController.EXTRA_DIRECT_UID, payload.uid)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    ),
            )
        }
    }

    companion object {
        const val ACTION_CONFIRM = "io.github.winddrift.fuckpangguai.action.ISLAND_CONFIRM"
        const val EXTRA_RAW_URL = "io.github.winddrift.fuckpangguai.extra.UNLOCK_RAW_URL"
        const val EXTRA_UID = "io.github.winddrift.fuckpangguai.extra.UNLOCK_UID"

        private const val DRY_RUN_STAGE_MS = 1_200L
    }
}