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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cardfolio.app.finance.defaultCurrencyCode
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
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val current = AppLanguage.current(this)
            if (LanguagePreference.read(this) != current.storageValue) LanguagePreference.write(this, current)
        }
    }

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
        listOf(card.entry.id, card.entry.faceId, card.entry.name, card.entry.description, card.entry.provider, card.entry.category,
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
    val totalBalance by vm.totalBalance.collectAsStateWithLifecycle()
    val bindingCounts by vm.bindingCounts.collectAsStateWithLifecycle()
    val cardHistory by vm.cardHistory.collectAsStateWithLifecycle()
    val savedPrimaryCurrency by vm.primaryCurrency.collectAsStateWithLifecycle()
    val primaryCurrency = savedPrimaryCurrency ?: defaultCurrencyCode()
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
    val providerSuggestions = remember(library) {
        library.map { it.entry.provider.trim() }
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
    var balanceEntry by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        if (android.os.Build.VERSION.SDK_INT >= 33) activity?.setRecentsScreenshotEnabled(false)
        onDispose { if (android.os.Build.VERSION.SDK_INT >= 33) activity?.setRecentsScreenshotEnabled(true) }
    }
    SideEffect {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            if (accountPage || balanceEntry != null || (!hideBalances && cards.any { it.showBalance && balances.containsKey(it.entry.id) })) activity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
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
    var retainedBalanceEntry by remember { mutableStateOf<String?>(null) }
    SideEffect { if (balanceEntry != null) retainedBalanceEntry = balanceEntry }
    val shownBalanceEntry = balanceEntry ?: retainedBalanceEntry
    val walletState = rememberSaveableStateHolder()
    val editorActive = editorMode != 0
    val overlayOpen = editorActive || backupPage || accountPage || settingsPage || orderPage || balanceEntry != null
    val settingsActive = settingsPage && !accountPage && !backupPage && !editorActive && !orderPage
    val accountActive = accountPage && !backupPage && !editorActive
    val balanceActive = balanceEntry != null && !editorActive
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
                            when (val state = balanceUiState(it.entry.id, it.showBalance, hideBalances, balanceState, bindingCounts?.get(it.entry.id)?.let { count -> count > 0 })) {
                                BalanceUiState.Hidden, BalanceUiState.Unbound -> null
                                BalanceUiState.Loading -> CardBalance("", null, false, loading = true)
                                BalanceUiState.Error -> balances[it.entry.id] ?: CardBalance(stringResource(R.string.wallet_account_fallback), null, false)
                                is BalanceUiState.Available -> state.balance
                            }
                        }
                        val sharedFace = Modifier.sharedElement(
                            rememberSharedContentState(key = "card:$pageId"), animatedVisibilityScope = this@AnimatedContent
                        )
                        CardDetailScreen(card, balance, sharedFace = sharedFace, onBack = { selected = null },
                            onBind = { if (card != null) bindingEntry = card.entry.id },
                            onManageBalance = { if (card != null) balanceEntry = card.entry.id },
                            onToggleTotalInclusion = { if (card != null) vm.setCardIncludedInTotal(card.entry.id, !card.includeInTotal) },
                            onEdit = { if (card != null) { editCardId = card.entry.id; editDigest = editFingerprint(card); editCard = card; editorSessionId = UUID.randomUUID().toString(); editorMode = 2 } },
                            onRemove = { if (card != null) delete = card },
                            primaryCurrency = primaryCurrency,
                            history = cardHistory.takeIf { it.entryId == card?.entry?.id } ?: CardHistoryUiState.Idle,
                            historyHidden = hideBalances,
                            onHistoryVisible = vm::requestCardHistory,
                            onHistoryRange = vm::setCardHistoryRange,
                            onHistoryRetry = vm::retryCardHistory,
                        )
                    } else {
                        walletState.SaveableStateProvider("wallet") {
                            Scaffold(topBar = {
                                WalletTopBar(
                                    title = profile?.name ?: stringResource(R.string.wallet_default_name),
                                    subtitle = totalBalance.text(),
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
                                                Text(stringResource(R.string.wallet_empty_title), style = MaterialTheme.typography.headlineSmall)
                                                Text(
                                                    stringResource(R.string.wallet_empty_body),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                FilledTonalButton(onClick = {
                                                    editCardId = null; editDigest = null; editCard = null
                                                    editorSessionId = UUID.randomUUID().toString(); editorMode = 1
                                                }) {
                                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                                                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                                    Text(stringResource(R.string.wallet_add_card))
                                                }
                                            }
                                        }
                                    } else {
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
                                                card, profile?.name ?: stringResource(R.string.wallet_default_name), bindingCounts?.get(card.entry.id) ?: if (bindingCounts == null) null else 0,
                                                hideBalances, open
                                            ), balance = when (val state = balanceUiState(card.entry.id, card.showBalance, hideBalances, balanceState, bindingCounts?.get(card.entry.id)?.let { count -> count > 0 })) {
                                                BalanceUiState.Hidden, BalanceUiState.Unbound -> null
                                                BalanceUiState.Loading -> CardBalance("", null, false, loading = true)
                                                BalanceUiState.Error -> balances[card.entry.id] ?: CardBalance(stringResource(R.string.wallet_account_fallback), null, false)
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
                    primaryCurrency = primaryCurrency,
                    onPrimaryCurrency = vm::setPrimaryCurrency,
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
            visible = balanceEntry != null,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            val entryId = shownBalanceEntry
            if (entryId != null) {
                Box(Modifier.fillMaxSize().then(if (balanceActive) Modifier else Modifier.inactiveLayer())) {
                    BalanceManagementScreen(
                        card = cards.firstOrNull { it.entry.id == entryId },
                        profileId = vm.profileId,
                        hideBalances = hideBalances,
                        onBack = { balanceEntry = null },
                        onRequestBind = { bindingEntry = it },
                        active = balanceActive,
                    )
                }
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
                AlertDialog(onDismissRequest = { closeEditor() }, title = { Text(stringResource(R.string.error_restore_editor)) },
                    text = { Text(stringResource(R.string.error_restore_editor_detail)) }, confirmButton = { TextButton(onClick = { closeEditor() }) { Text(stringResource(R.string.action_ok)) } })
            } else {
                val draftOnly = editorMode == 2 && editorCard == null
                val displayedCard = editorCard ?: if (draftOnly) DisplayCard(
                    WalletEntry(requireNotNull(editCardId), "", "", "", ""), CardFace("", "")
                ) else null
                key(editorSessionId) {
                    val previewBalance = editorCard?.let { card -> if (hideBalances || !card.showBalance) null else balances[card.entry.id] }
                    CardEditor(displayedCard, { closeEditor() }, canSave = !draftOnly, draftOnly = draftOnly,
                        previewBalance = previewBalance, balanceGloballyHidden = hideBalances,
                        providerSuggestions = providerSuggestions,
                        saving = editorSessionId != null && savingSession == editorSessionId) { name, description, provider, category, uri, clearImage, fit, ratio, corner, crop, overlay, kind, network, networkTiers, supportedCurrencies, displayCurrency, done ->
                        if (draftOnly) { done(false); return@CardEditor }
                        val savingSessionId = editorSessionId ?: return@CardEditor
                        vm.save(savingSessionId, editorCard, name, description, provider, category, uri, fit, ratio, corner, crop.zoom, crop.x, crop.y, overlay, kind, network, networkTiers, supportedCurrencies, displayCurrency, clearImage) { success ->
                            if (success) closeEditor()
                            done(success)
                        }
                    }
                }
            }
            error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text(stringResource(R.string.error_save_unavailable)) }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(R.string.action_ok)) } }) }
        }
    }
    bindingEntry?.let { id ->
        val card = cards.firstOrNull { it.entry.id == id }
        if (vm.isRemote) com.cardfolio.app.wealthfolio.RemoteBindingDialog(id, vm, card?.showBalance ?: false, card?.displayCurrency) { bindingEntry = null }
        else AccountBindingDialog(id, vm, card?.showBalance ?: false, card?.displayCurrency) { bindingEntry = null }
    }
    BindingConflictDialog(vm)
    if (showLibrary) AlertDialog(onDismissRequest = { showLibrary = false }, title = { Text(stringResource(R.string.library_title)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (library.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.library_empty), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.library_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            library.forEach { card ->
                val inWallet = cards.any { it.entry.id == card.entry.id }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CardFaceThumbnail(card.toDisplayCard())
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(card.entry.name.ifBlank { stringResource(R.string.state_unnamed_card) }, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        Text(
                            stringResource(if (inWallet) R.string.library_in_wallet else R.string.library_not_in_wallet),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(enabled = !inWallet, onClick = { vm.addFromLibrary(card.entry.id) }) { Text(stringResource(R.string.library_add)) }
                    val deleteDescription = stringResource(R.string.library_delete_description, card.entry.name)
                    IconButton(onClick = { deleteLibraryEntry = card }, modifier = Modifier.semantics { contentDescription = deleteDescription }) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (card != library.last()) HorizontalDivider()
            }
        }
    }, confirmButton = { TextButton(onClick = { showLibrary = false }) { Text(stringResource(R.string.action_close)) } })
    deleteLibraryEntry?.let { card ->
        val count = libraryReferences.firstOrNull { it.entryId == card.entry.id }?.count ?: 0
        AlertDialog(onDismissRequest = { deleteLibraryEntry = null }, title = { Text(stringResource(R.string.library_delete_title)) }, text = {
            Text(stringResource(R.string.library_delete_body, card.entry.name, pluralStringResource(R.plurals.profile_references_count, count, count)))
        }, confirmButton = { TextButton(onClick = { vm.permanentlyDelete(card.entry.id); deleteLibraryEntry = null }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.library_delete_confirm)) } }, dismissButton = { TextButton(onClick = { deleteLibraryEntry = null }) { Text(stringResource(R.string.action_cancel)) } })
    }
    if (rename) { var name by remember { mutableStateOf(profile?.name.orEmpty()) }; AlertDialog(onDismissRequest = { rename = false }, title = { Text(stringResource(R.string.profile_rename_title)) }, text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.label_name)) }) }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name.trim()); rename = false }) { Text(stringResource(R.string.action_save)) } }, dismissButton = { TextButton(onClick = { rename = false }) { Text(stringResource(R.string.action_cancel)) } }) }
    delete?.let { card -> AlertDialog(onDismissRequest = { delete = null }, title = { Text(stringResource(R.string.delete_from_profile_title)) }, text = { Text(stringResource(R.string.delete_from_profile_body, card.entry.name)) }, confirmButton = { TextButton(onClick = { vm.delete(card.entry.id); delete = null; selected = null }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.action_remove)) } }, dismissButton = { TextButton(onClick = { delete = null }) { Text(stringResource(R.string.action_cancel)) } }) }
    if (editorMode == 0) error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text(stringResource(R.string.error_operation_failed)) }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text(stringResource(R.string.action_ok)) } }) }
}

