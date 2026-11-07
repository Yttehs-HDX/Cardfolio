package com.cardfolio.app

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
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
        MaterialTheme(colorScheme = colors) { Surface(Modifier.fillMaxSize()) { WalletScreen() } }
    } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable fun WalletScreen(vm: WalletViewModel = viewModel()) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var editCard by remember { mutableStateOf<DisplayCard?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<DisplayCard?>(null) }
    if (editing) {
        CardEditor(editCard, { editing = false }) { name, description, category, uri, fit, ratio, corner ->
            vm.save(editCard, name, description, category, uri, fit, ratio, corner) { editing = false }
        }
        error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("无法保存") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
        return
    }
    Scaffold(topBar = { TopAppBar(title = { Column { Text(profile?.name ?: "我的卡包", fontWeight = FontWeight.Bold); Text("${cards.size} 张卡片", style = MaterialTheme.typography.labelMedium) } }, actions = {
        IconButton(onClick = { rename = true }) { Icon(Icons.Default.Edit, "重命名卡包") }
        IconButton(onClick = { editCard = null; editing = true }) { Icon(Icons.Default.Add, "添加卡片") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Stack", "Grid", "Carousel").forEachIndexed { i, value ->
                    SegmentedButton(selected = (profile?.layout ?: "Stack") == value, onClick = { vm.setLayout(value) }, shape = SegmentedButtonDefaults.itemShape(i, 3)) { Text(value) }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (cards.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Default.Wallet, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(16.dp)); Text("收藏你的第一张卡面", style = MaterialTheme.typography.titleLarge); Text("从相册添加图片，离线保存到设备") ; Spacer(Modifier.height(16.dp)); Button(onClick = { editCard = null; editing = true }) { Text("添加卡片") } } }
            } else {
                val content: @Composable (DisplayCard) -> Unit = { card ->
                    var drag by remember(card.entry.id) { mutableFloatStateOf(0f) }
                    Column(Modifier.animateContentSize().pointerInput(card.entry.id, cards.map { it.entry.id }) {
                        detectDragGesturesAfterLongPress(onDragEnd = { drag = 0f }, onDragCancel = { drag = 0f }) { change, amount ->
                            change.consume(); drag += amount.y
                            if (drag > 90f) { vm.move(card.entry.id, 1); drag = 0f }
                            if (drag < -90f) { vm.move(card.entry.id, -1); drag = 0f }
                        }
                    }) {
                        CardFaceView(card, Modifier.fillMaxWidth().clickable { selected = if (selected == card.entry.id) null else card.entry.id }, selected == card.entry.id)
                        AnimatedVisibility(selected == card.entry.id) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { vm.move(card.entry.id, -1) }) { Icon(Icons.Default.KeyboardArrowUp, "上移") }
                                IconButton(onClick = { vm.move(card.entry.id, 1) }) { Icon(Icons.Default.KeyboardArrowDown, "下移") }
                                IconButton(onClick = { editCard = card; editing = true }) { Icon(Icons.Default.Edit, "编辑") }
                                IconButton(onClick = { delete = card }) { Icon(Icons.Default.Delete, "删除") }
                            }
                        }
                    }
                }
                when (profile?.layout ?: "Stack") {
                    "Grid" -> LazyVerticalGrid(GridCells.Adaptive(160.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(cards, key = { it.entry.id }) { card -> Box(Modifier.animateItem()) { content(card) } } }
                    "Carousel" -> { val pager = rememberPagerState(pageCount = { cards.size }); HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 24.dp), pageSpacing = 12.dp) { content(cards[it]) } }
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(if (selected == null) (-56).dp else 12.dp), contentPadding = PaddingValues(bottom = 24.dp)) { items(cards, key = { it.entry.id }) { card -> Box(Modifier.animateItem()) { content(card) } } }
                }
            }
        }
    }
    if (rename) { var name by remember { mutableStateOf(profile?.name.orEmpty()) }; AlertDialog(onDismissRequest = { rename = false }, title = { Text("重命名卡包") }, text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名称") }) }, confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.rename(name.trim()); rename = false }) { Text("保存") } }, dismissButton = { TextButton(onClick = { rename = false }) { Text("取消") } }) }
    delete?.let { card -> AlertDialog(onDismissRequest = { delete = null }, title = { Text("删除卡片？") }, text = { Text(card.entry.name) }, confirmButton = { TextButton(onClick = { vm.delete(card.entry.id); delete = null; selected = null }) { Text("删除") } }, dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } }) }
    error?.let { AlertDialog(onDismissRequest = vm::clearError, title = { Text("操作失败") }, text = { Text(it) }, confirmButton = { TextButton(onClick = vm::clearError) { Text("确定") } }) }
}

