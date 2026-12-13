package io.github.winddrift.fuckpangguai.nfc

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.winddrift.fuckpangguai.AppGraph
import io.github.winddrift.fuckpangguai.MainActivity
import io.github.winddrift.fuckpangguai.PangguaiApp
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.hook.NfcHookLogic
import io.github.winddrift.fuckpangguai.service.NotificationChannels
import io.github.winddrift.fuckpangguai.water.SessionPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 承接 NfcDispatcher 改写后交给本 App 的 NDEF 分发，不展示任何界面。
 *
 * 直达模式转交 MainActivity；仅通知模式暂存解析结果并发提示通知；
 * 未登录或通知不可用时退回打开 App。
 */
class NfcRelayActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as PangguaiApp).graph
        lifecycleScope.launch {
            val dispatched = runCatching { dispatch(graph) }
            if (dispatched.isFailure) {
                val error = dispatched.exceptionOrNull()
                if (error is CancellationException) throw error
                graph.diagnostics.event(
                    DiagLevel.Warn,
                    DiagFlow.Scan,
                    "nfc_relay_failed",
                    message = error?.javaClass?.simpleName.orEmpty(),
                )
                showRetry(graph)
            } else if (!isFinishing) {
                finish()
            }
        }
    }

    private fun showRetry(graph: AppGraph) {
        if (isFinishing || isDestroyed) return
        android.app.AlertDialog.Builder(this)
            .setMessage("碰一下处理失败，请重试或重新扫码")
            .setCancelable(false)
            .setNegativeButton("关闭") { _, _ -> finish() }
            .setPositiveButton("重试") { _, _ ->
                lifecycleScope.launch {
                    val result = runCatching { dispatch(graph) }
                    if (result.isFailure) {
                        val error = result.exceptionOrNull()
                        if (error is CancellationException) throw error
                        graph.diagnostics.event(
                            DiagLevel.Warn,
                            DiagFlow.Scan,
                            "nfc_relay_retry_failed",
                            message = error?.javaClass?.simpleName.orEmpty(),
                        )
                        showRetry(graph)
                    } else if (!isFinishing) {
                        finish()
                    }
                }
            }
            .show()
    }

    private suspend fun dispatch(graph: AppGraph) {
        val payload = readPayload(intent)
        if (payload == null || !NfcHookLogic.matchesTakeoverUri(payload.rawUrl)) return
        when (graph.settingsStore.getNfcTakeoverMode()) {
            NfcTakeoverMode.Off -> {
                graph.diagnostics.event(DiagLevel.Debug, DiagFlow.Scan, "nfc_relay_off")
            }

            NfcTakeoverMode.Direct -> openDevicePage(graph, payload)

            NfcTakeoverMode.Notify -> {
                if (!graph.accountStore.hasActiveSession()) {
                    graph.diagnostics.event(DiagLevel.Info, DiagFlow.Scan, "nfc_relay_needs_login")
                    openApp(graph, NfcEntryController.EXTRA_NEEDS_LOGIN)
                    return
                }
                val session = graph.waterSessionStore.session.value
                if (session != null && session.phase in SessionPhase.ACTIVE) {
                    graph.diagnostics.event(
                        DiagLevel.Debug,
                        DiagFlow.Scan,
                        "nfc_relay_session_active",
                        fields = mapOf("phase" to session.phase),
                    )
                    return
                }
                if (graph.nfcPendingStore.load() != null) {
                    graph.diagnostics.event(DiagLevel.Debug, DiagFlow.Scan, "nfc_relay_pending_active")
                    return
                }
                NotificationChannels.notifyIdentifying(this)
                val prepared = try {
                    graph.headlessUnlockController.prepare(payload)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    graph.diagnostics.event(
                        DiagLevel.Warn,
                        DiagFlow.Scan,
                        "nfc_relay_prepare_failed",
                        message = throwable.message.orEmpty(),
                    )
                    null
                }
                if (prepared == null) {
                    NotificationChannels.cancelSessionNotification(this)
                    openDevicePage(graph, payload)
                    return
                }
                graph.nfcPendingStore.save(payload)
                val confirmed = prepared.confirmed != null
                if (confirmed && graph.settingsStore.isNfcDirectUnlockEnabled()) {
                    graph.diagnostics.event(DiagLevel.Info, DiagFlow.Scan, "nfc_relay_direct_unlock")
                    startHeadlessUnlock(graph, payload)
                    return
                }
                NotificationChannels.cancelSessionNotification(this)
                if (!NotificationChannels.notifyNfcPrompt(
                        this,
                        prepared.device.detail.name,
                        confirmButton = confirmed,
                    )
                ) {
                    graph.nfcPendingStore.clear()
                    runCatching { openDevicePage(graph, payload) }
                    return
                }
                graph.diagnostics.event(
                    DiagLevel.Info,
                    DiagFlow.Scan,
                    "nfc_relay_notified",
                    fields = mapOf(
                        "hasTagId" to (payload.tagId != null).toString(),
                        "confirmed" to confirmed.toString(),
                    ),
                )
            }
        }
    }

    private fun openDevicePage(graph: AppGraph, payload: NfcPayload) {
        openApp(
            graph,
            directUrl = payload.rawUrl,
            directUid = payload.uid,
        )
        graph.diagnostics.event(DiagLevel.Info, DiagFlow.Scan, "nfc_relay_direct")
    }

    private suspend fun startHeadlessUnlock(graph: AppGraph, payload: NfcPayload) {
        val started = runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                this,
                Intent(this, io.github.winddrift.fuckpangguai.service.HeadlessUnlockService::class.java)
                    .setAction(io.github.winddrift.fuckpangguai.service.HeadlessUnlockService.ACTION_CONFIRM)
                    .putExtra(
                        io.github.winddrift.fuckpangguai.service.HeadlessUnlockService.EXTRA_RAW_URL,
                        payload.rawUrl,
                    )
                    .putExtra(
                        io.github.winddrift.fuckpangguai.service.HeadlessUnlockService.EXTRA_UID,
                        payload.uid,
                    ),
            )
        }.isSuccess
        if (!started) {
            graph.nfcPendingStore.clear()
            NotificationChannels.cancelSessionNotification(this)
            openDevicePage(graph, payload)
        }
    }

    private fun openApp(
        graph: AppGraph,
        extraKey: String? = null,
        directUrl: String? = null,
        directUid: String? = null,
    ) {
        val target = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (extraKey != null) target.putExtra(extraKey, true)
        if (directUrl != null) {
            target.putExtra(NfcEntryController.EXTRA_DIRECT_RAW_URL, directUrl)
            target.putExtra(NfcEntryController.EXTRA_DIRECT_UID, directUid)
        }
        startActivity(target)
    }

    private fun readPayload(intent: Intent?): NfcPayload? {
        intent ?: return null
        @Suppress("DEPRECATION")
        val messages = intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
            ?.filterIsInstance<NdefMessage>()
            .orEmpty()
        val rawUrl = messages.asSequence()
            .flatMap { it.records.asSequence() }
            .mapNotNull { record ->
                runCatching { record.toUri()?.toString() }.getOrNull()
            }
            .firstOrNull()
            ?: return null
        @Suppress("DEPRECATION")
        val tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG) as? Tag
        val uid = tag?.id?.joinToString("") { "%02x".format(it) }
        return NfcPayloadParser.parse(rawUrl, uid)
    }
}
