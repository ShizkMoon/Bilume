package app.bilume.feature.login

import android.content.ClipData
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.QrLoginMode
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.ui.UiMessage
import kotlinx.coroutines.launch

private val QR_MAX_SIZE = 240.dp

/**
 * 登录页公开入口：用 [AuthRepository] 创建并持有 [LoginViewModel]。
 *
 * 页面在 STARTED 时开始工作、在 STOPPED 时停止扫码轮询与倒计时；登录成功后通过
 * [onLoggedIn] 通知上层导航返回，[onBack] 交给顶部返回按钮。
 */
@Composable
fun LoginScreen(
    authRepository: AuthRepository,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: LoginViewModel = viewModel(factory = LoginViewModel.factory(authRepository))
    LoginScreen(viewModel = viewModel, onBack = onBack, onLoggedIn = onLoggedIn, modifier = modifier)
}

/** 登录页公开入口：由调用方提供 [LoginViewModel]。 */
@Composable
fun LoginScreen(
    viewModel: LoginViewModel,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnLoggedIn = rememberUpdatedState(onLoggedIn)

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onScreenStarted()
                Lifecycle.Event.ON_STOP -> viewModel.onScreenStopped()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            viewModel.onScreenStarted()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenStopped()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                LoginEffect.LoggedIn -> currentOnLoggedIn.value()
            }
        }
    }

    val actions = remember(viewModel) {
        LoginActions(
            onTabSelected = viewModel::onTabSelected,
            onQrModeSelected = viewModel::onQrModeSelected,
            onQrRefresh = viewModel::onQrRefresh,
            onUseQrInstead = viewModel::onUseQrInstead,
            onDismissSecurityChallenge = viewModel::onDismissSecurityChallenge,
            onUsernameChange = viewModel::onUsernameChange,
            onPasswordChange = viewModel::onPasswordChange,
            onTogglePasswordVisibility = viewModel::onTogglePasswordVisibility,
            onSubmitPassword = viewModel::onSubmitPassword,
            onReloadCountries = viewModel::onReloadCountries,
            onCountrySelected = viewModel::onCountrySelected,
            onTelChange = viewModel::onTelChange,
            onSmsCodeChange = viewModel::onSmsCodeChange,
            onSendSmsCode = viewModel::onSendSmsCode,
            onSubmitSmsLogin = viewModel::onSubmitSmsLogin,
            onCaptchaSolved = viewModel::onCaptchaSolved,
            onCaptchaFailed = viewModel::onCaptchaFailed,
            onCaptchaCancelled = viewModel::onCaptchaCancelled,
            onRiskCodeChange = viewModel::onRiskCodeChange,
            onRiskSendCode = viewModel::onRiskSendCode,
            onRiskVerifySubmit = viewModel::onRiskVerifySubmit,
            onRiskCancel = viewModel::onRiskCancel,
        )
    }

    LoginScreenContent(
        state = state,
        actions = actions,
        onBack = onBack,
        modifier = modifier,
    )
}

/** 无状态页面内容，供页面与预览共用。 */
@Stable
internal class LoginActions(
    val onTabSelected: (LoginTab) -> Unit = {},
    val onQrModeSelected: (QrLoginMode) -> Unit = {},
    val onQrRefresh: () -> Unit = {},
    val onUseQrInstead: () -> Unit = {},
    val onDismissSecurityChallenge: () -> Unit = {},
    val onUsernameChange: (String) -> Unit = {},
    val onPasswordChange: (String) -> Unit = {},
    val onTogglePasswordVisibility: () -> Unit = {},
    val onSubmitPassword: () -> Unit = {},
    val onReloadCountries: () -> Unit = {},
    val onCountrySelected: (String) -> Unit = {},
    val onTelChange: (String) -> Unit = {},
    val onSmsCodeChange: (String) -> Unit = {},
    val onSendSmsCode: () -> Unit = {},
    val onSubmitSmsLogin: () -> Unit = {},
    val onCaptchaSolved: (String, String, String) -> Unit = { _, _, _ -> },
    val onCaptchaFailed: (String?) -> Unit = {},
    val onCaptchaCancelled: () -> Unit = {},
    val onRiskCodeChange: (String) -> Unit = {},
    val onRiskSendCode: () -> Unit = {},
    val onRiskVerifySubmit: () -> Unit = {},
    val onRiskCancel: () -> Unit = {},
)