@Composable fun CardFaceView(card: DisplayCard, modifier: Modifier = Modifier, expanded: Boolean = false) {
    var flipped by remember(card.entry.id) { mutableStateOf(false) }
    val angle by animateFloatAsState(if (flipped) 180f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "flip")
    Surface(modifier.aspectRatio(card.face.ratio).graphicsLayer { rotationY = angle; cameraDistance = 12f * density }, shape = RoundedCornerShape(card.face.corner.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.primaryContainer) {
        if (angle <= 90f) {
            Box {
                AsyncImage(model = File(card.face.imagePath), contentDescription = card.entry.name, contentScale = if (card.face.fit == "Fit") ContentScale.Fit else ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
@Composable fun CardEditor(existing: DisplayCard?, cancel: () -> Unit, save: (String, String, String, Uri?, String, Float, Int) -> Unit) {
    var name by remember { mutableStateOf(existing?.entry?.name.orEmpty()) }
    var description by remember { mutableStateOf(existing?.entry?.description.orEmpty()) }
    var category by remember { mutableStateOf(existing?.entry?.category.orEmpty()) }
    var image by remember { mutableStateOf<Uri?>(null) }
    var fit by remember { mutableStateOf(existing?.face?.fit ?: "Crop") }
    var ratio by remember { mutableFloatStateOf(existing?.face?.ratio ?: 1.586f) }
    var corner by remember { mutableFloatStateOf((existing?.face?.corner ?: 20).toFloat()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { image = it }
    Scaffold(topBar = { TopAppBar(title = { Text(if (existing == null) "添加卡片" else "编辑卡片") }, navigationIcon = { IconButton(onClick = cancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } }, actions = { TextButton(enabled = name.isNotBlank() && (image != null || existing != null), onClick = { save(name.trim(), description.trim(), category.trim(), image, fit, ratio, corner.toInt()) }) { Text("保存") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val model = image ?: existing?.face?.imagePath?.let(::File)
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(corner.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, contentAlignment = Alignment.Center) {
                if (model != null) AsyncImage(model = model, contentDescription = "卡面预览", modifier = Modifier.fillMaxSize(), contentScale = if (fit == "Fit") ContentScale.Fit else ContentScale.Crop) else Text("选择卡面图片")
            }
            OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("选择图片") }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true)
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("描述") })
            OutlinedTextField(category, { category = it }, Modifier.fillMaxWidth(), label = { Text("分类") }, singleLine = true)
            Text("图片适配")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Crop", "Fit").forEach { FilterChip(selected = fit == it, onClick = { fit = it }, label = { Text(if (it == "Crop") "裁剪填充" else "完整适配") }) } }
            Text("卡片比例")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1.586f to "标准", 1f to "方形", 1.8f to "宽版").forEach { (value, label) -> FilterChip(selected = ratio == value, onClick = { ratio = value }, label = { Text(label) }) } }
            Text("圆角 ${corner.toInt()} dp")
            Slider(value = corner, onValueChange = { corner = it }, valueRange = 0f..36f)
        }
    }
}
