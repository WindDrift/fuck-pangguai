package io.github.winddrift.fuckpangguai.hook

/**
 * 「碰一下」AAR 改写决策，保持纯 JVM 实现便于单元测试。
 *
 * 只有在 URI 命中饮水机标签作用域、接管开关未关闭且本 App 的中继入口可解析时，
 * 才把支付宝的 AAR 目标包名改写为本 App；其余情况一律回退原生分发。
 */
object NfcHookLogic {
    const val TAKEOVER_MODE_KEY = "takeover_mode"
    const val MODE_OFF = "off"

    private const val TAKEOVER_SCHEME = "https"
    private const val TAKEOVER_HOST = "render.alipay.com"
    private const val TAKEOVER_PATH_PREFIX = "/p/s/ulink/ysj"

    fun matchesTakeoverUri(raw: String): Boolean {
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme ?: return false
        if (!scheme.equals(TAKEOVER_SCHEME, ignoreCase = true)) return false
        val host = uri.host ?: return false
        if (!host.equals(TAKEOVER_HOST, ignoreCase = true)) return false
        val path = uri.path ?: return false
        return path.startsWith(TAKEOVER_PATH_PREFIX)
    }

    fun shouldTakeOver(mode: String?, uris: List<String>, relayAvailable: Boolean): Boolean {
        if (mode == MODE_OFF) return false
        if (!relayAvailable) return false
        return uris.any(::matchesTakeoverUri)
    }
}
