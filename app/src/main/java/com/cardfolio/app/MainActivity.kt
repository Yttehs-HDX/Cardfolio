package com.cardfolio.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.DataOutputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import android.net.Uri

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appearance by viewModel<AppearanceViewModel>().state.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val dark = when (appearance.mode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> systemDark
            }
            CardfolioTheme(
                darkTheme = dark,
                dynamicColor = appearance.dynamicColor,
                colorPreset = appearance.colorPreset,
            ) {
                Surface(Modifier.fillMaxSize()) { CardfolioRoot() }
            }
        }
    }
}

internal fun editFingerprint(card: DisplayCard): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val sink = object : OutputStream() {
        override fun write(value: Int) = Unit
        override fun write(bytes: ByteArray, offset: Int, length: Int) = Unit
    }
    DataOutputStream(DigestOutputStream(sink, digest)).use { out ->
        val buffer = ByteArray(8192)
        fun writeString(value: String) {
            out.writeInt(value.length)
            var offset = 0
            while (offset < value.length) {
                val count = minOf(buffer.size / 2, value.length - offset)
                repeat(count) { index ->
                    val character = value[offset + index].code
                    buffer[index * 2] = (character ushr 8).toByte()
                    buffer[index * 2 + 1] = character.toByte()
                }
                out.write(buffer, 0, count * 2)
                offset += count
            }
        }
        out.writeInt(3)
        listOf(card.entry.id, card.entry.faceId, card.entry.name, card.entry.description, card.entry.category,
            card.face.id, card.face.imagePath, card.face.fit).forEach(::writeString)
        out.writeInt(card.face.ratio.toBits())
        out.writeInt(card.face.corner)
        out.writeInt(card.face.zoom.toBits())
        out.writeInt(card.face.offsetX.toBits())
        out.writeInt(card.face.offsetY.toBits())
        out.writeInt(if (card.face.overlay.showAccountName) 1 else 0)
        out.writeInt(if (card.face.overlay.showAmount) 1 else 0)
        out.writeInt(card.face.overlay.accountNameX.toBits())
        out.writeInt(card.face.overlay.accountNameY.toBits())
        out.writeInt(card.face.overlay.amountX.toBits())
        out.writeInt(card.face.overlay.amountY.toBits())
        out.writeInt(card.face.overlay.textScale.toBits())
        out.writeInt(card.face.overlay.accountNameScale.toBits())
        out.writeLong(card.face.overlay.textColor ?: -1L)
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class, ExperimentalTransitionApi::class)
@Composable fun WalletScreen(vm: WalletViewModel, openProfiles: () -> Unit) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val hideBalances by vm.hideBalances.collectAsStateWithLifecycle()
    val balanceState by vm.balanceState.collectAsStateWithLifecycle()
    val balances = (balanceState as? WalletBalanceState.Ready)?.cards.orEmpty()
    val library by vm.library.collectAsStateWithLifecycle()
    val libraryReferences by vm.libraryReferences.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val facePaths = remember(cards, library) {
        (cards.map { it.face.imagePath } + library.map { it.face.imagePath })
            .filter { it.isNotBlank() }
            .distinct()
    }
    LaunchedEffect(facePaths) {
        if (facePaths.isEmpty()) return@LaunchedEffect
        // Let the visible wallet finish its own image requests first; this only prepares
        // the persistent cache for the next cold start.
        delay(1200)
        FaceThumbnails.prewarm(context.applicationContext, facePaths)
    }
    val categorySuggestions = remember(library) {
        library.map { it.entry.category.trim() }
            .filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }
    }
    val error by vm.error.collectAsStateWithLifecycle()
    val remoteRefreshing by vm.remoteRefreshing.collectAsStateWithLifecycle()
    val savingSession by vm.savingSession.collectAsStateWithLifecycle()
    val lastSaveResult by vm.lastSaveResult.collectAsStateWithLifecycle()
    var accountPage by rememberSaveable { mutableStateOf(false) }
    var settingsPage by rememberSaveable { mutableStateOf(false) }
    var orderPage by rememberSaveable { mutableStateOf(false) }
    var backupPage by rememberSaveable { mutableStateOf(false) }
    var bindingEntry by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        if (android.os.Build.VERSION.SDK_INT >= 33) activity?.setRecentsScreenshotEnabled(false)
        onDispose { if (android.os.Build.VERSION.SDK_INT >= 33) activity?.setRecentsScreenshotEnabled(true) }
    }
    SideEffect {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            if (accountPage || (!hideBalances && cards.any { it.showBalance && balances.containsKey(it.entry.id) })) activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else activity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    var editorMode by rememberSaveable { mutableIntStateOf(0) }
    var editCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var editDigest by rememberSaveable { mutableStateOf<String?>(null) }
    var editorSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var editCard by remember { mutableStateOf<DisplayCard?>(null) }
    val memoryDigest = remember(editCard) { editCard?.let(::editFingerprint) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val walletState = rememberSaveableStateHolder()
    val editorActive = editorMode != 0
    val overlayOpen = editorActive || backupPage || accountPage || settingsPage || orderPage
    val settingsActive = settingsPage && !accountPage && !backupPage && !editorActive && !orderPage
    val accountActive = accountPage && !backupPage && !editorActive
    val backupActive = backupPage && !editorActive
    val detailTransition = remember { SeekableTransitionState<String?>(selected) }
    val detailPageTransition = rememberTransition(detailTransition, label = "card page")
    LaunchedEffect(selected) {
        if (detailTransition.targetState != selected) detailTransition.animateTo(selected)
    }
    val backScope = rememberCoroutineScope()
    val detailSettled = detailTransition.currentState == selected && detailTransition.targetState == selected
    // Only scrub once the enter/shared-element transition has settled. Seeking
    // while it is running races the shared element set-up and can leave the card
    // detail page stuck; an early gesture falls back to the ordinary exit.
    PredictiveBackHandler(enabled = selected != null && !overlayOpen) { events ->
        val id = selected ?: return@PredictiveBackHandler
        if (!detailSettled) {
            events.collect { }
            selected = null
            return@PredictiveBackHandler
        }
        try {
            events.collect { detailTransition.seekTo(it.progress, targetState = null) }
            selected = null
            detailTransition.snapTo(null)
        } catch (cancellation: CancellationException) {
            backScope.launch { detailTransition.animateTo(id) }
            throw cancellation
        }
    }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<DisplayCard?>(null) }
    var showLibrary by remember { mutableStateOf(false) }
    var deleteLibraryEntry by remember { mutableStateOf<DisplayCardRow?>(null) }
    fun closeEditor() { editorMode = 0; editCardId = null; editDigest = null; editorSessionId = null; editCard = null }
    LaunchedEffect(editorSessionId, lastSaveResult) {
        val session = editorSessionId
        val result = lastSaveResult
        if (session != null && result?.sessionId == session && result.success) closeEditor()
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (overlayOpen) Modifier.inactiveLayer() else Modifier)) {
            SharedTransitionLayout {
                detailPageTransition.AnimatedContent(
                    transitionSpec = { fadeIn(tween(durationMillis = 90, delayMillis = 50)) togetherWith fadeOut(tween(70)) },
                    contentKey = { it == null }
                ) { pageId ->
                    if (pageId != null) {
                        val card = cards.firstOrNull { it.entry.id == pageId }
                        val balance = card?.let {
                            when (val state = balanceUiState(it.entry.id, it.showBalance, hideBalances, balanceState)) {
                                BalanceUiState.Hidden, BalanceUiState.Unbound -> null
                                BalanceUiState.Loading -> CardBalance("", null, false, loading = true)
                                BalanceUiState.Error -> balances[it.entry.id] ?: CardBalance("账户", null, false)
                                is BalanceUiState.Available -> state.balance
                            }
                        }
                        val sharedFace = Modifier.sharedElement(
                            rememberSharedContentState(key = "card:$pageId"), animatedVisibilityScope = this@AnimatedContent
                        )
                        CardDetailScreen(card, balance, sharedFace = sharedFace, onBack = { selected = null },
                            onBind = { if (card != null) bindingEntry = card.entry.id },
                            onEdit = { if (card != null) { editCardId = card.entry.id; editDigest = editFingerprint(card); editCard = card; editorSessionId = UUID.randomUUID().toString(); editorMode = 2 } },
                            onRemove = { if (card != null) delete = card })
                    } else {
                        walletState.SaveableStateProvider("wallet") {
                            Scaffold(topBar = {
                                WalletTopBar(
                                    title = profile?.name ?: "我的卡包",
                                    subtitle = remember(cards, balances, hideBalances) { totalCardBalance(cards, balances, hideBalances) },
                                    openProfiles = openProfiles,
                                    addCard = { editCardId = null; editDigest = null; editCard = null; editorSessionId = UUID.randomUUID().toString(); editorMode = 1 },
                                    openSettings = { settingsPage = true },
                                    onBalanceClick = { vm.setHideBalances(!hideBalances) },
                                    refreshing = remoteRefreshing,
                                    onRefresh = if (vm.isRemote) vm::refreshRemote else null,
                                    layoutAction = {
                                        if (cards.isNotEmpty()) {
                                            WalletLayoutSwitcher(
                                                layout = profile?.layout ?: "Stack",
                                                onChange = vm::setLayout,
                                                compact = true,
                                            )
                                        }
                                    },
                                )
                            }) { padding ->
                                Column(Modifier.fillMaxSize().padding(padding)) {
                                    if (cards.isEmpty()) {
                                        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                                Icon(Icons.Default.Wallet, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                                                Text("收藏你的第一张卡面", style = MaterialTheme.typography.headlineSmall)
                                                Text(
                                                    "添加图片，或直接使用预设卡面",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                FilledTonalButton(onClick = {
                                                    editCardId = null; editDigest = null; editCard = null
                                                    editorSessionId = UUID.randomUUID().toString(); editorMode = 1
                                                }) {
                                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                                                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                                    Text("添加卡片")
                                                }
                                            }
                                        }
                                    } else {
                                        val bindingCounts by vm.bindingCounts.collectAsStateWithLifecycle()
                                        val content: @Composable (DisplayCard) -> Unit = { card ->
                                            val open = { selected = card.entry.id }
                                            val sharedFace = if (LocalCardCanShare.current) {
                                                Modifier.sharedElement(rememberSharedContentState(key = "card:${card.entry.id}"), animatedVisibilityScope = this@AnimatedContent)
                                            } else Modifier
                                            CardFaceView(card, Modifier.then(sharedFace).fillMaxWidth().clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = open
                                            ).cardAccessibility(
                                                card, profile?.name ?: "我的卡包", bindingCounts?.get(card.entry.id) ?: if (bindingCounts == null) null else 0,
                                                hideBalances, open
                                            ), balance = when (val state = balanceUiState(card.entry.id, card.showBalance, hideBalances, balanceState)) {
                                                BalanceUiState.Hidden, BalanceUiState.Unbound -> null
                                                BalanceUiState.Loading -> CardBalance("", null, false, loading = true)
                                                BalanceUiState.Error -> balances[card.entry.id] ?: CardBalance("账户", null, false)
                                                is BalanceUiState.Available -> state.balance
                                            }, decorativeFace = true, onBalanceClick = { vm.setHideBalances(!hideBalances) })
                                        }
                                        when (profile?.layout ?: "Stack") {
                                            "Grid" -> Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) { WalletGrid(cards, content = content) }
                                            "Carousel" -> WalletCarousel(cards, Modifier.fillMaxWidth().weight(1f), content = content)
                                            else -> Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) { WalletStack(cards, content = content) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = settingsPage,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            PredictiveBackLayer(
                onBack = { settingsPage = false; true },
                active = settingsActive
            ) {
                WalletSettingsScreen(
                    canRetry = balanceState is WalletBalanceState.Error || balances.values.any { it.amount == null },
                    onBack = { settingsPage = false },
                    openAccounts = { accountPage = true }, openLibrary = { showLibrary = true },
                    openOrder = { orderPage = true },
                    rename = { rename = true }, openBackup = { if (vm.canSwitchProfile()) backupPage = true }, retry = vm::retryBalances,
                    openProfiles = { settingsPage = false; openProfiles() },
                )
            }
        }
        AnimatedVisibility(
            visible = accountPage,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            Box(Modifier.fillMaxSize().then(if (accountActive) Modifier else Modifier.inactiveLayer())) {
                if (vm.isRemote) com.cardfolio.app.wealthfolio.RemoteAccountsScreen(vm.profileId, back = { accountPage = false }, hideBalances = hideBalances, active = accountActive)
                else AccountScreen(onBack = { accountPage = false }, hideBalances = hideBalances, profileId = vm.profileId, active = accountActive)
            }
        }
        AnimatedVisibility(
            visible = orderPage,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            PredictiveBackLayer(onBack = { orderPage = false; true }, active = orderPage) {
                CardOrderScreen(cards, onBack = { orderPage = false }, onReorder = vm::reorder)
            }
        }
        AnimatedVisibility(
            visible = backupPage,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            val backup: com.cardfolio.app.backup.BackupViewModel = viewModel()
            val state by backup.state.collectAsStateWithLifecycle()
            PredictiveBackLayer(
                onBack = { backup.closeScreen(); backupPage = false; true },
                active = backupActive,
                predictive = !state.busy
            ) {
                com.cardfolio.app.backup.BackupScreen(state, backup::prepareExport, backup::publish, backup::openImport, restore = backup::restore, unlockImport = backup::unlockImport, handleBack = false) {
                    backup.closeScreen(); backupPage = false
                }
            }
        }
        if (editorMode != 0) {
            val current = cards.firstOrNull { it.entry.id == editCardId }
            val currentDigest = remember(current) { current?.let(::editFingerprint) }
            val validDigest = editDigest?.matches(Regex("[0-9a-f]{64}")) == true
            val invalid = editorSessionId == null || when (editorMode) {
                1 -> editCardId != null || editDigest != null || editCard != null
                2 -> editCardId == null || !validDigest || (editCard != null &&
                    (editCard?.entry?.id != editCardId || memoryDigest != editDigest))
                else -> true
            }
            val candidate = if (editorMode == 2 && editCard == null && current != null && validDigest && currentDigest == editDigest) current else null
            LaunchedEffect(editorMode, editCardId, editDigest, candidate) {
                if (editorMode == 2 && editCard == null && candidate != null) editCard = candidate
            }
            val editorCard = editCard ?: candidate
            if (invalid) {
                AlertDialog(onDismissRequest = { closeEditor() }, title = { Text("无法恢复编辑状态") },
                    text = { Text("卡片可能已更改，请重新打开后再编辑。") }, confirmButton = { TextButton(onClick = { closeEditor() }) { Text("确定") } })
            } else {
                val draftOnly = editorMode == 2 && editorCard == null
                val displayedCard = editorCard ?: if (draftOnly) DisplayCard(
                    WalletEntry(requireNotNull(editCardId), "", "", "", ""), CardFace("", "")
                ) else null
                key(editorSessionId) {
                    val previewBalance = editorCard?.let { card -> if (hideBalances || !card.showBalance) null else balances[card.entry.id] }
                    CardEditor(displayedCard, { closeEditor() }, canSave = !draftOnly, draftOnly = draftOnly,
                        previewBalance = previewBalance, balanceGloballyHidden = hideBalances,
                        categorySuggestions = categorySuggestions,
                        saving = editorSessionId != null && savingSession == editorSessionId) { name, description, category, uri, clearImage, fit, ratio, corner, crop, overlay, kind, network, networkTiers, done ->
                        if (draftOnly) { done(false); return@CardEditor }
                        val savingSessionId = editorSessionId ?: return@CardEditor
                        vm.save(savingSessionId, editorCard, name, description, category, uri, fit, ratio, corner, crop.zoom, crop.x, crop.y, overlay, kind, network, networkTiers, clearImage) { success ->
                            if (success) closeEditor()
                            done(success)
                        }
                    }
                }
            }
            error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("无法保存") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
        }
    }
    bindingEntry?.let { id ->
        val card = cards.firstOrNull { it.entry.id == id }
        if (vm.isRemote) com.cardfolio.app.wealthfolio.RemoteBindingDialog(id, vm, card?.showBalance ?: false, card?.displayCurrency) { bindingEntry = null }
        else AccountBindingDialog(id, vm, card?.showBalance ?: false, card?.displayCurrency) { bindingEntry = null }
    }
    if (showLibrary) AlertDialog(onDismissRequest = { showLibrary = false }, title = { Text("卡片素材库") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (library.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("素材库为空", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "从卡包移除的卡片会保存在这里，可随时重新加入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            library.forEach { card ->
                val inWallet = cards.any { it.entry.id == card.entry.id }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LibraryThumbnail(card.toDisplayCard())
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(card.entry.name.ifBlank { "未命名卡片" }, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(
                            if (inWallet) "已在当前卡包" else "未加入当前卡包",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(enabled = !inWallet, onClick = { vm.addFromLibrary(card.entry.id) }) { Text("加入") }
                    IconButton(onClick = { deleteLibraryEntry = card }, modifier = Modifier.semantics { contentDescription = "永久删除 ${card.entry.name}" }) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (card != library.last()) HorizontalDivider()
            }
        }
    }, confirmButton = { TextButton(onClick = { showLibrary = false }) { Text("关闭") } })
    deleteLibraryEntry?.let { card ->
        val count = libraryReferences.firstOrNull { it.entryId == card.entry.id }?.count ?: 0
        AlertDialog(onDismissRequest = { deleteLibraryEntry = null }, title = { Text("永久删除卡片？") }, text = {
            Text("${card.entry.name} 当前被 $count 个 Profile 引用。永久删除将移除所有引用和卡片绑定；账户和账本会保留。此操作无法撤销。")
        }, confirmButton = { TextButton(onClick = { vm.permanentlyDelete(card.entry.id); deleteLibraryEntry = null }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("永久删除") } }, dismissButton = { TextButton(onClick = { deleteLibraryEntry = null }) { Text("取消") } })
    }
    if (rename) { var name by remember { mutableStateOf(profile?.name.orEmpty()) }; AlertDialog(onDismissRequest = { rename = false }, title = { Text("重命名卡包") }, text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名称") }) }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name.trim()); rename = false }) { Text("保存") } }, dismissButton = { TextButton(onClick = { rename = false }) { Text("取消") } }) }
    delete?.let { card -> AlertDialog(onDismissRequest = { delete = null }, title = { Text("从当前卡包移除？") }, text = { Text("${card.entry.name} 将从此卡包移除，卡片素材和账户不会删除。") }, confirmButton = { TextButton(onClick = { vm.delete(card.entry.id); delete = null; selected = null }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("移除") } }, dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } }) }
    if (editorMode == 0) error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@Composable
private fun LibraryThumbnail(card: DisplayCard) {
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.width(64.dp).aspectRatio(1.586f).clip(shape)) {
        if (card.face.imagePath.isBlank()) {
            Box(Modifier.fillMaxSize().background(presetFaceColors(card.entry.name).container))
        } else {
            FaceImage(File(card.face.imagePath), null, card.face.fit, CropTransform(card.face.zoom, card.face.offsetX, card.face.offsetY))
        }
    }
}

@Composable fun CardFaceView(card: DisplayCard, modifier: Modifier = Modifier, balance: CardBalance? = null, decorativeFace: Boolean = false, highResolution: Boolean = false, flipped: Boolean? = null, onFlipChange: ((Boolean) -> Unit)? = null, onBalanceClick: (() -> Unit)? = null) {
    var internalFlipped by remember(card.entry.id) { mutableStateOf(false) }
    val isFlipped = flipped ?: internalFlipped
    val angle by animateFloatAsState(if (isFlipped) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "flip")
    val presetOnContainer = if (card.face.imagePath.isBlank()) presetFaceColors(card.entry.name).onContainer else MaterialTheme.colorScheme.onPrimaryContainer
    fun setFlipped(value: Boolean) { if (flipped == null) internalFlipped = value else onFlipChange?.invoke(value) }
    Surface(modifier.aspectRatio(card.face.ratio).graphicsLayer { rotationY = angle; cameraDistance = 12f * density }, shape = RoundedCornerShape(card.face.corner.dp), shadowElevation = LocalCardElevation.current, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.fillMaxSize()) {
            if (angle <= 90f) {
                Box(Modifier.fillMaxSize()) {
                    if (card.face.imagePath.isBlank()) PresetCardFace(card.entry.name, card.entry.category, Modifier.fillMaxSize(), if (decorativeFace) null else card.entry.name)
                    else FaceImage(File(card.face.imagePath), if (decorativeFace) null else card.entry.name, card.face.fit, CropTransform(card.face.zoom, card.face.offsetX, card.face.offsetY), highResolution = highResolution)
                    if (balance != null) {
                        CardInfoOverlay(
                            accountName = balance.accountName,
                            amountText = balance.amountDisplay(),
                            settings = card.face.overlay,
                            textColor = if (card.face.imagePath.isBlank()) presetOnContainer else androidx.compose.ui.graphics.Color.White,
                            shadow = card.face.imagePath.isNotBlank(),
                            modifier = Modifier.matchParentSize(),
                            onAmountClick = onBalanceClick,
                        )
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }
                        .clickable(onClickLabel = "翻回正面") { setFlipped(false) }
                ) {
                    PresetCardFace(card.entry.name, card.entry.category, Modifier.fillMaxSize())
                    Text(
                        "点击翻回",
                        modifier = Modifier.align(Alignment.BottomStart).padding(20.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = presetFaceColors(card.entry.name).onContainer.copy(alpha = 0.7f),
                    )
                }
            }

        }
    }
}

private val NetworkTiersSaver = mapSaver(
    save = { it.toMap() },
    restore = { values -> values.mapNotNull { (network, tier) -> (tier as? String)?.let { network to it } }.toMap() },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable fun CardEditor(existing: DisplayCard?, cancel: () -> Unit, canSave: Boolean = true, draftOnly: Boolean = false, previewBalance: CardBalance? = null, balanceGloballyHidden: Boolean = false, categorySuggestions: List<String> = emptyList(), saving: Boolean = false, save: (String, String, String, Uri?, Boolean, String, Float, Int, CropTransform, CardOverlaySettings, CardKind, String?, Map<String, String>, (Boolean) -> Unit) -> Unit) {
    var name by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.name.orEmpty()) }
    var description by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.description.orEmpty()) }
    var category by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.category.orEmpty()) }
    var cardKind by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.cardKind ?: CardKind.PAYMENT) }
    var network by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.network.orEmpty()) }
    var networkTiers by rememberSaveable(existing?.entry?.id, stateSaver = NetworkTiersSaver) {
        mutableStateOf(existing?.entry?.networkTiers.orEmpty())
    }
    var image by rememberSaveable(existing?.entry?.id) { mutableStateOf<Uri?>(null) }
    var clearImage by rememberSaveable(existing?.entry?.id) { mutableStateOf(false) }
    var fit by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.face?.fit ?: "Crop") }
    var ratio by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.ratio ?: 1.586f) }
    var corner by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf((existing?.face?.corner ?: 20).toFloat()) }
    var zoom by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.zoom ?: 1f) }
    var cropX by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.offsetX ?: 0f) }
    var cropY by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.offsetY ?: 0f) }
    val initialOverlay = existing?.face?.overlay ?: CardOverlaySettings()
    var showAccountName by rememberSaveable(existing?.entry?.id) { mutableStateOf(initialOverlay.showAccountName) }
    var showAmount by rememberSaveable(existing?.entry?.id) { mutableStateOf(initialOverlay.showAmount) }
    var accountNameX by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(initialOverlay.accountNameX) }
    var accountNameY by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(initialOverlay.accountNameY) }
    var amountX by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(initialOverlay.amountX) }
    var amountY by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(initialOverlay.amountY) }
    var textScale by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(initialOverlay.textScale) }
    var textColor by rememberSaveable(existing?.entry?.id) { mutableStateOf(initialOverlay.textColor) }
    var accountNameScale by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(initialOverlay.accountNameScale) }
    val overlay = CardOverlaySettings(showAccountName, showAmount, accountNameX, accountNameY, amountX, amountY, textScale, textColor, accountNameScale)
    val crop = CropTransform(zoom, cropX, cropY)
    fun updateCrop(value: CropTransform) { zoom = value.zoom; cropX = value.x; cropY = value.y }
    var localSaving by remember { mutableStateOf(false) }
    val isSaving = saving || localSaving
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val descriptionFocus = remember { FocusRequester() }
    val categoryFocus = remember { FocusRequester() }
    val categoryBringIntoView = remember { BringIntoViewRequester() }
    var categoryFocused by remember { mutableStateOf(false) }
    val categoryCandidates = remember(category, categorySuggestions) {
        val input = category.trim()
        val others = categorySuggestions.filter { it != input }
        val matches = if (input.isEmpty()) others else others.filter { it.contains(input, ignoreCase = true) }
        (if (matches.isEmpty()) others else matches).take(8)
    }
    LaunchedEffect(categoryFocused, categoryCandidates) {
        if (categoryFocused) categoryBringIntoView.bringIntoView()
    }
    val dirty = name != existing?.entry?.name.orEmpty() || description != existing?.entry?.description.orEmpty() ||
        category != existing?.entry?.category.orEmpty() || cardKind != (existing?.entry?.cardKind ?: CardKind.PAYMENT) ||
        network != existing?.entry?.network.orEmpty() || networkTiers != existing?.entry?.networkTiers.orEmpty() ||
        image != null || (clearImage && existing?.face?.imagePath?.isNotEmpty() == true) || fit != (existing?.face?.fit ?: "Crop") ||
        ratio != (existing?.face?.ratio ?: 1.586f) || corner != (existing?.face?.corner ?: 20).toFloat() ||
        zoom != (existing?.face?.zoom ?: 1f) || cropX != (existing?.face?.offsetX ?: 0f) || cropY != (existing?.face?.offsetY ?: 0f) ||
        overlay != initialOverlay
    fun requestCancel(): Boolean {
        if (isSaving) return false
        if (dirty) { confirmDiscard = true; return false }
        cancel()
        return true
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) { image = it; clearImage = false; updateCrop(CropTransform()) }
    }
    PredictiveBackLayer(onBack = { requestCancel() }, predictive = !isSaving) {
        Scaffold(topBar = { TopAppBar(title = { Text(if (existing == null) "添加卡片" else "编辑卡片") }, navigationIcon = { IconButton(onClick = { requestCancel() }, enabled = !isSaving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } }, actions = { TextButton(enabled = canSave && name.isNotBlank() && !isSaving, onClick = {
            if (isSaving) return@TextButton
            localSaving = true
            save(name.trim(), description.trim(), category.trim(), image, clearImage, fit, ratio, corner.toInt(), crop, overlay, cardKind, network.trim().takeIf { it.isNotEmpty() }, networkTiers) { localSaving = false }
        }) { Text("保存") } }) }) { padding ->
            val editorScroll = rememberScrollState()
            Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(editorScroll).imeNestedScroll().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (draftOnly) Text("卡片可能已更改或删除。请先复制草稿内容，再返回卡包；当前无法保存。")
                val model = if (clearImage) null else image ?: existing?.face?.imagePath?.takeIf { it.isNotEmpty() }?.let(::File)
                val previewOnPreset = model == null
                val previewName = previewBalance?.accountName?.takeIf { it.isNotBlank() } ?: "账户名称"
                val previewAmount = previewBalance?.amountDisplay() ?: "1,234.56"
                val previewTextColor = if (previewOnPreset) presetFaceColors(name).onContainer else androidx.compose.ui.graphics.Color.White
                Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(corner.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, contentAlignment = Alignment.Center) {
                    if (model != null) FaceImage(model, "卡面预览", fit, crop, highResolution = true) { updateCrop(it) }
                    else PresetCardFace(name, category, Modifier.fillMaxSize(), "卡面预览")
                    CardInfoOverlay(
                        accountName = previewName,
                        amountText = previewAmount,
                        settings = overlay,
                        textColor = if (previewBalance == null) previewTextColor.copy(alpha = 0.55f) else previewTextColor,
                        shadow = !previewOnPreset,
                        modifier = Modifier.matchParentSize(),
                        editable = true,
                        onSettingsChange = { updated ->
                            showAccountName = updated.showAccountName
                            showAmount = updated.showAmount
                            accountNameX = updated.accountNameX
                            accountNameY = updated.accountNameY
                            amountX = updated.amountX
                            amountY = updated.amountY
                            textScale = updated.textScale
                            textColor = updated.textColor
                            accountNameScale = updated.accountNameScale
                        },
                        testTagPrefix = "editor-card-info"
                    )
                }
                if (model == null) Text("未选择图片，将使用预设卡面", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("选择图片") }
                    OutlinedButton(
                        onClick = { image = null; clearImage = true },
                        enabled = !clearImage && (image != null || existing?.face?.imagePath?.isNotEmpty() == true),
                    ) { Text("恢复默认") }
                }
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { descriptionFocus.requestFocus() })
                )
                OutlinedTextField(
                    description, { description = it }, Modifier.fillMaxWidth(),
                    label = { Text("描述") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { categoryFocus.requestFocus() })
                )
                Column(Modifier.bringIntoViewRequester(categoryBringIntoView), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (categoryFocused && categoryCandidates.isNotEmpty()) {
                        Text("已有分类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            categoryCandidates.forEach { suggestion ->
                                SuggestionChip(
                                    onClick = {
                                        category = suggestion
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                    },
                                    label = { Text(suggestion) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        modifier = Modifier.fillMaxWidth().focusRequester(categoryFocus).onFocusChanged { state ->
                            categoryFocused = state.isFocused
                        },
                        label = { Text("分类") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        })
                    )
                }
                HorizontalDivider()
                Text("卡片类型与卡组织", style = MaterialTheme.typography.titleSmall)
                CardMetadataFields(
                    kind = cardKind,
                    network = network,
                    networkTiers = networkTiers,
                    onKindChange = { cardKind = it },
                    onNetworkChange = { network = it },
                    onNetworkTiersChange = { networkTiers = it },
                )
                if (model != null) {
                    Text("双指缩放，拖动调整位置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { updateCrop(CropTransform()) }) { Text("重置裁剪") }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("图片适配", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { fit = "Crop" }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("恢复默认") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Crop", "Fit").forEach { FilterChip(selected = fit == it, onClick = { fit = it }, label = { Text(if (it == "Crop") "裁剪填充" else "完整适配") }) } }
                }
                HorizontalDivider()
                Text("卡面账户信息", style = MaterialTheme.typography.titleSmall)
                Text("拖动预览中的名称或金额调整位置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().toggleable(value = showAccountName, role = Role.Switch, onValueChange = { showAccountName = it }), verticalAlignment = Alignment.CenterVertically) {
                    Text("显示名称", Modifier.weight(1f))
                    Switch(checked = showAccountName, onCheckedChange = null)
                }
                Row(Modifier.fillMaxWidth().toggleable(value = showAmount, role = Role.Switch, onValueChange = { showAmount = it }), verticalAlignment = Alignment.CenterVertically) {
                    Text("显示金额", Modifier.weight(1f))
                    Switch(checked = showAmount, onCheckedChange = null)
                }
                Text("快速对齐", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "底部对齐" to listOf(0f, 1f, 1f, 1f),
                        "顶部对齐" to listOf(0f, 0f, 1f, 0f),
                        "左侧堆叠" to listOf(0f, 0f, 0f, 1f),
                        "右侧堆叠" to listOf(1f, 0f, 1f, 1f),
                        "居中" to listOf(0.5f, 0.18f, 0.5f, 0.8f),
                    ).forEach { (label, points) ->
                        FilterChip(
                            selected = accountNameX == points[0] && accountNameY == points[1] && amountX == points[2] && amountY == points[3],
                            onClick = {
                                accountNameX = points[0]; accountNameY = points[1]
                                amountX = points[2]; amountY = points[3]
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        accountNameX = 0f
                        accountNameY = 0f
                        amountX = 0f
                        amountY = 1f
                    }) { Text("恢复默认位置") }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("名称大小", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { accountNameScale = 1f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("恢复默认") }
                }
                Text("${"%.0f".format(accountNameScale * 100)}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = accountNameScale, onValueChange = { accountNameScale = it.coerceIn(0.7f, 1.5f) }, valueRange = 0.7f..1.5f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("余额大小", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { textScale = 1f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("恢复默认") }
                }
                Text("${"%.0f".format(textScale * 100)}%", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = textScale, onValueChange = { textScale = it.coerceIn(0.7f, 1.5f) }, valueRange = 0.7f..1.5f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("文字颜色", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { textColor = null }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("恢复默认") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        null to "自动",
                        0xFFFFFFFFL to "白色",
                        0xFF111111L to "黑色",
                        0xFFFFD54FL to "金色",
                        0xFFFFCDD2L to "浅红",
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = textColor == value,
                            onClick = { textColor = value },
                            label = { Text(label) },
                        )
                    }
                }
                if (previewBalance == null) Text(
                    if (balanceGloballyHidden) "全局余额已隐藏，预览使用占位文本。" else "当前未绑定账户，预览使用占位文本。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("绑定账户并开启「显示卡面余额」后，账户信息才会显示在卡包中。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("卡片比例", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { ratio = 1.586f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("恢复默认") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1.586f to "标准", 1f to "方形", 1.8f to "宽版").forEach { (value, label) -> FilterChip(selected = ratio == value, onClick = { ratio = value }, label = { Text(label) }) } }
                Text("比例 ${"%.2f".format(ratio)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = ratio, onValueChange = { ratio = it.coerceIn(1f, 2f) }, valueRange = 1f..2f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("圆角 ${corner.toInt()} dp", Modifier.weight(1f))
                    TextButton(onClick = { corner = 20f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("恢复默认") }
                }
                Slider(value = corner, onValueChange = { corner = it }, valueRange = 0f..36f)
            }
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false }, title = { Text("放弃未保存的更改？") },
        text = { Text("返回将丢失当前卡面编辑内容。") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; cancel() }) { Text("放弃更改") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("继续编辑") } }
    )
}
