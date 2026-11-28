package io.github.winddrift.fuckpangguai.nfc

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.winddrift.fuckpangguai.storage.appDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PendingNfcTap(
    val rawUrl: String,
    val uid: String? = null,
    val tagId: String? = null,
    val alipayServiceId: String? = null,
    val sn: String? = null,
    val nqt: String? = null,
    val imei: String? = null,
    val savedAt: Long = 0L,
) {
    fun toPayload(): NfcPayload = NfcPayload(
        rawUrl = rawUrl,
        uid = uid,
        tagId = tagId,
        alipayServiceId = alipayServiceId,
        sn = sn,
        nqt = nqt,
        imei = imei,
    )
}

object NfcPendingPolicy {
    const val TTL_MS = 10 * 60_000L

    fun isExpired(savedAt: Long, now: Long): Boolean =
        savedAt <= 0L || now - savedAt > TTL_MS
}

class NfcPendingStore(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun save(payload: NfcPayload, now: Long = System.currentTimeMillis()) {
        val pending = PendingNfcTap(
            rawUrl = payload.rawUrl,
            uid = payload.uid,
            tagId = payload.tagId,
            alipayServiceId = payload.alipayServiceId,
            sn = payload.sn,
            nqt = payload.nqt,
            imei = payload.imei,
            savedAt = now,
        )
        context.appDataStore.edit { it[PENDING] = json.encodeToString(pending) }
    }

    fun observe(): kotlinx.coroutines.flow.Flow<PendingNfcTap?> =
        context.appDataStore.data.map { prefs -> decode(prefs[PENDING]) }

    suspend fun load(now: Long = System.currentTimeMillis()): PendingNfcTap? {
        val pending = decode(context.appDataStore.data.first()[PENDING]) ?: return null
        if (NfcPendingPolicy.isExpired(pending.savedAt, now)) {
            clear()
            return null
        }
        return pending
    }

    suspend fun consume(now: Long = System.currentTimeMillis()): PendingNfcTap? {
        val pending = context.appDataStore.data.first()[PENDING]
        if (pending != null) clear()
        val decoded = decode(pending) ?: return null
        return decoded.takeUnless { NfcPendingPolicy.isExpired(it.savedAt, now) }
    }

    suspend fun clear() {
        context.appDataStore.edit { it.remove(PENDING) }
    }

    private fun decode(raw: String?): PendingNfcTap? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.decodeFromString(PendingNfcTap.serializer(), raw) }.getOrNull()
    }

    private companion object {
        val PENDING = stringPreferencesKey("nfc_pending_v1")
    }
}
