package com.cardfolio.app

/** What a card can be used as. A card can combine several roles. */
enum class CardRole(val label: String) {
    PAYMENT("消费卡"),
    ACCOUNT("账户卡"),
    TRANSIT("交通卡"),
}

/** The selected roles of a card, stored by enum name for backward compatibility. */
enum class CardKind(val roles: Set<CardRole>) {
    PAYMENT(setOf(CardRole.PAYMENT)),
    ACCOUNT(setOf(CardRole.ACCOUNT)),
    TRANSIT(setOf(CardRole.TRANSIT)),
    BOTH(setOf(CardRole.PAYMENT, CardRole.ACCOUNT)),
    PAYMENT_TRANSIT(setOf(CardRole.PAYMENT, CardRole.TRANSIT)),
    ACCOUNT_TRANSIT(setOf(CardRole.ACCOUNT, CardRole.TRANSIT)),
    ALL(setOf(CardRole.PAYMENT, CardRole.ACCOUNT, CardRole.TRANSIT));

    val label: String get() = CardRole.entries.filter { it in roles }.joinToString(" · ") { it.label }

    /** Every role except a pure account card carries an issuing network. */
    val acceptsNetwork: Boolean get() = roles.any { it != CardRole.ACCOUNT }

    /** Adds or removes [role], keeping at least one role selected. */
    fun toggle(role: CardRole): CardKind {
        if (role in roles && roles.size == 1) return this
        val next = roles.toMutableSet()
        if (!next.remove(role)) next.add(role)
        return of(next) ?: this
    }

    companion object {
        fun of(roles: Collection<CardRole>): CardKind? = entries.firstOrNull { it.roles == roles.toSet() }

        fun fromStorage(value: String?): CardKind = entries.firstOrNull { it.name == value } ?: PAYMENT
    }
}

/** Common networks offered as chips; any other value can still be typed in. */
val CARD_NETWORKS = listOf("银联", "Visa", "Mastercard", "JCB", "American Express", "Discover", "交通联合")

/** Product tiers published by networks that formalize them; other networks offer no tier menu. */
val CARD_NETWORK_TIERS: Map<String, List<String>> = mapOf(
    "银联" to listOf("普卡", "金卡", "白金卡", "钻石卡"),
    "Visa" to listOf("Classic", "Gold", "Platinum", "Signature", "Infinite"),
    "Mastercard" to listOf("Standard", "Gold", "Platinum", "World", "World Elite"),
    "JCB" to listOf("Classic", "Gold", "Platinum"),
    "American Express" to listOf("Green", "Gold", "Platinum", "Centurion"),
)

/** Tier choices for the selected networks, deduplicated and in network order. */
fun cardTierOptions(networks: Collection<String>): List<String> = networks
    .flatMap { network ->
        CARD_NETWORK_TIERS.entries.firstOrNull { it.key.equals(network.trim(), ignoreCase = true) }?.value.orEmpty()
    }
    .distinct()

/** Trims a tier and rejects control characters; callers drop it when the card is not a payment card. */
fun normalizeCardTier(value: String?): String? {
    val tier = value?.trim()?.take(40)?.takeIf { it.isNotEmpty() } ?: return null
    require(tier.none(Char::isISOControl)) { "卡片等级无效" }
    return tier
}
