package app.beadpattern

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

class BeadViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Application get() = getApplication()

    // ---- 图纸状态 ----
    var source by mutableStateOf<Bitmap?>(null); private set
    var palette by mutableStateOf(PaletteStore.load(app)); private set
    var result by mutableStateOf<PatternResult?>(null); private set
    var preview by mutableStateOf<Bitmap?>(null); private set
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null); private set

    var width by mutableIntStateOf(48); private set
    var maxColors by mutableIntStateOf(24); private set
    var contrast by mutableFloatStateOf(1.0f); private set
    var saturation by mutableFloatStateOf(1.0f); private set
    var whiteAsEmpty by mutableStateOf(false); private set
    var boardSize by mutableIntStateOf(29); private set
    var highlight by mutableIntStateOf(-1); private set

    // ---- 更新状态 ----
    var updateInfo by mutableStateOf<UpdateInfo?>(null); private set
    var updateProgress by mutableStateOf<Float?>(null); private set
    var downloadedApk by mutableStateOf<File?>(null); private set

    private var job: Job? = null
    private var pendingRegen = false

    init {
        Updater.cleanup(app)
        checkUpdate(manual = false)
    }

    // ---- 参数 ----
    fun setWidth(v: Int) { width = v; schedule(true) }
    fun setMaxColors(v: Int) { maxColors = v; schedule(true) }
    fun setContrast(v: Float) { contrast = v; schedule(true) }
    fun setSaturation(v: Float) { saturation = v; schedule(true) }
    fun setWhiteAsEmpty(v: Boolean) { whiteAsEmpty = v; schedule(true) }
    fun setBoardSize(v: Int) { boardSize = v; schedule(false) }
    fun toggleHighlight(idx: Int) { highlight = if (highlight == idx) -1 else idx; schedule(false) }

    fun postMessage(text: String) { message = text }
    fun consumeMessage() { message = null }

    private fun params() = Params(
        width = width,
        maxColors = minOf(maxColors, palette.size),
        contrast = contrast,
        saturation = saturation,
        whiteAsEmpty = whiteAsEmpty
    )

    private fun previewCell(r: PatternResult): Int =
        (2400 / maxOf(r.width, r.height)).coerceIn(10, 30)

    /** regen=true 重新生成图纸；false 只重画预览（高亮、分板线变化）。带 120ms 防抖。 */
    private fun schedule(regen: Boolean) {
        pendingRegen = pendingRegen || regen
        job?.cancel()
        job = viewModelScope.launch {
            delay(120)
            val src = source ?: return@launch
            val old = result
            val doRegen = pendingRegen || old == null
            val pal = palette
            val prm = params()
            val bs = boardSize
            val hl = highlight
            busy = true
            try {
                val (res, bmp) = withContext(Dispatchers.Default) {
                    val r = if (doRegen || old == null) PatternGenerator.generate(src, pal, prm) else old
                    r to PatternRenderer.render(r, previewCell(r), bs, hl, false)
                }
                pendingRegen = false
                result = res
                preview = bmp
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "生成失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    // ---- 图片 ----
    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) { decode(uri) }
                source = bmp
                highlight = -1
                result = null
                schedule(true)
            } catch (e: Throwable) {
                message = "无法读取这张图片：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private fun decode(uri: Uri): Bitmap {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val maxSide = maxOf(w, h)
            if (maxSide > 2048) {
                val s = 2048f / maxSide
                decoder.setTargetSize(
                    (w * s).roundToInt().coerceAtLeast(1),
                    (h * s).roundToInt().coerceAtLeast(1)
                )
            }
        }
    }

    // ---- 色板 ----
    fun importPalette(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IOException("无法打开文件")
                }
                val parsed = PaletteStore.parse(text)
                if (parsed.size < 2) {
                    message = "没有解析出有效颜色，每行需要：色号,名称,#RRGGBB"
                    return@launch
                }
                withContext(Dispatchers.IO) { PaletteStore.save(ctx, text) }
                palette = parsed
                maxColors = minOf(maxColors, parsed.size)
                highlight = -1
                result = null
                message = "已导入 ${parsed.size} 种颜色"
                schedule(true)
            } catch (e: Throwable) {
                message = "导入失败：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun resetPalette() {
        PaletteStore.reset(ctx)
        palette = DefaultPalette.colors
        maxColors = minOf(maxColors, palette.size)
        highlight = -1
        result = null
        message = "已恢复内置通用色板"
        schedule(true)
    }

    // ---- 导出 ----
    fun export(uri: Uri) {
        val res = result ?: return
        val bs = boardSize
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val cell = (4000 / maxOf(res.width, res.height)).coerceIn(14, 36)
                    val bmp = PatternRenderer.render(res, cell, bs, -1, true)
                    val ok = ctx.contentResolver.openOutputStream(uri)?.use {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                    } ?: throw IOException("无法写入文件")
                    bmp.recycle()
                    if (!ok) throw IOException("图片编码失败")
                }
                message = "图纸已保存"
            } catch (e: Throwable) {
                message = "保存失败：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    // ---- 自动更新 ----
    fun checkUpdate(manual: Boolean) {
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) { Updater.fetchLatest() }
                if (info != null) {
                    updateInfo = info
                } else if (manual) {
                    message = "已是最新版本（${BuildConfig.VERSION_NAME}）"
                }
            } catch (e: Throwable) {
                if (manual) message = e.message ?: "检查更新失败"
            }
        }
    }

    fun downloadUpdate() {
        val info = updateInfo ?: return
        if (updateProgress != null) return
        updateProgress = 0f
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    Updater.download(ctx, info) { p -> updateProgress = p }
                }
                downloadedApk = file
            } catch (e: Throwable) {
                message = e.message ?: "下载失败"
            } finally {
                updateProgress = null
            }
        }
    }

    fun dismissUpdate() {
        if (updateProgress != null) return
        updateInfo = null
        downloadedApk = null
    }
}
