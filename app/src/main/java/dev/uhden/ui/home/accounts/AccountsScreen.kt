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

package dev.uhden.ui.home.accounts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.uhden.R
import dev.uhden.model.AccountInfo
import dev.uhden.services.WalletState
import dev.uhden.ui.components.CenteredAlertDialog
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    modifier: Modifier = Modifier,
    onBackPress: () -> Unit = {},
) {
    val walletState = koinInject<WalletState>()
    val accounts by walletState.accounts.collectAsState(emptyList())
    val active by walletState.activeAccount.collectAsState(0)
    val hideAmounts by walletState.hideAmountsFlow.collectAsState(false)
    val offline by walletState.offlineFlow.collectAsState(walletState.offline)
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<AccountInfo?>(null) }
    val locked by walletState.backgroundSyncFlow.collectAsState(walletState.backgroundSync)
    val snackbar = remember { SnackbarHostState() }
    var busy by remember { mutableStateOf(false) }
    val failureMessage = stringResource(R.string.wallet_operation_failed)

    // Serialize actions from this screen while WalletState performs the actual mutation.
    fun mutate(operation: suspend () -> Boolean) {
        if (busy || locked) return
        busy = true
        scope.launch {
            try {
                if (!withContext(Dispatchers.IO) { operation() }) snackbar.showSnackbar(failureMessage)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbar.showSnackbar(failureMessage)
            } finally {
                busy = false
            }
        }
    }

    BackHandler { onBackPress() }

    LaunchedEffect(locked) {
        if (locked) {
            showAdd = false
            renameTarget = null
        }
    }

    if (showAdd && !locked) {
        AccountLabelDialog(
            title = stringResource(R.string.new_account),
            initial = "",
            onDismiss = { showAdd = false },
            onConfirm = { label ->
                showAdd = false
                mutate { walletState.addAccount(label) }
            },
        )
    }
    renameTarget?.takeIf { !locked }?.let { target ->
        AccountLabelDialog(
            title = stringResource(R.string.rename_account),
            initial = target.label,
            onDismiss = { renameTarget = null },
            onConfirm = { label ->
                renameTarget = null
                mutate { walletState.updateAccountLabel(target.index, label) }
            },
        )
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.accounts)) },
                navigationIcon = {
                    IconButton(onClick = onBackPress) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
            )
        },
        floatingActionButton = {
            val fabDisabled = busy || locked
            FloatingActionButton(
                modifier =
                    Modifier
                        .alpha(if (fabDisabled) 0.5f else 1f)
                        .semantics { if (fabDisabled) disabled() },
                onClick = { if (!busy && !locked) showAdd = true },
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_account))
            }
        },
    ) { padding ->
        if (accounts.isEmpty()) {
            Column(
                modifier =
                    Modifier
                        .padding(padding)
                        .padding(24.dp)
                        .fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.no_accounts),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            items(accounts.size) { index ->
                val account = accounts[index]
                ListItem(
                    modifier =
                        Modifier
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .clickable(enabled = !busy && !locked) {
                                mutate { walletState.selectAccount(account.index) }
                            },
                    leadingContent = {
                        if (account.index == active) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = stringResource(R.string.a11y_selected),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    content = {
                        Text(
                            account.label,
                            fontWeight = if (account.index == active) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = {
                        Column {
                            Text(
                                account.address,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (hideAmounts ||
                                    offline
                                ) {
                                    Formats.maskAmount(account.balance)
                                } else {
                                    Formats.getDisplayAmount(account.balance)
                                },
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            IconButton(enabled = !busy && !locked, onClick = { renameTarget = account }) {
                                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.rename_account))
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AccountLabelDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    CenteredAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { if (it.length <= 32) value = it },
                singleLine = true,
                label = { Text(stringResource(R.string.account_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank(),
                onClick = { onConfirm(value.trim()) },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Preview(device = "id:pixel_5")
@Composable
private fun AccountsPreview() {
    AnonNeroTheme { AccountsScreen() }
}
