package io.github.winddrift.fuckpangguai.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.winddrift.fuckpangguai.R
import io.github.winddrift.fuckpangguai.storage.AppSettingsStore
import io.github.winddrift.fuckpangguai.water.SessionPhase
import kotlinx.coroutines.launch
import io.github.winddrift.fuckpangguai.water.WaterConversion
import io.github.winddrift.fuckpangguai.water.WaterSession
import io.github.winddrift.fuckpangguai.water.formatAmountWithWater

object NotificationChannels {
    const val WATER_SESSION = "water_session"
    const val SESSION_NOTIFICATION_ID = 4101

    const val NFC_TAP_PROMPT = "nfc_tap_prompt"
    const val NFC_TAP_NOTIFICATION_ID = 4102

    private const val NFC_TAP_TIMEOUT_MS = 10 * 60_000L
    private const val IDENTIFYING_TIMEOUT_MS = 2 * 60_000L
    private const val TERMINAL_NOTIFICATION_KEEP_MS = 15_000L

    @Volatile
    private var aospFallback = false

    fun watchSettings(scope: kotlinx.coroutines.CoroutineScope, settingsStore: AppSettingsStore) {
        scope.launch { settingsStore.nfcAospFallback.collect { aospFallback = it } }
    }

    /** ongoing+promoted 会被 HyperOS 路由到 AOSP 实时活动并压过官方模板；官方优先时两者都不设。 */
    private fun officialPreferred(context: Context): Boolean =
        XiaomiFocus.capability(context).canAttach && !aospFallback

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            WATER_SESSION,
            "接水状态",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "接水进度与结算状态"
        }
        val prompt = NotificationChannel(
            NFC_TAP_PROMPT,
            "碰一下取水",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "碰一下饮水机标签后的待确认提醒"
        }
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(prompt)
    }

    fun buildNfcPrompt(
        context: Context,
        deviceName: String,
        confirmButton: Boolean,
    ): android.app.Notification {
        val contentIntent = openAppIntent(context)
        val name = deviceName.ifBlank { "饮水机" }
        val text = if (confirmButton) {
            "点按展开超级岛确认开锁"
        } else {
            "需先在 App 内确认该设备"
        }
        val official = officialPreferred(context)
        val builder = NotificationCompat.Builder(context, NFC_TAP_PROMPT)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("碰一下待确认")
            .setContentText("$name · $text")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name · $text"))
            .setOngoing(!official)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(!official)
            .setShortCriticalText("待确认")
            .setContentIntent(contentIntent)
            .setTimeoutAfter(NFC_TAP_TIMEOUT_MS)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "待确认",
                ticker = "待确认",
                title = name,
                content = text,
                baseTitle = "碰一下待确认",
                baseContent = "$name · $text",
                timeoutSeconds = 600,
                confirm = if (confirmButton) {
                    XiaomiFocus.ConfirmButton("确认开锁", confirmUnlockIntent(context))
                } else {
                    null
                },
            ),
            contentIntent,
        )
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun notifyNfcPrompt(context: Context, deviceName: String, confirmButton: Boolean): Boolean {
        if (!canPost(context)) return false
        return runCatching {
            NotificationManagerCompat.from(context)
                .notify(NFC_TAP_NOTIFICATION_ID, buildNfcPrompt(context, deviceName, confirmButton))
            true
        }.getOrDefault(false)
    }

    fun cancelNfcPrompt(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NFC_TAP_NOTIFICATION_ID)
        }
    }

    fun cancelSessionNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(SESSION_NOTIFICATION_ID)
        }
    }

    /** 碰一下后立刻上岛的占位通知：设备解析完成前先给反馈，解析完由解锁通知接手同一 ID。 */
    fun buildIdentifying(context: Context): android.app.Notification {
        val contentIntent = openAppIntent(context)
        val official = officialPreferred(context)
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("正在识别设备")
            .setContentText("正在识别饮水机")
            .setOngoing(!official)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(!official)
            .setShortCriticalText("识别中")
            .setContentIntent(contentIntent)
            .setTimeoutAfter(IDENTIFYING_TIMEOUT_MS)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "识别中",
                ticker = "识别中",
                title = "饮水机",
                content = "正在识别饮水机",
                baseTitle = "正在识别设备",
                baseContent = "正在识别饮水机",
                timeoutSeconds = 120,
                autoExpand = true,
            ),
            contentIntent,
        )
        return builder.build()
    }

    /** 无通知权限时跳过，不阻断解锁。 */
    @SuppressLint("MissingPermission")
    fun notifyIdentifying(context: Context) {
        if (!canPost(context)) return
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(SESSION_NOTIFICATION_ID, buildIdentifying(context))
        }
    }

    /** 岛上「确认开锁」按钮：通知 action 启动前台服务有后台豁免，解锁全程保活。 */
    fun confirmUnlockIntent(context: Context): android.app.PendingIntent =
        android.app.PendingIntent.getForegroundService(
            context,
            3,
            android.content.Intent(context, HeadlessUnlockService::class.java)
                .setAction(HeadlessUnlockService.ACTION_CONFIRM),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE,
        )

    fun buildUnlocking(context: Context, deviceName: String?): android.app.Notification {
        val contentIntent = openAppIntent(context)
        val official = officialPreferred(context)
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("正在解锁")
            .setContentText("碰一下取水，无需打开 App")
            .setOngoing(!official)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(!official)
            .setShortCriticalText("解锁中")
            .setContentIntent(contentIntent)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "解锁中",
                ticker = "解锁中",
                title = deviceName?.takeIf { it.isNotBlank() } ?: "正在解锁设备",
                content = "正在解锁，无需打开 App",
                baseTitle = "正在解锁",
                baseContent = "碰一下取水，无需打开 App",
                timeoutSeconds = 120,
                progress = 5,
                progressPoints = 3,
                progressLabel = "解锁中",
                autoExpand = true,
            ),
            contentIntent,
        )
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun notifyUnlocking(context: Context, deviceName: String?) {
        if (!canPost(context)) return
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(SESSION_NOTIFICATION_ID, buildUnlocking(context, deviceName))
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyUnlockFailed(context: Context, message: String) {
        if (!canPost(context)) return
        val contentIntent = openAppIntent(context)
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("解锁失败")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setShortCriticalText("解锁失败")
            .setContentIntent(contentIntent)
            .setTimeoutAfter(TERMINAL_NOTIFICATION_KEEP_MS)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "解锁失败",
                ticker = "解锁失败",
                title = "解锁失败",
                content = message,
                baseTitle = "解锁失败",
                baseContent = message,
                timeoutSeconds = 15,
                done = true,
            ),
            contentIntent,
        )
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(SESSION_NOTIFICATION_ID, builder.build())
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyDryRunStage(context: Context, progress: Int, label: String) {
        if (!canPost(context)) return
        val contentIntent = openAppIntent(context)
        val official = officialPreferred(context)
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("演练模式")
            .setContentText("模拟进度，未真实解锁")
            .setOngoing(!official)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(!official)
            .setShortCriticalText("演练中")
            .setContentIntent(contentIntent)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "演练中",
                ticker = "演练中",
                title = "演练模式",
                content = "模拟进度，未真实解锁",
                baseTitle = "演练模式",
                baseContent = "模拟进度，未真实解锁",
                timeoutSeconds = 120,
                progress = progress,
                progressPoints = 3,
                progressLabel = label,
            ),
            contentIntent,
        )
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(SESSION_NOTIFICATION_ID, builder.build())
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyDryRunDone(context: Context, deviceName: String) {
        if (!canPost(context)) return
        val contentIntent = openAppIntent(context)
        val text = "$deviceName 演练完成，未真实解锁与扣费"
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("演练完成")
            .setContentText(text)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setShortCriticalText("演练完成")
            .setContentIntent(contentIntent)
            .setTimeoutAfter(TERMINAL_NOTIFICATION_KEEP_MS)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "演练完成",
                ticker = "演练完成",
                title = "演练完成",
                content = text,
                baseTitle = "演练完成",
                baseContent = text,
                timeoutSeconds = 15,
                progress = 100,
                progressPoints = 3,
                progressLabel = "演练完成",
                done = true,
            ),
            contentIntent,
        )
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(SESSION_NOTIFICATION_ID, builder.build())
        }
    }

    private fun openAppIntent(context: Context): android.app.PendingIntent =
        android.app.PendingIntent.getActivity(
            context,
            1,
            android.content.Intent(context, io.github.winddrift.fuckpangguai.MainActivity::class.java)
                .putExtra(
                    io.github.winddrift.fuckpangguai.nfc.NfcEntryController.EXTRA_OPEN_PENDING,
                    true,
                )
                .addFlags(
                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE,
        )

    /** 前台服务通知不适用 setTimeoutAfter，结算终态用定时广播清理，仍处接水的通知不受影响。 */
    fun scheduleSessionCancel(context: Context) {
        runCatching {
            val alarm = context.getSystemService(android.app.AlarmManager::class.java) ?: return
            val pending = android.app.PendingIntent.getBroadcast(
                context,
                2,
                android.content.Intent(context, WaterNotificationCleanupReceiver::class.java),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            alarm.set(
                android.app.AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + TERMINAL_NOTIFICATION_KEEP_MS,
                pending,
            )
        }
    }

    private fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun build(
        context: Context,
        session: WaterSession?,
        terminal: Boolean = false,
        conversion: WaterConversion? = null,
    ): android.app.Notification {
        val title = when (session?.phase) {
            SessionPhase.SETTLING -> "正在结算"
            SessionPhase.PAID -> "接水已完成并支付"
            SessionPhase.FINISHED_NO_CHARGE -> "接水已结束"
            SessionPhase.PAY_UNKNOWN -> "支付状态待确认"
            SessionPhase.FAULT -> "设备异常"
            else -> "接水中"
        }
        val text = buildString {
            session?.deviceName?.takeIf { it.isNotBlank() }?.let { append(it) }
            session?.amount?.takeIf { it.isNotBlank() }?.let { amount ->
                if (isNotEmpty()) append(" · ")
                append("用量 ").append(formatAmountWithWater(amount, conversion))
            }
            if (isEmpty()) append("保持前台服务，等待设备结算")
        }
        val contentIntent = android.app.PendingIntent.getActivity(
            context,
            0,
            android.content.Intent(context, io.github.winddrift.fuckpangguai.MainActivity::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val shortCritical = NotificationTexts.sessionShortCritical(session)
        val official = officialPreferred(context)
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setShortCriticalText(shortCritical)
            .setRequestPromotedOngoing(!official)
            .setOngoing(!terminal && !official)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = NotificationTexts.sessionHeadline(session),
                ticker = shortCritical,
                title = session?.deviceName?.takeIf { it.isNotBlank() } ?: "饮水机",
                content = NotificationTexts.sessionContent(session, conversion),
                baseTitle = title,
                baseContent = text,
                timeoutSeconds = if (terminal) 15 else 3600,
                progress = NotificationTexts.sessionProgress(session),
                progressPoints = 3,
                progressLabel = NotificationTexts.sessionProgressLabel(session, conversion),
                done = terminal,
                autoExpand = true,
            ),
            contentIntent,
        )
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun notify(
        context: Context,
        session: WaterSession?,
        terminal: Boolean = false,
        conversion: WaterConversion? = null,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(context)
        if (manager.areNotificationsEnabled()) {
            runCatching {
                manager.notify(
                    SESSION_NOTIFICATION_ID,
                    build(context, session, terminal = terminal, conversion = conversion),
                )
            }
        }
    }
}
