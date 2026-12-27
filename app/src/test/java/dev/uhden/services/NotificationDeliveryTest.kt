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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NotificationDeliveryTest {
    @Test
    fun `failed post retries and stealth transitions bypass duplicate content`() {
        val delivery = NotificationDelivery()
        var posts = 0
        delivery.publish(false, "loading") { posts++ }
        assertThrows(IllegalStateException::class.java) {
            delivery.publish(true, "loading") { error("Unavailable") }
        }
        delivery.publish(true, "loading") { posts++ }
        delivery.publish(true, "loading") { error("Duplicate") }
        delivery.publish(false, "loading") { posts++ }
        delivery.publish(false, "loading", force = true) { posts++ }
        assertEquals(4, posts)
    }

    @Test
    fun `failed cancellation retries until cleared or replaced by a neutral notice`() {
        val delivery = NotificationDelivery()
        var cancellations = 0
        assertThrows(IllegalStateException::class.java) {
            delivery.clearExposedIncoming { error("Unavailable") }
        }
        delivery.clearExposedIncoming { cancellations++ }
        delivery.clearExposedIncoming { error("Already cleared") }
        delivery.incomingPosted(false)
        assertThrows(IllegalStateException::class.java) {
            delivery.clearExposedIncoming { error("Unavailable") }
        }
        delivery.incomingPosted(true)
        delivery.clearExposedIncoming { error("Neutral replacement") }
        delivery.incomingPosted(false)
        delivery.clearExposedIncoming { cancellations++ }
        assertEquals(2, cancellations)
    }
}
