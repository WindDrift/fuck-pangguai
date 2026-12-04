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
 * 展开态按阶段选官方模板：待确认 OS3 模板16/OS2 模板12（带按钮），
 * 进行中 OS3 模板22/OS2 模板6（带进度）；摘要态大岛模板5、小岛图标组合承载进度。
 */
object XiaomiFocus {
    const val PARAM_KEY = "miui.focus.param"
    const val PICS_KEY = "miui.focus.pics"
    const val ACTIONS_KEY = "miui.focus.actions"
    const val PIC_PRIMARY = "miui.focus.pic_primary"
    const val PIC_PRIMARY_DARK = "miui.focus.pic_primary_dark"
    const val ACTION_OPEN = "miui.focus.action_open"
    const val ACTION_CONFIRM = "miui.focus.action_confirm"

    private const val FOCUS_PROTOCOL_KEY = "notification_focus_protocol"
    private const val FOCUS_PROVIDER = "content://miui.statusbar.notification.public"
    private const val CACHE_MS = 30_000L

    private const val PROGRESS_COLOR = "#FF3482FF"
    private const val PROGRESS_TRACK = "#333482FF"

    data class Capability(
        val island: Boolean,
        val protocol: Int,
        val focusAllowed: Boolean?,
    ) {
        val os3: Boolean get() = island && protocol >= 3
        val canAttach: Boolean get() = protocol >= 2 && focusAllowed == true
    }

    data class ConfirmButton(
        val title: String,
        val intent: PendingIntent,
    )

    data class IslandContent(
        val headline: String,
        val ticker: String,
        val title: String,
        val content: String,
        val baseTitle: String,
        val baseContent: String,
        val timeoutSeconds: Int,
        val progress: Int? = null,
        val progressPoints: Int = 0,
        val progressLabel: String = "",
        val confirm: ConfirmButton? = null,
        val done: Boolean = false,
        val autoExpand: Boolean = false,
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
        capability.protocol < 2 -> null
        capability.focusAllowed == false -> "系统未允许本应用显示焦点通知；仍可使用普通通知"
        capability.canAttach -> "焦点通知已允许；官方模板若未生效，需小米接入资格或用 HyperCeiler 等模块解除白名单"
        else -> "系统未返回焦点通知状态；请在系统通知设置中查看"
    }

    fun attach(
        context: Context,
        builder: NotificationCompat.Builder,
        content: IslandContent,
        openIntent: PendingIntent,
    ) {
        runCatching {
            val capability = capability(context)
            if (!capability.canAttach) return
            val icon = Icon.createWithResource(context, R.drawable.ic_water_drop)
            val iconDark = Icon.createWithResource(context, R.drawable.ic_water_drop_dark)
            val extras = Bundle().apply {
                putString(PARAM_KEY, buildParamJson(content, os3 = capability.os3))
                putBundle(
                    PICS_KEY,
                    Bundle().apply {
                        putParcelable(PIC_PRIMARY, icon)
                        putParcelable(PIC_PRIMARY_DARK, iconDark)
                    },
                )
                putBundle(
                    ACTIONS_KEY,
                    Bundle().apply {
                        putParcelable(
                            ACTION_OPEN,
                            Notification.Action.Builder(icon, "打开", openIntent).build(),
                        )
                        content.confirm?.let { confirm ->
                            putParcelable(
                                ACTION_CONFIRM,
                                Notification.Action.Builder(icon, confirm.title, confirm.intent).build(),
                            )
                        }
                    },
                )
            }
            builder.addExtras(extras)
        }
    }

