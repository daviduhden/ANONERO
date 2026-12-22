/*
 * Copyright (c) 2026, David Uhden Collado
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

package dev.uhden.services

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Serializes endpoint revocation with listener callbacks arriving on runtime threads. */
internal class TorListenerState<T : Any> {
    private val endpoint = MutableStateFlow<T?>(null)
    val flow: StateFlow<T?> = endpoint.asStateFlow()
    private var generation = 0L
    private var runToken = 0L

    @Volatile
    var wanted = false
        private set

    @Synchronized
    fun start(): Boolean = startRun() != null

    /** Begins a run and returns its token, or null when a run is already active. */
    @Synchronized
    fun startRun(): Long? {
        if (wanted) return null
        wanted = true
        runToken++
        return runToken
    }

    /** Rotates the token and revokes the published endpoint for a new or restarted run. */
    @Synchronized
    fun restartRun(): Long {
        runToken++
        wanted = true
        updateLocked(null)
        return runToken
    }

    /** Rotates the active run token only if [runToken] is still current and wanted. */
    @Synchronized
    fun restartRunIfActive(runToken: Long): Long? {
        if (!wanted || runToken != this.runToken) return null
        this.runToken++
        updateLocked(null)
        return this.runToken
    }

    @Synchronized
    fun reset(wantDaemon: Boolean) {
        runToken++
        wanted = wantDaemon
        updateLocked(null)
    }

    @Synchronized
    fun update(listener: T?) {
        val accepted = listener.takeIf { wanted }
        updateLocked(accepted)
    }

    @Synchronized
    fun update(
        listener: T?,
        runToken: Long,
    ) {
        if (!wanted || runToken != this.runToken) return
        updateLocked(listener)
    }

    /** Drops a run that failed synchronously so a later start can retry. */
    @Synchronized
    fun abandonRun(runToken: Long) {
        if (!wanted || runToken != this.runToken) return
        this.runToken++
        wanted = false
        updateLocked(null)
    }

    @Synchronized
    fun isActive(runToken: Long): Boolean = wanted && runToken == this.runToken

    @Synchronized
    fun activeToken(): Long? = runToken.takeIf { wanted }

    @Synchronized
    fun snapshot(): Pair<T?, Long> = endpoint.value to generation

    private fun updateLocked(accepted: T?) {
        if (endpoint.value != accepted) {
            generation++
            endpoint.value = accepted
        }
    }
}
