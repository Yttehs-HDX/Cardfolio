package com.shettydev.cardfolio.backup

import okio.BufferedSource
import okio.Closeable

internal enum class PortableJsonToken {
    NONE,
    BEGIN_OBJECT,
    END_OBJECT,
    BEGIN_ARRAY,
    END_ARRAY,
    STRING,
    NUMBER,
    BOOLEAN,
    NULL,
    END_DOCUMENT,
}

/** Strict UTF-8 JSON parser used at archive and journal boundaries. */
internal class PortableJsonReader(
    private val source: BufferedSource,
    private val maxStringCharacters: Int = Int.MAX_VALUE,
) : Closeable {
    private enum class ContainerKind { OBJECT, ARRAY }
    private enum class ContainerState { FIRST_OR_END, EXPECT_VALUE, AFTER_VALUE }

    private data class Container(var kind: ContainerKind, var state: ContainerState)
    private val containers = ArrayDeque<Container>()

    init {
        require(maxStringCharacters > 0)
    }

    fun peek(): PortableJsonToken {
        val value = peekRaw()
        return when {
            value < 0 -> PortableJsonToken.END_DOCUMENT
            value == '{'.code -> PortableJsonToken.BEGIN_OBJECT
            value == '}'.code -> PortableJsonToken.END_OBJECT
            value == '['.code -> PortableJsonToken.BEGIN_ARRAY
            value == ']'.code -> PortableJsonToken.END_ARRAY
            value == '"'.code -> PortableJsonToken.STRING
            value == '-'.code || value in '0'.code..'9'.code -> PortableJsonToken.NUMBER
            value == 't'.code || value == 'f'.code -> PortableJsonToken.BOOLEAN
            value == 'n'.code -> PortableJsonToken.NULL
            else -> invalid("Invalid JSON token")
        }
    }

    /** Next non-whitespace byte, or -1 at end of input. Separators survive this probe. */
    private fun peekRaw(): Int {
        skipWhitespace()
        if (source.exhausted()) return -1
        return source.buffer[0].toInt() and 0xff
    }

    fun beginObject() {
        beforeValue()
        require(peek() == PortableJsonToken.BEGIN_OBJECT) { "Expected object" }
        source.readByte()
        containers.addLast(Container(ContainerKind.OBJECT, ContainerState.FIRST_OR_END))
    }

    fun endObject() {
        val container = containers.removeLastOrNull() ?: invalid("Unexpected object end")
        require(container.kind == ContainerKind.OBJECT) { "Expected object" }
        require(container.state != ContainerState.EXPECT_VALUE) { "Missing object value" }
        require(peek() == PortableJsonToken.END_OBJECT) { "Expected object end" }
        source.readByte()
    }

    fun beginArray() {
        beforeValue()
        require(peek() == PortableJsonToken.BEGIN_ARRAY) { "Expected array" }
        source.readByte()
        containers.addLast(Container(ContainerKind.ARRAY, ContainerState.FIRST_OR_END))
    }

    fun endArray() {
        val container = containers.removeLastOrNull() ?: invalid("Unexpected array end")
        require(container.kind == ContainerKind.ARRAY) { "Expected array" }
        require(container.state != ContainerState.EXPECT_VALUE) { "Missing array value" }
        require(peek() == PortableJsonToken.END_ARRAY) { "Expected array end" }
        source.readByte()
    }

    fun hasNext(): Boolean {
        val container = containers.lastOrNull() ?: invalid("No JSON container")
        val end = when (container.kind) {
            ContainerKind.OBJECT -> PortableJsonToken.END_OBJECT
            ContainerKind.ARRAY -> PortableJsonToken.END_ARRAY
        }
        // A value was just read: the separator belongs to the next element. hasNext() is the
        // one place every loop calls before nextName()/nextLong(), so consume it here and mark
        // the container ready for the next element.
        if (container.state == ContainerState.AFTER_VALUE) {
            val closing = if (end == PortableJsonToken.END_OBJECT) '}'.code else ']'.code
            val value = peekRaw()
            if (value == closing) return false
            require(value == ','.code) { "Missing separator" }
            source.readByte()
            require(peekRaw() != closing) { "Trailing comma" }
            container.state = ContainerState.FIRST_OR_END
        }
        return peek() != end
    }

    fun nextName(): String {
        val container = containers.lastOrNull() ?: invalid("No JSON object")
        require(container.kind == ContainerKind.OBJECT) { "Expected object name" }
        when (container.state) {
            ContainerState.FIRST_OR_END -> Unit
            // hasNext() consumes separators; a direct nextName() after a value would mean the
            // caller skipped it, which the strict parser rejects.
            ContainerState.AFTER_VALUE -> invalid("Missing object separator")
            ContainerState.EXPECT_VALUE -> invalid("Missing object value")
        }
        val name = readString()
        skipWhitespace()
        consume(':')
        container.state = ContainerState.EXPECT_VALUE
        return name
    }

    fun nextString(): String {
        beforeValue()
        return readString()
    }

    fun nextLong(): Long {
        beforeValue()
        val token = readNumber()
        return token.toLongOrNull() ?: invalid("Integer is out of range")
    }

    fun nextDouble(): Double {
        beforeValue()
        val token = readNumber()
        return token.toDoubleOrNull()?.also { require(it.isFinite()) { "Non-finite number" } }
            ?: invalid("Invalid number")
    }

    fun nextBoolean(): Boolean {
        beforeValue()
        return when (peek()) {
            PortableJsonToken.BOOLEAN -> readBoolean()
            else -> invalid("Expected boolean")
        }
    }

    fun nextNull() {
        beforeValue()
        require(peek() == PortableJsonToken.NULL) { "Expected null" }
        readLiteral("null")
    }

    fun requireEndDocument() {
        skipWhitespace()
        require(source.exhausted() && containers.isEmpty()) { "Unexpected trailing JSON" }
    }

    override fun close() = source.close()

    /** Malformed JSON is invalid input, not a broken invariant. */
    private fun invalid(message: String): Nothing = throw IllegalArgumentException(message)

    private fun beforeValue() {
        val container = containers.lastOrNull() ?: return
        when (container.kind) {
            ContainerKind.OBJECT -> {
                require(container.state == ContainerState.EXPECT_VALUE) { "Expected object name" }
                container.state = ContainerState.AFTER_VALUE
            }
            ContainerKind.ARRAY -> when (container.state) {
                ContainerState.FIRST_OR_END -> container.state = ContainerState.AFTER_VALUE
                ContainerState.AFTER_VALUE -> invalid("Missing array separator")
                ContainerState.EXPECT_VALUE -> invalid("Missing array value")
            }
        }
    }

    private fun readString(): String {
        require(peek() == PortableJsonToken.STRING) { "Expected string" }
        source.readByte()
        val result = StringBuilder()
        while (true) {
            // Okio also returns U+FFFD for malformed bytes. Only accept its literal encoding.
            val literalReplacement = source.request(1) && source.buffer[0] == 0xef.toByte() &&
                source.request(3) && source.buffer[1] == 0xbf.toByte() && source.buffer[2] == 0xbd.toByte()
            val codePoint = source.readUtf8CodePoint()
            require(codePoint != 0xfffd || literalReplacement) { "Invalid UTF-8 in JSON string" }
            when (codePoint) {
                '"'.code -> return requireValidUnicode(result.toString())
                '\\'.code -> when (val escape = source.readUtf8CodePoint()) {
                    '"'.code, '\\'.code, '/'.code -> result.append(escape.toChar())
                    'b'.code -> result.append('\b')
                    'f'.code -> result.append('\u000c')
                    'n'.code -> result.append('\n')
                    'r'.code -> result.append('\r')
                    't'.code -> result.append('\t')
                    'u'.code -> {
                        val first = readHexQuad()
                        when {
                            first in 0xd800..0xdbff -> {
                                source.readUtf8CodePoint().also { require(it == '\\'.code) { "Invalid Unicode escape" } }
                                source.readUtf8CodePoint().also { require(it == 'u'.code) { "Invalid Unicode escape" } }
                                val second = readHexQuad()
                                require(second in 0xdc00..0xdfff) { "Invalid Unicode surrogate pair" }
                                appendCodePoint(result, 0x10000 + ((first - 0xd800) shl 10) + second - 0xdc00)
                            }
                            first in 0xdc00..0xdfff -> invalid("Unpaired Unicode surrogate")
                            else -> appendCodePoint(result, first)
                        }
                    }
                    else -> invalid("Invalid JSON escape")
                }
                else -> {
                    require(codePoint >= 0x20 && codePoint !in 0xd800..0xdfff) { "Invalid JSON string" }
                    appendCodePoint(result, codePoint)
                }
            }
            require(result.length <= maxStringCharacters) { "JSON string is too large" }
        }
    }

    private fun readHexQuad(): Int {
        var value = 0
        repeat(4) {
            val digit = source.readUtf8CodePoint()
            val nibble = when {
                digit in '0'.code..'9'.code -> digit - '0'.code
                digit in 'a'.code..'f'.code -> digit - 'a'.code + 10
                digit in 'A'.code..'F'.code -> digit - 'A'.code + 10
                else -> invalid("Invalid Unicode escape")
            }
            value = (value shl 4) or nibble
        }
        return value
    }

    private fun readBoolean(): Boolean {
        val codePoint = source.readUtf8CodePoint()
        return if (codePoint == 't'.code) {
            readLiteral("rue")
            true
        } else {
            require(codePoint == 'f'.code) { "Expected boolean" }
            readLiteral("alse")
            false
        }
    }

    private fun readNumber(): String {
        require(peek() == PortableJsonToken.NUMBER) { "Expected number" }
        val token = StringBuilder()
        while (!source.exhausted()) {
            val codePoint = source.buffer[0].toInt() and 0xff
            if (codePoint.toChar().isWhitespace() || codePoint.toChar() in ",]}:") break
            token.append(source.readUtf8CodePoint().toChar())
            require(token.length <= 128) { "JSON number is too large" }
        }
        return token.toString().also { require(it.matches(INTEGER_OR_REAL)) { "Invalid JSON number" } }
    }

    private fun readLiteral(literal: String) {
        literal.forEach { expected -> require(source.readUtf8CodePoint() == expected.code) { "Invalid JSON literal" } }
    }

    private fun skipWhitespace() {
        while (!source.exhausted()) {
            val value = source.buffer[0].toInt() and 0xff
            if (value !in JSON_WHITESPACE) return
            source.readByte()
        }
    }

    private fun consume(expected: Char) {
        skipWhitespace()
        require(source.readUtf8CodePoint() == expected.code) { "Invalid JSON structure" }
    }

    private fun appendCodePoint(target: StringBuilder, codePoint: Int) {
        if (codePoint <= 0xffff) {
            target.append(codePoint.toChar())
        } else {
            val value = codePoint - 0x10000
            target.append((0xd800 + (value shr 10)).toChar())
            target.append((0xdc00 + (value and 0x3ff)).toChar())
        }
    }

    private companion object {
        val INTEGER_OR_REAL = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
        val JSON_WHITESPACE = setOf(0x20, 0x09, 0x0a, 0x0d)
    }
}