@Composable
internal fun LoginScreenContent(
    state: LoginUiState,
    actions: LoginActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notify: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                BilumeTopAppBar(
                    title = "登录",
                    onNavigationClick = onBack,
                )
            },
            snackbarHost = { BilumeSnackbarHost(hostState = snackbarHostState) },
        ) { innerPadding ->
            LoginBody(
                state = state,
                actions = actions,
                onNotify = notify,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding(),
            )
        }
    }

    state.securityChallenge?.let { challenge ->
        SecurityChallengeDialog(
            challenge = challenge,
            onUseQrInstead = actions.onUseQrInstead,
            onDismiss = actions.onDismissSecurityChallenge,
        )
    }

    state.captchaPrompt?.let { prompt ->
        CaptchaDialog(
            prompt = prompt,
            onSolved = actions.onCaptchaSolved,
            onFailed = actions.onCaptchaFailed,
            onClose = actions.onCaptchaCancelled,
        )
    }

    state.riskVerification?.let { risk ->
        RiskVerificationSheet(
            state = risk,
            actions = actions,
            onDismiss = actions.onRiskCancel,
        )
    }
}

@Composable
private fun LoginBody(
    state: LoginUiState,
    actions: LoginActions,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val widthClass = bilumeContentWidthClass(maxWidth)
        val twoPane = loginUsesTwoPane(maxWidth)
        val horizontalPadding = widthClass.horizontalPadding
        val verticalPadding = if (widthClass == BilumeWidthClass.Compact) 16.dp else 24.dp
        val contentWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(0.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!twoPane) {
                Column(
                    modifier = Modifier
                        .widthIn(max = BilumeWidthTokens.LoginSingleColumnMax)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    CompactBrandHeader()
                    LoginCard(
                        state = state,
                        actions = actions,
                        onNotify = onNotify,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                val cappedContentWidth = contentWidth.coerceAtMost(BilumeWidthTokens.Auth)
                val gap = if (widthClass >= BilumeWidthClass.Large) 48.dp else 32.dp
                val cardWidth = (cappedContentWidth * 0.46f).coerceIn(320.dp, 420.dp)
                Row(
                    modifier = Modifier
                        .widthIn(max = BilumeWidthTokens.Auth)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.Top,
                ) {
                    BrandPanel(modifier = Modifier.weight(1f))
                    LoginCard(
                        state = state,
                        actions = actions,
                        onNotify = onNotify,
                        modifier = Modifier.width(cardWidth),
                    )
                }
            }
        }
    }
}

/** 登录页在内容宽度不少于 720dp 时使用双栏品牌布局，较窄窗口保持单栏。 */
internal fun loginUsesTwoPane(width: Dp): Boolean = width >= BilumeWidthTokens.LoginTwoPaneMin

