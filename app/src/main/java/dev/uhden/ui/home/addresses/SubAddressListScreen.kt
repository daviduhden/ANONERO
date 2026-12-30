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

package dev.uhden.ui.home.addresses

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.uhden.R
import dev.uhden.model.Subaddress
import dev.uhden.services.WalletState
import dev.uhden.ui.theme.AnonOutlineButton
import dev.uhden.ui.theme.WalletLayout
import dev.uhden.ui.theme.robotoMonoFamily
import dev.uhden.ui.util.localizedDisplayLabel
import dev.uhden.util.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun SubaddressSummary(
    address: Subaddress,
    amount: String,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth().heightIn(min = WalletLayout.touch).padding(vertical = WalletLayout.gap),
        verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
    ) {
        Text(address.localizedDisplayLabel(), style = MaterialTheme.typography.titleMedium)
        Text(
            text = if (expanded) address.address else address.squashedAddress,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = robotoMonoFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.review_amount_xmr, amount),
            style = MaterialTheme.typography.bodyLarge,
            fontFamily = robotoMonoFamily,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun SubAddressesScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    navigateToDetails: (Subaddress) -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    val walletState = koinInject<WalletState>()
    val account by walletState.accountOwner.collectAsState()
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState()
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val owner = account.takeUnless { locked }
    val context = LocalContext.current
    BackHandler { onBackPress() }
    key(owner) {
        val scope = rememberCoroutineScope()
        val rows by walletState.subAddresses.collectAsState(null)
        val addresses =
            remember(rows, owner) {
                rows?.filter { it.accountIndex == owner?.index && it.address.isNotBlank() }
            }
        var issuing by remember { mutableStateOf(false) }
        val list = rememberLazyListState()

        fun issueAddress() {
            if (owner == null || issuing || !walletState.isCurrentAccount(owner)) return
            issuing = true
            scope.launch {
                try {
                    val issued =
                        try {
                            withContext(Dispatchers.IO) { walletState.issueReceiveAddress(owner) }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    if (!walletState.isCurrentAccount(owner)) return@launch
                    if (issued == null) {
                        Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                    } else {
                        list.scrollToItem(0)
                    }
                } finally {
                    issuing = false
                }
            }
        }

        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBackPress) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                        }
                    },
                    title = { Text(stringResource(R.string.subaddresses)) },
                    actions = {
                        IconButton(onClick = ::issueAddress, enabled = owner != null && !issuing) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.a11y_add_subaddress))
                        }
                    },
                )
            },
        ) { padding ->
            if (locked) return@Scaffold
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(WalletLayout.gutter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
            ) {
                if (issuing) item { CircularProgressIndicator() }
                when {
                    owner == null -> {
                        item { Text(stringResource(R.string.wallet_not_open)) }
                    }

                    addresses == null -> {
                        item { Text(stringResource(R.string.loading)) }
                    }

                    addresses.isEmpty() -> {
                        item {
                            Column(
                                modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(WalletLayout.gap),
                            ) {
                                Text(stringResource(R.string.receive_no_subaddresses))
                                AnonOutlineButton(onClick = ::issueAddress, enabled = !issuing) {
                                    Text(stringResource(R.string.a11y_add_subaddress))
                                }
                            }
                        }
                    }

                    else -> {
                        items(addresses.size) { index ->
                            val address = addresses[index]
                            Column(modifier = Modifier.widthIn(max = WalletLayout.maxWidth).fillMaxWidth()) {
                                with(sharedTransitionScope) {
                                    SubaddressSummary(
                                        address = address,
                                        amount =
                                            if (hideAmounts ||
                                                offline
                                            ) {
                                                Formats.HIDDEN_AMOUNT
                                            } else {
                                                Formats.getExactDisplayAmount(address.totalAmount)
                                            },
                                        modifier =
                                            Modifier
                                                .sharedElement(
                                                    rememberSharedContentState(key = address.accountIndex to address.addressIndex),
                                                    animatedVisibilityScope = animatedContentScope,
                                                ).clickable(
                                                    role = Role.Button,
                                                    onClickLabel = stringResource(R.string.subaddress_details),
                                                ) {
                                                    if (walletState.isCurrentAccount(owner)) navigateToDetails(address)
                                                },
                                    )
                                }
                                if (index < addresses.lastIndex) HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
