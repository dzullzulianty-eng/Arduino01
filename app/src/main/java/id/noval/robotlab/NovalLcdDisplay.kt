package id.noval.robotlab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Base64
import android.view.View
import org.json.JSONObject
import kotlin.math.min

/** A monochrome 128x64 framebuffer with SSD1306 page-byte export. */
internal class NovalLcdDisplay(
    val width: Int = 128,
    val height: Int = 64
) {
    private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val paint = Paint().apply {
        isAntiAlias = false
        color = Color.WHITE
        style = Paint.Style.FILL
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        textSize = 8f
        textScaleX = 1.18f
    }
    private var cursorX = 0
    private var cursorY = 0
    private var textScale = 1
    private var foreground = 1
    private var background: Int? = null
    private var inverted = false

    init { clear() }

    fun clear() {
        canvas.drawColor(Color.BLACK)
        cursorX = 0
        cursorY = 0
    }

    fun setTextSize(size: Int) {
        textScale = size.coerceIn(1, 4)
        paint.textSize = 8f * textScale
    }

    fun setTextColor(foreground: Int, background: Int?) {
        this.foreground = foreground
        this.background = background
    }

    fun setCursor(x: Int, y: Int) {
        cursorX = x.coerceIn(0, width)
        cursorY = y.coerceIn(0, height)
    }

    fun print(value: String, newline: Boolean) {
        val cellWidth = 6 * textScale
        val cellHeight = 8 * textScale
        value.forEach { ch ->
            when (ch) {
                '\n' -> { cursorX = 0; cursorY += cellHeight }
                '\r' -> cursorX = 0
                else -> {
                    if (cursorX + cellWidth > width) {
                        cursorX = 0
                        cursorY += cellHeight
                    }
                    if (cursorY + cellHeight > height) cursorY = 0
                    background?.let { color ->
                        paint.style = Paint.Style.FILL
                        paint.color = if (color == 0) Color.BLACK else Color.WHITE
                        canvas.drawRect(cursorX.toFloat(), cursorY.toFloat(),
                            min(width, cursorX + cellWidth).toFloat(),
                            min(height, cursorY + cellHeight).toFloat(), paint)
                    }
                    paint.style = Paint.Style.FILL
                    paint.color = if (foreground == 0) Color.BLACK else Color.WHITE
                    paint.textSize = 8f * textScale
                    paint.textScaleX = 1.18f
                    canvas.drawText(ch.toString(), cursorX.toFloat(),
                        (cursorY + 7 * textScale).toFloat(), paint)
                    cursorX += cellWidth
                }
            }
        }
        if (newline) {
            cursorX = 0
            cursorY += cellHeight
            if (cursorY >= height) cursorY = 0
        }
    }

    fun drawPixel(x: Int, y: Int, color: Int) {
        if (x !in 0 until width || y !in 0 until height) return
        paint.style = Paint.Style.FILL
        paint.color = if (color == 0) Color.BLACK else Color.WHITE
        canvas.drawPoint(x.toFloat(), y.toFloat(), paint)
    }

    fun drawLine(x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (color == 0) Color.BLACK else Color.WHITE
        canvas.drawLine(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), paint)
        paint.style = Paint.Style.FILL
    }

    fun drawRect(x: Int, y: Int, w: Int, h: Int, color: Int, filled: Boolean) {
        if (w <= 0 || h <= 0) return
        paint.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (color == 0) Color.BLACK else Color.WHITE
        canvas.drawRect(RectF(x.toFloat(), y.toFloat(), (x + w - 1).toFloat(), (y + h - 1).toFloat()), paint)
        paint.style = Paint.Style.FILL
    }

    fun drawCircle(x: Int, y: Int, radius: Int, color: Int, filled: Boolean) {
        if (radius < 0) return
        paint.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (color == 0) Color.BLACK else Color.WHITE
        canvas.drawCircle(x.toFloat(), y.toFloat(), radius.toFloat(), paint)
        paint.style = Paint.Style.FILL
    }

    fun fillScreen(color: Int) {
        canvas.drawColor(if (color == 0) Color.BLACK else Color.WHITE)
        cursorX = 0
        cursorY = 0
    }

    fun drawRoundRect(x: Int, y: Int, w: Int, h: Int, radius: Int, color: Int, filled: Boolean) {
        if (w <= 0 || h <= 0) return
        paint.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (color == 0) Color.BLACK else Color.WHITE
        val rect = RectF(x.toFloat(), y.toFloat(), (x + w - 1).toFloat(), (y + h - 1).toFloat())
        val r = radius.coerceAtLeast(0).toFloat().coerceAtMost(min(w, h) / 2f)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.FILL
    }

    fun drawTriangle(x0: Int, y0: Int, x1: Int, y1: Int, x2: Int, y2: Int,
                     color: Int, filled: Boolean) {
        val path = Path().apply {
            moveTo(x0.toFloat(), y0.toFloat())
            lineTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
            close()
        }
        paint.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (color == 0) Color.BLACK else Color.WHITE
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
    }

    fun invertDisplay(inverted: Boolean) {
        this.inverted = inverted
    }

    /** Adafruit_GFX drawBitmap(): MSB-first rows, zero bits transparent. */
    fun drawBitmap(x: Int, y: Int, bytes: IntArray, bitmapWidth: Int, bitmapHeight: Int,
                   color: Int, background: Int? = null) {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || bitmapWidth > width || bitmapHeight > height) {
            throw SketchRuntimeException("drawBitmap() hanya mendukung bitmap sampai " + width + "x" + height + ".")
        }
        val bytesPerRow = (bitmapWidth + 7) / 8
        if (bytes.size < bytesPerRow * bitmapHeight) {
            throw SketchRuntimeException("Data bitmap kurang: butuh " + (bytesPerRow * bitmapHeight) +
                " byte, tersedia " + bytes.size + ".")
        }
        for (row in 0 until bitmapHeight) {
            for (column in 0 until bitmapWidth) {
                val value = bytes[row * bytesPerRow + column / 8]
                val bitSet = (value and (0x80 shr (column and 7))) != 0
                if (bitSet) drawPixel(x + column, y + row, color)
                else if (background != null) drawPixel(x + column, y + row, background)
            }
        }
    }

    /** XBM format stores the leftmost pixel in the least-significant bit. */
    fun drawXBitmap(x: Int, y: Int, bytes: IntArray, bitmapWidth: Int, bitmapHeight: Int, color: Int) {
        if (bitmapWidth <= 0 || bitmapHeight <= 0 || bitmapWidth > width || bitmapHeight > height) {
            throw SketchRuntimeException("drawXBitmap() hanya mendukung bitmap hingga " + width + "x" + height + ".")
        }
        val bytesPerRow = (bitmapWidth + 7) / 8
        if (bytes.size < bytesPerRow * bitmapHeight) {
            throw SketchRuntimeException("Data XBM kurang: butuh " + (bytesPerRow * bitmapHeight) +
                " byte, tersedia " + bytes.size + ".")
        }
        for (row in 0 until bitmapHeight) {
            for (column in 0 until bitmapWidth) {
                val value = bytes[row * bytesPerRow + column / 8]
                if ((value and (1 shl (column and 7))) != 0) drawPixel(x + column, y + row, color)
            }
        }
    }

    fun toBase64(): String {
        val colors = IntArray(width * height)
        bitmap.getPixels(colors, 0, width, 0, 0, width, height)
        val packed = ByteArray(width * height / 8)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val sourceOn = Color.red(colors[y * width + x]) > 100
                val pixelOn = if (inverted) !sourceOn else sourceOn
                if (pixelOn) {
                    val index = (y shr 3) * width + x
                    packed[index] = (packed[index].toInt() or (1 shl (y and 7))).toByte()
                }
            }
        }
        return Base64.encodeToString(packed, Base64.NO_WRAP)
    }
}