@Composable
private fun CompactBrandHeader(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "登录哔哩哔哩",
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun BrandPanel(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "登录哔哩哔哩",
            style = MaterialTheme.typography.displaySmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "登录后可同步收藏、历史与观看进度。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LoginCard(
    state: LoginUiState,
    actions: LoginActions,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BilumeCard(modifier = modifier) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            LoginTab.entries.forEachIndexed { index, tab ->
                SegmentedButton(
                    selected = state.selectedTab == tab,
                    onClick = { actions.onTabSelected(tab) },
                    shape = SegmentedButtonDefaults.itemShape(index, LoginTab.entries.size),
                    label = { Text(tab.label()) },
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        val reduceMotion = rememberReduceMotion()
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = state.selectedTab,
            modifier = Modifier.fillMaxWidth(),
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(BilumeMotion.reducedFade()) togetherWith
                        fadeOut(BilumeMotion.reducedFade())
                } else {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enter = fadeIn(motion.defaultEffectsSpec()) +
                        slideInHorizontally(motion.defaultSpatialSpec()) { fullWidth ->
                            if (forward) fullWidth / 8 else -fullWidth / 8
                        }
                    val exit = fadeOut(motion.fastEffectsSpec()) +
                        slideOutHorizontally(motion.defaultSpatialSpec()) { fullWidth ->
                            if (forward) -fullWidth / 8 else fullWidth / 8
                        }
                    enter togetherWith exit
                } using SizeTransform(clip = false)
            },
            contentAlignment = Alignment.TopCenter,
            label = "LoginTabContent",
        ) { tab ->
            when (tab) {
                LoginTab.Qr -> QrPanel(
                    qr = state.qr,
                    qrMode = state.qrMode,
                    actions = actions,
                    onNotify = onNotify,
                )
                LoginTab.Password -> PasswordPanel(form = state.password, actions = actions)
                LoginTab.Sms -> SmsPanel(form = state.sms, actions = actions)
            }
        }
    }
}

private fun LoginTab.label(): String = when (this) {
    LoginTab.Qr -> "扫码登录"
    LoginTab.Password -> "密码登录"
    LoginTab.Sms -> "短信登录"
}

private fun QrLoginMode.label(): String = when (this) {
    QrLoginMode.Tv -> "TV 扫码"
    QrLoginMode.Web -> "手机扫码"
}

// ---- 扫码面板 ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrPanel(
    qr: QrCodeState,
    qrMode: QrLoginMode,
    actions: LoginActions,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            QrLoginMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = qrMode == mode,
                    onClick = { actions.onQrModeSelected(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, QrLoginMode.entries.size),
                    label = { Text(mode.label()) },
                )
            }
        }
        when (qr) {
            QrCodeState.Idle, QrCodeState.LoadingQr -> QrLoading()
            is QrCodeState.QrReady -> {
                val statusText = when (qr.status) {
                    QrScanStatus.Waiting -> if (qrMode == QrLoginMode.Tv) {
                        "使用哔哩哔哩 App 扫码确认"
                    } else {
                        "打开哔哩哔哩客户端，扫一扫登录"
                    }
                    QrScanStatus.Scanned -> "已扫码，请在手机上确认登录"
                    QrScanStatus.Confirmed -> "登录成功，正在返回"
                }
                val bitmap = remember(qr.image) {
                    Bitmap.createBitmap(qr.image.pixels, qr.image.width, qr.image.height, Bitmap.Config.ARGB_8888)
                }
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                Surface(
                    modifier = Modifier
                        .widthIn(max = QR_MAX_SIZE)
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = Color.White,
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "登录二维码，$statusText",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = if (qr.status == QrScanStatus.Waiting) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                try {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("登录链接", qr.url)))
                                    onNotify("已复制链接")
                                } catch (_: Exception) {
                                    onNotify("无法复制链接")
                                }
                            }
                        },
                        modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                    ) {
                        Text("复制链接")
                    }
                    if (qrMode == QrLoginMode.Web && LoginUrlPolicy.canOpenInBrowser(qr.url)) {
                        TextButton(
                            onClick = {
                                try {
                                    uriHandler.openUri(qr.url)
                                } catch (_: Exception) {
                                    onNotify("无法打开浏览器")
                                }
                            },
                            modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                        ) {
                            Text("在浏览器打开")
                        }
                    }
                }
            }

            QrCodeState.Expired -> QrTerminal(
                icon = BilumeIcons.Refresh,
                title = "二维码已过期",
                description = "刷新二维码后重新扫码",
                actionLabel = "刷新二维码",
                onAction = actions.onQrRefresh,
                isError = false,
            )

            is QrCodeState.Error -> QrTerminal(
                icon = BilumeIcons.Warning,
                title = qr.message.title,
                description = qr.message.description,
                actionLabel = "重试",
                onAction = actions.onQrRefresh,
                isError = true,
            )
        }
    }
}

