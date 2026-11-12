package com.cardfolio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardDetailScreen(
    card: DisplayCard?,
    balance: CardBalance?,
    hideBalances: Boolean,
    sharedFace: Modifier = Modifier,
    onToggleBalances: () -> Unit,
    onBack: () -> Unit,
    onBind: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    var flipped by remember(card?.entry?.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("卡片详情") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回卡包") }
        }, actions = {
            if (card != null) {
                IconButton(onClick = onToggleBalances) {
                    Icon(if (hideBalances) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        if (hideBalances) "余额已隐藏" else "隐藏所有余额")
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, "更多操作")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("编辑") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-edit"),
                            onClick = { menuOpen = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text("绑定账户") },
                            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-bind"),
                            onClick = { menuOpen = false; onBind() },
                        )
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = { Text("从卡包移除") },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            modifier = Modifier.testTag("detail-menu-remove"),
                            colors = MenuDefaults.itemColors(
                                textColor = MaterialTheme.colorScheme.error,
                                leadingIconColor = MaterialTheme.colorScheme.error,
                            ),
                            onClick = { menuOpen = false; onRemove() },
                        )
                    }
                }
            }
        })
    }) { padding ->
        if (card == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("卡片暂不可用或已从卡包移除。")
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                Column(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CardFaceView(
                        card,
                        sharedFace.fillMaxWidth().testTag("detail-card-face")
                            .clickable(onClickLabel = "翻转卡片") { flipped = !flipped },
                        balance = balance,
                        highResolution = true,
                        flipped = flipped,
                        onFlipChange = { flipped = it },
                    )
                    Spacer(Modifier.height(6.dp))
                    CardIdentity(card.entry)
                    Spacer(Modifier.height(2.dp))
                    CardInfoSection(card.entry)
                }
            }
        }
    }
}

@Composable
private fun CardIdentity(entry: WalletEntry) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Badge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("基本信息", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "名称、描述与分类",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(
                Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    entry.name.ifBlank { "未命名卡片" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    entry.description.ifBlank { "暂无描述" },
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    entry.category.ifBlank { "未分类" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CardInfoSection(entry: WalletEntry) {
    val networks = networkTokens(entry.network)
    val network = entry.network?.trim()?.takeIf { it.isNotEmpty() }
    val showsNetwork = entry.cardKind.acceptsNetwork
    val showsTier = showsNetwork && CardRole.PAYMENT in entry.cardKind.roles && networks.isNotEmpty()
    val assignedTiers = if (!showsTier) emptyList() else {
        networks.mapNotNull { name ->
            entry.networkTiers[name]?.trim()?.takeIf { it.isNotEmpty() }?.let { name to it }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.CreditCard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("卡片信息", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "类型、卡组织与等级",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(
                Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                SpecRow("卡片类型", entry.cardKind.label)
                if (showsNetwork) SpecRow("卡组织", network ?: "未填写", muted = network == null)
                if (showsTier) {
                    if (assignedTiers.isEmpty()) {
                        SpecRow("卡片等级", "未设置", muted = true)
                    } else {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                "卡片等级",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                assignedTiers.forEach { (name, tier) ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (isPremiumCardTier(tier, listOf(name))) PremiumTierBadge(tier)
                                        else Text(
                                            tier,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String, muted: Boolean = false) {
    SpecRow(label) {
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun SpecRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Box(Modifier.weight(1.3f), contentAlignment = Alignment.CenterEnd) { content() }
    }
}

/** Metallic badge for the two most premium tiers of a card network. */
@Composable
private fun PremiumTierBadge(tier: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(Brush.linearGradient(listOf(Color(0xFFF7E9B5), Color(0xFFE4C25C), Color(0xFFC49A2E))))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            Icons.Default.WorkspacePremium,
            contentDescription = null,
            tint = Color(0xFF3B2A05),
            modifier = Modifier.size(14.dp),
        )
        Text(
            tier,
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF3B2A05),
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
        )
    }
}
