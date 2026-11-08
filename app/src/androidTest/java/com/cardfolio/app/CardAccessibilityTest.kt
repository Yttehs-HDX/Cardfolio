package com.cardfolio.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CardAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    @Test fun announcesStateAndExposesReorderWithoutDrag() {
        val card = DisplayCard(WalletEntry("id", "face", "交通卡", "", "交通"), CardFace("face", "/missing"), showBalance = true)
        val actions = mutableListOf<String>()
        var opened = false
        compose.setContent {
            var focused by remember { mutableStateOf(false) }
            val toggle = { if (focused) opened = true else focused = true }
            Box(Modifier.size(100.dp).testTag("card").clickable(onClick = toggle)
                .cardAccessibility(card, "工作", 1, true, focused, true, true, toggle,
                    { actions += "move:$it" }, { actions += "edge:$it" }))
        }
        val node = compose.onNodeWithTag("card")
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("交通卡，交通，卡包 工作，关联账户 1 个")))
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "未选中，余额已隐藏"))
        assertEquals("选中卡片", node.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        node.performClick()
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已选中，余额已隐藏"))
        assertEquals("查看卡片详情", node.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        node.performClick()
        compose.runOnIdle { org.junit.Assert.assertTrue(opened) }
        val entries = node.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { listOf("上移", "下移", "移至开头", "移至末尾").forEach { label -> entries.single { it.label == label }.action() } }
        assertEquals(listOf("move:-1", "move:1", "edge:true", "edge:false"), actions)
    }

    @Test fun boundariesAndUnknownBindingsAreRepresentedHonestly() {
        val card = DisplayCard(WalletEntry("id", "face", "测试", "", ""), CardFace("face", "/missing"))
        compose.setContent {
            Box(Modifier.size(100.dp).testTag("card").cardAccessibility(card, "个人", null, false,
                false, false, true, {}, {}, {}))
        }
        val node = compose.onNodeWithTag("card")
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("测试，未分类，卡包 个人，关联账户数量暂不可用")))
        val entries = node.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(setOf("下移", "移至末尾"), entries.map { it.label }.toSet())
    }
    @Test fun expandedCardKeepsAccessibleFlipButton() {
        val card = DisplayCard(WalletEntry("id", "face", "测试", "", ""), CardFace("face", "/missing"))
        compose.setContent {
            CardFaceView(card, Modifier.clickable {}.cardAccessibility(card, "个人", 0, true,
                false, false, false, {}, {}, {}), expanded = true, decorativeFace = true)
        }
        compose.onNodeWithText("翻转").assertHasClickAction().performClick()
        compose.onNodeWithText("点击翻回").assertIsDisplayed().assertHasClickAction()
    }

    @Test fun movingToEitherEdgeLeavesOtherProfileUnchanged() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).build()
        try {
            val dao = db.walletDao()
            dao.insertProfile(Profile("one", "One").toEntity())
            dao.insertProfile(Profile("two", "Two").toEntity())
            listOf("a", "b", "c").forEach { id ->
                dao.save(CardFace(id, "/missing").toEntity(), WalletEntry(id, id, id, "", "").toEntity(), true, "one")
                dao.putMembership(ProfileEntry("two", id, listOf("a", "b", "c").indexOf(id)))
            }
            dao.moveToEdge("one", "c", true)
            assertEquals(listOf("c", "a", "b"), dao.orderedIds("one"))
            dao.moveToEdge("one", "c", false)
            assertEquals(listOf("a", "b", "c"), dao.orderedIds("one"))
            assertEquals(listOf("a", "b", "c"), dao.orderedIds("two"))
        } finally { db.close() }
    }

}