@Composable
private fun QrLoading(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 260.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BilumeLoading()
        Spacer(modifier = Modifier.heightIn(min = 12.dp))
        Text(
            text = "正在生成二维码…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun QrTerminal(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 260.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        BilumeIcon(
            icon = icon,
            contentDescription = null,
            size = BilumeSpacing.StateIcon,
            tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.heightIn(min = 4.dp))
        Button(
            onClick = onAction,
            modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            shape = MaterialTheme.shapes.large,
        ) {
            Text(actionLabel, style = MaterialTheme.typography.labelLargeEmphasized)
        }
    }
}

// ---- 密码面板 ----

@Suppress("DEPRECATION") // Material3 1.5 的 OutlinedTextField 仍用 VisualTransformation 隐藏密码。
@Composable
private fun PasswordPanel(
    form: PasswordFormState,
    actions: LoginActions,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = form.username,
            onValueChange = actions.onUsernameChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !form.isSubmitting,
            label = { Text("账号", style = MaterialTheme.typography.bodyLarge) },
            singleLine = true,
            isError = form.error != null,
            shape = MaterialTheme.shapes.extraLarge,
            colors = loginTextFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
        )
        OutlinedTextField(
            value = form.password,
            onValueChange = actions.onPasswordChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !form.isSubmitting,
            label = { Text("密码", style = MaterialTheme.typography.bodyLarge) },
            singleLine = true,
            isError = form.error != null,
            shape = MaterialTheme.shapes.extraLarge,
            colors = loginTextFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge,
            visualTransformation = if (form.passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                TextButton(
                    onClick = actions.onTogglePasswordVisibility,
                    enabled = !form.isSubmitting,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text(text = if (form.passwordVisible) "隐藏" else "显示")
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    actions.onSubmitPassword()
                },
            ),
        )
        FormError(message = form.error)
        if (form.error != null) {
            TextButton(
                onClick = actions.onUseQrInstead,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text("改用扫码登录", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
        SubmitButton(
            label = "登录",
            loadingLabel = "登录中…",
            isSubmitting = form.isSubmitting,
            onClick = actions.onSubmitPassword,
        )
    }
}

// ---- 短信面板 ----

@Composable
private fun SmsPanel(
    form: SmsFormState,
    actions: LoginActions,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val sendLabel = when {
        form.isSending -> "发送中…"
        form.countdownSeconds > 0 -> "${form.countdownSeconds} 秒后可重发"
        else -> "获取验证码"
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CountrySelector(
            form = form,
            onCountrySelected = actions.onCountrySelected,
            onReloadCountries = actions.onReloadCountries,
        )
        OutlinedTextField(
            value = form.tel,
            onValueChange = actions.onTelChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !form.isSubmitting && !form.isSending,
            label = { Text("手机号", style = MaterialTheme.typography.bodyLarge) },
            singleLine = true,
            isError = form.error != null,
            shape = MaterialTheme.shapes.extraLarge,
            colors = loginTextFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
        )
        OutlinedTextField(
            value = form.code,
            onValueChange = actions.onSmsCodeChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !form.isSubmitting && !form.isSending,
            label = { Text("验证码", style = MaterialTheme.typography.bodyLarge) },
            singleLine = true,
            isError = form.error != null,
            shape = MaterialTheme.shapes.extraLarge,
            colors = loginTextFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    actions.onSubmitSmsLogin()
                },
            ),
        )
        OutlinedButton(
            onClick = actions.onSendSmsCode,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BilumeSpacing.TouchTarget),
            enabled = !form.isSending && !form.isSubmitting && form.countdownSeconds == 0,
            shape = MaterialTheme.shapes.large,
        ) {
            Text(sendLabel, style = MaterialTheme.typography.labelLargeEmphasized)
        }
        form.notice?.let { notice ->
            Text(
                text = notice,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        FormError(message = form.error)
        if (form.error != null) {
            TextButton(
                onClick = actions.onUseQrInstead,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text("改用扫码登录", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
        SubmitButton(
            label = "登录",
            loadingLabel = "登录中…",
            isSubmitting = form.isSubmitting,
            enabled = !form.isSending,
            onClick = actions.onSubmitSmsLogin,
        )
    }
}

@Composable
private fun CountrySelector(
    form: SmsFormState,
    onCountrySelected: (String) -> Unit,
    onReloadCountries: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = form.countries.firstOrNull { it.cid == form.cid }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                enabled = !form.isLoadingCountries && !form.isSubmitting && !form.isSending,
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = when {
                        form.isLoadingCountries -> "正在加载国家或地区…"
                        else -> "国家或地区：${selected?.label ?: DEFAULT_COUNTRIES.first().label}"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                BilumeIcon(icon = BilumeIcons.ExpandMore, contentDescription = null, size = 24.dp)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.widthIn(min = 240.dp),
                shape = MaterialTheme.shapes.large,
            ) {
                form.countries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        },
                        onClick = {
                            expanded = false
                            onCountrySelected(option.cid)
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        trailingIcon = {
                            if (option.cid == form.cid) {
                                BilumeIcon(icon = BilumeIcons.Check, contentDescription = "当前选择")
                            }
                        },
                    )
                }
            }
        }
        if (form.countryLoadFailed) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "国家或地区列表加载失败",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onReloadCountries,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text("重试", style = MaterialTheme.typography.labelLargeEmphasized)
                }
            }
        }
    }
}

