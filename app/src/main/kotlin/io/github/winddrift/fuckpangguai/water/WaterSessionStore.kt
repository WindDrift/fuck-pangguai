package io.github.winddrift.fuckpangguai.water

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.winddrift.fuckpangguai.storage.appDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

class WaterSessionStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val _session = MutableStateFlow<WaterSession?>(null)
    val session = _session.asStateFlow()

    suspend fun load(): WaterSession? = lock.withLock {
        val raw = context.appDataStore.data.first()[SESSION].orEmpty()
        val value = if (raw.isBlank()) {
            null
        } else {
            runCatching { json.decodeFromString<WaterSession>(raw) }.getOrNull()
        }
        _session.value = value
        value
    }

    suspend fun save(session: WaterSession) = lock.withLock {
        context.appDataStore.edit {
            it[SESSION] = json.encodeToString(WaterSession.serializer(), session)
        }
        _session.value = session
    }

    suspend fun clear(session: WaterSession) = lock.withLock {
        if (_session.value != session) return@withLock
        context.appDataStore.edit { it.remove(SESSION) }
        _session.value = null
    }

    private companion object {
        val SESSION = stringPreferencesKey("water_session")
    }
}
