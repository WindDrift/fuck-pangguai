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
import io.github.winddrift.fuckpangguai.water.SessionPhase
import io.github.winddrift.fuckpangguai.water.WaterConversion
import io.github.winddrift.fuckpangguai.water.WaterSession
import io.github.winddrift.fuckpangguai.water.formatAmountWithWater

object NotificationChannels {
    const val WATER_SESSION = "water_session"
    const val SESSION_NOTIFICATION_ID = 4101

    const val NFC_TAP_PROMPT = "nfc_tap_prompt"
    const val NFC_TAP_NOTIFICATION_ID = 4102

    private const val NFC_TAP_TIMEOUT_MS = 10 * 60_000L
    private const val TERMINAL_NOTIFICATION_KEEP_MS = 60_000L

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

    fun buildNfcPrompt(context: Context): android.app.Notification {
        val contentIntent = android.app.PendingIntent.getActivity(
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
        val builder = NotificationCompat.Builder(context, NFC_TAP_PROMPT)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle("碰一下待确认")
            .setContentText("点按打开 App 确认取水")
            .setStyle(NotificationCompat.BigTextStyle().bigText("点按打开 App 确认取水"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText("待确认")
            .setContentIntent(contentIntent)
            .setTimeoutAfter(NFC_TAP_TIMEOUT_MS)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = "待确认",
                ticker = "待确认",
                frontTitle = "碰一下",
                infoTitle = "待确认",
                infoContent = "点按确认取水",
                baseTitle = "碰一下待确认",
                baseContent = "点按打开 App 确认取水",
                timeoutMinutes = 10,
            ),
            contentIntent,
        )
        return builder.build()
    }

    @SuppressLint("MissingPermission")
    fun notifyNfcPrompt(context: Context): Boolean {
        if (!canPost(context)) return false
        return runCatching {
            NotificationManagerCompat.from(context)
                .notify(NFC_TAP_NOTIFICATION_ID, buildNfcPrompt(context))
            true
        }.getOrDefault(false)
    }

    fun cancelNfcPrompt(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NFC_TAP_NOTIFICATION_ID)
        }
    }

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
        val builder = NotificationCompat.Builder(context, WATER_SESSION)
            .setSmallIcon(R.drawable.ic_water_drop)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setShortCriticalText(shortCritical)
            .setRequestPromotedOngoing(true)
            .setOngoing(!terminal)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
        XiaomiFocus.attach(
            context,
            builder,
            XiaomiFocus.IslandContent(
                headline = NotificationTexts.sessionHeadline(session),
                ticker = shortCritical,
                frontTitle = "取水",
                infoTitle = title,
                infoContent = session?.deviceName?.takeIf { it.isNotBlank() } ?: "等待设备状态",
                baseTitle = title,
                baseContent = text,
                timeoutMinutes = 60,
                done = terminal,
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