    internal fun buildParamJson(
        content: IslandContent,
        os3: Boolean = true,
        hasConfirm: Boolean = content.confirm != null,
    ): String = buildJsonObject {
        putJsonObject("param_v2") {
            put("protocol", 1)
            put("business", "pangguai")
            put("updatable", true)
            put("reopen", "reopen")
            put("islandFirstFloat", content.autoExpand)
            // 取水中每 3 秒刷新一次，更新即展开会让岛反复弹出，只允许首次出现时展开。
            put("enableFloat", false)
            put("timeout", (content.timeoutSeconds + 59) / 60)
            if (content.ticker.isNotBlank()) {
                put("ticker", content.ticker)
                put("aodTitle", content.ticker)
                put("aodPic", PIC_PRIMARY)
            }
            if (os3) {
                putJsonObject("param_island") {
                    put("islandProperty", 1)
                    put("islandTimeout", content.timeoutSeconds)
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
                            }
                        }
                        val progress = content.progress
                        if (progress != null) {
                            putJsonObject("progressTextInfo") {
                                putJsonObject("textInfo") {
                                    put("title", content.progressLabel.ifBlank { content.headline })
                                    put("showHighlightColor", false)
                                }
                                putJsonObject("progressInfo") {
                                    put("progress", progress.coerceIn(0, 100))
                                    put("colorReach", PROGRESS_COLOR)
                                    put("colorUnReach", PROGRESS_TRACK)
                                }
                            }
                        } else {
                            putJsonObject("textInfo") {
                                put("title", content.content.ifBlank { content.headline })
                                put("showHighlightColor", false)
                            }
                        }
                    }
                    putJsonObject("smallIslandArea") {
                        if (content.progress != null) {
                            putJsonObject("combinePicInfo") {
                                putJsonObject("picInfo") {
                                    put("type", 1)
                                    put("pic", PIC_PRIMARY)
                                }
                                putJsonObject("progressInfo") {
                                    put("progress", content.progress.coerceIn(0, 100))
                                    put("colorReach", PROGRESS_COLOR)
                                    put("colorUnReach", PROGRESS_TRACK)
                                    put("isCCW", false)
                                }
                            }
                        } else {
                            putJsonObject("picInfo") {
                                put("type", 1)
                                put("pic", PIC_PRIMARY)
                            }
                        }
                    }
                }
                putJsonObject("iconTextInfo") {
                    putJsonObject("animIconInfo") {
                        put("type", 0)
                        put("src", PIC_PRIMARY)
                        put("srcDark", PIC_PRIMARY_DARK)
                    }
                    put("title", content.title)
                    put("content", content.content)
                }
                if (content.progress != null) {
                    putJsonObject("picInfo") {
                        put("type", 1)
                        put("pic", PIC_PRIMARY)
                    }
                    putJsonObject("multiProgressInfo") {
                        put("title", content.progressLabel)
                        put("progress", content.progress.coerceIn(0, 100))
                        put("color", PROGRESS_COLOR)
                        put("points", content.progressPoints.coerceIn(0, 4))
                    }
                }
            } else {
                put("tickerPic", PIC_PRIMARY)
                put("tickerPicDark", PIC_PRIMARY_DARK)
                if (hasConfirm) {
                    putJsonObject("chatInfo") {
                        put("picProfile", PIC_PRIMARY)
                        put("title", content.title)
                        put("content", content.content)
                    }
                } else {
                    putJsonObject("baseInfo") {
                        put("type", 2)
                        put("title", content.title)
                        put("content", content.content)
                    }
                    putJsonObject("picInfo") {
                        put("type", 1)
                        put("pic", PIC_PRIMARY)
                    }
                    if (content.progress != null) {
                        putJsonObject("progressInfo") {
                            put("progress", content.progress.coerceIn(0, 100))
                            put("colorProgress", PROGRESS_COLOR)
                            put("colorProgressEnd", PROGRESS_COLOR)
                        }
                    }
                }
            }
            putJsonArray("actions") {
                if (hasConfirm) {
                    addJsonObject {
                        put("action", ACTION_CONFIRM)
                        put("type", 0)
                    }
                }
                addJsonObject {
                    put("action", ACTION_OPEN)
                    put("type", 0)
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