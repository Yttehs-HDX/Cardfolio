package com.shettydev.cardfolio.backup

import okio.BufferedSink
import okio.Closeable

/** Strict JSON writer. It flushes on close but leaves ownership of the sink to the caller. */
internal class PortableJsonWriter(private val sink: BufferedSink) : Closeable {
    private enum class Kind { OBJECT, ARRAY }
    private data class Frame(val kind: Kind, var count: Int = 0)

    private val frames = ArrayDeque<Frame>()

    fun beginObject(): PortableJsonWriter {
        beforeArrayValue()
        sink.writeUtf8("{")
        frames.addLast(Frame(Kind.OBJECT))
        return this
    }

    fun endObject(): PortableJsonWriter {
        val frame = frames.removeLastOrNull() ?: error("No object")
        require(frame.kind == Kind.OBJECT)
        sink.writeUtf8("}")
        return this
    }

    fun beginArray(): PortableJsonWriter {
        beforeArrayValue()
        sink.writeUtf8("[")
        frames.addLast(Frame(Kind.ARRAY))
        return this
    }

    fun endArray(): PortableJsonWriter {
        val frame = frames.removeLastOrNull() ?: error("No array")
        require(frame.kind == Kind.ARRAY)
        sink.writeUtf8("]")
        return this
    }

    fun name(value: String): PortableJsonWriter {
        val frame = frames.lastOrNull() ?: error("No object")
        require(frame.kind == Kind.OBJECT)
        if (frame.count++ > 0) sink.writeUtf8(",")
        string(value)
        sink.writeUtf8(":")
        return this
    }

    fun value(value: String): PortableJsonWriter {
        beforeValue()
        string(value)
        return this
    }

    fun value(value: Long): PortableJsonWriter {
        beforeValue()
        sink.writeUtf8(value.toString())
        return this
    }

    fun value(value: Int): PortableJsonWriter = value(value.toLong())

    fun value(value: Double): PortableJsonWriter {
        beforeValue()
        require(value.isFinite()) { "Non-finite JSON number" }
        sink.writeUtf8(value.toString())
        return this
    }

    fun value(value: Boolean): PortableJsonWriter {
        beforeValue()
        sink.writeUtf8(if (value) "true" else "false")
        return this
    }

    fun nullValue(): PortableJsonWriter {
        beforeValue()
        sink.writeUtf8("null")
        return this
    }

    fun flush() = sink.flush()

    override fun close() = flush()

    private fun beforeValue() {
        val frame = frames.lastOrNull() ?: return
        when (frame.kind) {
            Kind.ARRAY -> if (frame.count++ > 0) sink.writeUtf8(",")
            Kind.OBJECT -> Unit
        }
    }

    private fun beforeArrayValue() {
        val frame = frames.lastOrNull() ?: return
        if (frame.kind == Kind.ARRAY && frame.count++ > 0) sink.writeUtf8(",")
    }

    private fun string(value: String) {
        requireValidUnicode(value)
        sink.writeUtf8("\"")
        var segmentStart = 0
        value.forEachIndexed { index, character ->
            val escaped = when (character) {
                '"' -> "\\\""
                '\\' -> "\\\\"
                '\b' -> "\\b"
                '\u000c' -> "\\f"
                '\n' -> "\\n"
                '\r' -> "\\r"
                '\t' -> "\\t"
                else -> if (character.code < 0x20) "\\u${character.code.toString(16).padStart(4, '0')}" else null
            }
            if (escaped != null) {
                if (segmentStart < index) sink.writeUtf8(value.substring(segmentStart, index))
                sink.writeUtf8(escaped)
                segmentStart = index + 1
            }
        }
        if (segmentStart < value.length) sink.writeUtf8(value.substring(segmentStart))
        sink.writeUtf8("\"")
    }
}
