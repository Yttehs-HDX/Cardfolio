package com.cardfolio.app

import com.cardfolio.app.finance.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CardBalanceDisplayTest {
    private fun balance(
        amount: Money? = null,
        loading: Boolean = false,
        label: String? = null,
        note: String? = null,
        unavailable: String? = null,
    ) = CardBalance("Account", amount, false, loading = loading, label = label, note = note, unavailable = unavailable)

    @Test fun loadingTakesPriorityOverAnyAmount() {
        val money = Money.parse("12.34", "USD")
        assertEquals("加载余额…", balance(amount = money, loading = true, label = "现金余额").amountDisplay())
        assertNull(balance(amount = money, loading = true, label = "现金余额").statusDisplay())
    }

    @Test fun availableAmountFormatsAndKeepsTheStatusCaption() {
        val money = Money.parse("1234.56", "USD")
        assertEquals(money.format(), balance(amount = money, label = "现金余额 · 缓存").amountDisplay())
        assertEquals("现金余额 · 缓存", balance(amount = money, label = "现金余额 · 缓存").statusDisplay())
        assertNull(balance(amount = money).statusDisplay())
    }

    @Test fun missingAmountUsesExplicitUnavailableThenNote() {
        assertEquals("估值不可用", balance(label = "资产市值", note = "资产市值暂不支持", unavailable = "估值不可用").amountDisplay())
        assertEquals("资产市值暂不支持", balance(label = "资产市值", note = "资产市值暂不支持").amountDisplay())
        assertNull(balance(label = "资产市值", note = "资产市值暂不支持").statusDisplay())
        assertNull(balance(label = "资产市值", note = "资产市值暂不支持").noteDisplay())
    }

    @Test fun noteRemainsVisibleBelowAnAvailableAmount() {
        val money = Money.parse("3.50", "EUR")
        val value = balance(amount = money, label = "原币现金余额 · 缓存（认证失败）", note = "资产市值暂不支持")
        assertEquals("资产市值暂不支持", value.noteDisplay())
        assertNull(balance(amount = money).noteDisplay())
    }

    @Test fun missingAmountFallsBackToTheLabelKindThenGenericText() {
        assertEquals("暂不支持", balance(label = "资产市值 · 缓存").amountDisplay())
        assertEquals("暂不支持", balance(label = "当前欠款").amountDisplay())
        assertEquals("余额不可用", balance(label = "现金余额").amountDisplay())
        assertEquals("余额不可用", balance().amountDisplay())
    }
}
