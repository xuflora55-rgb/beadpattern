package app.beadpattern

import android.content.Context
import java.io.File
import kotlin.math.pow

object ColorMath {
    private fun lin(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun f(t: Double): Double =
        if (t > 216.0 / 24389.0) Math.cbrt(t) else (24389.0 / 27.0 * t + 16.0) / 116.0

    /** sRGB(0..255) -> CIE Lab (D65) */
    fun rgbToLab(r: Int, g: Int, b: Int): FloatArray {
        val lr = lin(r)
        val lg = lin(g)
        val lb = lin(b)
        val x = (0.4124564 * lr + 0.3575761 * lg + 0.1804375 * lb) / 0.95047
        val y = 0.2126729 * lr + 0.7151522 * lg + 0.0721750 * lb
        val z = (0.0193339 * lr + 0.1191920 * lg + 0.9503041 * lb) / 1.08883
        val fx = f(x)
        val fy = f(y)
        val fz = f(z)
        return floatArrayOf(
            (116.0 * fy - 16.0).toFloat(),
            (500.0 * (fx - fy)).toFloat(),
            (200.0 * (fy - fz)).toFloat()
        )
    }

    fun argbToLab(argb: Int): FloatArray =
        rgbToLab((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF)

    /** 浅色底上用黑字，深色底上用白字 */
    fun isLight(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b > 150.0
    }
}

class BeadColor(val code: String, val name: String, val argb: Int) {
    val lab: FloatArray = ColorMath.argbToLab(argb)
}

/**
 * 内置的是一套"通用近似色板"，色值是按常见拼豆色系估的，并不对应任何品牌的官方色号。
 * 想要和实物豆子一一对应，请在 App 里导入自己品牌的色卡 CSV（见 README）。
 */
object DefaultPalette {
    private fun c(code: String, name: String, rgb: Int) =
        BeadColor(code, name, 0xFF000000.toInt() or rgb)

    val colors: List<BeadColor> = listOf(
        c("01", "白色", 0xFFFFFF),
        c("02", "米白", 0xF5F0E1),
        c("03", "浅灰", 0xD3D3D3),
        c("04", "灰色", 0x9E9E9E),
        c("05", "深灰", 0x5F5F5F),
        c("06", "黑色", 0x1E1E1E),
        c("07", "浅粉", 0xFADADD),
        c("08", "粉色", 0xF7A8C4),
        c("09", "玫红", 0xE0457B),
        c("10", "红色", 0xD32F2F),
        c("11", "深红", 0x8E1B2B),
        c("12", "橙红", 0xF4511E),
        c("13", "橙色", 0xFB8C00),
        c("14", "浅橙", 0xFFB74D),
        c("15", "肤色", 0xF8D5B8),
        c("16", "浅肤色", 0xFFE3CF),
        c("17", "焦糖肤色", 0xE0A97F),
        c("18", "浅棕", 0xB98B5E),
        c("19", "棕色", 0x7B4A2B),
        c("20", "深棕", 0x4A2C1A),
        c("21", "浅黄", 0xFFF59D),
        c("22", "黄色", 0xFDD835),
        c("23", "金黄", 0xF5B400),
        c("24", "芥末黄", 0xC9A227),
        c("25", "浅绿", 0xC5E1A5),
        c("26", "草绿", 0x7CB342),
        c("27", "绿色", 0x2E9E4F),
        c("28", "深绿", 0x1B5E3A),
        c("29", "橄榄绿", 0x6B7B3A),
        c("30", "薄荷绿", 0xA8E6CF),
        c("31", "青绿", 0x26A69A),
        c("32", "浅青", 0x80DEEA),
        c("33", "青色", 0x00ACC1),
        c("34", "天蓝", 0x81D4FA),
        c("35", "浅蓝", 0x64B5F6),
        c("36", "蓝色", 0x1E88E5),
        c("37", "深蓝", 0x1A3A8A),
        c("38", "藏青", 0x0D1B4C),
        c("39", "靛蓝", 0x3F51B5),
        c("40", "浅紫", 0xD1C4E9),
        c("41", "薰衣草", 0xB39DDB),
        c("42", "紫色", 0x8E44AD),
        c("43", "深紫", 0x4A235A),
        c("44", "紫红", 0xAD1457),
        c("45", "浅蓝灰", 0xB0BEC5),
        c("46", "蓝灰", 0x607D8B),
        c("47", "杏色", 0xF2C29B),
        c("48", "酒红", 0x6D1A36)
    )
}

/**
 * 自定义色板：每行 `色号,名称,#RRGGBB`（名称可省略，即 `色号,#RRGGBB`）。
 * 分隔符支持逗号、分号、制表符；无法解析出颜色的行（例如表头）会被跳过。
 */
object PaletteStore {
    private const val FILE = "palette.csv"

    fun load(context: Context): List<BeadColor> {
        val f = File(context.filesDir, FILE)
        if (f.exists()) {
            val parsed = runCatching { parse(f.readText()) }.getOrNull()
            if (parsed != null && parsed.size >= 2) return parsed
        }
        return DefaultPalette.colors
    }

    fun parse(text: String): List<BeadColor> {
        val out = ArrayList<BeadColor>()
        for (raw in text.lineSequence()) {
            val line = raw.trim().trimStart('﻿')
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("#")) continue
            val parts = line.split(',', ';', '\t').map { it.trim() }
            if (parts.size < 2) continue
            val rgb = parseHex(parts.last()) ?: continue
            val code = parts[0]
            val name = if (parts.size >= 3) parts[1] else code
            if (code.isEmpty()) continue
            out.add(BeadColor(code, name, 0xFF000000.toInt() or rgb))
        }
        return out
    }

    private fun parseHex(s: String): Int? {
        val h = s.trim().removePrefix("#")
        if (h.length != 6) return null
        return h.toIntOrNull(16)
    }

    fun save(context: Context, text: String) {
        File(context.filesDir, FILE).writeText(text)
    }

    fun reset(context: Context) {
        File(context.filesDir, FILE).delete()
    }
}
