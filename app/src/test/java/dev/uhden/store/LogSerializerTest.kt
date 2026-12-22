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

package dev.uhden.store

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

class LogSerializerTest {
    @Test
    fun `empty whitespace and corrupt stores reset to an empty list`() =
        runBlocking {
            for (text in listOf("", "  \n", "{", "{\"message\":\"not-a-list\"}", "null")) {
                assertEquals(
                    text,
                    emptyList<AnonLog>(),
                    LogSerializer.readFrom(ByteArrayInputStream(text.toByteArray())),
                )
            }
        }

    @Test
    fun `priority floor and diagnostic redaction apply on read and roundtrip`() =
        runBlocking {
            val events =
                listOf(
                    AnonLog(123_456L, "wallet-name", "Node connection failed", 5),
                    AnonLog(123_456L, "untrusted", "transaction deadbeef", 6),
                    AnonLog(123_456L, "hidden", "low priority", 4),
                )
            val output = ByteArrayOutputStream()
            LogSerializer.writeTo(events, output)
            val restored = LogSerializer.readFrom(ByteArrayInputStream(output.toByteArray()))
            assertEquals(2, restored.size)
            assertEquals("Node connection failed", restored[0].message)
            assertEquals(120_000L, restored[0].date)
            assertEquals("Application", restored[1].tag)
            assertEquals("Diagnostic details withheld", restored[1].message)
            assertTrue(restored.all { it.priority >= 5 })
        }

    @Test
    fun `write and read preserve sanitized synthetic payloads`() =
        runBlocking {
            val log = AnonLog(600_001L, "Application", "Backup export failed", 6)
            val output = ByteArrayOutputStream()
            LogSerializer.writeTo(listOf(log), output)
            assertEquals(
                listOf(log.copy(date = 600_000L)),
                LogSerializer.readFrom(ByteArrayInputStream(output.toByteArray())),
            )
        }

    @Test
    fun `input stream cancellation propagates instead of being swallowed`() {
        val cancellation = CancellationException("synthetic cancellation")
        val stream =
            object : InputStream() {
                override fun read(): Int = throw IOException("not used")

                override fun read(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ): Int = throw cancellation
            }
        val thrown =
            runBlocking {
                runCatching { LogSerializer.readFrom(stream) }.exceptionOrNull()
            }
        assertSame(cancellation, thrown)
    }
}
