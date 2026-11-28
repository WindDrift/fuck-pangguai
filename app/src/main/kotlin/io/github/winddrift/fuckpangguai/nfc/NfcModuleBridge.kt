package io.github.winddrift.fuckpangguai.nfc

import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.winddrift.fuckpangguai.hook.NfcHookLogic

object NfcModuleBridge {
    private const val TAG = "NfcModuleBridge"
    private const val PREFS_GROUP = "nfc"

    @Volatile
    private var service: XposedService? = null

    fun onServiceBind(boundService: XposedService) {
        service = boundService
    }

    fun onServiceDied() {
        service = null
    }

    fun publishMode(mode: NfcTakeoverMode) {
        val current = service ?: return
        runCatching {
            current.getRemotePreferences(PREFS_GROUP)
                .edit()
                .putString(NfcHookLogic.TAKEOVER_MODE_KEY, mode.stored)
                .apply()
        }.onFailure {
            Log.w(TAG, "event=publish_mode_failed", it)
        }
    }
}
