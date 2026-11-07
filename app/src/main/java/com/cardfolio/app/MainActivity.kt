package com.cardfolio.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import java.io.File
import android.net.Uri

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent {
        val context = LocalContext.current
        val dark = isSystemInDarkTheme()
        val colors = if (Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) } else { if (dark) darkColorScheme() else lightColorScheme() }
        MaterialTheme(colorScheme = colors) { Surface(Modifier.fillMaxSize()) { CardfolioRoot() } }
    } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable fun WalletScreen(vm: WalletViewModel, openProfiles: () -> Unit) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val hideBalances by vm.hideBalances.collectAsStateWithLifecycle()
    val balanceState by vm.balanceState.collectAsStateWithLifecycle()
    val balances = (balanceState as? WalletBalanceState.Ready)?.cards.orEmpty()
    val library by vm.library.collectAsStateWithLifecycle()
    val libraryReferences by vm.libraryReferences.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var accountPage by rememberSaveable { mutableStateOf(false) }
    var bindingEntry by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = LocalContext.current as? android.app.Activity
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
    if (accountPage) { if (vm.isRemote) com.cardfolio.app.wealthfolio.RemoteAccountsScreen(vm.profileId, back = { accountPage = false }, hideBalances = hideBalances) else AccountScreen(onBack = { accountPage = false }, hideBalances = hideBalances, profileId = vm.profileId); return }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editCardId by rememberSaveable { mutableStateOf<String?>(null) }
    val editCard = cards.firstOrNull { it.entry.id == editCardId }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<DisplayCard?>(null) }
    var showLibrary by remember { mutableStateOf(false) }
    var deleteLibraryEntry by remember { mutableStateOf<DisplayCardRow?>(null) }
    if (editing) {
        BackHandler { editing = false }
        if (editCardId != null && editCard == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return }
        CardEditor(editCard, { editing = false }) { name, description, category, uri, fit, ratio, corner, crop, done ->
            vm.save(editCard, name, description, category, uri, fit, ratio, corner, crop.zoom, crop.x, crop.y) { success ->
                if (success) editing = false
                done(success)
            }
        }
        error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("无法保存") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
        return
    }
    Scaffold(topBar = { TopAppBar(title = { Column { Text(profile?.name ?: "我的卡包", fontWeight = FontWeight.Bold); Text("${cards.size} 张卡片", style = MaterialTheme.typography.labelMedium) } }, actions = {
        IconButton(onClick = openProfiles) { Icon(Icons.Default.People, "切换卡包") }
        IconButton(onClick = { vm.setHideBalances(!hideBalances) }) { Icon(if (hideBalances) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (hideBalances) "余额已隐藏" else "隐藏所有余额") }
        if (balanceState is WalletBalanceState.Error || balances.values.any { it.amount == null }) IconButton(onClick = vm::retryBalances) { Icon(Icons.Default.Refresh, "重试余额查询") }
        IconButton(onClick = { accountPage = true }) { Icon(Icons.Default.AccountBalance, "账户管理") }
        IconButton(onClick = { showLibrary = true }) { Icon(Icons.Default.Collections, "卡片素材库") }
        IconButton(onClick = { rename = true }) { Icon(Icons.Default.Edit, "重命名卡包") }
        IconButton(onClick = { editCardId = null; editing = true }) { Icon(Icons.Default.Add, "添加卡片") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Stack", "Grid", "Carousel").forEachIndexed { i, value ->
                    SegmentedButton(selected = (profile?.layout ?: "Stack") == value, onClick = { vm.setLayout(value) }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(value) }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (cards.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Default.Wallet, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(16.dp)); Text("收藏你的第一张卡面", style = MaterialTheme.typography.titleLarge); Text("从相册添加图片，离线保存到设备") ; Spacer(Modifier.height(16.dp)); Button(onClick = { editCardId = null; editing = true }) { Text("添加卡片") } } }
            } else {
                val content: @Composable (DisplayCard) -> Unit = { card ->
                    Column(Modifier.animateContentSize()) {
                        CardFaceView(card, Modifier.fillMaxWidth().clickable { selected = if (selected == card.entry.id) null else card.entry.id }, selected == card.entry.id, when (val state = balanceUiState(card.entry.id, card.showBalance, hideBalances, balanceState)) { BalanceUiState.Hidden, BalanceUiState.Unbound -> null; BalanceUiState.Loading -> CardBalance("", null, false, loading = true); BalanceUiState.Error -> balances[card.entry.id] ?: CardBalance("账户", null, false); is BalanceUiState.Available -> state.balance })
                        AnimatedVisibility(selected == card.entry.id) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { vm.move(card.entry.id, -1) }) { Icon(Icons.Default.KeyboardArrowUp, "上移") }
                                IconButton(onClick = { vm.move(card.entry.id, 1) }) { Icon(Icons.Default.KeyboardArrowDown, "下移") }
                                IconButton(onClick = { bindingEntry = card.entry.id }) { Icon(Icons.Default.Link, "绑定账户") }
                                IconButton(onClick = { editCardId = card.entry.id; editing = true }) { Icon(Icons.Default.Edit, "编辑") }
                                IconButton(onClick = { delete = card }) { Icon(Icons.Default.Delete, "删除") }
                            }
                        }
                    }
                }
                when (profile?.layout ?: "Stack") {
                    "Grid" -> LazyVerticalGrid(GridCells.Adaptive(160.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(cards, key = { it.entry.id }) { card -> Box(Modifier.animateItem()) { content(card) } } }
                    "Carousel" -> { val pager = rememberPagerState(pageCount = { cards.size }); HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 24.dp), pageSpacing = 12.dp) { content(cards[it]) } }
                    else -> WalletStack(cards, selected != null, vm::reorder, content = content)
                }
            }
        }
    }
    bindingEntry?.let { id -> if (vm.isRemote) com.cardfolio.app.wealthfolio.RemoteBindingDialog(id, vm, cards.firstOrNull { it.entry.id == id }?.showBalance ?: false) { bindingEntry = null } else AccountBindingDialog(id, vm, cards.firstOrNull { it.entry.id == id }?.showBalance ?: false) { bindingEntry = null } }
    if (showLibrary) AlertDialog(onDismissRequest = { showLibrary = false }, title = { Text("卡片素材库") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (library.isEmpty()) Text("素材库为空")
            library.forEach { card ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(card.entry.name, Modifier.weight(1f))
                    TextButton(enabled = cards.none { it.entry.id == card.entry.id }, onClick = { vm.addFromLibrary(card.entry.id) }) { Text("加入") }
                    TextButton(onClick = { deleteLibraryEntry = card }) { Text("永久删除") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { showLibrary = false }) { Text("关闭") } })
    deleteLibraryEntry?.let { card ->
        val count = libraryReferences.firstOrNull { it.entryId == card.entry.id }?.count ?: 0
        AlertDialog(onDismissRequest = { deleteLibraryEntry = null }, title = { Text("永久删除卡片？") }, text = {
            Text("${card.entry.name} 当前被 $count 个 Profile 引用。永久删除将移除所有引用和卡片绑定；账户和账本会保留。此操作无法撤销。")
        }, confirmButton = { TextButton(onClick = { vm.permanentlyDelete(card.entry.id); deleteLibraryEntry = null }) { Text("永久删除") } }, dismissButton = { TextButton(onClick = { deleteLibraryEntry = null }) { Text("取消") } })
    }
    if (rename) { var name by remember { mutableStateOf(profile?.name.orEmpty()) }; AlertDialog(onDismissRequest = { rename = false }, title = { Text("重命名卡包") }, text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名称") }) }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name.trim()); rename = false }) { Text("保存") } }, dismissButton = { TextButton(onClick = { rename = false }) { Text("取消") } }) }
    delete?.let { card -> AlertDialog(onDismissRequest = { delete = null }, title = { Text("从当前卡包移除？") }, text = { Text("${card.entry.name} 将从此卡包移除，卡片素材和账户不会删除。") }, confirmButton = { TextButton(onClick = { vm.delete(card.entry.id); delete = null; selected = null }) { Text("移除") } }, dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } }) }
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@Composable fun CardFaceView(card: DisplayCard, modifier: Modifier = Modifier, expanded: Boolean = false, balance: CardBalance? = null) {
    var flipped by remember(card.entry.id) { mutableStateOf(false) }
    val angle by animateFloatAsState(if (flipped) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "flip")
    Surface(modifier.aspectRatio(card.face.ratio).graphicsLayer { rotationY = angle; cameraDistance = 12f * density }, shape = RoundedCornerShape(card.face.corner.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.primaryContainer) {
        if (angle <= 90f) {
            Box {
                FaceImage(File(card.face.imagePath), card.entry.name, card.face.fit, CropTransform(card.face.zoom, card.face.offsetX, card.face.offsetY))
                if (balance != null) BalanceOverlay(balance, Modifier.align(Alignment.TopEnd))
                if (expanded) TextButton(onClick = { flipped = true }, modifier = Modifier.align(Alignment.BottomEnd)) { Text("翻转", color = MaterialTheme.colorScheme.onPrimaryContainer) }
            }
        } else {
            Column(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }.clickable { flipped = false }.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column { Text(card.entry.name, style = MaterialTheme.typography.titleLarge); Text(card.entry.category); Text(card.entry.description) }
                Text("点击翻回", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CardEditor(existing: DisplayCard?, cancel: () -> Unit, save: (String, String, String, Uri?, String, Float, Int, CropTransform, (Boolean) -> Unit) -> Unit) {
    var name by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.name.orEmpty()) }
    var description by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.description.orEmpty()) }
    var category by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.entry?.category.orEmpty()) }
    var image by rememberSaveable(existing?.entry?.id) { mutableStateOf<Uri?>(null) }
    var fit by rememberSaveable(existing?.entry?.id) { mutableStateOf(existing?.face?.fit ?: "Crop") }
    var ratio by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.ratio ?: 1.586f) }
    var corner by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf((existing?.face?.corner ?: 20).toFloat()) }
    var zoom by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.zoom ?: 1f) }
    var cropX by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.offsetX ?: 0f) }
    var cropY by rememberSaveable(existing?.entry?.id) { mutableFloatStateOf(existing?.face?.offsetY ?: 0f) }
    val crop = CropTransform(zoom, cropX, cropY)
    fun updateCrop(value: CropTransform) { zoom = value.zoom; cropX = value.x; cropY = value.y }
    var isSaving by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) { image = it; updateCrop(CropTransform()) } }
    Scaffold(topBar = { TopAppBar(title = { Text(if (existing == null) "添加卡片" else "编辑卡片") }, navigationIcon = { IconButton(onClick = cancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } }, actions = { TextButton(enabled = name.isNotBlank() && (image != null || existing != null) && !isSaving, onClick = {
        if (isSaving) return@TextButton
        isSaving = true
        save(name.trim(), description.trim(), category.trim(), image, fit, ratio, corner.toInt(), crop) { isSaving = false }
    }) { Text("保存") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val model = image ?: existing?.face?.imagePath?.let(::File)
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(corner.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, contentAlignment = Alignment.Center) {
                if (model != null) FaceImage(model, "卡面预览", fit, crop) { updateCrop(it) } else Text("选择卡面图片")
            }
            OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("选择图片") }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true)
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("描述") })
            OutlinedTextField(category, { category = it }, Modifier.fillMaxWidth(), label = { Text("分类") }, singleLine = true)
            Text("双指缩放，拖动调整位置")
            TextButton(onClick = { updateCrop(CropTransform()) }) { Text("重置裁剪") }
            Text("图片适配")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Crop", "Fit").forEach { FilterChip(selected = fit == it, onClick = { fit = it }, label = { Text(if (it == "Crop") "裁剪填充" else "完整适配") }) } }
            Text("卡片比例")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1.586f to "标准", 1f to "方形", 1.8f to "宽版").forEach { (value, label) -> FilterChip(selected = ratio == value, onClick = { ratio = value }, label = { Text(label) }) } }
            Text("圆角 ${corner.toInt()} dp")
            Slider(value = corner, onValueChange = { corner = it }, valueRange = 0f..36f)
        }
    }
}
