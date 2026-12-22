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

package dev.uhden.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.dataStore
import dev.uhden.AnonConfig
import dev.uhden.jsonDecoder
import dev.uhden.util.StealthMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong

const val LOG_STORE = "logs"

@Serializable
data class AnonLog(
    val date: Long,
    val tag: String,
    val message: String,
    val priority: Int,
)

object LogSerializer : Serializer<List<AnonLog>> {
    override val defaultValue: List<AnonLog> = emptyList()

    override suspend fun readFrom(input: InputStream): List<AnonLog> =
        try {
            val json = input.readBytes().decodeToString()
            jsonDecoder
                .decodeFromString(ListSerializer(AnonLog.serializer()), json)
                .filter { it.priority >= 5 }
                .map(DiagnosticPolicy::sanitize)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Logs are diagnostic, capped, and cleared on unlock. A corrupt log store must
            // never break logging or block the app, so reset it instead of failing closed
            // like the security-relevant node store.
            emptyList()
        }

    override suspend fun writeTo(
        t: List<AnonLog>,
        output: OutputStream,
    ) {
        val json = jsonDecoder.encodeToString(ListSerializer(AnonLog.serializer()), t)
        withContext(Dispatchers.IO) {
            output.write(json.encodeToByteArray())
        }
    }
}

private val Context.logsStore: DataStore<List<AnonLog>> by dataStore(
    fileName = LOG_STORE,
    serializer = LogSerializer,
)

/**
 * Persisted application log shown in the Logs screen.
 *
 * `AnonLogTree` writes this store; stealth mode suppresses persistence entirely. The store
 * is capped and pruned, is cleared on a successful unlock and on secure wipe, and must
 * never receive seeds, passphrases, PINs, wallet passwords, or node credentials.
 */
class LogRepository(
    private val context: Context,
) {
    private val epoch = AtomicLong()
    private val files = Mutex()
    private val readable = MutableStateFlow(true)
    private val directory get() = File(context.cacheDir, "logs")
    val generation: Long get() = epoch.get()
    private val prefs = context.getSharedPreferences(AnonConfig.PREFS, Context.MODE_PRIVATE)

    val logFlow: Flow<List<AnonLog>> =
        context.logsStore.data
            .combine(readable.combine(StealthMode.enabled) { ready, hidden -> ready && !hidden }) { items, available ->
                if (available && !StealthMode.isEnabled(prefs)) {
                    items.filter { it.priority >= 5 }.map(DiagnosticPolicy::sanitize)
                } else {
                    emptyList()
                }
            }.catch { exception ->
                if (exception is IOException) {
                    emit(emptyList())
                } else {
                    throw exception
                }
            }

    suspend fun saveItems(items: List<AnonLog>) {
        context.logsStore.updateData {
            if (StealthMode.isEnabled(prefs)) emptyList() else items.filter { it.priority >= 5 }.map(DiagnosticPolicy::sanitize)
        }
    }

    // Check the generation and stealth mode inside the DataStore update. A write
    // queued before a session clear can no longer publish an old diagnostic.
    suspend fun addItem(
        item: AnonLog,
        expectedGeneration: Long = generation,
    ) {
        context.logsStore.updateData { currentItems ->
            if (expectedGeneration != generation || StealthMode.isEnabled(prefs) || item.priority < 5) {
                currentItems
            } else {
                currentItems.takeLast(AnonConfig.MAX_LOG_SIZE - 1) + DiagnosticPolicy.sanitize(item)
            }
        }
    }

    // Remove only the requested diagnostic record.
    suspend fun remove(logId: AnonLog) {
        context.logsStore.updateData { currentItems ->
            currentItems.filter {
                it != logId
            }
        }
    }

    fun canShare(expected: Long): Boolean = expected == generation && readable.value && !StealthMode.isEnabled(prefs)

    suspend fun export(
        expected: Long,
        format: (List<AnonLog>) -> String,
    ): File =
        withContext(Dispatchers.IO) {
            files.withLock {
                check(canShare(expected))
                val text = format(logFlow.first())
                check(canShare(expected))
                val dir = directory
                check(dir.isDirectory || dir.mkdirs())
                // Never overwrite the target of an outstanding Android URI grant.
                val file = File.createTempFile("diagnostics-", ".txt", dir)
                try {
                    withContext(NonCancellable) {
                        file.writeText(text)
                        check(canShare(expected))
                    }
                    // If the caller was cancelled during the non-cancellable write,
                    // delete the temporary export before propagating cancellation.
                    currentCoroutineContext().ensureActive()
                    file
                } catch (failure: Throwable) {
                    withContext(NonCancellable) {
                        if (!file.delete() && file.exists()) {
                            failure.addSuppressed(IOException("Diagnostic cleanup failed"))
                        }
                    }
                    throw failure
                }
            }
        }

    suspend fun clear() {
        readable.value = false
        val current = epoch.incrementAndGet()
        // The cleanup mutates persistent diagnostics and files. Finish it even if the
        // caller is cancelled so an interrupted lock/wipe cannot leave stale logs behind.
        withContext(NonCancellable + Dispatchers.IO) {
            files.withLock {
                context.logsStore.updateData { emptyList() }
                val dir = directory
                if (dir.exists() && !dir.deleteRecursively()) throw IOException("Diagnostic cleanup failed")
                if (generation == current) readable.value = true
            }
        }
    }
}