// ---- 共用控件 ----

@Composable
private fun loginTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
)

@Composable
private fun FormError(
    message: UiMessage?,
    modifier: Modifier = Modifier,
) {
    if (message == null) return
    Text(
        text = message.displayText(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubmitButton(
    label: String,
    loadingLabel: String,
    isSubmitting: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        enabled = enabled && !isSubmitting,
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    ) {
        if (isSubmitting) {
            LoadingIndicator(
                modifier = Modifier.size(18.dp),
                color = LocalContentColor.current,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = if (isSubmitting) loadingLabel else label,
            style = MaterialTheme.typography.labelLargeEmphasized,
        )
    }
}

@Composable
private fun SecurityChallengeDialog(
    challenge: SecurityChallengeState,
    onUseQrInstead: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = challenge.title,
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
        },
        text = {
            Text(
                text = challenge.description,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onUseQrInstead,
                shape = MaterialTheme.shapes.large,
            ) {
                Text("使用扫码登录", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
            ) {
                Text("关闭", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RiskVerificationSheet(
    state: RiskVerificationState,
    actions: LoginActions,
    onDismiss: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sendLabel = when {
        state.isSending -> "发送中…"
        state.countdownSeconds > 0 -> "${state.countdownSeconds} 秒后可重发"
        state.captchaKey != null -> "重新发送"
        else -> "获取验证码"
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "安全验证",
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "验证码将发送至账号绑定手机号",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = "账号绑定手机号",
                onValueChange = {},
                readOnly = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSubmitting,
                label = { Text("手机号", style = MaterialTheme.typography.bodyLarge) },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                colors = loginTextFieldColors(),
                textStyle = MaterialTheme.typography.bodyLarge,
            )
            OutlinedTextField(
                value = state.code,
                onValueChange = actions.onRiskCodeChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSubmitting && !state.isSending,
                label = { Text("短信验证码", style = MaterialTheme.typography.bodyLarge) },
                singleLine = true,
                isError = state.error != null,
                shape = MaterialTheme.shapes.extraLarge,
                colors = loginTextFieldColors(),
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        actions.onRiskVerifySubmit()
                    },
                ),
            )
            OutlinedButton(
                onClick = actions.onRiskSendCode,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = BilumeSpacing.TouchTarget),
                enabled = !state.isSending && !state.isSubmitting && state.countdownSeconds == 0,
                shape = MaterialTheme.shapes.large,
            ) {
                Text(sendLabel, style = MaterialTheme.typography.labelLargeEmphasized)
            }
            state.notice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            FormError(message = state.error)
            SubmitButton(
                label = "验证",
                loadingLabel = "验证中…",
                isSubmitting = state.isSubmitting,
                enabled = !state.isSending,
                onClick = actions.onRiskVerifySubmit,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text("取消", style = MaterialTheme.typography.labelLargeEmphasized)
                }
                TextButton(
                    onClick = actions.onUseQrInstead,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text("改用扫码登录", style = MaterialTheme.typography.labelLargeEmphasized)
                }
            }
        }
    }
}

// ---- 预览（无网络、无 ViewModel） ----

private const val PREVIEW_QR_URL =
    "https://passport.bilibili.com/h5-app/passport/login/scan?qrcode_key=preview-key-0001"

@Preview(name = "Compact QR", widthDp = 400, heightDp = 860, showBackground = true)
@Composable
private fun LoginCompactQrPreview() {
    BilumeTheme(darkTheme = false, dynamicColor = false) {
        val image = remember { QrEncoder.encode(PREVIEW_QR_URL) }
        LoginScreenContent(
            state = LoginUiState(qr = QrCodeState.QrReady(PREVIEW_QR_URL, image, QrScanStatus.Waiting)),
            actions = LoginActions(),
            onBack = {},
        )
    }
}

@Preview(
    name = "Compact QR Scanned Dark",
    widthDp = 400,
    heightDp = 860,
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LoginCompactQrDarkPreview() {
    BilumeTheme(darkTheme = true, dynamicColor = false) {
        val image = remember { QrEncoder.encode(PREVIEW_QR_URL) }
        LoginScreenContent(
            state = LoginUiState(qr = QrCodeState.QrReady(PREVIEW_QR_URL, image, QrScanStatus.Scanned)),
            actions = LoginActions(),
            onBack = {},
        )
    }
}

@Preview(name = "Compact Password Error", widthDp = 400, heightDp = 860, showBackground = true)
@Composable
private fun LoginCompactPasswordPreview() {
    BilumeTheme(darkTheme = false, dynamicColor = false) {
        LoginScreenContent(
            state = LoginUiState(
                selectedTab = LoginTab.Password,
                password = PasswordFormState(
                    username = "bili_user",
                    password = "secret",
                    error = UiMessage("账号或密码错误", "检查账号和密码后重试", canRetry = true),
                ),
            ),
            actions = LoginActions(),
            onBack = {},
        )
    }
}

@Preview(name = "Two Pane QR", widthDp = 1100, heightDp = 760, showBackground = true)
@Composable
private fun LoginTwoPanePreview() {
    BilumeTheme(darkTheme = false, dynamicColor = false) {
        val image = remember { QrEncoder.encode(PREVIEW_QR_URL) }
        LoginScreenContent(
            state = LoginUiState(qr = QrCodeState.QrReady(PREVIEW_QR_URL, image, QrScanStatus.Waiting)),
            actions = LoginActions(),
            onBack = {},
        )
    }
}

@Preview(name = "Compact Security Challenge", widthDp = 400, heightDp = 860, showBackground = true)
@Composable
private fun LoginChallengePreview() {
    BilumeTheme(darkTheme = false, dynamicColor = false) {
        LoginScreenContent(
            state = LoginUiState(
                selectedTab = LoginTab.Password,
                securityChallenge = SecurityChallengeState(
                    reason = SecurityChallengeReason.Captcha,
                    title = LoginErrorMapper.CHALLENGE_TITLE,
                    description = LoginErrorMapper.SOLVER_UNAVAILABLE_DESCRIPTION,
                    solverUnavailable = true,
                ),
            ),
            actions = LoginActions(),
            onBack = {},
        )
    }
}