@Composable fun CardFaceView(card: DisplayCard, modifier: Modifier = Modifier, balance: CardBalance? = null, decorativeFace: Boolean = false, highResolution: Boolean = false, flipped: Boolean? = null, onFlipChange: ((Boolean) -> Unit)? = null, onBalanceClick: (() -> Unit)? = null, history: CardHistoryUiState = CardHistoryUiState.Idle, historyHidden: Boolean = false, preferredCurrency: String? = null, onHistoryRange: (HistoryRange) -> Unit = {}, onHistoryRetry: () -> Unit = {}) {
    var internalFlipped by remember(card.entry.id) { mutableStateOf(false) }
    val isFlipped = flipped ?: internalFlipped
    val angle by animateFloatAsState(if (isFlipped) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "flip")
    val presetOnContainer = if (card.face.imagePath.isBlank()) presetFaceColors(card.entry.name).onContainer else MaterialTheme.colorScheme.onPrimaryContainer
    fun setFlipped(value: Boolean) { if (flipped == null) internalFlipped = value else onFlipChange?.invoke(value) }
    Surface(modifier.aspectRatio(card.face.ratio).graphicsLayer { rotationY = angle; cameraDistance = 12f * density }, shape = RoundedCornerShape(card.face.corner.dp), shadowElevation = LocalCardElevation.current, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.fillMaxSize()) {
            if (angle <= 90f) {
                Box(Modifier.fillMaxSize()) {
                    if (card.face.imagePath.isBlank()) PresetCardFace(card.entry.name, cardCategoryLabel(card.entry.category), Modifier.fillMaxSize(), if (decorativeFace) null else card.entry.name)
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
                        .clickable(onClickLabel = stringResource(R.string.wallet_flip_back)) { setFlipped(false) }
                ) {
                    CardHistoryBack(
                        entry = card.entry,
                        state = history,
                        hidden = historyHidden,
                        preferredCurrency = preferredCurrency,
                        onRangeChange = onHistoryRange,
                        onRetry = onHistoryRetry,
                        modifier = Modifier.fillMaxSize(),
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
@Composable fun CardEditor(existing: DisplayCard?, cancel: () -> Unit, canSave: Boolean = true, draftOnly: Boolean = false, previewBalance: CardBalance? = null, balanceGloballyHidden: Boolean = false, providerSuggestions: List<String> = emptyList(), saving: Boolean = false, save: (String, String, String, String, Uri?, Boolean, String, Float, Int, CropTransform, CardOverlaySettings, CardKind, String?, Map<String, String>, Set<String>, String?, (Boolean) -> Unit) -> Unit) {
    var name by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.name.orEmpty()) }
    var description by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.description.orEmpty()) }
    var provider by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.provider.orEmpty()) }
    var category by rememberSaveable(existing?.entry?.id) { mutableStateOf(normalizeCardCategory(existing?.entry?.category)) }
    var cardKind by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.cardKind ?: CardKind.PAYMENT) }
    var network by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.network.orEmpty()) }
    var networkTiers by rememberSaveable(existing?.entry?.id, stateSaver = NetworkTiersSaver) {
        mutableStateOf(existing?.entry?.networkTiers.orEmpty())
    }
    var spendCurrencyCodes by rememberSaveable(existing?.entry?.id) {
        mutableStateOf(encodeCurrencyCodes(existing?.supportedCurrencies.orEmpty()).orEmpty())
    }
    val supportedCurrencies = remember(spendCurrencyCodes) { decodeCurrencyCodes(spendCurrencyCodes) }
    var displayCurrency by rememberSaveable(existing?.entry?.id) {
        mutableStateOf(existing?.displayCurrency.orEmpty())
    }
    var spendCurrencyDialog by remember { mutableStateOf(false) }
    var displayCurrencyDialog by remember { mutableStateOf(false) }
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
    val providerFocus = remember { FocusRequester() }
    val providerBringIntoView = remember { BringIntoViewRequester() }
    var providerFocused by remember { mutableStateOf(false) }
    val providerCandidates = remember(provider, providerSuggestions) {
        val input = provider.trim()
        val others = providerSuggestions.filter { it != input }
        val matches = if (input.isEmpty()) others else others.filter { it.contains(input, ignoreCase = true) }
        (if (matches.isEmpty()) others else matches).take(8)
    }
    LaunchedEffect(providerFocused, providerCandidates) {
        if (providerFocused) providerBringIntoView.bringIntoView()
    }
    val dirty = name != existing?.entry?.name.orEmpty() || description != existing?.entry?.description.orEmpty() ||
        provider != existing?.entry?.provider.orEmpty() ||
        category != normalizeCardCategory(existing?.entry?.category) || cardKind != (existing?.entry?.cardKind ?: CardKind.PAYMENT) ||
        network != existing?.entry?.network.orEmpty() || networkTiers != existing?.entry?.networkTiers.orEmpty() ||
        spendCurrencyCodes != encodeCurrencyCodes(existing?.supportedCurrencies.orEmpty()).orEmpty() ||
        displayCurrency != existing?.displayCurrency.orEmpty() ||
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
        Scaffold(topBar = { TopAppBar(title = { Text(stringResource(if (existing == null) R.string.editor_add_title else R.string.editor_edit_title)) }, navigationIcon = { IconButton(onClick = { requestCancel() }, enabled = !isSaving) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } }, actions = { TextButton(enabled = canSave && name.isNotBlank() && !isSaving, onClick = {
            if (isSaving) return@TextButton
            localSaving = true
            save(name.trim(), description.trim(), provider.trim(), category, image, clearImage, fit, ratio, corner.toInt(), crop, overlay, cardKind, network.trim().takeIf { it.isNotEmpty() }, networkTiers, supportedCurrencies, displayCurrency.takeIf { it.isNotBlank() }) { localSaving = false }
        }) { Text(stringResource(R.string.action_save)) } }) }) { padding ->
            val editorScroll = rememberScrollState()
            val numberLocale = AppLocale.currentLocale(LocalContext.current)
            val percentFormat = java.text.NumberFormat.getPercentInstance(numberLocale).apply { maximumFractionDigits = 0 }
            val ratioFormat = java.text.NumberFormat.getNumberInstance(numberLocale).apply { maximumFractionDigits = 2 }
            Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(editorScroll).imeNestedScroll().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (draftOnly) Text(stringResource(R.string.error_card_changed_editor))
                val model = if (clearImage) null else image ?: existing?.face?.imagePath?.takeIf { it.isNotEmpty() }?.let(::File)
                val previewOnPreset = model == null
                val previewName = previewBalance?.accountName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.label_account_name)
                val previewDescription = stringResource(R.string.editor_card_preview)
                val previewAmount = previewBalance?.amountDisplay() ?: java.text.NumberFormat.getNumberInstance(AppLocale.currentLocale(LocalContext.current)).apply {
                    minimumFractionDigits = 2
                    maximumFractionDigits = 2
                }.format(1234.56)
                val previewTextColor = if (previewOnPreset) presetFaceColors(name).onContainer else androidx.compose.ui.graphics.Color.White
                Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(corner.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, contentAlignment = Alignment.Center) {
                    if (model != null) FaceImage(model, previewDescription, fit, crop, highResolution = true) { updateCrop(it) }
                    else PresetCardFace(name, cardCategoryLabel(category), Modifier.fillMaxSize(), previewDescription)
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
                if (model == null) Text(stringResource(R.string.editor_no_image), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(stringResource(R.string.editor_choose_image)) }
                    OutlinedButton(
                        onClick = { image = null; clearImage = true },
                        enabled = !clearImage && (image != null || existing?.face?.imagePath?.isNotEmpty() == true),
                    ) { Text(stringResource(R.string.action_restore_default)) }
                }
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.label_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { descriptionFocus.requestFocus() })
                )
                OutlinedTextField(
                    description, { description = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.label_description)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { providerFocus.requestFocus() })
                )
                Column(Modifier.bringIntoViewRequester(providerBringIntoView), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (providerFocused && providerCandidates.isNotEmpty()) {
                        Text(stringResource(R.string.editor_existing_providers), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            providerCandidates.forEach { suggestion ->
                                SuggestionChip(
                                    onClick = {
                                        provider = suggestion
                                        focusManager.clearFocus()
                                        keyboard?.hide()
                                    },
                                    label = { Text(suggestion) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = provider,
                        onValueChange = { provider = it },
                        modifier = Modifier.fillMaxWidth().focusRequester(providerFocus).onFocusChanged { state ->
                            providerFocused = state.isFocused
                        },
                        label = { Text(stringResource(R.string.label_provider)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        })
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.label_type), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CARD_CATEGORIES.forEach { option ->
                            FilterChip(
                                selected = category == option,
                                onClick = { category = if (category == option) "" else option },
                                modifier = Modifier.testTag("category-chip-$option"),
                                label = { Text(cardCategoryLabel(option)) },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.editor_category_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                Text(stringResource(R.string.editor_type_section), style = MaterialTheme.typography.titleSmall)
                CardMetadataFields(
                    kind = cardKind,
                    network = network,
                    networkTiers = networkTiers,
                    onKindChange = { cardKind = it },
                    onNetworkChange = { network = it },
                    onNetworkTiersChange = { networkTiers = it },
                )
                if (CardRole.PAYMENT in cardKind.roles) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.detail_spend_currencies), style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (supportedCurrencies.isEmpty()) stringResource(R.string.state_not_filled)
                                else supportedCurrencies.sorted().joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { spendCurrencyDialog = true },
                            modifier = Modifier.testTag("editor-spend-currencies"),
                        ) { Text(stringResource(R.string.action_choose)) }
                    }
                    Text(
                        stringResource(R.string.editor_spend_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.binding_choose_currency), style = MaterialTheme.typography.titleSmall)
                        Text(
                            displayCurrency.ifBlank { stringResource(R.string.binding_follow_primary) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (displayCurrency.isNotBlank()) {
                        TextButton(onClick = { displayCurrency = "" }) { Text(stringResource(R.string.action_auto)) }
                    }
                    TextButton(
                        onClick = { displayCurrencyDialog = true },
                        modifier = Modifier.testTag("editor-display-currency"),
                    ) { Text(stringResource(R.string.action_choose)) }
                }
                if (model != null) {
                    Text(stringResource(R.string.editor_zoom_drag), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { updateCrop(CropTransform()) }) { Text(stringResource(R.string.editor_reset_crop)) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.editor_image_fit), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { fit = "Crop" }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.action_restore_default)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Crop", "Fit").forEach { FilterChip(selected = fit == it, onClick = { fit = it }, label = { Text(stringResource(if (it == "Crop") R.string.editor_fit_crop else R.string.editor_fit_contain)) }) } }
                }
                HorizontalDivider()
                Text(stringResource(R.string.editor_overlay_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.editor_overlay_drag_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().toggleable(value = showAccountName, role = Role.Switch, onValueChange = { showAccountName = it }), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_show_name), Modifier.weight(1f))
                    Switch(checked = showAccountName, onCheckedChange = null)
                }
                Row(Modifier.fillMaxWidth().toggleable(value = showAmount, role = Role.Switch, onValueChange = { showAmount = it }), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_show_amount), Modifier.weight(1f))
                    Switch(checked = showAmount, onCheckedChange = null)
                }
                Text(stringResource(R.string.editor_quick_align), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        R.string.editor_align_bottom to listOf(0f, 1f, 1f, 1f),
                        R.string.editor_align_top to listOf(0f, 0f, 1f, 0f),
                        R.string.editor_align_left to listOf(0f, 0f, 0f, 1f),
                        R.string.editor_align_right to listOf(1f, 0f, 1f, 1f),
                        R.string.editor_align_center to listOf(0.5f, 0.18f, 0.5f, 0.8f),
                    ).forEach { (labelRes, points) ->
                        FilterChip(
                            selected = accountNameX == points[0] && accountNameY == points[1] && amountX == points[2] && amountY == points[3],
                            onClick = {
                                accountNameX = points[0]; accountNameY = points[1]
                                amountX = points[2]; amountY = points[3]
                            },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        accountNameX = 0f
                        accountNameY = 0f
                        amountX = 0f
                        amountY = 1f
                    }) { Text(stringResource(R.string.editor_restore_position)) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_name_size), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { accountNameScale = 1f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.action_restore_default)) }
                }
                Text(percentFormat.format(accountNameScale.toDouble()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = accountNameScale, onValueChange = { accountNameScale = it.coerceIn(0.7f, 1.5f) }, valueRange = 0.7f..1.5f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_balance_size), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { textScale = 1f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.action_restore_default)) }
                }
                Text(percentFormat.format(textScale.toDouble()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = textScale, onValueChange = { textScale = it.coerceIn(0.7f, 1.5f) }, valueRange = 0.7f..1.5f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_text_color), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { textColor = null }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.action_restore_default)) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        null to R.string.action_auto,
                        0xFFFFFFFFL to R.string.editor_color_white,
                        0xFF111111L to R.string.editor_color_black,
                        0xFFFFD54FL to R.string.editor_color_gold,
                        0xFFFFCDD2L to R.string.editor_color_light_red,
                    ).forEach { (value, labelRes) ->
                        FilterChip(
                            selected = textColor == value,
                            onClick = { textColor = value },
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }
                if (previewBalance == null) Text(
                    if (balanceGloballyHidden) stringResource(R.string.editor_preview_hidden) else stringResource(R.string.editor_preview_unbound),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(stringResource(R.string.editor_bind_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_aspect_ratio), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { ratio = 1.586f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.action_restore_default)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1.586f to R.string.editor_ratio_standard, 1f to R.string.editor_ratio_square, 1.8f to R.string.editor_ratio_wide).forEach { (value, labelRes) -> FilterChip(selected = ratio == value, onClick = { ratio = value }, label = { Text(stringResource(labelRes)) }) } }
                Text(stringResource(R.string.editor_ratio_value, ratioFormat.format(ratio.toDouble())), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = ratio, onValueChange = { ratio = it.coerceIn(1f, 2f) }, valueRange = 1f..2f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_corner, corner.toInt()), Modifier.weight(1f))
                    TextButton(onClick = { corner = 20f }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.action_restore_default)) }
                }
                Slider(value = corner, onValueChange = { corner = it }, valueRange = 0f..36f)
            }
        }
    }
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false }, title = { Text(stringResource(R.string.editor_unsaved_title)) },
        text = { Text(stringResource(R.string.editor_unsaved_body)) },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; cancel() }) { Text(stringResource(R.string.action_discard_changes)) } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.action_continue_editing)) } }
    )
    if (spendCurrencyDialog) CurrencyMultiPickerDialog(
        selected = supportedCurrencies,
        options = (COMMON_CURRENCY_CODES + supportedCurrencies).distinct(),
        titleRes = R.string.detail_spend_currencies,
        subtitleRes = R.string.editor_spend_dialog_hint,
        onDismiss = { spendCurrencyDialog = false },
    ) { codes ->
        spendCurrencyCodes = encodeCurrencyCodes(codes).orEmpty()
        spendCurrencyDialog = false
    }
    if (displayCurrencyDialog) CurrencyPickerDialog(
        current = displayCurrency,
        titleRes = R.string.binding_choose_currency,
        onDismiss = { displayCurrencyDialog = false },
    ) { code ->
        displayCurrency = code
        displayCurrencyDialog = false
    }
}
