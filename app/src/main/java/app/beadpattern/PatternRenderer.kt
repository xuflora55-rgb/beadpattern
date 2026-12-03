package app.beadpattern

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

object PatternRenderer {

    /**
     * 把图纸画成位图。
     * @param cellPx     每个格子的像素边长
     * @param boardSize  每隔多少格画一条红色分板线，0 表示不画
     * @param highlight  只突出显示该色板下标的格子，其余变淡；-1 表示不突出
     * @param legend     是否在图纸下方附上颜色用量清单（导出时用）
     */
    fun render(
        r: PatternResult,
        cellPx: Int,
        boardSize: Int,
        highlight: Int,
        legend: Boolean
    ): Bitmap {
        val labelSize = (cellPx * 0.42f).coerceAtLeast(11f)
        val m = (labelSize * 2.8f).toInt()
        val pad = m / 2
        val gridW = r.width * cellPx
        val gridH = r.height * cellPx
        val totalW = maxOf(m + gridW + pad, if (legend) 340 else 0)

        val used = r.usedIndices
        val titleH = 64
        val rowH = 44
        val cols = if (legend) maxOf(1, totalW / 300) else 1
        val rows = if (legend) (used.size + cols - 1) / cols else 0
        val legendH = if (legend) titleH + rows * rowH + 20 else 0
        val totalH = m + gridH + pad + legendH

        val bmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(Color.WHITE)

        val fill = Paint()
        val dim = Paint().apply { color = 0xCCFFFFFF.toInt() }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = cellPx * 0.36f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        val showCode = cellPx >= 18
        val codeOffset = (codePaint.fontMetrics.ascent + codePaint.fontMetrics.descent) / 2f

        // 格子
        for (y in 0 until r.height) {
            for (x in 0 until r.width) {
                val idx = r.cells[y * r.width + x]
                if (idx < 0) continue
                val argb = r.palette[idx].argb
                val left = (m + x * cellPx).toFloat()
                val top = (m + y * cellPx).toFloat()
                fill.color = argb
                cv.drawRect(left, top, left + cellPx, top + cellPx, fill)
                if (showCode) {
                    codePaint.color = if (ColorMath.isLight(argb)) Color.BLACK else Color.WHITE
                    cv.drawText(
                        r.palette[idx].code,
                        left + cellPx / 2f,
                        top + cellPx / 2f - codeOffset,
                        codePaint
                    )
                }
                if (highlight >= 0 && idx != highlight) {
                    cv.drawRect(left, top, left + cellPx, top + cellPx, dim)
                }
            }
        }

        // 网格线：细灰线 / 每 5 格深灰 / 分板线红色
        val thin = Paint().apply {
            color = 0xFFBBBBBB.toInt()
            strokeWidth = 1f
        }
        val mid = Paint().apply {
            color = 0xFF666666.toInt()
            strokeWidth = maxOf(2f, cellPx / 14f)
        }
        val board = Paint().apply {
            color = 0xFFE53935.toInt()
            strokeWidth = maxOf(3f, cellPx / 9f)
        }
        fun pick(i: Int): Paint = when {
            boardSize > 0 && i % boardSize == 0 -> board
            i % 5 == 0 -> mid
            else -> thin
        }
        val top0 = m.toFloat()
        val left0 = m.toFloat()
        val bottom = (m + gridH).toFloat()
        val right = (m + gridW).toFloat()
        for (i in 0..r.width) {
            val x = (m + i * cellPx).toFloat()
            cv.drawLine(x, top0, x, bottom, pick(i))
        }
        for (j in 0..r.height) {
            val y = (m + j * cellPx).toFloat()
            cv.drawLine(left0, y, right, y, pick(j))
        }

        // 坐标（第 1 列/行以及每 5 的倍数）
        val topNum = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF444444.toInt()
            this.textSize = labelSize
            textAlign = Paint.Align.CENTER
        }
        val leftNum = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF444444.toInt()
            this.textSize = labelSize
            textAlign = Paint.Align.RIGHT
        }
        val numOffset = (leftNum.fontMetrics.ascent + leftNum.fontMetrics.descent) / 2f
        for (i in 1..r.width) {
            if (i == 1 || i % 5 == 0) {
                val cx = m + (i - 1) * cellPx + cellPx / 2f
                cv.drawText(i.toString(), cx, m - labelSize * 0.4f, topNum)
            }
        }
        for (j in 1..r.height) {
            if (j == 1 || j % 5 == 0) {
                val cy = m + (j - 1) * cellPx + cellPx / 2f
                cv.drawText(j.toString(), m - labelSize * 0.4f, cy - numOffset, leftNum)
            }
        }

        // 颜色清单
        if (legend) {
            val legendTop = (m + gridH + pad).toFloat()
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                this.textSize = 28f
                typeface = Typeface.DEFAULT_BOLD
            }
            cv.drawText(
                "${r.width}×${r.height} 格 · 共 ${r.total} 颗 · ${used.size} 种颜色",
                16f,
                legendTop + 40f,
                title
            )
            val item = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                this.textSize = 22f
            }
            val stroke = Paint().apply {
                color = 0xFF333333.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            val itemW = (totalW - 32f) / cols
            for ((k, idx) in used.withIndex()) {
                val col = k % cols
                val row = k / cols
                val x = 16f + col * itemW
                val y = legendTop + titleH + row * rowH
                fill.color = r.palette[idx].argb
                cv.drawRect(x, y, x + 32f, y + 32f, fill)
                cv.drawRect(x, y, x + 32f, y + 32f, stroke)
                cv.drawText(
                    "${r.palette[idx].code} ${r.palette[idx].name}  ×${r.counts[idx]}",
                    x + 44f,
                    y + 25f,
                    item
                )
            }
        }
        return bmp
    }
}
