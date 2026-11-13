package com.shettydev.cardfolio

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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import com.shettydev.cardfolio.finance.defaultCurrencyCode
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
    val cardCurrencies by vm.cardCurrencies.collectAsStateWithLifecycle()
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
    var aboutPage by rememberSaveable { mutableStateOf(false) }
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
    val overlayOpen = editorActive || backupPage || accountPage || settingsPage || orderPage || aboutPage || balanceEntry != null
    val settingsActive = settingsPage && !accountPage && !backupPage && !editorActive && !orderPage && !aboutPage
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
    var delete by remember { mutableStateOf<DisplayCard?>(null) }
    var showLibrary by remember { mutableStateOf(false) }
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
                            cardCurrency = card?.let { cardCurrencies[it.entry.id] } ?: primaryCurrency,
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
                    openBackup = { if (vm.canSwitchProfile()) backupPage = true }, retry = vm::retryBalances,
                    openAbout = { aboutPage = true },
                    primaryCurrency = primaryCurrency,
                    onPrimaryCurrency = vm::setPrimaryCurrency,
                )
            }
        }
        AnimatedVisibility(
            visible = aboutPage,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            PredictiveBackLayer(onBack = { aboutPage = false; true }, active = aboutPage) {
                AboutScreen(onBack = { aboutPage = false })
            }
        }
        AnimatedVisibility(
            visible = accountPage,
            enter = fadeIn(tween(220)) + slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 6 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { it / 6 },
        ) {
            Box(Modifier.fillMaxSize().then(if (accountActive) Modifier else Modifier.inactiveLayer())) {
                if (vm.isRemote) com.shettydev.cardfolio.wealthfolio.RemoteAccountsScreen(vm.profileId, back = { accountPage = false }, hideBalances = hideBalances, active = accountActive)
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
            val backup: com.shettydev.cardfolio.backup.BackupViewModel = viewModel()
            val state by backup.state.collectAsStateWithLifecycle()
            PredictiveBackLayer(
                onBack = { backup.closeScreen(); backupPage = false; true },
                active = backupActive,
                predictive = !state.busy
            ) {
                com.shettydev.cardfolio.backup.BackupScreen(state, backup::prepareExport, backup::publish, backup::openImport, restore = backup::restore, unlockImport = backup::unlockImport, handleBack = false) {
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
                        suggestedCurrency = editorCard?.let { cardCurrencies[it.entry.id] } ?: defaultCurrencyCode(),
                        saving = editorSessionId != null && savingSession == editorSessionId) { name, description, provider, category, uri, clearImage, fit, ratio, corner, crop, overlay, kind, network, networkTiers, supportedCurrencies, spendCurrencyAuto, displayCurrency, done ->
                        if (draftOnly) { done(false); return@CardEditor }
                        val savingSessionId = editorSessionId ?: return@CardEditor
                        vm.save(savingSessionId, editorCard, name, description, provider, category, uri, fit, ratio, corner, crop.zoom, crop.x, crop.y, overlay, kind, network, networkTiers, supportedCurrencies, spendCurrencyAuto, displayCurrency, clearImage) { success ->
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
        val suggested = cardCurrencies[id] ?: defaultCurrencyCode()
        if (vm.isRemote) com.shettydev.cardfolio.wealthfolio.RemoteBindingDialog(id, vm, card?.showBalance ?: false, card?.displayCurrency, suggested) { bindingEntry = null }
        else AccountBindingDialog(id, vm, card?.showBalance ?: false, card?.displayCurrency, suggested) { bindingEntry = null }
    }
    BindingConflictDialog(vm)
    if (showLibrary) CardLibraryDialog(
        library = library,
        walletEntryIds = cards.mapTo(mutableSetOf()) { it.entry.id },
        referenceCount = { id -> libraryReferences.firstOrNull { it.entryId == id }?.count ?: 0 },
        onAdd = { vm.addFromLibrary(it) },
        onDelete = { vm.permanentlyDelete(it) },
        onDismiss = { showLibrary = false },
    )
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
@Composable fun CardEditor(existing: DisplayCard?, cancel: () -> Unit, canSave: Boolean = true, draftOnly: Boolean = false, previewBalance: CardBalance? = null, balanceGloballyHidden: Boolean = false, providerSuggestions: List<String> = emptyList(), suggestedCurrency: String = defaultCurrencyCode(), saving: Boolean = false, save: (String, String, String, String, Uri?, Boolean, String, Float, Int, CropTransform, CardOverlaySettings, CardKind, String?, Map<String, String>, Set<String>, Boolean, String?, (Boolean) -> Unit) -> Unit) {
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
    var spendCurrencyAuto by rememberSaveable(existing?.entry?.id) {
        mutableStateOf(existing?.spendCurrencyAuto ?: true)
    }
    val initialDisplayCurrency = existing?.displayCurrency ?: suggestedCurrency
    var displayCurrency by rememberSaveable(existing?.entry?.id) {
        mutableStateOf(initialDisplayCurrency)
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
        spendCurrencyAuto != (existing?.spendCurrencyAuto ?: true) ||
        displayCurrency != initialDisplayCurrency ||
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
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(stringResource(if (existing == null) R.string.editor_add_title else R.string.editor_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = { requestCancel() }, enabled = !isSaving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                    }
                },
                actions = {
                    FilledTonalButton(
                        enabled = canSave && name.isNotBlank() && displayCurrency.isNotBlank() && !isSaving,
                        onClick = {
                            if (isSaving) return@FilledTonalButton
                            localSaving = true
                            save(name.trim(), description.trim(), provider.trim(), category, image, clearImage, fit, ratio, corner.toInt(), crop, overlay, cardKind, network.trim().takeIf { it.isNotEmpty() }, networkTiers, supportedCurrencies, spendCurrencyAuto, displayCurrency.takeIf { it.isNotBlank() }) { localSaving = false }
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.action_save))
                    }
                },
            )
        }) { padding ->
            val editorScroll = rememberScrollState()
            val numberLocale = AppLocale.currentLocale(LocalContext.current)
            val percentFormat = java.text.NumberFormat.getPercentInstance(numberLocale).apply { maximumFractionDigits = 0 }
            val ratioFormat = java.text.NumberFormat.getNumberInstance(numberLocale).apply { maximumFractionDigits = 2 }
            Column(
                Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(editorScroll).imeNestedScroll()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(30.dp),
            ) {
                if (draftOnly) {
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.error_card_changed_editor),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
                val model = if (clearImage) null else image ?: existing?.face?.imagePath?.takeIf { it.isNotEmpty() }?.let(::File)
                val previewOnPreset = model == null
                val previewName = previewBalance?.accountName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.label_account_name)
                val previewDescription = stringResource(R.string.editor_card_preview)
                val previewAmount = previewBalance?.amountDisplay() ?: java.text.NumberFormat.getNumberInstance(AppLocale.currentLocale(LocalContext.current)).apply {
                    minimumFractionDigits = 2
                    maximumFractionDigits = 2
                }.format(1234.56)
                val previewTextColor = if (previewOnPreset) presetFaceColors(name).onContainer else androidx.compose.ui.graphics.Color.White
                val markColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                Box(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    MaterialTheme.colorScheme.surfaceContainerLow,
                                )
                            )
                        )
                        .drawBehind {
                            val inset = 14.dp.toPx()
                            val arm = 16.dp.toPx()
                            val stroke = 1.5.dp.toPx()
                            fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                                drawLine(markColor, Offset(x, y), Offset(x + dx * arm, y), stroke)
                                drawLine(markColor, Offset(x, y), Offset(x, y + dy * arm), stroke)
                            }
                            corner(inset, inset, 1f, 1f)
                            corner(size.width - inset, inset, -1f, 1f)
                            corner(inset, size.height - inset, 1f, -1f)
                            corner(size.width - inset, size.height - inset, -1f, -1f)
                        }
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth().widthIn(max = 440.dp).aspectRatio(ratio)
                                .shadow(10.dp, RoundedCornerShape(corner.dp))
                                .clip(RoundedCornerShape(corner.dp))
                                .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        ) {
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
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(if (model == null) R.string.editor_preset_face else R.string.editor_image_face),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stringResource(R.string.editor_ratio_value, ratioFormat.format(ratio.toDouble())),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AssistChip(
                                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                label = { Text(stringResource(R.string.editor_choose_image)) },
                                leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                            AssistChip(
                                onClick = { image = null; clearImage = true },
                                enabled = !clearImage && (image != null || existing?.face?.imagePath?.isNotEmpty() == true),
                                label = { Text(stringResource(R.string.editor_use_preset)) },
                                leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                        }
                        if (model == null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.editor_no_image),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.editor_zoom_drag),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                EditorSection(
                    title = stringResource(R.string.editor_identity_title),
                    caption = stringResource(R.string.editor_identity_caption),
                ) {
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
                    Text(stringResource(R.string.editor_category_title), style = MaterialTheme.typography.titleSmall)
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
                }
                EditorSection(
                    title = stringResource(R.string.editor_type_section),
                    caption = stringResource(R.string.editor_type_caption),
                ) {
                CardMetadataFields(
                    kind = cardKind,
                    network = network,
                    networkTiers = networkTiers,
                    onKindChange = { cardKind = it },
                    onNetworkChange = { network = it },
                    onNetworkTiersChange = { networkTiers = it },
                )
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        EditorValueRow(
                            label = stringResource(R.string.binding_choose_currency),
                            value = displayCurrency.ifBlank { stringResource(R.string.state_not_filled) },
                            actionLabel = stringResource(R.string.action_choose),
                            onClick = { displayCurrencyDialog = true },
                            modifier = Modifier.testTag("editor-display-currency"),
                        )
                        HorizontalDivider(
                            Modifier.padding(horizontal = 14.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                        EditorValueRow(
                            label = stringResource(R.string.detail_spend_currencies),
                            value = when {
                                spendCurrencyAuto -> stringResource(R.string.spend_currency_auto, displayCurrency.ifBlank { suggestedCurrency })
                                supportedCurrencies.isEmpty() -> stringResource(R.string.state_not_filled)
                                else -> supportedCurrencies.sorted().joinToString(" · ")
                            },
                            actionLabel = stringResource(R.string.action_choose),
                            onClick = { spendCurrencyDialog = true },
                            modifier = Modifier.testTag("editor-spend-currencies"),
                        )
                    }
                }
                Text(
                    stringResource(R.string.editor_card_currency_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.editor_spend_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                }
                if (model != null) {
                    EditorSection(
                        title = stringResource(R.string.editor_image_title),
                        caption = stringResource(R.string.editor_zoom_drag),
                    ) {
                        Text(stringResource(R.string.editor_image_fit), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Crop", "Fit").forEach { option ->
                                FilterChip(
                                    selected = fit == option,
                                    onClick = { fit = option },
                                    label = { Text(stringResource(if (option == "Crop") R.string.editor_fit_crop else R.string.editor_fit_contain)) },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { updateCrop(CropTransform()) }) {
                                Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.editor_reset_crop))
                            }
                        }
                    }
                }
                EditorSection(
                    title = stringResource(R.string.editor_overlay_title),
                    caption = stringResource(R.string.editor_overlay_drag_hint),
                ) {
                    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            OverlayToggleRow(
                                label = stringResource(R.string.editor_show_name),
                                checked = showAccountName,
                                onCheckedChange = { showAccountName = it },
                            )
                            OverlayToggleRow(
                                label = stringResource(R.string.editor_show_amount),
                                checked = showAmount,
                                onCheckedChange = { showAmount = it },
                            )
                            HorizontalDivider(
                                Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            Text(stringResource(R.string.editor_quick_align), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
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
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = {
                                    accountNameX = 0f
                                    accountNameY = 0f
                                    amountX = 0f
                                    amountY = 1f
                                }) {
                                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.editor_restore_position))
                                }
                            }
                            HorizontalDivider(
                                Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            EditorSlider(
                                label = stringResource(R.string.editor_name_size),
                                valueText = percentFormat.format(accountNameScale.toDouble()),
                                value = accountNameScale,
                                range = 0.7f..1.5f,
                                onValueChange = { accountNameScale = it.coerceIn(0.7f, 1.5f) },
                                onReset = { accountNameScale = 1f },
                                resetDescription = stringResource(R.string.editor_reset_value, stringResource(R.string.editor_name_size)),
                            )
                            EditorSlider(
                                label = stringResource(R.string.editor_balance_size),
                                valueText = percentFormat.format(textScale.toDouble()),
                                value = textScale,
                                range = 0.7f..1.5f,
                                onValueChange = { textScale = it.coerceIn(0.7f, 1.5f) },
                                onReset = { textScale = 1f },
                                resetDescription = stringResource(R.string.editor_reset_value, stringResource(R.string.editor_balance_size)),
                            )
                            HorizontalDivider(
                                Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            Text(stringResource(R.string.editor_text_color), style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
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
                                        leadingIcon = {
                                            Box(
                                                Modifier.size(16.dp).clip(CircleShape)
                                                    .background(
                                                        if (value == null) {
                                                            Brush.sweepGradient(
                                                                listOf(
                                                                    MaterialTheme.colorScheme.primary,
                                                                    MaterialTheme.colorScheme.tertiary,
                                                                    MaterialTheme.colorScheme.secondary,
                                                                )
                                                            )
                                                        } else {
                                                            Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(value), androidx.compose.ui.graphics.Color(value)))
                                                        }
                                                    )
                                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                            )
                                        },
                                        label = { Text(stringResource(labelRes)) },
                                    )
                                }
                            }
                        }
                    }
                    if (previewBalance == null) {
                        Text(
                            if (balanceGloballyHidden) stringResource(R.string.editor_preview_hidden) else stringResource(R.string.editor_preview_unbound),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                EditorSection(
                    title = stringResource(R.string.editor_layout_title),
                    caption = stringResource(R.string.editor_layout_caption),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            1.586f to R.string.editor_ratio_standard,
                            1f to R.string.editor_ratio_square,
                            1.8f to R.string.editor_ratio_wide,
                        ).forEach { (value, labelRes) ->
                            FilterChip(
                                selected = ratio == value,
                                onClick = { ratio = value },
                                label = { Text(stringResource(labelRes)) },
                            )
                        }
                    }
                    EditorSlider(
                        label = stringResource(R.string.editor_aspect_ratio),
                        valueText = ratioFormat.format(ratio.toDouble()),
                        value = ratio,
                        range = 1f..2f,
                        onValueChange = { ratio = it.coerceIn(1f, 2f) },
                        onReset = { ratio = 1.586f },
                        resetDescription = stringResource(R.string.editor_reset_value, stringResource(R.string.editor_aspect_ratio)),
                    )
                    EditorSlider(
                        label = stringResource(R.string.editor_corner_title),
                        valueText = stringResource(R.string.editor_corner_value, corner.toInt()),
                        value = corner,
                        range = 0f..36f,
                        onValueChange = { corner = it },
                        onReset = { corner = 20f },
                        resetDescription = stringResource(R.string.editor_reset_value, stringResource(R.string.editor_corner_title)),
                    )
                }
                Text(
                    stringResource(R.string.editor_bind_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
        auto = spendCurrencyAuto,
        autoTarget = displayCurrency.ifBlank { suggestedCurrency },
        options = (COMMON_CURRENCY_CODES + supportedCurrencies).distinct(),
        titleRes = R.string.detail_spend_currencies,
        subtitleRes = R.string.editor_spend_dialog_hint,
        onDismiss = { spendCurrencyDialog = false },
    ) { auto, codes ->
        spendCurrencyAuto = auto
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

/**
 * Studio-style chapter heading: a slim accent bar, a title and an optional caption.
 * Chapters are separated by whitespace rather than nested cards, so the live preview
 * stays the only strong surface on the page.
 */
@Composable
private fun EditorSection(
    title: String,
    caption: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(3.dp).height(20.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        content()
    }
}

@Composable
private fun EditorValueRow(
    label: String,
    value: String,
    actionLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Default.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun OverlayToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun EditorSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    resetDescription: String,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            IconButton(onClick = onReset, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.RestartAlt,
                    contentDescription = resetDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
