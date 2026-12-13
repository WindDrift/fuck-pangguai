package io.github.winddrift.fuckpangguai.scan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.winddrift.fuckpangguai.account.StoredAccount
import io.github.winddrift.fuckpangguai.device.ResolvedDevice
import io.github.winddrift.fuckpangguai.nfc.NfcAvailability
import io.github.winddrift.fuckpangguai.nfc.openNfcSettings
import io.github.winddrift.fuckpangguai.nfc.rememberNfcAvailability
import io.github.winddrift.fuckpangguai.ui.animation.ColorSpringSpec
import io.github.winddrift.fuckpangguai.ui.animation.ContentFadeSpec
import io.github.winddrift.fuckpangguai.ui.components.AnimatedCheckMark
import io.github.winddrift.fuckpangguai.ui.components.AppIcons
import io.github.winddrift.fuckpangguai.ui.components.AppSnackbarState
import io.github.winddrift.fuckpangguai.ui.components.LocalBackdrop
import io.github.winddrift.fuckpangguai.ui.components.LocalSnackbar
import io.github.winddrift.fuckpangguai.ui.components.MinimumTouchTarget
import io.github.winddrift.fuckpangguai.ui.components.ScanFrameOverlay
import io.github.winddrift.fuckpangguai.ui.components.TorchIcon
import io.github.winddrift.fuckpangguai.ui.components.rememberGlassPopup
import io.github.winddrift.fuckpangguai.ui.components.sheetBottomGap
import io.github.winddrift.fuckpangguai.ui.theme.CameraOverlayColors
import io.github.winddrift.fuckpangguai.update.UpdateState
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassBottomSheetDefaults
import top.yukonga.miuix.kmp.glass.glassBottomSheetSurface
import top.yukonga.miuix.kmp.layout.SheetMotion
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ScanScreen(
    controller: ScanController,
    onDeviceReady: (ResolvedDevice) -> Unit,
    skipDeviceInfo: Boolean = false,
    autoStartCamera: Boolean = true,
    cameraSessionStarted: Boolean = false,
    onCameraStarted: () -> Unit = {},
    account: StoredAccount? = null,
    updateState: UpdateState = UpdateState.Idle,
    onShowUpdate: () -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    onWarmUpLocation: () -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val state by controller.state.collectAsStateWithLifecycle()
    val nfc = rememberNfcAvailability()
    var resolvingSource by remember { mutableStateOf(ScanSource.Qr) }

    LaunchedEffect(state) {
        (state as? ScanState.Resolving)?.let { resolvingSource = it.source }
    }

    var manualInput by rememberSaveable { mutableStateOf(false) }
    val manualText = rememberTextFieldState()
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var startRequested by remember { mutableStateOf(false) }
    val cameraRequested = autoStartCamera || cameraSessionStarted
    val cameraState = if (cameraRequested && hasCameraPermission) rememberQrCameraState() else null
    val latestOnCameraStarted = rememberUpdatedState(onCameraStarted)

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (granted) onCameraStarted()
    }

    fun requestCameraStart() {
        startRequested = true
        if (hasCameraPermission) {
            onCameraStarted()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(autoStartCamera) {
        if (autoStartCamera && !hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(Unit) {
        onWarmUpLocation()
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
                hasCameraPermission = granted
                if (granted && startRequested) latestOnCameraStarted.value()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state) {
        if (state is ScanState.Resolving) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
    }

    LaunchedEffect(state, skipDeviceInfo) {
        val ready = state as? ScanState.DeviceReady ?: return@LaunchedEffect
        if (!skipDeviceInfo) return@LaunchedEffect
        // 先清空扫码状态，避免从确认页返回时再次自动跳转；trace 交给确认页继续。
        controller.reset(keepTrace = true)
        onDeviceReady(ready.device)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { QrImageDecoder.decode(context, uri) }
            }.getOrNull()
            if (result == null || result.text.isBlank()) {
                snackbar.show("相册图片里没有识别到二维码", isError = true)
            } else {
                controller.onQr(
                    ScanInput(
                        raw = result.text,
                        source = ScanSource.Gallery,
                        decodeMs = result.decodeMs,
                    ),
                )
            }
        }
    }

    fun submitManualInput() {
        val text = manualText.text.toString()
        if (text.isBlank()) return
        controller.onQr(ScanInput(text, ScanSource.Manual))
        manualInput = false
        manualText.clearText()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CameraOverlayColors.PreviewBackground),
    ) {
        val compactLayout = maxHeight < 620.dp
        if (cameraState != null) {
            QrCameraPreview(
                cameraState = cameraState,
                onQr = { input ->
                    if (state.acceptsCameraScan()) controller.onQr(input)
                },
                modifier = Modifier.fillMaxSize(),
            )
            ScanFrameOverlay(modifier = Modifier.fillMaxSize())
        }

        ScanHeader(
            account = account,
            showUpdate = updateState is UpdateState.Available,
            onShowUpdate = onShowUpdate,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        if ((cameraRequested || startRequested) && !hasCameraPermission) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp, vertical = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Info,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = CameraOverlayColors.IconMuted,
                )
                Text(
                    text = "需要相机权限才能扫码",
                    style = MiuixTheme.textStyles.title3,
                    color = CameraOverlayColors.PrimaryText,
                )
                Text(
                    text = "相册、手动输入与 NFC 仍然可用。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = CameraOverlayColors.SecondaryText,
                )
                Button(
                    onClick = {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("授权相机")
                }
                TextButton(
                    text = "去系统设置",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        }
                    },
                )
            }
        }

        if (!cameraRequested && !startRequested && state is ScanState.Idle) {
            ScanIdleCenter(
                nfc = nfc,
                onScan = { requestCameraStart() },
                modifier = Modifier.align(Alignment.Center),
                compact = compactLayout,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    top = if (compactLayout) 8.dp else 20.dp,
                    end = 16.dp,
                    bottom = (if (compactLayout) 8.dp else 20.dp) + bottomContentPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compactLayout) 8.dp else 16.dp),
        ) {
            if (nfc != NfcAvailability.Unsupported) {
                NfcHintPill(
                    text = if (nfc == NfcAvailability.Enabled) {
                        "碰一碰 NFC 标签也可识别"
                    } else {
                        "NFC 未开启，点此开启"
                    },
                    onClick = if (nfc == NfcAvailability.Disabled) {
                        {
                            if (!openNfcSettings(context)) {
                                snackbar.show("无法打开 NFC 设置", isError = true)
                            }
                        }
                    } else {
                        null
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                ScanToolButton(
                    icon = AppIcons.Photos,
                    contentDescription = "从相册选择",
                    onClick = { galleryLauncher.launch("image/*") },
                )
                if (cameraState != null) {
                    TorchToolButton(cameraState)
                }
                ScanToolButton(
                    icon = AppIcons.Edit,
                    contentDescription = "手动输入",
                    onClick = { manualInput = true },
                )
            }
        }

        AnimatedVisibility(
            visible = state is ScanState.Resolving,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(ContentFadeSpec) + scaleIn(ContentFadeSpec, initialScale = 0.94f),
            exit = fadeOut(ContentFadeSpec) + scaleOut(ContentFadeSpec, targetScale = 0.96f),
        ) {
            ResolvingOverlay(
                source = resolvingSource,
                modifier = Modifier.fillMaxSize(),
            )
        }

        ScanStateOverlays(
            state = state,
            onContinue = onDeviceReady,
            onConfirmBind = controller::confirmBind,
            onSkipBind = controller::skipBind,
            onReset = controller::reset,
            onOpenAlipay = { url -> openAlipay(context, url, snackbar) },
            modifier = Modifier.fillMaxSize(),
        )

        val glassPopup = rememberGlassPopup(manualInput)
        OverlayBottomSheet(
            show = manualInput,
            title = "手动输入",
            onDismissRequest = { manualInput = false },
            dimColor = if (glassPopup) GlassBottomSheetDefaults.ScrimColor else MiuixTheme.colorScheme.windowDimming,
            motion = if (glassPopup) SheetMotion.Glass else SheetMotion.Default,
            surface = if (glassPopup) glassBottomSheetSurface(LocalBackdrop.current) else null,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .sheetBottomGap(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextField(
                    state = manualText,
                    modifier = Modifier.fillMaxWidth(),
                    label = "二维码内容或 NQT/SN/IMEI",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = KeyboardActionHandler { submitManualInput() },
                )
                Button(
                    onClick = { submitManualInput() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = manualText.text.isNotBlank(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text("识别")
                }
            }
        }
    }
}

@Composable
private fun ScanHeader(
    account: StoredAccount?,
    showUpdate: Boolean,
    onShowUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(60_000L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(CameraOverlayColors.HeaderGradientStart, Color.Transparent),
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = greetingText(account, now.hour),
                    style = MiuixTheme.textStyles.title2,
                    color = CameraOverlayColors.PrimaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "对准设备上的二维码，或碰一碰 NFC 标签",
                    style = MiuixTheme.textStyles.footnote1,
                    color = CameraOverlayColors.SecondaryText,
                )
            }
            if (showUpdate) {
                UpdateAvailablePill(
                    onClick = onShowUpdate,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun UpdateAvailablePill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    MinimumTouchTarget(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(colors.primary)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = AppIcons.Update,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = colors.onPrimary,
            )
            Text(
                text = "新版本可用",
                style = MiuixTheme.textStyles.footnote1,
                color = colors.onPrimary,
            )
        }
    }
}

@Composable
private fun NfcHintPill(
    text: String,
    onClick: (() -> Unit)? = null,
) {
    if (onClick != null) {
        MinimumTouchTarget(onClick = onClick, role = Role.Button) {
            NfcHintPillContent(text)
        }
    } else {
        NfcHintPillContent(text)
    }
}

@Composable
private fun NfcHintPillContent(text: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CameraOverlayColors.PanelBackground)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = AppIcons.Scan,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = CameraOverlayColors.IconMuted,
        )
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = CameraOverlayColors.IconMuted,
        )
    }
}

