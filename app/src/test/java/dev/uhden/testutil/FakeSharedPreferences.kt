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

package dev.uhden.testutil

import android.content.SharedPreferences
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy

/**
 * In-memory SharedPreferences for JVM tests.
 *
 * It preserves Android's type checks and memory-before-disk commit semantics so tests can
 * model corrupt values and failed commits without a device or framework stubs.
 */
class FakeSharedPreferences(
    initial: Map<String, Any?> = emptyMap(),
) {
    private val values = LinkedHashMap<String, Any?>()
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()
    private var commitsToFail = 0

    val prefs: SharedPreferences =
        Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
            InvocationHandler { _, method, args -> handle(method.name, args.orEmpty()) },
        ) as SharedPreferences

    init {
        initial.forEach { (key, value) ->
            if (value != null) values[key] = value
        }
    }

    fun putRaw(
        key: String,
        value: Any?,
    ) {
        if (value == null) {
            values.remove(key)
        } else {
            values[key] = value
        }
    }

    fun rawValue(key: String): Any? = values[key]

    fun failNextCommit() {
        failCommits(1)
    }

    fun failCommits(count: Int) {
        require(count >= 1)
        commitsToFail = maxOf(commitsToFail, count)
    }

    private fun handle(
        name: String,
        args: Array<out Any?>,
    ): Any? =
        when (name) {
            "getAll" -> {
                LinkedHashMap(values)
            }

            "getString" -> {
                stringValue(args[0] as String, args[1] as String?)
            }

            "getStringSet" -> {
                stringSetValue(args[0] as String, args[1])
            }

            "getInt" -> {
                numberValue(args[0] as String, args[1] as Int) { it as? Int }
            }

            "getLong" -> {
                numberValue(args[0] as String, args[1] as Long) { it as? Long }
            }

            "getFloat" -> {
                numberValue(args[0] as String, args[1] as Float) { it as? Float }
            }

            "getBoolean" -> {
                numberValue(args[0] as String, args[1] as Boolean) { it as? Boolean }
            }

            "contains" -> {
                values.containsKey(args[0] as String)
            }

            "edit" -> {
                newEditor()
            }

            "registerOnSharedPreferenceChangeListener" -> {
                @Suppress("UNCHECKED_CAST")
                listeners.add(args[0] as SharedPreferences.OnSharedPreferenceChangeListener)
                null
            }

            "unregisterOnSharedPreferenceChangeListener" -> {
                listeners.remove(args[0])
                null
            }

            "toString" -> {
                "FakeSharedPreferences"
            }

            "hashCode" -> {
                System.identityHashCode(prefs)
            }

            "equals" -> {
                args.firstOrNull() === prefs
            }

            else -> {
                error("Unexpected SharedPreferences call: $name")
            }
        }

    private fun stringValue(
        key: String,
        defaultValue: String?,
    ): String? {
        val value = values[key] ?: return defaultValue
        if (value !is String) throw ClassCastException("Expected String for $key")
        return value
    }

    private fun stringSetValue(
        key: String,
        defaultValue: Any?,
    ): Set<String>? {
        if (!values.containsKey(key)) {
            @Suppress("UNCHECKED_CAST")
            return defaultValue as Set<String>?
        }
        val value = values[key]
        if (value !is Set<*>) throw ClassCastException("Expected Set for $key")
        val result = LinkedHashSet<String>()
        for (entry in value) {
            if (entry !is String) throw ClassCastException("Expected String set for $key")
            result.add(entry)
        }
        return result
    }

    private inline fun <reified T> numberValue(
        key: String,
        defaultValue: T,
        read: (Any?) -> T?,
    ): T {
        val value = values[key] ?: return defaultValue
        return read(value) ?: throw ClassCastException("Expected ${T::class.simpleName} for $key")
    }

    private fun newEditor(): SharedPreferences.Editor {
        val pending = LinkedHashMap<String, Any?>()
        val removed = linkedSetOf<String>()
        var clearRequested = false
        lateinit var editor: SharedPreferences.Editor

        fun commit(): Boolean {
            if (clearRequested) values.clear()
            removed.forEach { values.remove(it) }
            val changed = (removed + pending.keys).toList()
            pending.forEach { (key, value) -> values[key] = value }
            pending.clear()
            removed.clear()
            clearRequested = false
            listeners.toList().forEach { listener ->
                changed.distinct().forEach { key -> listener.onSharedPreferenceChanged(prefs, key) }
            }
            if (commitsToFail > 0) {
                commitsToFail--
                return false
            }
            return true
        }

        editor =
            Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java),
            ) { _, method, args ->
                val arguments = args.orEmpty()
                when (method.name) {
                    "putString",
                    "putStringSet",
                    "putInt",
                    "putLong",
                    "putFloat",
                    "putBoolean",
                    -> {
                        val key = arguments[0] as String
                        removed.remove(key)
                        pending[key] = arguments[1]
                        editor
                    }

                    "remove" -> {
                        val key = arguments[0] as String
                        pending.remove(key)
                        removed.add(key)
                        editor
                    }

                    "clear" -> {
                        pending.clear()
                        removed.clear()
                        clearRequested = true
                        editor
                    }

                    "commit" -> {
                        commit()
                    }

                    "apply" -> {
                        commit()
                        null
                    }

                    "toString" -> {
                        "FakeSharedPreferences.Editor"
                    }

                    else -> {
                        error("Unexpected SharedPreferences.Editor call: ${method.name}")
                    }
                }
            } as SharedPreferences.Editor
        return editor
    }
}
