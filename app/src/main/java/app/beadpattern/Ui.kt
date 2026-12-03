package app.beadpattern

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt

@Composable
fun BeadTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Color(0xFFD81B60)),
        content = content
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeadApp(vm: BeadViewModel = viewModel()) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val snack = remember { SnackbarHostState() }
    var menuOpen by remember { mutableStateOf(false) }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) vm.loadImage(uri) }
    val pickPalette = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) vm.importPalette(uri) }
    val savePng = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri -> if (uri != null) vm.export(uri) }

    val launchPick = {
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    LaunchedEffect(vm.message) {
        val msg = vm.message
        if (msg != null) {
            snack.showSnackbar(msg)
            vm.consumeMessage()
        }
    }

    // 下载完成后自动调起安装
    LaunchedEffect(vm.downloadedApk) {
        val apk = vm.downloadedApk
        if (apk != null && activity != null) {
            if (!Updater.install(activity, apk)) {
                vm.postMessage("请在设置里允许“安装未知应用”，返回后再点“安装”")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("拼豆图纸") },
                actions = {
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("更多") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("导入色板（CSV）") },
                                onClick = { menuOpen = false; pickPalette.launch("*/*") }
                            )
                            DropdownMenuItem(
                                text = { Text("恢复内置色板") },
                                onClick = { menuOpen = false; vm.resetPalette() }
                            )
                            DropdownMenuItem(
                                text = { Text("检查更新") },
                                onClick = { menuOpen = false; vm.checkUpdate(true) }
                            )
                            DropdownMenuItem(
                                text = { Text("当前版本 ${BuildConfig.VERSION_NAME}") },
                                enabled = false,
                                onClick = {}
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snack) }
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val controlsMax = maxHeight * 0.46f
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    PatternPane(vm, onPick = launchPick)
                }
                HorizontalDivider()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = controlsMax)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Controls(vm, onPick = launchPick, onSave = { savePng.launch("拼豆图纸.png") })
                }
            }
        }
    }

    UpdateDialog(vm, activity)
}

@Composable
private fun PatternPane(vm: BeadViewModel, onPick: () -> Unit) {
    val bmp = vm.preview
    var scale by remember(vm.source) { mutableFloatStateOf(1f) }
    var offset by remember(vm.source) { mutableStateOf(Offset.Zero) }
    val tState = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(0.5f, 10f)
        offset += pan
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFEFEFEF))
            .clipToBounds()
            .transformable(tState)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    scale = 1f
                    offset = Offset.Zero
                })
            }
    ) {
        if (bmp == null) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("选一张照片，生成拼豆图纸", fontSize = 16.sp, textAlign = TextAlign.Center)
                Text(
                    "主体清晰、背景简单的图片效果最好",
                    fontSize = 13.sp,
                    color = Color(0xFF777777),
                    textAlign = TextAlign.Center
                )
                Button(onClick = onPick) { Text("选择照片") }
            }
        } else {
            val image = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = "拼豆图纸预览",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
            vm.result?.let { r ->
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xCC000000)
                ) {
                    Text(
                        "${r.width}×${r.height} · ${r.total} 颗 · ${r.usedIndices.size} 色",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                "双指缩放 · 拖动平移 · 双击复位",
                color = Color(0xFF777777),
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)
            )
        }
    }
}

@Composable
private fun Controls(vm: BeadViewModel, onPick: () -> Unit, onSave: () -> Unit) {
    val res = vm.result

    if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onPick, modifier = Modifier.weight(1f)) {
            Text(if (vm.source == null) "选择照片" else "换一张照片")
        }
        OutlinedButton(onClick = onSave, enabled = res != null, modifier = Modifier.weight(1f)) {
            Text("保存图纸")
        }
    }

    val sizeText = if (res != null) "${vm.width} × ${res.height} 格" else "${vm.width} 格宽"
    SliderRow("尺寸  $sizeText", vm.width.toFloat(), 8f..150f) { vm.setWidth(it.roundToInt()) }

    if (vm.palette.size > 2) {
        val shown = minOf(vm.maxColors, vm.palette.size)
        SliderRow(
            "最多颜色  $shown 种（色板共 ${vm.palette.size} 色）",
            shown.toFloat(),
            2f..vm.palette.size.toFloat()
        ) { vm.setMaxColors(it.roundToInt()) }
    }

    SliderRow("对比度  %.1f".format(vm.contrast), vm.contrast, 0.5f..1.8f) { vm.setContrast(it) }
    SliderRow("饱和度  %.1f".format(vm.saturation), vm.saturation, 0f..2f) { vm.setSaturation(it) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("白色/近白当作空白（该格不放豆）", Modifier.weight(1f))
        Switch(checked = vm.whiteAsEmpty, onCheckedChange = { vm.setWhiteAsEmpty(it) })
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("红色分板线")
        listOf(0, 10, 29, 52).forEach { n ->
            FilterChip(
                selected = vm.boardSize == n,
                onClick = { vm.setBoardSize(n) },
                label = { Text(if (n == 0) "无" else "每 $n 格") }
            )
        }
    }

    if (res != null) {
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("颜色清单（点一行，在图纸上高亮该颜色）", fontSize = 13.sp, color = Color(0xFF555555))
        res.usedIndices.forEach { idx ->
            val c = res.palette[idx]
            val selected = vm.highlight == idx
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { vm.toggleHighlight(idx) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(c.argb))
                        .border(1.dp, Color(0x55000000), RoundedCornerShape(4.dp))
                )
                Spacer(Modifier.width(12.dp))
                Text("${c.code}  ${c.name}", Modifier.weight(1f))
                Text("×${res.counts[idx]}", fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Text(label, fontSize = 14.sp)
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun UpdateDialog(vm: BeadViewModel, activity: Activity?) {
    val info = vm.updateInfo ?: return
    val progress = vm.updateProgress
    val apk = vm.downloadedApk

    AlertDialog(
        onDismissRequest = { vm.dismissUpdate() },
        title = { Text("发现新版本 ${info.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    Text(info.notes.ifBlank { "（本次发布没有填写更新说明）" }, fontSize = 14.sp)
                }
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("正在下载 ${(progress * 100).roundToInt()}%", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = progress == null,
                onClick = {
                    if (apk != null) {
                        if (activity != null && !Updater.install(activity, apk)) {
                            vm.postMessage("请在设置里允许“安装未知应用”，返回后再点“安装”")
                        }
                    } else {
                        vm.downloadUpdate()
                    }
                }
            ) { Text(if (apk != null) "安装" else "下载并安装") }
        },
        dismissButton = {
            TextButton(enabled = progress == null, onClick = { vm.dismissUpdate() }) { Text("稍后") }
        }
    )
}
