package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import com.shettydev.cardfolio.finance.Money

/**
 * User-visible text produced outside composition. Domain and ViewModel code keeps resource IDs
 * here instead of resolving strings early, so language changes and system locale fallbacks apply
 * consistently. [Raw] is reserved for user or upstream data that must not be translated.
 */
sealed interface TextRef {
    data class Resource(val id: ResourceId, val args: List<Any> = emptyList()) : TextRef

    data class Quantity(
        val id: ResourceId,
        val quantity: Int,
        val args: List<Any> = listOf(quantity),
    ) : TextRef

    data class Raw(val value: String) : TextRef

    /** An exact amount formatted with the active app locale when it is drawn. */
    data class Amount(val money: Money) : TextRef
}

@Composable
fun TextRef.text(): String = when (this) {
    is TextRef.Resource -> stringResource(id, *args.toTypedArray())
    is TextRef.Quantity -> pluralStringResource(id, quantity, *args.toTypedArray())
    is TextRef.Raw -> value
    is TextRef.Amount -> money.format()
}


@Composable
fun List<TextRef>.composedText(): String {
    val values = ArrayList<String>(size)
    for (ref in this) {
        values.add(
            when (ref) {
                is TextRef.Resource -> stringResource(ref.id, *ref.args.toTypedArray())
                is TextRef.Quantity -> pluralStringResource(ref.id, ref.quantity, *ref.args.toTypedArray())
                is TextRef.Raw -> ref.value
                is TextRef.Amount -> ref.money.format()
            }
        )
    }
    return values.joinToString(" · ")
}
