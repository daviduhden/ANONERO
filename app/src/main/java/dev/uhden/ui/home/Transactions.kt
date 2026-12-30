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

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.uhden.AnonConfig
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.TransactionInfo
import dev.uhden.model.Wallet
import dev.uhden.services.WalletAccount
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.components.walletContentWidth
import dev.uhden.ui.home.graph.routes.AccountsRoute
import dev.uhden.ui.home.graph.routes.CoinsScreenRoute
import dev.uhden.ui.home.graph.routes.PayToManyRoute
import dev.uhden.ui.home.graph.routes.ProcessRoutePayloads
import dev.uhden.ui.home.graph.routes.ReviewDraftKind
import dev.uhden.ui.home.graph.routes.ReviewRequest
import dev.uhden.ui.home.graph.routes.SendRoute
import dev.uhden.ui.home.graph.routes.SendScreenRoute
import dev.uhden.ui.home.graph.routes.SettingsNodeRoute
import dev.uhden.ui.home.graph.routes.SignVerifyRoute
import dev.uhden.ui.home.graph.routes.WalletHistoryRoute
import dev.uhden.ui.home.graph.routes.newReviewRoute
import dev.uhden.ui.home.spend.qr.ExportType
import dev.uhden.ui.home.spend.qr.ImportEvents
import dev.uhden.ui.home.spend.qr.QRExchangeScreen
import dev.uhden.ui.home.spend.qr.QrImportException
import dev.uhden.ui.home.spend.qr.SpendQRExchangeParam
import dev.uhden.ui.home.spend.qr.URQRScanner
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.util.StealthMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.time.ZoneId

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun TransactionScreen(
    modifier: Modifier = Modifier,
    historyOnly: Boolean = false,
    onItemClick: (TransactionInfo) -> Unit = {},
    navigateTo: (route: Any) -> Unit = {},
    animatedContentScope: AnimatedContentScope,
    sharedTransitionScope: SharedTransitionScope,
) {
    val walletState = koinInject<WalletState>()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val owner by walletState.accountOwner.collectAsState()
    if (locked) return

    // A lock or account replacement must dispose the search, dialogs, QR data and pending UI jobs.
    key(owner) {
        WalletActivity(
            modifier = modifier,
            historyOnly = historyOnly,
            walletState = walletState,
            owner = owner,
            onItemClick = onItemClick,
            navigateTo = navigateTo,
            animatedContentScope = animatedContentScope,
            sharedTransitionScope = sharedTransitionScope,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun WalletActivity(
    modifier: Modifier,
    historyOnly: Boolean,
    walletState: WalletState,
    owner: WalletAccount?,
    onItemClick: (TransactionInfo) -> Unit,
    navigateTo: (Any) -> Unit,
    animatedContentScope: AnimatedContentScope,
    sharedTransitionScope: SharedTransitionScope,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val activity = LocalActivity.current
    val snackbar = remember { SnackbarHostState() }
    val stealth by StealthMode.enabled.collectAsState()
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val lightWallet by walletState.lightWallet.collectAsStateWithLifecycle()
    val loading by walletState.isLoading.collectAsStateWithLifecycle(false)
    val status by walletState.walletStatus.collectAsStateWithLifecycle(walletState.walletStatusValue)
    val connection by walletState.walletConnectionStatus.collectAsStateWithLifecycle(walletState.connectionStatusValue)
    val source by walletState.transactions.collectAsStateWithLifecycle(initialValue = null)
    val accounts by walletState.accounts.collectAsStateWithLifecycle()
    val hidden = hideAmounts || offline
    val current = owner != null && walletState.isCurrentAccount(owner)
    val accountLabel =
        if (!hidden && current) {
            accounts.firstOrNull { it.index == owner.index }?.label?.takeIf { it.isNotBlank() }
        } else {
            null
        }
    val coinControl = current && !offline && !lightWallet
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showExit by remember { mutableStateOf(false) }
    var showRescan by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf<SpendQRExchangeParam?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var search by remember(hidden) { mutableStateOf("") }
    var filter by remember(hidden) { mutableStateOf(HistoryFilter.ALL) }
    val rows = visibleHistory(source, owner?.index, historyOnly, filter, search)
    val canRefresh = current && !offline && connection == Wallet.ConnectionStatus.ConnectionStatus_Connected

    LaunchedEffect(stealth, historyOnly) {
        if (stealth && !historyOnly) walletState.setHideAmounts(true)
    }

    fun message(
        @StringRes id: Int,
    ) {
        if (!walletState.backgroundSync) scope.launch { snackbar.showSnackbar(resources.getString(id)) }
    }

    fun refresh(rescan: Boolean) {
        if (refreshing || owner == null || !canRefresh || !walletState.isCurrentAccount(owner)) return
        refreshing = true
        scope.launch {
            val accepted =
                try {
                    withContext(Dispatchers.IO) {
                        if (!walletState.isCurrentAccount(owner)) return@withContext false
                        if (rescan) {
                            walletState.resyncBlockchain().getOrNull() == true
                        } else {
                            walletState.refresh()
                            true
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    false
                } finally {
                    refreshing = false
                }
            if (walletState.isCurrentAccount(owner)) {
                when {
                    !accepted -> message(if (rescan) R.string.resync_failed else R.string.connection_failed)
                    rescan -> message(R.string.resync_initiated_this_may_take_a_while)
                }
            }
        }
    }

    BackHandler(enabled = !historyOnly && !showScanner && export == null) { showExit = true }
    if (showExit) {
        CenteredAlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn, dismissOnBackPress = false),
            title = { Text(stringResource(if (stealth) R.string.wallet_title else R.string.app_name)) },
            text = {
                val name = stringResource(if (stealth) R.string.wallet_title else R.string.app_name)
                Text(stringResource(R.string.exit_question, name))
            },
            onDismissRequest = { showExit = false },
            dismissButton = {
                TextButton(onClick = { showExit = false }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                Button(onClick = { activity?.finishAffinity() }) { Text(stringResource(R.string.exit)) }
            },
        )
    }
    if (showRescan) {
        CenteredAlertDialog(
            onDismissRequest = { showRescan = false },
            title = { Text(stringResource(R.string.resync_blockchain)) },
            text = { Text(stringResource(R.string.history_rescan_warning)) },
            dismissButton = {
                TextButton(onClick = { showRescan = false }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                Button(
                    enabled = canRefresh && !refreshing,
                    onClick = {
                        showRescan = false
                        refresh(rescan = true)
                    },
                ) { Text(stringResource(R.string.resync_blockchain)) }
            },
        )
    }

    export?.let { params ->
        QRExchangeScreen(
            params = params,
            onNavigateToHome = { export = null },
            onBackPressed = { export = null },
            onCtaCalled = {
                export = null
                showScanner = true
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    if (showScanner && owner != null) {
        URQRScanner(
            showScanner = true,
            onDismiss = { showScanner = false },
            onQRCodeScanned = { code ->
                showScanner = false
                scope.launch {
                    val parsed =
                        withContext(Dispatchers.IO) {
                            if (code.isEmpty()) null else SendScreenRoute.parse(code)
                        }
                    if (!walletState.isCurrentAccount(owner)) return@launch
                    if (parsed == null) {
                        message(R.string.invalid_qr_code)
                    } else {
                        navigateTo(SendRoute(ProcessRoutePayloads.rememberSend(parsed)))
                    }
                }
            },
            onURResult = { result ->
                showScanner = false
                if (walletState.isCurrentAccount(owner)) {
                    when (result.getOrNull()) {
                        ImportEvents.IMPORT_OUTPUTS -> {
                            export =
                                SpendQRExchangeParam(
                                    exportType = ExportType.IMAGE,
                                    title = resources.getString(R.string.key_images),
                                    ctaText = resources.getString(R.string.scan_unsigned_tx),
                                )
                        }

                        ImportEvents.IMPORT_KEY_IMAGES -> {
                            message(R.string.key_images_imported)
                        }

                        ImportEvents.IMPORT_UNSIGNED_TX -> {
                            if (!AnonConfig.viewOnly && walletState.isCurrentAccount(owner)) {
                                val unsigned = owner.wallet.getUnsginedTx()
                                if (unsigned != null &&
                                    owner.wallet.getUnsignedTxAccount() == owner.index
                                ) {
                                    navigateTo(
                                        newReviewRoute(
                                            ReviewRequest(
                                                toAddress = "",
                                                draftKind = ReviewDraftKind.UNSIGNED_IMPORT,
                                                wallet = owner.wallet,
                                                profile = owner.profile,
                                                account = owner.index,
                                                draftTransaction = unsigned,
                                            ),
                                        ),
                                    )
                                }
                            }
                        }

                        null -> {
                            message((result.exceptionOrNull() as? QrImportException)?.messageRes ?: R.string.invalid_qr_code)
                        }
                    }
                }
            },
        )
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = {
                    val title =
                        when {
                            historyOnly -> R.string.transactions
                            stealth -> R.string.wallet_title
                            else -> R.string.app_name
                        }
                    Text(stringResource(title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    IconButton(enabled = current, onClick = { showScanner = true }) {
                        Icon(AnonIcons.Scan, contentDescription = stringResource(R.string.scan))
                    }
                    WalletMenu(
                        current = current,
                        offline = offline,
                        coinControl = coinControl,
                        canRefresh = canRefresh && !refreshing,
                        navigateTo = navigateTo,
                        onRefresh = { refresh(rescan = false) },
                        onRescan = { showRescan = true },
                        onExport = {
                            export =
                                if (AnonConfig.viewOnly) {
                                    SpendQRExchangeParam(
                                        exportType = ExportType.OUTPUT,
                                        title = resources.getString(R.string.outputs),
                                        ctaText = resources.getString(R.string.scan_key_images),
                                    )
                                } else {
                                    SpendQRExchangeParam(
                                        exportType = ExportType.IMAGE,
                                        title = resources.getString(R.string.key_images),
                                        ctaText = "",
                                    )
                                }
                        },
                    )
                },
            )
        },
    ) { contentPadding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                if (canRefresh) refresh(rescan = false) else message(R.string.history_refresh_unavailable)
            },
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .consumeWindowInsets(contentPadding)
                    .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val zone = ZoneId.systemDefault()
            LazyColumn(
                modifier =
                    Modifier
                        .walletContentWidth()
                        .fillMaxSize()
                        .padding(horizontal = WalletLayout.gutter),
                contentPadding = PaddingValues(vertical = WalletLayout.gutter),
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                if (!historyOnly) {
                    item {
                        WalletOverview(walletState, owner, hidden, offline, coinControl, navigateTo)
                    }
                }
                item {
                    WalletRouteSummary(offline, lightWallet.takeIf { current }, connection, navigateTo)
                }
                if (historyOnly) {
                    item {
                        HistoryControls(
                            account = owner?.index,
                            search = search,
                            filter = filter,
                            onSearch = { search = it },
                            onFilter = { filter = it },
                            accountLabel = accountLabel,
                        )
                    }
                } else {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.history_recent),
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            TextButton(
                                onClick = { navigateTo(WalletHistoryRoute) },
                                modifier = Modifier.heightIn(min = WalletLayout.touch),
                            ) { Text(stringResource(R.string.history_view_all)) }
                        }
                    }
                }
                if (rows.isNullOrEmpty() || !current) {
                    item {
                        val filtered = filter != HistoryFilter.ALL || search.isNotBlank()
                        val emptyMessage =
                            when {
                                rows == null && current -> {
                                    R.string.history_loading
                                }

                                filtered && current && !source.isNullOrEmpty() -> {
                                    R.string.history_no_matches
                                }

                                loading && !offline -> {
                                    R.string.wallet_loading
                                }

                                status?.status?.let { it != Wallet.StatusEnum.Status_Ok } == true -> {
                                    R.string.wallet_operation_failed
                                }

                                !current -> {
                                    R.string.wallet_not_open
                                }

                                offline || connection != Wallet.ConnectionStatus.ConnectionStatus_Connected -> {
                                    R.string.history_empty_offline
                                }

                                else -> {
                                    R.string.no_transactions
                                }
                            }
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = WalletLayout.gutter)) {
                            Text(
                                stringResource(emptyMessage),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (filtered && current) {
                                TextButton(onClick = {
                                    search = ""
                                    filter = HistoryFilter.ALL
                                }) { Text(stringResource(R.string.history_reset)) }
                            }
                        }
                    }
                } else {
                    // Positional lazy keys keep transaction hashes out of saved list state.
                    itemsIndexed(rows) { index, tx ->
                        if (tx.accountIndex != owner.index) return@itemsIndexed
                        if (historyOnly) HistoryDayHeader(rows, index, zone)
                        with(sharedTransitionScope) {
                            val hash = tx.hash?.takeIf { it.isNotBlank() }
                            val action =
                                if (hash == null) {
                                    Modifier
                                } else {
                                    Modifier
                                        .clickable(onClickLabel = stringResource(R.string.transaction_details)) {
                                            if (walletState.isCurrentAccount(owner)) onItemClick(tx)
                                        }.sharedElement(
                                            rememberSharedContentState(key = hash),
                                            animatedVisibilityScope = animatedContentScope,
                                        )
                                }
                            TransactionItem(
                                tx = tx,
                                hideAmounts = hidden,
                                modifier = action,
                                timeOnly = historyOnly,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletMenu(
    current: Boolean,
    offline: Boolean,
    coinControl: Boolean,
    canRefresh: Boolean,
    navigateTo: (Any) -> Unit,
    onRefresh: () -> Unit,
    onRescan: () -> Unit,
    onExport: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            @Composable
            fun Action(
                @StringRes label: Int,
                enabled: Boolean = true,
                action: () -> Unit,
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    enabled = enabled,
                    onClick = {
                        expanded = false
                        action()
                    },
                )
            }

            Action(R.string.accounts) { navigateTo(AccountsRoute) }
            Action(R.string.sign_verify_title, current) { navigateTo(SignVerifyRoute) }
            Action(R.string.pay_to_many, current) { navigateTo(PayToManyRoute) }
            if (coinControl) Action(R.string.coin_control) { navigateTo(CoinsScreenRoute) }
            Action(R.string.nodes) { navigateTo(SettingsNodeRoute) }
            if (!offline) {
                Action(R.string.refresh, canRefresh, onRefresh)
                Action(R.string.resync_blockchain, canRefresh, onRescan)
            }
            Action(if (AnonConfig.viewOnly) R.string.show_outputs else R.string.export_key_images, current, onExport)
        }
    }
}
