package com.shettydev.cardfolio.backup

internal fun requireValidUnicode(value: String): String {
    var index = 0
    while (index < value.length) {
        val character = value[index++]
        when {
            character.isHighSurrogate() -> require(index < value.length && value[index++].isLowSurrogate()) { "Invalid Unicode text" }
            character.isLowSurrogate() -> throw IllegalArgumentException("Invalid Unicode text")
        }
    }
    return value
}
