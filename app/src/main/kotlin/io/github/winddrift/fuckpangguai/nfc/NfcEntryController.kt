package io.github.winddrift.fuckpangguai.nfc

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface NfcEntry {
    data class Direct(val payload: NfcPayload) : NfcEntry
    data object PendingFromNotification : NfcEntry
    data object NeedsLogin : NfcEntry
}

class NfcEntryController(private val pendingStore: NfcPendingStore) {

    private val _entry = MutableStateFlow<NfcEntry?>(null)
    val entry = _entry.asStateFlow()

    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when {
            intent.getBooleanExtra(EXTRA_NEEDS_LOGIN, false) -> {
                intent.removeExtra(EXTRA_NEEDS_LOGIN)
                _entry.value = NfcEntry.NeedsLogin
            }
            intent.getBooleanExtra(EXTRA_OPEN_PENDING, false) -> {
                intent.removeExtra(EXTRA_OPEN_PENDING)
                _entry.value = NfcEntry.PendingFromNotification
            }
            else -> {
                val rawUrl = intent.getStringExtra(EXTRA_DIRECT_RAW_URL)
                if (rawUrl.isNullOrBlank()) return
                val uid = intent.getStringExtra(EXTRA_DIRECT_UID)
                intent.removeExtra(EXTRA_DIRECT_RAW_URL)
                intent.removeExtra(EXTRA_DIRECT_UID)
                _entry.value = NfcEntry.Direct(NfcPayloadParser.parse(rawUrl, uid))
            }
        }
    }

    fun clear() {
        _entry.value = null
    }

    suspend fun consumePending(now: Long = System.currentTimeMillis()): NfcPayload? =
        pendingStore.consume(now)?.toPayload()

    suspend fun clearPending() {
        pendingStore.clear()
    }

    companion object {
        const val EXTRA_DIRECT_RAW_URL = "io.github.winddrift.fuckpangguai.extra.NFC_DIRECT_URL"
        const val EXTRA_DIRECT_UID = "io.github.winddrift.fuckpangguai.extra.NFC_DIRECT_UID"
        const val EXTRA_OPEN_PENDING = "io.github.winddrift.fuckpangguai.extra.NFC_OPEN_PENDING"
        const val EXTRA_NEEDS_LOGIN = "io.github.winddrift.fuckpangguai.extra.NFC_NEEDS_LOGIN"
    }
}
