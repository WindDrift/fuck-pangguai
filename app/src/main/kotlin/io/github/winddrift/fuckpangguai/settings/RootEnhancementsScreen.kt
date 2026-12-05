package io.github.winddrift.fuckpangguai.settings

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.winddrift.fuckpangguai.nfc.NfcTakeoverMode
import io.github.winddrift.fuckpangguai.service.XiaomiFocus
import io.github.winddrift.fuckpangguai.storage.AppSettingsStore
import io.github.winddrift.fuckpangguai.ui.components.AppDropdownPreference
import io.github.winddrift.fuckpangguai.ui.components.LocalSnackbar
import io.github.winddrift.fuckpangguai.ui.components.PreferenceDivider
import io.github.winddrift.fuckpangguai.ui.components.PreferenceGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun RootEnhancementsScreen(
    settingsStore: AppSettingsStore,
    scrollBehavior: ScrollBehavior,
    bottomContentPadding: Dp,
    topContentPadding: Dp = 0.dp,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val mode by settingsStore.nfcTakeoverMode.collectAsStateWithLifecycle(initialValue = NfcTakeoverMode.Notify)
    val directUnlock by settingsStore.nfcDirectUnlock.collectAsStateWithLifecycle(initialValue = false)
    val aospFallback by settingsStore.nfcAospFallback.collectAsStateWithLifecycle(initialValue = false)
    var notificationsAllowed by remember { mutableStateOf(false) }
    var promotionAllowed by remember { mutableStateOf(true) }
    var focusCapability by remember { mutableStateOf<XiaomiFocus.Capability?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    LifecycleResumeEffect(context) {
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        promotionAllowed = Build.VERSION.SDK_INT < 36 ||
            context.getSystemService(NotificationManager::class.java)
                ?.canPostPromotedNotifications() == true
        val query = scope.launch {
            focusCapability = withContext(Dispatchers.IO) {
                XiaomiFocus.capability(context, force = true)
            }
        }
        onPauseOrDispose { query.cancel() }
    }

    fun openSettings(promotion: Boolean = false) {
        val ordinary = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        if (promotion && Build.VERSION.SDK_INT >= 36) {
            try {
                context.startActivity(Intent(ordinary).setAction(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS))
                return
            } catch (_: ActivityNotFoundException) {
                // 部分系统只提供应用通知设置，不提供单独的实时活动页面。
            }
        }
        try {
            context.startActivity(ordinary)
        } catch (_: ActivityNotFoundException) {
            snackbar.show("无法打开系统通知设置", isError = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp + topContentPadding, end = 16.dp, bottom = 12.dp + bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PreferenceGroup(title = "NFC") {
                AppDropdownPreference(
                    items = NfcTakeoverMode.entries.map { it.label },
                    selectedIndex = mode.ordinal,
                    title = "碰一下接管",
                    summary = mode.description,
                    onSelectedIndexChange = { index ->
                        val selected = NfcTakeoverMode.entries[index]
                        scope.launch { settingsStore.setNfcTakeoverMode(selected) }
                        if (selected != NfcTakeoverMode.Off && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
                if (mode == NfcTakeoverMode.Notify) {
                    PreferenceDivider()
                    SwitchPreference(
                        checked = directUnlock,
                        onCheckedChange = { enabled ->
                            scope.launch { settingsStore.setNfcDirectUnlockEnabled(enabled) }
                        },
                        title = "碰一下直接开锁",
                        summary = "已确认设备碰一下后不打开 App 直接解锁，进度在超级岛展示；未确认设备仍需在 App 内确认",
                    )
                }
                if (mode != NfcTakeoverMode.Off) {
                    SwitchPreference(
                        checked = aospFallback,
                        onCheckedChange = { enabled ->
                            scope.launch { settingsStore.setNfcAospFallbackEnabled(enabled) }
                        },
                        title = "回退 AOSP 实时活动",
                        summary = "开启后进行中通知用 Android 实时活动样式；关闭则强制小米官方模板并随进度自动展开",
                    )
                    if (!notificationsAllowed) {
                        PreferenceDivider()
                        ArrowPreference(
                            title = "通知未开启",
                            summary = "前往系统设置，允许本应用显示取水通知",
                            onClick = { openSettings() },
                        )
                    } else if (!promotionAllowed) {
                        PreferenceDivider()
                        ArrowPreference(
                            title = "实时活动未开启",
                            summary = "点按设置 Android 实时活动；此开关不是小米大岛授权",
                            onClick = { openSettings(promotion = true) },
                        )
                    }
                    focusCapability?.let { capability ->
                        XiaomiFocus.statusSummary(capability)?.let { summary ->
                            PreferenceDivider()
                            ArrowPreference(
                                title = "小米超级岛",
                                summary = summary,
                                onClick = { openSettings() },
                            )
                        }
                    }
                }
            }
        }
    }
}