@Composable
private fun ScanIdleCenter(
    nfc: NfcAvailability,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp, vertical = if (compact) 56.dp else 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 14.dp),
    ) {
        Icon(
            imageVector = if (nfc == NfcAvailability.Enabled) {
                AppIcons.SearchDevice
            } else {
                AppIcons.Scan
            },
            contentDescription = null,
            modifier = Modifier.size(if (compact) 48.dp else 64.dp),
            tint = CameraOverlayColors.FrameAccent,
        )
        if (nfc == NfcAvailability.Enabled) {
            Text(
                text = "NFC 读取已就绪",
                style = MiuixTheme.textStyles.title3,
                color = CameraOverlayColors.PrimaryText,
            )
        }
        Button(
            onClick = onScan,
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("扫描二维码")
        }
        if (nfc == NfcAvailability.Unsupported) {
            Text(
                text = "设备不支持 NFC",
                style = MiuixTheme.textStyles.footnote1,
                color = CameraOverlayColors.TertiaryText,
            )
        }
    }
}

@Composable
private fun TorchToolButton(cameraState: QrCameraState) {
    val torchOn by cameraState.torchOn.collectAsStateWithLifecycle()
    val flashAvailable by cameraState.flashAvailable.collectAsStateWithLifecycle()
    if (flashAvailable) {
        val torchTint by animateColorAsState(
            targetValue = if (torchOn) MiuixTheme.colorScheme.primary else CameraOverlayColors.Icon,
            animationSpec = ColorSpringSpec,
            label = "torchTint",
        )
        ScanToolButton(
            icon = TorchIcon,
            contentDescription = if (torchOn) "关闭手电筒" else "打开手电筒",
            tint = torchTint,
            onClick = cameraState::toggleTorch,
        )
    }
}

@Composable
private fun ScanToolButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = CameraOverlayColors.Icon,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(52.dp),
        backgroundColor = CameraOverlayColors.ToolBackground,
        cornerRadius = 26.dp,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp),
            tint = tint,
        )
    }
}

@Composable
private fun ResolvingOverlay(
    source: ScanSource,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = modifier.background(CameraOverlayColors.PillBackground),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.padding(horizontal = 32.dp),
            insideMargin = PaddingValues(0.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedCheckMark()
                Text(
                    text = when (source) {
                        ScanSource.Nfc -> "已读取标签"
                        ScanSource.Manual -> "已输入"
                        else -> "扫码成功"
                    },
                    style = MiuixTheme.textStyles.title3,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InfiniteProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = colors.primary,
                    )
                    Text(
                        text = if (source == ScanSource.Nfc) {
                            "正在解析设备…"
                        } else {
                            "正在获取设备信息…"
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = colors.onSurfaceSecondary,
                    )
                }
            }
        }
    }
}

private fun openAlipay(
    context: android.content.Context,
    url: String,
    snackbar: AppSnackbarState,
) {
    val ok = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.isSuccess
    if (!ok) {
        snackbar.show("无法打开支付宝", isError = true)
    }
}
