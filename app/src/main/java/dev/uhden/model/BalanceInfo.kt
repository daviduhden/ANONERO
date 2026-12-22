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

package dev.uhden.model

/**
 * Atomic-unit balance split between spendable and locked outputs.
 *
 * "Locked" here means outputs that are not yet unlocked by wallet2 (for example, recent
 * coinbase outputs or time-locked outputs), not outputs frozen by the user. Use
 * `Wallet`/`Coins` for freeze state. Amounts are atomic units (`1 XMR = 10^12`).
 */
class BalanceInfo(
    val rawUnlocked: Long,
    val rawLocked: Long,
) {
    val isUnlockedBalanceZero: Boolean
        get() = rawUnlocked == 0L
    val isLockedBalanceZero: Boolean
        get() = rawLocked == 0L

    val total: Long get() = Math.addExact(rawUnlocked, rawLocked)
}