/** Live preview of the virtual OLED in the sketch editor. */
internal class NovalLcdPreviewView(context: Context) : View(context) {
    private val preferences = context.getSharedPreferences("noval_3d_workspace", Context.MODE_PRIVATE)
    private val screenBitmap = Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(46, 120, 132)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val backgroundPaint = Paint().apply { color = Color.rgb(5, 12, 19) }
    private val pixelColors = IntArray(128 * 64)

    fun refresh() = invalidate()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(11, 23, 35))
        val frame = runCatching {
            val state = JSONObject(preferences.getString("sketch_live_state", "{}") ?: "{}")
            if (!state.optBoolean("lcdEnabled", false) ||
                !preferences.getBoolean("device_oled_connected", false)) ByteArray(1024)
            else Base64.decode(state.optString("lcdFrame", ""), Base64.DEFAULT)
        }.getOrDefault(ByteArray(1024))
        for (y in 0 until 64) {
            for (x in 0 until 128) {
                val index = (y shr 3) * 128 + x
                val on = index < frame.size && (frame[index].toInt() and (1 shl (y and 7))) != 0
                pixelColors[y * 128 + x] = if (on) Color.rgb(104, 255, 224) else Color.BLACK
            }
        }
        screenBitmap.setPixels(pixelColors, 0, 128, 0, 0, 128, 64)
        val padding = 7f * resources.displayMetrics.density
        val scale = min((width - padding * 2f) / 128f, (height - padding * 2f) / 64f)
        val drawW = 128f * scale
        val drawH = 64f * scale
        val left = (width - drawW) / 2f
        val top = (height - drawH) / 2f
        val screen = RectF(left, top, left + drawW, top + drawH)
        canvas.drawRoundRect(screen, 4f, 4f, backgroundPaint)
        canvas.drawBitmap(screenBitmap, null, screen, bitmapPaint)
        canvas.drawRoundRect(screen, 4f, 4f, borderPaint)
    }
}
