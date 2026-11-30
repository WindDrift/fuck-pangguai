package io.github.winddrift.fuckpangguai.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import io.github.winddrift.fuckpangguai.R
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * 小米焦点通知/超级岛官方模板（param_v2）的探测与组装。
 *
 * 系统未允许时不附加参数；组装失败也不影响 AOSP 实时通知本身。
 */
object XiaomiFocus {
    const val PARAM_KEY = "miui.focus.param"
    const val PICS_KEY = "miui.focus.pics"
    const val ACTIONS_KEY = "miui.focus.actions"
    const val PIC_PRIMARY = "miui.focus.pic_primary"
    const val ACTION_OPEN = "miui.focus.action_open"

    private const val FOCUS_PROTOCOL_KEY = "notification_focus_protocol"
    private const val FOCUS_PROVIDER = "content://miui.statusbar.notification.public"
    private const val CACHE_MS = 30_000L

    data class Capability(
        val island: Boolean,
        val protocol: Int,
        val focusAllowed: Boolean?,
    ) {
        val canAttach: Boolean get() = island && protocol >= 3 && focusAllowed == true
    }

    data class IslandContent(
        val headline: String,
        val ticker: String,
        val frontTitle: String,
        val infoTitle: String,
        val infoContent: String,
        val baseTitle: String,
        val baseContent: String,
        val timeoutMinutes: Int,
        val done: Boolean = false,
    )

    @Volatile
    private var cached: Capability? = null

    @Volatile
    private var cachedAt = 0L

    @Synchronized
    fun capability(context: Context, force: Boolean = false): Capability {
        val now = SystemClock.elapsedRealtime()
        val hit = cached
        if (!force && hit != null && now - cachedAt < CACHE_MS) return hit
        val fresh = read(context.applicationContext)
        cached = fresh
        cachedAt = now
        return fresh
    }

    fun invalidate() {
        cached = null
    }

    fun statusSummary(capability: Capability): String? = when {
        !capability.island || capability.protocol < 3 -> null
        capability.focusAllowed == false -> "系统未允许本应用显示焦点通知；仍可使用普通通知"
        capability.canAttach -> "焦点通知已允许；模板生效还取决于小米接入资格与系统展示策略"
        else -> "系统未返回焦点通知状态；请在系统通知设置中查看"
    }

    fun attach(
        context: Context,
        builder: NotificationCompat.Builder,
        content: IslandContent,
        openIntent: PendingIntent,
    ) {
        runCatching {
            if (!capability(context).canAttach) return
            val icon = Icon.createWithResource(context, R.drawable.ic_water_drop)
            val extras = Bundle().apply {
                putString(PARAM_KEY, buildParamJson(content))
                putBundle(PICS_KEY, Bundle().apply { putParcelable(PIC_PRIMARY, icon) })
                putBundle(
                    ACTIONS_KEY,
                    Bundle().apply {
                        putParcelable(
                            ACTION_OPEN,
                            Notification.Action.Builder(icon, "打开", openIntent).build(),
                        )
                    },
                )
            }
            builder.addExtras(extras)
        }
    }

    internal fun buildParamJson(content: IslandContent): String = buildJsonObject {
        putJsonObject("param_v2") {
            put("protocol", 1)
            put("business", "pangguai")
            put("updatable", true)
            put("islandFirstFloat", false)
            put("enableFloat", false)
            put("islandTimeout", content.timeoutMinutes)
            if (content.ticker.isNotBlank()) {
                put("ticker", content.ticker)
                put("aodTitle", content.ticker)
            }
            putJsonObject("param_island") {
                put("islandProperty", 1)
                put("islandTimeout", content.timeoutMinutes)
                put("islandOrder", true)
                putJsonObject("bigIslandArea") {
                    putJsonObject("imageTextInfoLeft") {
                        put("type", 1)
                        putJsonObject("picInfo") {
                            put("type", 1)
                            put("pic", PIC_PRIMARY)
                        }
                        putJsonObject("textInfo") {
                            put("title", content.headline)
                            put("showHighlightColor", false)
                            put("narrowFont", true)
                        }
                    }
                    putJsonObject("textInfo") {
                        put("frontTitle", content.frontTitle)
                        put("title", content.infoTitle)
                        put("content", content.infoContent)
                        put("showHighlightColor", false)
                        put("narrowFont", false)
                        put("showDivider", true)
                    }
                }
                putJsonObject("smallIslandArea") {
                    putJsonObject("picInfo") {
                        put("type", 1)
                        put("pic", PIC_PRIMARY)
                    }
                }
            }
            putJsonObject("baseInfo") {
                put("type", 2)
                put("title", content.baseTitle)
                put("content", content.baseContent)
            }
            putJsonArray("actions") {
                addJsonObject {
                    put("action", ACTION_OPEN)
                    put("type", 1)
                }
            }
        }
    }.toString()

    private fun read(context: Context): Capability {
        val protocol = runCatching {
            Settings.System.getInt(context.contentResolver, FOCUS_PROTOCOL_KEY, 0)
        }.getOrDefault(0)
        val island = when (systemProperty("persist.sys.feature.island")) {
            "1" -> true
            // 隐藏属性读取被系统拦截时，焦点协议 3 同样只存在于支持超级岛的系统。
            null -> protocol >= 3
            else -> false
        }
        val focusAllowed = runCatching {
            context.contentResolver.call(
                Uri.parse(FOCUS_PROVIDER),
                "canShowFocus",
                null,
                Bundle().apply { putString("package", context.packageName) },
            )?.takeIf { it.containsKey("canShowFocus") }?.getBoolean("canShowFocus")
        }.getOrNull()
        return Capability(island = island, protocol = protocol, focusAllowed = focusAllowed)
    }

    private fun systemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        clazz.getMethod("get", String::class.java).invoke(null, key) as? String
    }.getOrNull()
}
