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

package dev.uhden.ui.home.settings

import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.uhden.R
import dev.uhden.icons.AnonIcons
import dev.uhden.model.WalletManager
import dev.uhden.services.WalletState
import dev.uhden.store.AnonLog
import dev.uhden.store.LogRepository
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.util.Formats
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import timber.log.Timber
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val TAG = "Logs"

class LogViewModel(
    private val logRepository: LogRepository,
) : ViewModel() {
    val logLines: StateFlow<List<AnonLog>> =
        logRepository
            .logFlow
            .map {
                it.reversed()
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Lazily,
                initialValue = emptyList(),
            )

    fun clearLogs() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                logRepository.clear()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Timber.tag(TAG).w("Diagnostic cleanup failed")
            }
        }
    }

    // Export the current diagnostic snapshot to the cache file used by FileProvider.
    val generation get() = logRepository.generation

    fun canShare(expected: Long) = logRepository.canShare(expected)

    suspend fun prepareForShare(expected: Long) =
        logRepository.export(expected) { items ->
            check(items.isNotEmpty())
            items.joinToString(separator = "\n") {
                val instant =
                    Instant.ofEpochMilli(it.date)
                val dateTime = LocalDateTime.ofInstant(instant, ZoneOffset.UTC)
                val formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME
                val level =
                    when (it.priority) {
                        Log.VERBOSE -> "VERBOSE"
                        Log.DEBUG -> "DEBUG"
                        Log.INFO -> "INFO"
                        Log.WARN -> "WARN"
                        Log.ERROR -> "ERROR"
                        Log.ASSERT -> "ASSERT"
                        else -> "UNKNOWN"
                    }
                "${formatter.format(dateTime)} | $level | ${it.tag} | ${it.message}"
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogViewer(onBackPress: () -> Unit = {}) {
    val viewModel = koinViewModel<LogViewModel>()
    val walletState = koinInject<WalletState>()
    val logLines by viewModel.logLines.collectAsState(emptyList())
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.logs))
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackPress,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.a11y_back))
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                    ),
                actions = {
                    IconButton(
                        enabled = !sharing && logLines.isNotEmpty(),
                        onClick = {
                            if (sharing || walletState.backgroundSync || walletState.backgroundSyncRunning) return@IconButton
                            val generation = viewModel.generation
                            val wallet = WalletManager.instance?.wallet
                            val profile = WalletSession.profile
                            sharing = true
                            scope.launch {
                                var exported: File? = null
                                try {
                                    val file = viewModel.prepareForShare(generation)
                                    exported = file
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.shareProvider", file)
                                    val share =
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                    check(viewModel.canShare(generation))
                                    check(WalletSession.profile == profile)
                                    val currentWallet = WalletManager.instance?.wallet
                                    check(
                                        if (wallet == null) {
                                            currentWallet == null
                                        } else {
                                            currentWallet === wallet
                                        },
                                    )
                                    check(!walletState.backgroundSync && !walletState.backgroundSyncRunning)
                                    context.startActivity(Intent.createChooser(share, resources.getString(R.string.share_logs)))
                                } catch (cancelled: CancellationException) {
                                    exported?.delete()
                                    throw cancelled
                                } catch (_: Exception) {
                                    exported?.delete()
                                    Toast.makeText(context, R.string.log_share_failed, Toast.LENGTH_LONG).show()
                                } finally {
                                    sharing = false
                                }
                            }
                        },
                    ) {
                        Icon(AnonIcons.Share_log, contentDescription = stringResource(R.string.share_logs))
                    }
                    IconButton(
                        onClick = {
                            viewModel.clearLogs()
                        },
                    ) {
                        Icon(AnonIcons.Clear_all, contentDescription = stringResource(R.string.clear_logs))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) {
        LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier =
                Modifier
                    .padding(it)
                    .imePadding()
                    .padding(
                        horizontal = 8.dp,
                    ).fillMaxSize(),
            contentPadding = PaddingValues(0.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            items(
                logLines.size,
                key = { index -> "$index:${logLines[index].date}:${logLines[index].tag}:${logLines[index].message.hashCode()}" },
            ) { index ->
                LogLine(logLines[index])
            }
        }
    }
}

@Composable
private fun LogLine(text: AnonLog) {
    val color =
        when (text.priority) {
            Log.VERBOSE -> MaterialTheme.colorScheme.onSurfaceVariant
            Log.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
            Log.INFO -> MaterialTheme.colorScheme.onBackground
            Log.WARN -> MaterialTheme.colorScheme.primary
            Log.ERROR -> MaterialTheme.colorScheme.error
            Log.ASSERT -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    vertical = 2.dp,
                    horizontal = 0.dp,
                ),
        Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            "${Formats.formatLogTime(text.date)}:  ",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            letterSpacing = 0.sp,
            modifier =
                Modifier
                    .width(84.dp)
                    .padding(0.dp),
        )
        Text(
            text.message,
            fontSize = 11.sp,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Normal,
            maxLines = 30,
            lineHeight = 15.sp,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(0.dp)
                    .background(Color.Transparent),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(device = "id:pixel_5")
@Composable
private fun LogViewerPrev() {
    AnonNeroTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(stringResource(R.string.logs))
                    },
                )
            },
        ) {
            LazyColumn(
                reverseLayout = true,
                contentPadding = PaddingValues(0.dp),
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(it)
                        .padding(
                            horizontal = 8.dp,
                            vertical = 0.dp,
                        ),
            ) {
                item {
                    LogLine(
                        AnonLog(
                            1734877537,
                            "Test",
                            "Compat change id reported: 171228096; UID 10452; state: ENABLED\n                                                                                                    Local Branch                     : \n                                                                                                    Remote Branch                    : \n                                                                                                    Remote Branch                    : ",
                            4,
                        ),
                    )
                }
                item {
                    LogLine(
                        AnonLog(
                            1734877537,
                            "Test",
                            " setDaemonAddressJ(): end",
                            4,
                        ),
                    )
                }
                item {
                    LogLine(
                        AnonLog(
                            1734877537,
                            "Test",
                            "Installing profile for dev.uhden.anon",
                            2,
                        ),
                    )
                }
            }
        }
    }
}
