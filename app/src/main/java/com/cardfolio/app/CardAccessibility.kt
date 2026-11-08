package com.cardfolio.app

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected

/** Semantics for the card and its non-gesture ordering alternatives. */
internal fun Modifier.cardAccessibility(
    card: DisplayCard,
    profileName: String,
    bindingCount: Int?,
    balanceHidden: Boolean,
    focused: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    open: () -> Unit,
    move: (Int) -> Unit,
    moveToEdge: (Boolean) -> Unit,
): Modifier = semantics(mergeDescendants = true) {
    val category = card.entry.category.ifBlank { "未分类" }
    val connections = bindingCount?.let { "关联账户 $it 个" } ?: "关联账户数量暂不可用"
    contentDescription = "${card.entry.name}，$category，卡包 $profileName，$connections"
    selected = focused
    stateDescription = (if (focused) "已选中" else "未选中") + "，" +
        if (balanceHidden || !card.showBalance) "余额已隐藏" else "余额显示已开启"
    onClick(label = if (focused) "查看卡片详情" else "选中卡片") { open(); true }
    customActions = buildList {
        if (canMoveUp) {
            add(CustomAccessibilityAction("上移") { move(-1); true })
            add(CustomAccessibilityAction("移至开头") { moveToEdge(true); true })
        }
        if (canMoveDown) {
            add(CustomAccessibilityAction("下移") { move(1); true })
            add(CustomAccessibilityAction("移至末尾") { moveToEdge(false); true })
        }
    }
}
