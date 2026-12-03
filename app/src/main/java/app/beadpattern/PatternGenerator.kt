package app.beadpattern

import android.graphics.Bitmap
import kotlin.math.roundToInt

data class Params(
    val width: Int,
    val maxColors: Int,
    val contrast: Float,
    val saturation: Float,
    val whiteAsEmpty: Boolean
)

/** cells 里存色板下标，-1 表示该格留空（透明/白色背景）。 */
class PatternResult(
    val width: Int,
    val height: Int,
    val cells: IntArray,
    val palette: List<BeadColor>,
    val counts: IntArray
) {
    /** 实际用到的色板下标，按用量从多到少 */
    val usedIndices: List<Int> by lazy {
        palette.indices.filter { counts[it] > 0 }.sortedByDescending { counts[it] }
    }
    val total: Int get() = counts.sum()
}

object PatternGenerator {

    fun generate(src: Bitmap, palette: List<BeadColor>, p: Params): PatternResult {
        val sw = src.width
        val sh = src.height
        val w = p.width.coerceAtLeast(1)
        val h = (w.toFloat() * sh / sw).roundToInt().coerceAtLeast(1)
        val px = IntArray(sw * sh)
        src.getPixels(px, 0, sw, 0, 0, sw, sh)

        val n = w * h
        val cl = FloatArray(n)
        val ca = FloatArray(n)
        val cb = FloatArray(n)
        val cells = IntArray(n) { -1 }
        val empty = BooleanArray(n)

        // 1) 区域平均缩放：每个格子取对应原图矩形内的平均色（按 alpha 加权）
        for (cy in 0 until h) {
            val y0 = (cy.toLong() * sh / h).toInt()
            val y1 = maxOf(y0 + 1, ((cy + 1).toLong() * sh / h).toInt()).coerceAtMost(sh)
            for (cx in 0 until w) {
                val x0 = (cx.toLong() * sw / w).toInt()
                val x1 = maxOf(x0 + 1, ((cx + 1).toLong() * sw / w).toInt()).coerceAtMost(sw)
                var aSum = 0L
                var rSum = 0L
                var gSum = 0L
                var bSum = 0L
                for (y in y0 until y1) {
                    val row = y * sw
                    for (x in x0 until x1) {
                        val c = px[row + x]
                        val a = c ushr 24
                        aSum += a
                        rSum += ((c shr 16) and 0xFF) * a
                        gSum += ((c shr 8) and 0xFF) * a
                        bSum += (c and 0xFF) * a
                    }
                }
                val i = cy * w + cx
                val cnt = (x1 - x0) * (y1 - y0)
                val alphaAvg = if (aSum == 0L) 0f else aSum.toFloat() / cnt / 255f
                if (aSum == 0L || alphaAvg < 0.5f) {
                    empty[i] = true
                    continue
                }
                var r = rSum.toFloat() / aSum
                var g = gSum.toFloat() / aSum
                var b = bSum.toFloat() / aSum
                if (p.whiteAsEmpty && r >= 240f && g >= 240f && b >= 240f) {
                    empty[i] = true
                    continue
                }
                // 对比度 / 饱和度
                r = (r - 128f) * p.contrast + 128f
                g = (g - 128f) * p.contrast + 128f
                b = (b - 128f) * p.contrast + 128f
                val gray = 0.299f * r + 0.587f * g + 0.114f * b
                r = (gray + (r - gray) * p.saturation).coerceIn(0f, 255f)
                g = (gray + (g - gray) * p.saturation).coerceIn(0f, 255f)
                b = (gray + (b - gray) * p.saturation).coerceIn(0f, 255f)
                val lab = ColorMath.rgbToLab(r.roundToInt(), g.roundToInt(), b.roundToInt())
                cl[i] = lab[0]
                ca[i] = lab[1]
                cb[i] = lab[2]
            }
        }

        // 2) 每格匹配最近的色板颜色（Lab 空间欧氏距离）
        val m = palette.size
        val pl = FloatArray(m) { palette[it].lab[0] }
        val pa = FloatArray(m) { palette[it].lab[1] }
        val pb = FloatArray(m) { palette[it].lab[2] }

        fun nearest(l: Float, a: Float, b: Float, allowed: BooleanArray?): Int {
            var best = -1
            var bd = Float.MAX_VALUE
            for (k in 0 until m) {
                if (allowed != null && !allowed[k]) continue
                val dl = l - pl[k]
                val da = a - pa[k]
                val db = b - pb[k]
                val d = dl * dl + da * da + db * db
                if (d < bd) {
                    bd = d
                    best = k
                }
            }
            return best
        }

        val counts = IntArray(m)
        for (i in 0 until n) {
            if (empty[i]) continue
            val k = nearest(cl[i], ca[i], cb[i], null)
            cells[i] = k
            counts[k]++
        }

        // 3) 限制颜色数：反复把用量最少的颜色并入其余已用颜色中最接近的
        val maxC = p.maxColors.coerceIn(1, m)
        val allowed = BooleanArray(m) { counts[it] > 0 }
        var distinct = counts.count { it > 0 }
        while (distinct > maxC) {
            var worst = -1
            for (k in 0 until m) {
                if (counts[k] > 0 && (worst < 0 || counts[k] < counts[worst])) worst = k
            }
            if (worst < 0) break
            allowed[worst] = false
            for (i in 0 until n) {
                if (cells[i] == worst) {
                    val k = nearest(cl[i], ca[i], cb[i], allowed)
                    cells[i] = k
                    counts[k]++
                }
            }
            counts[worst] = 0
            distinct--
        }

        return PatternResult(w, h, cells, palette, counts)
    }
}
