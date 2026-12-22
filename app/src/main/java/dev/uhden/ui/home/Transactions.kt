/*
 * Copyright (c) 2026, David Uhden Collado
 * Copyright (c) 2022-2026, r4v3r23
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.uhden.ui.home

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dokar.sonner.ToastType
import com.dokar.sonner.Toaster
import com.dokar.sonner.rememberToasterState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.TransactionInfo
import dev.uhden.model.Wallet
import dev.uhden.model.WalletManager
import dev.uhden.network.TransportConfig
import dev.uhden.services.TorService
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.WalletProgressIndicator
import dev.uhden.ui.home.graph.routes.AccountsRoute
import dev.uhden.ui.home.graph.routes.CoinsScreenRoute
import dev.uhden.ui.home.graph.routes.PayToManyRoute
import dev.uhden.ui.home.graph.routes.ProcessRoutePayloads
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.graph.routes.SendRoute
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.ui.home.graph.routes.SettingsNodeRoute
import dev.uhden.ui.home.graph.routes.SignVerifyRoute
import dev.uhden.ui.home.graph.routes.TransactionsRoute
import dev.uhden.ui.home.graph.routes.newReviewRoute
import dev.uhden.ui.home.spend.qr.ExportType
import dev.uhden.ui.home.spend.qr.ImportEvents
import dev.uhden.ui.home.spend.qr.QRExchangeScreen
import dev.uhden.ui.home.spend.qr.QrImportException
import dev.uhden.ui.home.spend.qr.SpendQRExchangeParam
import dev.uhden.ui.home.spend.qr.URQRScanner
import dev.uhden.util.Formats
import dev.uhden.util.StealthMode
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import org.koin.java.KoinJavaComponent.inject
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

class TransactionsViewModel : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)

    val balance =
        walletState.balanceInfo
            .map {
                it ?: 0L
            }.asLiveData()

    val transactions =
        walletState.transactions
            .asLiveData()
}

private const val TAG = "Transactions"

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalSharedTransitionApi::class,
)
@Composable
fun TransactionScreen(
    modifier: Modifier = Modifier,
    onItemClick: (TransactionInfo) -> Unit = {},
    navigateTo: (route: Any) -> Unit = {},
    navigateToShortCut: (shortcut: LockScreenShortCut) -> Unit = {},
    animatedContentScope: AnimatedContentScope,
    sharedTransitionScope: SharedTransitionScope,
) {
    val transactionsViewModel = viewModel<TransactionsViewModel>()
    val balance by transactionsViewModel.balance.observeAsState()
    val transactions by transactionsViewModel.transactions.observeAsState(listOf())
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior { true }
    var showExitDialog by remember { mutableStateOf(false) }
    var spendDialog by remember { mutableStateOf<String?>(null) }
    var settingBSync by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var qrScannerParam by remember { mutableStateOf<SpendQRExchangeParam?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    val walletState = koinInject<WalletState>()
    val torService = koinInject<TorService>()
    val anonPrefs = koinInject<android.content.SharedPreferences>(named(WALLET_PREFERENCES))
    val showLockScreen by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val streetMode by walletState.hideAmountsFlow.collectAsState(false)
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val lightWallet by walletState.lightWallet.collectAsState(false)
    // the offline signer cannot know its balance
    val hideAmounts = streetMode || offline
    val scope = rememberCoroutineScope()
    val toastState = rememberToasterState()
    val activity = LocalActivity.current
    val context = LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(showLockScreen) {
        if (showLockScreen) {
            showMenu = false
            showExitDialog = false
            spendDialog = null
            showScanner = false
            qrScannerParam = null
            ProcessRoutePayloads.clearWalletPayloads()
        }
    }

    if (showExitDialog && !showLockScreen) {
        CenteredAlertDialog(
            modifier =
                Modifier
                    .border(
                        1.dp,
                        color =
                            MaterialTheme.colorScheme.onBackground.copy(
                                alpha = .2f,
                            ),
                        shape = MaterialTheme.shapes.medium,
                    ).fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.background,
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnBackPress = false,
                ),
            title = {
                Text(
                    text = stringResource(R.string.app_name),
                    textAlign = TextAlign.Center,
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 18.sp,
                        ),
                )
            },
            text = {
                Text(stringResource(R.string.exit_question, stringResource(R.string.app_name)))
            },
            onDismissRequest = {
                showExitDialog = false
            },
            dismissButton = {
                Button(
                    onClick = {
                        showExitDialog = false
                    },
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.outline,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                ) {
                    Text(
                        stringResource(R.string.cancel),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                color =
                                    MaterialTheme.colorScheme.onBackground.copy(
                                        alpha = 0.8f,
                                    ),
                            ),
                    )
                }
            },
            confirmButton = {
                Button(
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.onBackground,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    onClick = {
                        activity?.finishAffinity()
                    },
                ) { Text(stringResource(R.string.exit)) }
            },
        )
    }

    if (qrScannerParam != null) {
        QRExchangeScreen(
            params = qrScannerParam!!,
            onNavigateToHome = {
                navigateTo.invoke(TransactionsRoute)
            },
            onBackPressed = {
                qrScannerParam = null
            },
            onCtaCalled = {
                qrScannerParam = null
                showScanner = true
            },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (showScanner) {
        URQRScanner(
            onQRCodeScanned = { code ->
                val owner = walletState.accountOwner.value
                val profile = WalletSession.profile
                val manager = WalletManager.instance
                scope.launch {
                    val parsed =
                        withContext(Dispatchers.IO) {
                            if (code.isEmpty()) null else SendScreenRoute.parse(code)
                        }
                    if (parsed != null &&
                        owner != null &&
                        WalletSession.profile == profile &&
                        WalletManager.instance === manager &&
                        walletState.isCurrentAccount(owner) &&
                        !walletState.backgroundSync &&
                        !walletState.backgroundSyncRunning
                    ) {
                        val token = ProcessRoutePayloads.rememberSend(parsed)
                        navigateTo(SendRoute(token))
                    } else if (parsed == null) {
                        toastState.show(
                            resources.getString(R.string.invalid_qr_code),
                            type = ToastType.Warning,
                            duration = 6.seconds,
                        )
                    }
                }
                showScanner = false
            },
            onDismiss = {
                showScanner = false
            },
            onURResult = {
                when (it.getOrNull()) {
                    ImportEvents.IMPORT_OUTPUTS -> {
                        showScanner = false
                        qrScannerParam =
                            SpendQRExchangeParam(
                                exportType = ExportType.IMAGE,
                                title = resources.getString(R.string.key_images),
                                ctaText = resources.getString(R.string.scan_unsigned_tx),
                            )
                    }

                    null -> {
                        val message =
                            resources.getString(
                                (it.exceptionOrNull() as? QrImportException)?.messageRes
                                    ?: R.string.invalid_qr_code,
                            )
                        toastState.show(message, type = ToastType.Warning, duration = 6.seconds)
                    }

                    ImportEvents.IMPORT_KEY_IMAGES -> {
                        toastState.show(
                            resources.getString(R.string.key_images_imported),
                            type = ToastType.Success,
                            duration = 4.seconds,
                        )
                    }

                    ImportEvents.IMPORT_UNSIGNED_TX -> {
                        val currentOwner = walletState.accountOwner.value
                        if (!AnonConfig.viewOnly && currentOwner != null &&
                            walletState.isCurrentAccount(currentOwner)
                        ) {
                            navigateTo.invoke(
                                newReviewRoute(
                                    ReviewRequest(
                                        toAddress = "",
                                        wallet = currentOwner.wallet,
                                        profile = currentOwner.profile,
                                        account = currentOwner.index,
                                    ),
                                ),
                            )
                        }
                    }
                }
                showScanner = false
            },
            showScanner = showScanner,
        )
    }

    if (spendDialog != null && !showLockScreen) {
        CenteredAlertDialog(
            modifier =
                Modifier
                    .border(
                        1.dp,
                        color =
                            MaterialTheme.colorScheme.onBackground.copy(
                                alpha = .2f,
                            ),
                        shape = MaterialTheme.shapes.medium,
                    ),
            containerColor = MaterialTheme.colorScheme.background,
            properties =
                DialogProperties(
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnBackPress = false,
                ),
            title = {
                Text(
                    text = stringResource(R.string.app_name),
                    textAlign = TextAlign.Center,
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 18.sp,
                        ),
                )
            },
            text = {
                Text("$spendDialog")
            },
            onDismissRequest = {
                spendDialog = null
            },
            confirmButton = {
                Button(
                    onClick = {
                        spendDialog = null
                    },
                    shape = MaterialTheme.shapes.small,
                    border =
                        BorderStroke(
                            1.dp,
                            color = MaterialTheme.colorScheme.outline,
                        ),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                ) {
                    Text(
                        stringResource(R.string.ok),
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                color =
                                    MaterialTheme.colorScheme.onBackground.copy(
                                        alpha = 0.8f,
                                    ),
                            ),
                    )
                }
            },
        )
    }
    val showIndefiniteLoading by walletState.isLoading.collectAsState(false)
    val connectionStatus by walletState.walletConnectionStatus.collectAsState(
        Wallet.ConnectionStatus.ConnectionStatus_Disconnected,
    )
    val refreshState = rememberPullToRefreshState()
    val view = LocalView.current
    val torSocket by torService.socksFlow.collectAsState(torService.socks)
    val torConnected = torSocket != null
    val useTor = TransportConfig.load(anonPrefs).mode.usesEmbeddedTor
    val stealthEnabled by StealthMode.enabled.collectAsState()
    val hazeState = rememberHazeState()
    val hazeSurface = MaterialTheme.colorScheme.surface
    val hazeStyle =
        remember(hazeSurface) {
            HazeBlurStyle {
                backgroundColor(hazeSurface.copy(alpha = 0.95f))
                blurRadius(26.dp)
            }
        }

    BackHandler(enabled = !showLockScreen) {
        showExitDialog = true
    }

    LaunchedEffect(true) {
        scope.launch {
            refreshState.snapTo(0f)
        }
        if (StealthMode.isEnabled(anonPrefs)) walletState.setHideAmounts(true)
    }

    Toaster(
        state = toastState,
        maxVisibleToasts = 4,
        alignment = Alignment.BottomCenter,
        darkTheme = true,
        richColors = true,
        containerPadding =
            PaddingValues(
                bottom = 84.dp,
            ),
    )
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                colors =
                    TopAppBarDefaults.topAppBarColors().copy(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                modifier =
                    Modifier
                        .hazeBlur(
                            input = HazeInput.Sources(hazeState),
                            style = hazeStyle,
                        ).fillMaxWidth(),
                title = {
                    Text(
                        if (stealthEnabled) {
                            stringResource(R.string.wallet_title)
                        } else {
                            stringResource(R.string.app_name)
                        },
                    )
                },
                actions = {
                    IconButton(
                        colors =
                            IconButtonDefaults.iconButtonColors(
                                contentColor = MaterialTheme.colorScheme.onBackground,
                            ),
                        onClick = {
                            showScanner = true
                        },
                    ) {
                        Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                    }
                    if (!offline) {
                        IconButton(
                            onClick = {
                                navigateTo(SettingsNodeRoute)
                            },
                        ) {
                            val torIconColor =
                                if (useTor &&
                                    torConnected == false
                                ) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                            Icon(
                                painterResource(R.drawable.ic_tor),
                                contentDescription = stringResource(R.string.tor_status),
                                tint = torIconColor,
                            )
                        }
                    }
                    IconButton(
                        colors =
                            IconButtonDefaults.iconButtonColors(
                                contentColor = MaterialTheme.colorScheme.onBackground,
                            ),
                        onClick = {
                            showMenu = !showMenu
                        },
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
                        DropdownMenu(
                            expanded = showMenu && !showLockScreen,
                            containerColor = MaterialTheme.colorScheme.background,
                            modifier =
                                Modifier
                                    .border(
                                        1.dp,
                                        color =
                                            MaterialTheme.colorScheme.onBackground.copy(
                                                alpha = .2f,
                                            ),
                                        shape = MaterialTheme.shapes.medium,
                                    ),
                            onDismissRequest = { showMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.accounts)) },
                                onClick = {
                                    showMenu = false
                                    navigateTo(AccountsRoute)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sign_verify_title)) },
                                onClick = {
                                    showMenu = false
                                    navigateTo(SignVerifyRoute)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.pay_to_many)) },
                                onClick = {
                                    showMenu = false
                                    navigateTo(PayToManyRoute)
                                },
                            )
                            if (!offline && !lightWallet) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.coin_control)) },
                                    onClick = {
                                        showMenu = false
                                        navigateTo(CoinsScreenRoute)
                                    },
                                )
                            }
                            if (!offline) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.refresh)) },
                                    onClick = {
                                        showMenu = false
                                        scope.launch {
                                            val failed =
                                                withContext(Dispatchers.IO) {
                                                    try {
                                                        walletState.refresh()
                                                        false
                                                    } catch (cancelled: CancellationException) {
                                                        throw cancelled
                                                    } catch (failure: Exception) {
                                                        Timber
                                                            .tag(TAG)
                                                            .e(failure, "wallet refresh failed")
                                                        true
                                                    }
                                                }
                                            if (failed) {
                                                toastState.show(
                                                    resources.getString(R.string.connection_failed),
                                                    type = ToastType.Warning,
                                                    duration = 6.seconds,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            if (!offline) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.resync_blockchain)) },
                                    onClick = {
                                        showMenu = false
                                        scope.launch {
                                            val result =
                                                withContext(Dispatchers.IO) {
                                                    try {
                                                        walletState.resyncBlockchain()
                                                    } catch (cancelled: CancellationException) {
                                                        throw cancelled
                                                    } catch (failure: Exception) {
                                                        Timber.tag(TAG).e(failure, "resync request failed")
                                                        Result.failure(failure)
                                                    }
                                                }
                                            if (result.isFailure) {
                                                toastState.show(
                                                    resources.getString(R.string.resync_failed),
                                                    type = ToastType.Warning,
                                                    duration = 6.seconds,
                                                )
                                            } else {
                                                toastState.show(
                                                    resources.getString(R.string.resync_initiated_this_may_take_a_while),
                                                    type = ToastType.Success,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            if (AnonConfig.viewOnly) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.show_outputs)) },
                                    onClick = {
                                        showMenu = false
                                        qrScannerParam =
                                            SpendQRExchangeParam(
                                                exportType = ExportType.OUTPUT,
                                                title = resources.getString(R.string.outputs),
                                                ctaText = resources.getString(R.string.scan_key_images),
                                            )
                                    },
                                )
                            }
                            if (!AnonConfig.viewOnly) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.export_key_images)) },
                                    onClick = {
                                        showMenu = false
                                        qrScannerParam =
                                            SpendQRExchangeParam(
                                                exportType = ExportType.IMAGE,
                                                title = resources.getString(R.string.key_images),
                                                ctaText = "",
                                            )
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { contentPadding ->
        PullToRefreshBox(
            isRefreshing = false,
            state = refreshState,
            modifier =
                Modifier
                    .hazeSource(
                        state = hazeState,
                    ),
            onRefresh = {
                scope.launch {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    } else {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    }
                    val failed =
                        withContext(Dispatchers.IO) {
                            try {
                                walletState.refresh()
                                false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                Timber.tag(TAG).e(failure, "wallet refresh failed")
                                true
                            }
                        }
                    if (failed) {
                        toastState.show(
                            resources.getString(R.string.connection_failed),
                            type = ToastType.Warning,
                            duration = 6.seconds,
                        )
                    }
                    refreshState.animateToHidden()
                }
            },
            indicator = {},
        ) {
            LazyColumn(
                contentPadding = contentPadding,
            ) {
                stickyHeader(key = "progress") {
                    Column {
                        WalletProgressIndicator(
                            refreshIndicatorProgress = refreshState.distanceFraction,
                        )
                        AnimatedVisibility(
                            visible = refreshState.distanceFraction > .2f && !showIndefiniteLoading,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.pull_to_start_refresh),
                                textAlign = TextAlign.Center,
                                modifier =
                                    Modifier.padding(
                                        top = 16.dp,
                                        bottom = 8.dp,
                                    ),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                item(key = "balance") {
                    Box(
                        modifier =
                            Modifier
                                .padding(
                                    vertical = 32.dp,
                                ).combinedClickable(
                                    onClick = { walletState.toggleHideAmounts() },
                                    onLongClick = {
                                        if (!offline) navigateTo(CoinsScreenRoute)
                                    },
                                ).fillParentMaxWidth(),
                    ) {
                        Text(
                            if (hideAmounts) {
                                Formats.maskAmount(balance ?: 0)
                            } else {
                                Formats.getDisplayAmount(balance ?: 0)
                            },
                            style =
                                MaterialTheme.typography
                                    .displaySmall,
                            modifier = Modifier.fillParentMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                if (transactions.isEmpty()) {
                    item(key = "empty") {
                        val emptyMessage =
                            when {
                                showIndefiniteLoading -> {
                                    R.string.wallet_loading
                                }

                                offline ||
                                    connectionStatus != Wallet.ConnectionStatus.ConnectionStatus_Connected -> {
                                    R.string.wallet_not_connected_to_node_please_check_network
                                }

                                else -> {
                                    R.string.no_transactions
                                }
                            }
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 220.dp)
                                    .padding(horizontal = 24.dp, vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stringResource(emptyMessage),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(transactions.size, key = { transactions[it].getListKey() }) {
                    with(sharedTransitionScope) {
                        TransactionItem(
                            transactions[it],
                            hideAmounts = hideAmounts,
                            modifier =
                                Modifier
                                    .clickable {
                                        onItemClick(transactions[it])
                                    }.sharedElement(
                                        sharedTransitionScope.rememberSharedContentState(
                                            key = "${transactions[it].hash}",
                                        ),
                                        animatedVisibilityScope = animatedContentScope,
                                    ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TransactionItem(
    tx: TransactionInfo,
    modifier: Modifier = Modifier,
    hideAmounts: Boolean = false,
) {
    val isIncoming = tx.direction == TransactionInfo.Direction.Direction_In
    val amount = tx.amount
    val confirmations = tx.confirmations
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 20.dp,
                ).border(
                    border =
                        BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f),
                        ),
                    shape = MaterialTheme.shapes.medium,
                ).padding(
                    horizontal = 12.dp,
                    vertical = 12.dp,
                ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(modifier = Modifier.padding(top = 2.dp)) {
            if (confirmations >= 10) {
                Icon(
                    if (isIncoming) AnonIcons.ArrowDownLeft else AnonIcons.ArrowUpRight,
                    modifier = Modifier.size(32.dp),
                    tint = if (isIncoming) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    contentDescription =
                        stringResource(if (isIncoming) R.string.a11y_incoming else R.string.a11y_outgoing),
                )
            } else {
                Box(
                    modifier =
                        Modifier
                            .size(28.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.dp,
                        progress = {
                            ((confirmations.toFloat()) / (10f))
                        },
                    )
                    Text(
                        text = "$confirmations",
                        modifier = Modifier.align(Alignment.Center),
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                            ),
                    )
                }
            }
        }
        Text(
            if (hideAmounts) {
                Formats.maskAmount(amount)
            } else {
                Formats.getDisplayAmount(amount)
            },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
        )
        Text(
            Formats.formatTransactionTime(tx.timestamp),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
fun LockButton(
    onLock: () -> Unit,
    loading: Boolean = false,
) {
    val walletState = koinInject<WalletState>()
    val walletLoading by walletState.isLoading.collectAsState(false)
    IconButton(
        modifier = Modifier.alpha(if (walletLoading) 0.2f else 1.0f),
        colors =
            IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.onBackground,
            ),
        onClick = {
            if (walletLoading || loading) {
                return@IconButton
            }
            onLock()
        },
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Default.Lock, contentDescription = stringResource(R.string.lock))
        }
    }
}
