package com.cardfolio.app

/** What the entry represents. A bank card can be both a spending card and an account. */
enum class CardKind(val label: String) {
    PAYMENT("消费卡"),
    ACCOUNT("账户卡"),
    BOTH("两者都是");

    val acceptsNetwork: Boolean get() = this != ACCOUNT

    companion object {
        fun fromStorage(value: String?): CardKind = entries.firstOrNull { it.name == value } ?: PAYMENT
    }
}

/** Common networks offered as chips; any other value can still be typed in. */
val CARD_NETWORKS = listOf("银联", "Visa", "Mastercard", "JCB", "American Express", "Discover")
