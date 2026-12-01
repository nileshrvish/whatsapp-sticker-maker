package com.stickerstudio.app.editor

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.stickerstudio.app.media.SourceFrame
import com.stickerstudio.app.util.Graphemes
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Renders a [Composition] into a 512x512 ARGB bitmap. Not thread-safe: use one instance per thread. */
class Renderer {
    companion object {
        const val SIZE = 512
        const val C = SIZE / 2f
        const val MARGIN = 14f

        fun shapePath(shape: Shape): Path {
            val p = Path()
            val r = C - MARGIN
            when (shape) {
                Shape.NONE -> p.addRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), Path.Direction.CW)
                Shape.CIRCLE -> p.addCircle(C, C, r, Path.Direction.CW)
                Shape.ROUNDED -> p.addRoundRect(RectF(MARGIN, MARGIN, SIZE - MARGIN, SIZE - MARGIN), 90f, 90f, Path.Direction.CW)
                Shape.HEART -> {
                    p.moveTo(C, 470f)
                    p.cubicTo(-40f, 250f, 80f, -10f, C, 130f)
                    p.cubicTo(432f, -10f, 552f, 250f, C, 470f)
                    p.close()
                }
                Shape.STAR, Shape.BURST -> {
                    val pts = if (shape == Shape.STAR) 5 else 12
                    val inner = if (shape == Shape.STAR) r * 0.5f else r * 0.8f
                    for (i in 0 until pts * 2) {
                        val rr = if (i % 2 == 0) r else inner
                        val a = -PI / 2 + i * PI / pts
                        val x = C + (rr * cos(a)).toFloat()
                        val y = C + (rr * sin(a)).toFloat() + if (shape == Shape.STAR) 20f else 0f
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    p.close()
                }
                Shape.HEXAGON -> {
                    for (i in 0 until 6) {
                        val a = PI / 6 + i * PI / 3
                        val x = C + (r * cos(a)).toFloat()
                        val y = C + (r * sin(a)).toFloat()
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    p.close()
                }
            }
            return p
        }

        fun strokePath(pts: FloatArray): Path {
            val p = Path()
            if (pts.size < 2) return p
            p.moveTo(pts[0], pts[1])
            if (pts.size == 2) {
                p.lineTo(pts[0] + 0.1f, pts[1] + 0.1f); return p
            }
            var i = 2
            while (i + 1 < pts.size) {
                val px = pts[i - 2]; val py = pts[i - 1]
                val x = pts[i]; val y = pts[i + 1]
                p.quadTo(px, py, (px + x) / 2, (py + y) / 2)
                i += 2
            }
            p.lineTo(pts[pts.size - 2], pts[pts.size - 1])
            return p
        }

        fun filterMatrix(b: BaseLayer): ColorMatrix? {
            if (b.filter == FilterPreset.NONE && b.brightness == 0f && b.contrast == 1f && b.saturation == 1f) return null
            val m = ColorMatrix()
            fun scale(r: Float, g: Float, bl: Float) = m.postConcat(ColorMatrix().apply { setScale(r, g, bl, 1f) })
            fun sat(s: Float) = m.postConcat(ColorMatrix().apply { setSaturation(s) })
            when (b.filter) {
                FilterPreset.NONE -> {}
                FilterPreset.VIVID -> sat(1.6f)
                FilterPreset.WARM -> scale(1.15f, 1.02f, 0.85f)
                FilterPreset.COOL -> scale(0.88f, 1f, 1.18f)
                FilterPreset.VINTAGE -> { sat(0.55f); scale(1.1f, 1f, 0.82f) }
                FilterPreset.SEPIA -> { sat(0f); scale(1.07f, 0.95f, 0.78f) }
                FilterPreset.GRAYSCALE -> sat(0f)
                FilterPreset.NOIR -> { sat(0f); m.postConcat(contrast(1.6f)) }
                FilterPreset.INVERT -> m.postConcat(ColorMatrix(floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))
                FilterPreset.POP -> { sat(1.9f); m.postConcat(contrast(1.3f)) }
            }
            if (b.saturation != 1f) sat(b.saturation)
            if (b.contrast != 1f) m.postConcat(contrast(b.contrast))
            if (b.brightness != 0f) {
                val v = b.brightness * 120f
                m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, v, 0f, 1f, 0f, 0f, v, 0f, 0f, 1f, 0f, v, 0f, 0f, 0f, 1f, 0f)))
            }
            return m
        }

        private fun contrast(c: Float): ColorMatrix {
            val t = 128f * (1 - c)
            return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
        }

        fun hueMatrix(degrees: Float): ColorMatrix {
            val a = Math.toRadians(degrees.toDouble())
            val cosA = cos(a).toFloat(); val sinA = sin(a).toFloat()
            val lr = 0.213f; val lg = 0.715f; val lb = 0.072f
            return ColorMatrix(floatArrayOf(
                lr + cosA * (1 - lr) + sinA * (-lr), lg + cosA * (-lg) + sinA * (-lg), lb + cosA * (-lb) + sinA * (1 - lb), 0f, 0f,
                lr + cosA * (-lr) + sinA * 0.143f, lg + cosA * (1 - lg) + sinA * 0.140f, lb + cosA * (-lb) + sinA * (-0.283f), 0f, 0f,
                lr + cosA * (-lr) + sinA * (-(1 - lr)), lg + cosA * (-lg) + sinA * lg, lb + cosA * (1 - lb) + sinA * lb, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            ))
        }

        private fun easeOutBack(t: Float): Float {
            val c1 = 1.70158f; val c3 = c1 + 1
            return 1 + c3 * (t - 1).pow(3) + c1 * (t - 1).pow(2)
        }

        private fun easeOut(t: Float) = 1 - (1 - t).pow(3)

        fun textPaint(t: TextLayer) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = t.font.typeface
            textSize = t.size
        }

        fun buildLayout(text: String, paint: TextPaint, width: Int, align: Layout.Alignment): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(align).setIncludePad(false).build()

        /** Width/height of a text layer before rotation (used for hit testing). */
        fun measureText(t: TextLayer): Pair<Int, Int> {
            val paint = textPaint(t)
            val w = textWidth(t.text, paint)
            val l = buildLayout(t.text, paint, w, Layout.Alignment.ALIGN_CENTER)
            return w to l.height
        }

        private fun textWidth(text: String, paint: TextPaint): Int {
            val maxW = text.split('\n').maxOf { paint.measureText(it) }
            return ceil(maxW).toInt().coerceIn(1, 2000) + 4
        }
    }

    private val layer = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    private val body = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
    private val layerCanvas = Canvas(layer)
    private val bodyCanvas = Canvas(body)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val clearFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val penPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val shadowBlur = Paint().apply { maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL) }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pixels = IntArray(SIZE * SIZE)
    private var cachedFilterKey: BaseLayer? = null
    private var cachedFilter: ColorMatrixColorFilter? = null

    fun render(c: Composition, src: SourceFrame, frame: Int, frameCount: Int, animate: Boolean, out: Bitmap) {
        val p = if (animate && frameCount > 1) frame.toFloat() / frameCount else 0f
        val cycles = c.anim.cycles.toFloat()
        val th = (2 * PI * cycles * p).toFloat()
        val hasBase = src.a != null

        if (hasBase) {
            layer.eraseColor(Color.TRANSPARENT)
            drawBase(c.base, src.a!!, 1f)
            src.b?.let { drawBase(c.base, it, src.mix) }
            if (c.base.colorKey) colorKey(c.base, src.a)
            if (c.base.eraseStrokes.isNotEmpty()) {
                layerCanvas.save()
                applyBaseTransform(layerCanvas, c.base)
                c.base.eraseStrokes.forEach {
                    clearPaint.strokeWidth = it.width
                    layerCanvas.drawPath(strokePath(it.points), clearPaint)
                }
                layerCanvas.restore()
            }
            if (c.shape != Shape.NONE) {
                val path = shapePath(c.shape).apply { fillType = Path.FillType.INVERSE_WINDING }
                layerCanvas.drawPath(path, clearFill)
            }
            body.eraseColor(Color.TRANSPARENT)
            if (c.outlineWidth > 0f) {
                tintPaint.colorFilter = PorterDuffColorFilter(c.outlineColor, PorterDuff.Mode.SRC_IN)
                for (ring in floatArrayOf(c.outlineWidth, c.outlineWidth * 0.5f)) {
                    for (k in 0 until 16) {
                        val a = k * PI / 8
                        bodyCanvas.drawBitmap(layer, (cos(a) * ring).toFloat(), (sin(a) * ring).toFloat(), tintPaint)
                    }
                }
            }
            bodyCanvas.drawBitmap(layer, 0f, 0f, null)
        }

        out.eraseColor(c.background)
        val cv = Canvas(out)
        if (hasBase) {
            val m = Matrix()
            var alpha = 1f
            var hue = 0f
            if (animate) when (c.anim.motion) {
                Motion.NONE -> {}
                Motion.PULSE -> { val s = 1 + 0.08f * sin(th); m.postScale(s, s, C, C) }
                Motion.HEARTBEAT -> { val s = 1 + 0.14f * max(0f, sin(2 * th)).pow(6); m.postScale(s, s, C, C) }
                Motion.BOUNCE -> {
                    val b = abs(sin(PI * cycles * p)).toFloat()
                    val squash = 1 - 0.06f * (1 - b)
                    m.postScale(1 / squash, squash, C, SIZE - MARGIN)
                    m.postTranslate(0f, -b * 45f)
                }
                Motion.FLOAT -> { m.postRotate(3 * sin(th), C, C); m.postTranslate(0f, 12 * sin(th)) }
                Motion.SHAKE -> m.postTranslate(12 * sin(th * 3), 0f)
                Motion.SWING -> m.postRotate(14 * sin(th), C, MARGIN)
                Motion.SPIN -> m.postRotate(360 * cycles * p, C, C)
                Motion.JELLY -> m.postScale(1 + 0.09f * sin(th), 1 - 0.09f * sin(th), C, C)
                Motion.ZOOM_IN -> {
                    val q = min(1f, ((p * cycles) % 1f) * 2.2f)
                    val s = 0.25f + 0.75f * easeOutBack(q)
                    m.postScale(s, s, C, C)
                }
                Motion.FLASH -> alpha = 0.3f + 0.7f * (0.5f + 0.5f * cos(th))
                Motion.HUE -> hue = 360f * cycles * p
                Motion.FLIP -> m.postScale(cos(th), 1f, C, C)
            }
            if (c.shadow) {
                val off = IntArray(2)
                val sh = body.extractAlpha(shadowBlur, off)
                shadowPaint.color = Color.argb((110 * alpha).toInt(), 0, 0, 0)
                cv.save(); cv.concat(m)
                cv.drawBitmap(sh, off[0] + 6f, off[1] + 12f, shadowPaint)
                cv.restore()
                sh.recycle()
            }
            bodyPaint.alpha = (alpha * 255).toInt()
            bodyPaint.colorFilter = if (hue != 0f) ColorMatrixColorFilter(hueMatrix(hue)) else null
            cv.save(); cv.concat(m)
            cv.drawBitmap(body, 0f, 0f, bodyPaint)
            cv.restore()
        }

        c.penStrokes.forEach {
            penPaint.color = it.color; penPaint.strokeWidth = it.width
            cv.drawPath(strokePath(it.points), penPaint)
        }
        c.texts.forEach { drawText(cv, it, p, animate, cycles) }
    }

    private fun applyBaseTransform(cv: Canvas, b: BaseLayer) {
        cv.translate(C + b.offsetX, C + b.offsetY)
        cv.rotate(b.rotation)
        cv.scale(if (b.flip) -b.scale else b.scale, b.scale)
    }

    private fun drawBase(b: BaseLayer, bmp: Bitmap, alphaMul: Float) {
        val f = SIZE.toFloat() / max(bmp.width, bmp.height)
        val hw = bmp.width * f / 2
        val hh = bmp.height * f / 2
        layerCanvas.save()
        applyBaseTransform(layerCanvas, b)
        bmpPaint.alpha = (b.opacity * alphaMul * 255).toInt().coerceIn(0, 255)
        if (cachedFilterKey?.let { it.filter == b.filter && it.brightness == b.brightness && it.contrast == b.contrast && it.saturation == b.saturation } != true) {
            cachedFilter = filterMatrix(b)?.let { ColorMatrixColorFilter(it) }
            cachedFilterKey = b
        }
        bmpPaint.colorFilter = cachedFilter
        layerCanvas.drawBitmap(bmp, null, RectF(-hw, -hh, hw, hh), bmpPaint)
        layerCanvas.restore()
    }

    private fun colorKey(b: BaseLayer, src: Bitmap) {
        val key = b.keyColor ?: src.getPixel(min(2, src.width - 1), min(2, src.height - 1))
        val kr = Color.red(key); val kg = Color.green(key); val kb = Color.blue(key)
        val tol = b.keyTolerance
        val soft = 0.08f
        layer.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = px ushr 24
            if (a == 0) continue
            val dr = ((px shr 16) and 0xFF) - kr
            val dg = ((px shr 8) and 0xFF) - kg
            val db = (px and 0xFF) - kb
            val d = sqrt((dr * dr + dg * dg + db * db).toFloat()) / 441.7f
            if (d < tol) pixels[i] = 0
            else if (d < tol + soft) {
                val na = (a * (d - tol) / soft).toInt()
                pixels[i] = (na shl 24) or (px and 0xFFFFFF)
            }
        }
        layer.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
    }

    private fun drawText(cv: Canvas, t: TextLayer, p: Float, animate: Boolean, cycles: Float) {
        if (t.text.isEmpty()) return
        val th = (2 * PI * cycles * p).toFloat()
        var text = t.text
        var alpha = 1f
        var color = t.color
        var dx = 0f; var dy = 0f; var s = 1f; var rot = 0f
        var align = Layout.Alignment.ALIGN_CENTER
        if (animate) when (t.motion) {
            TextMotion.NONE -> {}
            TextMotion.BLINK -> alpha = if (((p * cycles * 2).toInt() % 2) == 0) 1f else 0f
            TextMotion.PULSE -> s = 1 + 0.12f * sin(th)
            TextMotion.BOUNCE -> dy = -abs(sin(PI * cycles * p)).toFloat() * 40f
            TextMotion.SHAKE -> dx = 10 * sin(th * 3)
            TextMotion.SWING -> rot = 12 * sin(th)
            TextMotion.SPIN -> rot = 360 * cycles * p
            TextMotion.RAINBOW -> color = Color.HSVToColor(floatArrayOf((360 * cycles * p) % 360f, 0.85f, 1f))
            TextMotion.TYPEWRITER -> {
                val g = Graphemes.split(t.text)
                val k = ceil(g.size * min(1f, p * 1.35f)).toInt().coerceIn(1, g.size)
                text = g.take(k).joinToString("")
                align = Layout.Alignment.ALIGN_NORMAL
            }
            TextMotion.SLIDE_IN -> dx = -(1 - easeOut(min(1f, ((p * cycles) % 1f) * 2.5f))) * 560f
            TextMotion.ZOOM_IN -> s = 0.2f + 0.8f * easeOutBack(min(1f, ((p * cycles) % 1f) * 2.5f))
        }
        if (alpha <= 0f) return
        val paint = textPaint(t)
        val w = textWidth(t.text, paint)
        val full = buildLayout(t.text, paint, w, Layout.Alignment.ALIGN_CENTER)
        val h = full.height
        val layout = if (text == t.text && align == Layout.Alignment.ALIGN_CENTER) full else buildLayout(text, paint, w, align)
        cv.save()
        cv.translate(t.x + dx, t.y + dy)
        cv.rotate(t.rotation + rot)
        cv.scale(s, s)
        cv.translate(-w / 2f, -h / 2f)
        val a255 = (alpha * 255).toInt()
        if (Color.alpha(t.bubble) > 0) {
            val pad = t.size * 0.28f
            val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = t.bubble; this.alpha = Color.alpha(t.bubble) * a255 / 255 }
            cv.drawRoundRect(RectF(-pad, -pad * 0.6f, w + pad, h + pad * 0.6f), t.size * 0.45f, t.size * 0.45f, bp)
        }
        if (t.shadow) {
            paint.style = Paint.Style.FILL
            paint.color = Color.BLACK; paint.alpha = a255 / 2
            cv.save(); cv.translate(t.size * 0.05f, t.size * 0.08f); layout.draw(cv); cv.restore()
        }
        if (t.strokeWidth > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = t.strokeWidth
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = t.strokeColor; paint.alpha = Color.alpha(t.strokeColor) * a255 / 255
            layout.draw(cv)
        }
        paint.style = Paint.Style.FILL
        paint.color = color; paint.alpha = Color.alpha(color) * a255 / 255
        layout.draw(cv)
        cv.restore()
    }
}
