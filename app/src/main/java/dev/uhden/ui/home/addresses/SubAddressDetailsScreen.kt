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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.Subaddress
import dev.uhden.model.TransactionInfo
import dev.uhden.services.WalletState
import dev.uhden.ui.components.SubAddressLabelDialog
import dev.uhden.ui.components.qr.QrCodeView
import dev.uhden.ui.home.TransactionItem
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.util.localizedDisplayLabel
import dev.uhden.util.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject

class SubAddressDetail(
    subAddress: Subaddress,
) : ViewModel() {
    private val walletState: WalletState by inject(WalletState::class.java)

    val transactions =
        walletState.transactions
            .map {
                it.filter { txInfo ->
                    return@filter txInfo.accountIndex == subAddress.accountIndex && txInfo.addressIndex == subAddress.addressIndex &&
                        txInfo.direction == TransactionInfo.Direction.Direction_In
                }
            }.asLiveData()
    val hideAmounts = walletState.hideAmountsFlow.asLiveData()
    val offline = walletState.offlineFlow.asLiveData()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun SubAddressDetailScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
    onTransactionClick: (TransactionInfo) -> Unit = {},
    subAddress: Subaddress,
    sharedTransitionScope: SharedTransitionScope,
    animatedContentScope: AnimatedContentScope,
) {
    val walletState: WalletState by inject(WalletState::class.java)
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    var showQR by remember { mutableStateOf(false) }
    val subAddressDetailVm =
        viewModel {
            SubAddressDetail(subAddress)
        }
    val transactions by subAddressDetailVm.transactions.observeAsState(listOf())
    val hideAmounts by subAddressDetailVm.hideAmounts.observeAsState(false)
    val offline by subAddressDetailVm.offline.observeAsState(false)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val initialLabel = subAddress.localizedDisplayLabel()
    var addressLabel by remember(subAddress) { mutableStateOf(initialLabel) }
    BackHandler {
        onBackPress()
    }

    var labelDialog by remember { mutableStateOf(false) }

    LaunchedEffect(locked) {
        if (locked) {
            labelDialog = false
            showQR = false
        }
    }

    if (labelDialog && !locked) {
        SubAddressLabelDialog(
            label = addressLabel,
            onSave = { label ->
                labelDialog = false
                scope.launch {
                    try {
                        val saved = withContext(Dispatchers.IO) { walletState.updateAddressLabel(label, subAddress) }
                        if (saved) {
                            addressLabel = label
                        } else {
                            Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Toast.makeText(context, R.string.wallet_operation_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onCancel = {
                labelDialog = false
            },
        )
    }

    if (showQR && !locked) {
        ModalBottomSheet(
            scrimColor =
                MaterialTheme.colorScheme.background.copy(
                    alpha = 0.5f,
                ),
            containerColor = MaterialTheme.colorScheme.background,
            properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = {
                showQR = false
            },
        ) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                QrCodeView(
                    data = subAddress.address,
                    contentDescription = stringResource(R.string.a11y_qr_code),
                    modifier =
                        Modifier
                            .size(300.dp)
                            .padding(20.dp),
                )
                Text(
                    subAddress.address,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .navigationBarsPadding(),
                )
            }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBackPress,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                title = { Text(stringResource(R.string.subaddress_details)) },
                actions = {
                    IconButton(
                        onClick = {
                            showQR = true
                        },
                    ) {
                        Icon(AnonIcons.QrCode, contentDescription = stringResource(R.string.a11y_address_qr))
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(modifier = Modifier.padding(paddingValues)) {
            item {
                with(sharedTransitionScope) {
                    ListItem(
                        modifier =
                            Modifier
                                .sharedElement(
                                    sharedTransitionScope.rememberSharedContentState(
                                        key = "${subAddress.address}:${subAddress.addressIndex}",
                                    ),
                                    animatedVisibilityScope = animatedContentScope,
                                ).padding(
                                    horizontal = 4.dp,
                                    vertical = 6.dp,
                                ),
                        content = {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    addressLabel,
                                    modifier =
                                        Modifier.clickable(onClickLabel = stringResource(R.string.edit)) {
                                            labelDialog = true
                                        },
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    if (hideAmounts || offline) {
                                        Formats.maskAmount(subAddress.totalAmount)
                                    } else {
                                        Formats.getDisplayAmount(subAddress.totalAmount)
                                    },
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        },
                        supportingContent = {
                            SelectionContainer {
                                Text(
                                    subAddress.address,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Justify,
                                )
                            }
                        },
                    )
                }
            }
            if (transactions.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_transactions),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                    )
                }
            }
            items(transactions.size) {
                with(sharedTransitionScope) {
                    TransactionItem(
                        transactions[it],
                        hideAmounts = hideAmounts || offline,
                        modifier =
                            Modifier
                                .clickable {
                                    onTransactionClick(transactions[it])
                                }.sharedElement(
                                    sharedTransitionScope.rememberSharedContentState(key = "${transactions[it].hash}"),
                                    animatedVisibilityScope = animatedContentScope,
                                ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Preview(device = "id:pixel_7_pro")
@Composable
private fun SubAddressScreenPrev() {
    AnonNeroTheme {
    }
}
