package io.github.winddrift.fuckpangguai.hook

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

/**
 * 在 com.android.nfc 进程内把饮水机「碰一下」标签的 AAR 目标改写为本 App。
 *
 * 主 Hook 为 NfcDispatcher.extractAarPackages(NdefMessage)；HyperOS 改动签名时退到
 * tryNdef + checkForAar 组合。所有异常与不确定状态都回退原生分发（支付宝）。
 */
class NfcHookEntry : XposedModule() {
    private val installedStages = AtomicInteger(0)

    @Volatile
    private var processName: String? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var relayCheckedAt = 0L

    @Volatile
    private var relayAvailable = false

    private val uriStack = ThreadLocal.withInitial { ArrayDeque<List<String>>() }

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        processName = param.processName
        log(
            Log.INFO,
            TAG,
            "event=module_loaded process=${param.processName} api=$apiVersion framework=$frameworkName",
        )
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != TARGET_PACKAGE) return
        if (processName != TARGET_PACKAGE) return
        val stagesAtStart = installedStages.get()
        if (isReady(stagesAtStart)) return
        runCatching {
            log(Log.INFO, TAG, "event=hook_install_started stages=$stagesAtStart")
            val dispatcher = param.classLoader.loadClass(DISPATCHER_CLASS)
            if (installedStages.get() and CONTEXT_HOOK_INSTALLED == 0) {
                val contextInstalled = runCatching { captureDispatcherContext(dispatcher) }
                    .onFailure { log(Log.ERROR, TAG, "event=context_hook_install_failed", it) }
                    .getOrDefault(false)
                if (contextInstalled) installedStages.getAndUpdate { it or CONTEXT_HOOK_INSTALLED }
                else log(Log.WARN, TAG, "event=context_hook_missing target=$DISPATCHER_CLASS")
            }
            if (installedStages.get() and PRIMARY_HOOK_INSTALLED == 0 &&
                !hasFallbackHook(installedStages.get())
            ) {
                val primaryInstalled = runCatching { installPrimary(dispatcher) }
                    .onFailure { log(Log.ERROR, TAG, "event=primary_hook_install_failed", it) }
                    .getOrDefault(false)
                if (primaryInstalled) {
                    installedStages.getAndUpdate { it or PRIMARY_HOOK_INSTALLED }
                } else {
                    log(Log.WARN, TAG, "event=primary_hook_missing fallback=$CHECK_AAR_METHOD")
                    val fallbackStages = runCatching { installFallback(dispatcher) }
                        .onFailure { log(Log.ERROR, TAG, "event=fallback_hook_install_failed", it) }
                        .getOrDefault(0)
                    if (fallbackStages != 0) installedStages.getAndUpdate { it or fallbackStages }
                    if (hasFallbackHook(installedStages.get())) {
                        installedStages.getAndUpdate { it or FALLBACK_ACTIVE }
                    }
                }
            }
            val result = installedStages.get()
            log(
                if (isReady(result)) Log.INFO else Log.WARN,
                TAG,
                "event=hook_install_finished stages=$result missing=${missingStages(result)}",
            )
        }.onFailure {
            log(Log.ERROR, TAG, "event=hook_install_attempt_failed", it)
        }
    }

    private fun installPrimary(clazz: Class<*>): Boolean {
        val method = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == PRIMARY_METHOD &&
                candidate.parameterTypes.size == 1 &&
                candidate.parameterTypes[0] == NdefMessage::class.java
        } ?: return false
        method.isAccessible = true
        hook(method)
            .setId("nfc_extract_aar_packages")
            .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
            .intercept { chain ->
                val message = chain.getArg(0) as? NdefMessage
                val takeOver = runCatching { decide(message) }
                    .getOrElse {
                        log(Log.ERROR, TAG, "event=decide_failed", it)
                        false
                    }
                if (takeOver) listOf(OUR_PACKAGE) else chain.proceed()
            }
        log(Log.INFO, TAG, "event=hook_installed target=$PRIMARY_METHOD")
        return true
    }

    private fun installFallback(clazz: Class<*>): Int {
        val checkForAar = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == CHECK_AAR_METHOD && candidate.parameterTypes.size == 1
        } ?: return 0
        val tryNdef = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == TRY_NDEF_METHOD &&
                candidate.parameterTypes.size == 2 &&
                candidate.parameterTypes[1] == NdefMessage::class.java
        } ?: return 0

        checkForAar.isAccessible = true
        tryNdef.isAccessible = true

        var installed = 0
        if (installedStages.get() and FALLBACK_SCOPE_HOOK_INSTALLED == 0) {
            hook(tryNdef)
                .setId("nfc_try_ndef_scope")
                .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
                .intercept { chain ->
                    val stack = uriStack.get()
                    stack.addLast(urisOf(chain.getArg(1) as? NdefMessage))
                    try {
                        chain.proceed()
                    } finally {
                        stack.pollLast()
                    }
                }
            installed = installed or FALLBACK_SCOPE_HOOK_INSTALLED
            log(Log.INFO, TAG, "event=hook_installed target=$TRY_NDEF_METHOD")
        }

        if (installedStages.get() and FALLBACK_AAR_HOOK_INSTALLED == 0) {
            hook(checkForAar)
                .setId("nfc_check_for_aar")
                .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
                .intercept { chain ->
                    val original = chain.proceed()
                    val current = uriStack.get().peekLast()
                    val takeOver = current != null && runCatching { decideWithUris(current) }
                        .getOrElse {
                            log(Log.ERROR, TAG, "event=fallback_decide_failed", it)
                            false
                        }
                    if (takeOver && original == ALIPAY_PACKAGE) OUR_PACKAGE else original
                }
            installed = installed or FALLBACK_AAR_HOOK_INSTALLED
            log(Log.INFO, TAG, "event=hook_installed target=$CHECK_AAR_METHOD")
        }
        return installed
    }

    private fun captureDispatcherContext(clazz: Class<*>): Boolean {
        val constructor = clazz.declaredConstructors.firstOrNull { candidate ->
            candidate.parameterTypes.isNotEmpty() &&
                candidate.parameterTypes[0] == Context::class.java
        } ?: return false
        constructor.isAccessible = true
        hook(constructor)
            .setId("nfc_dispatcher_context")
            .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
            .intercept { chain ->
                (chain.getArg(0) as? Context)?.let { appContext = it }
                chain.proceed()
            }
        log(Log.INFO, TAG, "event=context_hook_installed")
        return true
    }

    private fun decide(message: NdefMessage?): Boolean =
        decideWithUris(urisOf(message))

    private fun decideWithUris(uris: List<String>): Boolean {
        val preferences = preferences() ?: return false
        val mode = try {
            preferences.getString(NfcHookLogic.TAKEOVER_MODE_KEY, null)
        } catch (throwable: Throwable) {
            log(Log.ERROR, TAG, "event=mode_read_failed", throwable)
            return false
        }
        val takeoverUri = uris.firstOrNull(NfcHookLogic::matchesTakeoverUri) ?: return false
        return NfcHookLogic.shouldTakeOver(mode, uris, relayAvailable(takeoverUri))
    }

    private fun urisOf(message: NdefMessage?): List<String> =
        message?.records?.mapNotNull { record ->
            runCatching { record.toUri()?.toString() }.getOrNull()
        }.orEmpty()

    private fun preferences(): SharedPreferences? {
        prefs?.let { return it }
        return runCatching { getRemotePreferences(PREFS_GROUP) }
            .getOrNull()
            ?.also { prefs = it }
    }

    private fun relayAvailable(uri: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - relayCheckedAt < RELAY_CACHE_MS) return relayAvailable
        val available = runCatching { resolveRelay(uri) }.getOrDefault(false)
        relayAvailable = available
        relayCheckedAt = now
        return available
    }

    private fun resolveRelay(uri: String): Boolean {
        val context = systemContext() ?: return false
        val intent = Intent(NfcAdapter.ACTION_NDEF_DISCOVERED).apply {
            setPackage(OUR_PACKAGE)
            data = Uri.parse(uri)
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val resolved = context.packageManager
            .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == OUR_PACKAGE
    }

    private fun systemContext(): Context? {
        appContext?.let { return it }
        return runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val thread = activityThread.getMethod("currentActivityThread").invoke(null)
                ?: return null
            activityThread.getMethod("getSystemContext").invoke(thread) as? Context
        }.getOrElse {
            log(Log.WARN, TAG, "event=system_context_failed", it)
            null
        }?.also { appContext = it }
    }

    private companion object {
        const val TAG = "PangguaiNfcHook"
        const val TARGET_PACKAGE = "com.android.nfc"
        const val DISPATCHER_CLASS = "com.android.nfc.NfcDispatcher"
        const val PRIMARY_METHOD = "extractAarPackages"
        const val CHECK_AAR_METHOD = "checkForAar"
        const val TRY_NDEF_METHOD = "tryNdef"
        const val OUR_PACKAGE = "io.github.winddrift.fuckpangguai"
        const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
        const val PREFS_GROUP = "nfc"
        const val RELAY_CACHE_MS = 30_000L
        const val CONTEXT_HOOK_INSTALLED = 1
        const val PRIMARY_HOOK_INSTALLED = 1 shl 1
        const val FALLBACK_SCOPE_HOOK_INSTALLED = 1 shl 2
        const val FALLBACK_AAR_HOOK_INSTALLED = 1 shl 3
        const val FALLBACK_ACTIVE = 1 shl 4

        fun hasFallbackHook(installed: Int): Boolean =
            installed and FALLBACK_SCOPE_HOOK_INSTALLED != 0 &&
                installed and FALLBACK_AAR_HOOK_INSTALLED != 0

        fun isReady(installed: Int): Boolean =
            installed and CONTEXT_HOOK_INSTALLED != 0 &&
                (installed and PRIMARY_HOOK_INSTALLED != 0 ||
                    installed and FALLBACK_ACTIVE != 0 && hasFallbackHook(installed))

        fun missingStages(installed: Int): String = buildList {
            if (installed and CONTEXT_HOOK_INSTALLED == 0) add("context")
            if (installed and PRIMARY_HOOK_INSTALLED == 0 &&
                installed and FALLBACK_SCOPE_HOOK_INSTALLED == 0
            ) add("primary_or_fallback_scope")
            if (installed and FALLBACK_SCOPE_HOOK_INSTALLED != 0 &&
                installed and FALLBACK_AAR_HOOK_INSTALLED == 0
            ) add("fallback_aar")
        }.joinToString(",").ifBlank { "none" }
    }
}
