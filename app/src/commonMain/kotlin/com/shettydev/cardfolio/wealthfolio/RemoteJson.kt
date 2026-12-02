package com.shettydev.cardfolio.wealthfolio

import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

internal object RemoteJson {
    val parser = Json { isLenient = false; allowSpecialFloatingPointValues = false }

    fun parse(text: String): JsonElement {
        rejectDuplicateKeys(text)
        return parser.parseToJsonElement(text)
    }

    private fun rejectDuplicateKeys(text: String) {
        data class Frame(val objectValue: Boolean, val keys: MutableSet<String> = mutableSetOf(), var expectingKey: Boolean = false)
        val stack = ArrayDeque<Frame>()
        var index = 0
        while (index < text.length) {
            when (val char = text[index]) {
                '{' -> stack.addLast(Frame(true, expectingKey = true))
                '[' -> stack.addLast(Frame(false))
                '}' , ']' -> if (stack.isNotEmpty()) stack.removeLast()
                ',' -> stack.lastOrNull()?.takeIf { it.objectValue }?.expectingKey = true
                '"' -> {
                    val start = index
                    index++
                    var escaped = false
                    while (index < text.length) {
                        val current = text[index++]
                        if (escaped) escaped = false
                        else when (current) {
                            '\\' -> escaped = true
                            '"' -> break
                        }
                    }
                    val frame = stack.lastOrNull()
                    if (frame != null && frame.objectValue && frame.expectingKey) {
                        val key = parser.decodeFromString<JsonPrimitive>(text.substring(start, index)).content
                        if (!frame.keys.add(key)) throw SerializationException("Duplicate JSON key $key")
                        frame.expectingKey = false
                    }
                    continue
                }
            }
            index++
        }
    }
}
