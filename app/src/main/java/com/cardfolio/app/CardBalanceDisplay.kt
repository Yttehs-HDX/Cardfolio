package com.cardfolio.app

/** Amount text used by the card face, keeping loading and unsupported states explicit. */
internal fun CardBalance.amountDisplay(): String = when {
    loading -> "加载余额…"
    amount != null -> amount!!.format()
    else -> unavailable ?: note ?: when {
        label?.startsWith("资产市值") == true -> "暂不支持"
        label?.startsWith("当前欠款") == true -> "暂不支持"
        else -> "余额不可用"
    }
}

/** Small caption under the amount; only meaningful when an amount is available. */
internal fun CardBalance.statusDisplay(): String? =
    if (loading || amount == null) null else label

/** Optional warning under the amount, such as an unsupported valuation. */
internal fun CardBalance.noteDisplay(): String? =
    if (loading || amount == null) null else note
