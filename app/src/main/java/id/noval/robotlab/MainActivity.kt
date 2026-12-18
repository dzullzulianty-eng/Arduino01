package id.noval.robotlab

import android.app.Activity
import android.os.Bundle
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(11, 18, 32)
        window.navigationBarColor = Color.rgb(11, 18, 32)
        window.decorView.systemUiVisibility = 0
        setContentView(NovalSimulatorView(this))
    }
}

private data class Terminal(val id: String, val label: String, val kind: String)
private data class Wire(val from: String, val to: String)
private data class Module(val title: String, val description: String, val terminals: List<Terminal>, val height: Float)

private class NovalSimulatorView(context: android.content.Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinRects = mutableMapOf<String, RectF>()
    private val terminalRects = mutableMapOf<String, RectF>()
    private val wireRects = mutableListOf<Pair<RectF, Int>>()
    private val simButtonRects = mutableMapOf<String, RectF>()
    private val wires = mutableListOf<Wire>()
    private var selected: String? = null
    private var scrollY = 0f
    private var downY = 0f
    private var lastY = 0f
    private var downX = 0f
    private var moved = false
    private var checked = false
    private var passed = false
    private var statusMessage = "Sambungkan pin komponen, lalu tekan PERIKSA."
    private var contentHeight = 1220f
    private var wireListTop = 1100f
    private var activeTab = 0
    private var distanceCm = 45
    private var servoAngle = 0
    private var buzzerActive = false
    private var simulationRunning = false
    private var simulationError = false
    private var oledLine1 = "NOVAL SIAP"
    private var oledLine2 = "Jarak: 45 cm"
    private var simulationLog = "Atur jarak, lalu tekan RUN DEMO."
    private var screenW = 360f
    private var screenH = 700f

    private val bg = Color.rgb(10, 17, 29)
    private val panel = Color.rgb(20, 31, 48)
    private val panel2 = Color.rgb(13, 23, 37)
    private val border = Color.rgb(47, 65, 88)
    private val text = Color.rgb(235, 244, 255)
    private val muted = Color.rgb(151, 170, 193)
    private val cyan = Color.rgb(53, 192, 224)
    private val green = Color.rgb(49, 209, 139)
    private val red = Color.rgb(255, 101, 119)
    private val yellow = Color.rgb(235, 185, 83)

    private val leftPins = listOf("3V3", "GND", "GPIO23", "GPIO22", "GPIO21", "GPIO19")
    private val rightPins = listOf("VIN5V", "GND2", "GPIO18", "GPIO5", "GPIO34", "GPIO35")

    private val modules = listOf(
        Module("OLED 0.96 INCI • I²C", "Layar wajah dan status NOVAL", listOf(
            Terminal("oled-vcc", "VCC", "power"), Terminal("oled-gnd", "GND", "ground"),
            Terminal("oled-sda", "SDA", "signal"), Terminal("oled-scl", "SCL", "signal")
        ), 104f),
        Module("HC-SR04 • SENSOR JARAK", "Gunakan pembagi tegangan untuk jalur ECHO 5V → 3.3V", listOf(
            Terminal("sonar-vcc", "VCC 5V", "power"), Terminal("sonar-gnd", "GND", "ground"),
            Terminal("sonar-trig", "TRIG", "signal"), Terminal("sonar-echo", "ECHO SAFE", "signal")
        ), 116f),
        Module("SERVO SG90", "Sinyal GPIO18; catu 5V eksternal dan GND bersama", listOf(
            Terminal("servo-vcc", "VCC 5V", "power"), Terminal("servo-gnd", "GND", "ground"),
            Terminal("servo-sig", "SIGNAL", "signal")
        ), 104f),
        Module("BUZZER MODULE • 3 PIN", "Modul buzzer aktif dengan pin VCC, GND, dan IN", listOf(
            Terminal("buzz-vcc", "VCC", "power"), Terminal("buzz-gnd", "GND", "ground"),
            Terminal("buzz-sig", "IN", "signal")
        ), 104f),
        Module("SUPLAI DC 5V EKSTERNAL", "Catu teratur untuk servo; satukan ground dengan ESP32", listOf(
            Terminal("ext5-vcc", "+5V", "power"), Terminal("ext5-gnd", "GND", "ground")
        ), 94f)
    )

    private val expected = listOf(
        Wire("esp-3V3", "oled-vcc"), Wire("esp-GND", "oled-gnd"),
        Wire("esp-GPIO21", "oled-sda"), Wire("esp-GPIO22", "oled-scl"),
        Wire("esp-VIN5V", "sonar-vcc"), Wire("esp-GND2", "sonar-gnd"),
        Wire("esp-GPIO5", "sonar-trig"), Wire("esp-GPIO34", "sonar-echo"),
        Wire("ext5-vcc", "servo-vcc"), Wire("ext5-gnd", "servo-gnd"),
        Wire("ext5-gnd", "esp-GND2"), Wire("esp-GPIO18", "servo-sig"),
        Wire("esp-3V3", "buzz-vcc"), Wire("esp-GND", "buzz-gnd"),
        Wire("esp-GPIO23", "buzz-sig")
    )

    init { isFocusable = true }

    private fun dp(v: Float) = v * density
    private fun rect(l: Float, t: Float, r: Float, b: Float) = RectF(l, t, r, b)

    private fun fill(color: Int) { p.color = color; p.style = Paint.Style.FILL; p.strokeWidth = dp(1f) }
    private fun stroke(color: Int, width: Float = 1f) { p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = width }
    private fun rr(c: Canvas, r: RectF, radius: Float, color: Int, outline: Int? = null) {
        fill(color); c.drawRoundRect(r, radius, radius, p)
        if (outline != null) { stroke(outline); c.drawRoundRect(r, radius, radius, p) }
    }
    private fun txt(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false) {
        fill(color); p.textSize = size; p.typeface = if (bold) android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD) else android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        c.drawText(s, dp(x), dp(y), p)
    }
    private fun centerTxt(c: Canvas, s: String, r: RectF, size: Float, color: Int, bold: Boolean = true) {
        fill(color); p.textSize = size; p.typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
        val x = r.centerX() - p.measureText(s) / 2f
        val y = r.centerY() - (p.ascent() + p.descent()) / 2f
        c.drawText(s, x, y, p)
    }
    private fun point(r: RectF) = Pair(r.centerX(), r.centerY())

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        screenW = width / density
        screenH = height / density
        canvas.drawColor(bg)
        canvas.save()
        canvas.scale(density, density)
        drawHeader(canvas)
        canvas.save()
        canvas.translate(0f, -scrollY)
        pinRects.clear(); terminalRects.clear(); wireRects.clear(); simButtonRects.clear()
        drawBody(canvas)
        drawWires(canvas)
        drawWireList(canvas)
        canvas.restore()
        canvas.restore()
    }

    private fun drawHeader(c: Canvas) {
        fill(Color.rgb(12, 21, 35)); c.drawRect(0f, 0f, screenW, 64f, p)
        rr(c, rect(14f, 11f, 54f, 51f), 12f, cyan)
        centerTxt(c, "N", rect(14f, 11f, 54f, 51f), 22f, Color.rgb(5, 25, 35))
        txt(c, "NOVAL ROBOT LAB", 64f, 29f, 16f, text, true)
        txt(c, "ANDROID ROBOT SIMULATOR  •  v0.2", 64f, 45f, 9f, muted)
        txt(c, "BETA", screenW - 49f, 34f, 10f, cyan, true)
    }

    private fun drawBody(c: Canvas) {
        val w = screenW
        txt(c, "Laboratorium rangkaian NOVAL", 16f, 88f, 20f, text, true)
        txt(c, "Rakit rangkaian ESP32 memakai kabel jumper virtual.", 16f, 109f, 11f, muted)

        val run = rect(16f, 130f, w * .50f - 5f, 174f)
        val undo = rect(w * .50f + 3f, 130f, w * .73f - 3f, 174f)
        val reset = rect(w * .73f + 3f, 130f, w - 16f, 174f)
        rr(c, run, 10f, Color.rgb(31, 142, 177))
        rr(c, undo, 10f, panel, border)
        rr(c, reset, 10f, panel, border)
        centerTxt(c, if (activeTab == 0) "▶  PERIKSA" else "▶  RUN DEMO", run, 12f, Color.WHITE)
        centerTxt(c, if (activeTab == 0) "UNDO" else "SERVO", undo, 11f, text)
        centerTxt(c, "RESET", reset, 11f, text)

        val status = rect(16f, 188f, w - 16f, 252f)
        val statusFill = if ((activeTab == 1 && simulationRunning) || (activeTab == 0 && checked && passed)) Color.rgb(15, 57, 48) else if ((activeTab == 1 && simulationError) || (activeTab == 0 && checked)) Color.rgb(62, 28, 39) else panel
        val statusBorder = if ((activeTab == 1 && simulationRunning) || (activeTab == 0 && checked && passed)) Color.rgb(35, 139, 99) else if ((activeTab == 1 && simulationError) || (activeTab == 0 && checked)) Color.rgb(155, 55, 75) else border
        rr(c, status, 12f, statusFill, statusBorder)
        fill(if ((activeTab == 1 && simulationRunning) || (activeTab == 0 && checked && passed)) green else if ((activeTab == 1 && simulationError) || (activeTab == 0 && checked)) red else muted)
        c.drawCircle(33f, 211f, 5f, p)
        txt(c, if (activeTab == 1 && simulationRunning) "SIMULASI DEMO AKTIF" else if (activeTab == 1 && simulationError) "RANGKAIAN BELUM LENGKAP" else if (activeTab == 1) "MODE SIMULASI" else if (checked && passed) "RANGKAIAN BENAR" else if (checked) "PERLU DIPERBAIKI" else "BELUM DIPERIKSA", 47f, 215f, 12f, text, true)
        txt(c, statusMessage.take(82), 47f, 235f, 10f, muted)

        val wiringTab = rect(16f, 264f, w / 2f - 4f, 306f)
        val simTab = rect(w / 2f + 4f, 264f, w - 16f, 306f)
        rr(c, wiringTab, 9f, if (activeTab == 0) Color.rgb(31, 109, 137) else panel, border)
        rr(c, simTab, 9f, if (activeTab == 1) Color.rgb(31, 109, 137) else panel, border)
        centerTxt(c, "RANGKAIAN", wiringTab, 11f, text)
        centerTxt(c, "SIMULASI", simTab, 11f, text)

        if (activeTab == 0) {
            txt(c, "MEJA PERAKITAN", 16f, 329f, 11f, cyan, true)
            txt(c, "Sentuh terminal pertama, lalu terminal tujuan.", 16f, 346f, 10f, muted)
            drawEsp32(c, 16f, 359f, w - 32f, 225f)

            var y = 598f
            modules.forEachIndexed { index, module ->
                drawModule(c, module, 16f, y, w - 32f, index)
                y += module.height + 10f
            }
            txt(c, "PETUNJUK KESELAMATAN", 16f, y + 7f, 11f, yellow, true)
            rr(c, rect(16f, y + 18f, w - 16f, y + 98f), 10f, Color.rgb(37, 34, 27), Color.rgb(104, 83, 48))
            txt(c, "GPIO ESP32 hanya aman untuk sinyal 3.3V.", 28f, y + 41f, 10f, text, true)
            txt(c, "ECHO HC-SR04 harus melewati pembagi tegangan.", 28f, y + 59f, 10f, muted)
            txt(c, "Servo gunakan 5V eksternal; satukan GND.", 28f, y + 77f, 10f, muted)
            wireListTop = y + 128f
            contentHeight = wireListTop + max(1, wires.size) * 31f + 75f
        } else {
            drawSimulation(c, w)
        }
    }

    private fun drawSimulation(c: Canvas, w: Float) {
        txt(c, "MEJA SIMULASI NOVAL", 16f, 329f, 12f, cyan, true)
        txt(c, "Hubungkan rangkaian dahulu, lalu uji sensor dan aktuator.", 16f, 347f, 10f, muted)

        rr(c, rect(16f, 362f, w - 16f, 493f), 12f, panel2, border)
        txt(c, "OLED 0.96 INCI • TAMPILAN ROBOT", 28f, 384f, 10f, muted, true)
        rr(c, rect(28f, 397f, w - 28f, 477f), 7f, Color.rgb(1, 12, 21), Color.rgb(35, 103, 124))
        txt(c, oledLine1, 40f, 426f, 15f, Color.rgb(65, 224, 239), true)
        txt(c, oledLine2, 40f, 450f, 11f, Color.rgb(118, 214, 230))

        rr(c, rect(16f, 505f, w - 16f, 637f), 12f, panel, border)
        txt(c, "HC-SR04 • JARAK VIRTUAL", 28f, 529f, 11f, text, true)
        txt(c, "Nilai sensor:", 28f, 554f, 10f, muted)
        txt(c, "$distanceCm cm", 28f, 588f, 25f, cyan, true)
        simButton(c, "distance-minus", "− 5 cm", w - 158f, 556f, w - 91f, 596f, Color.rgb(52, 72, 94))
        simButton(c, "distance-plus", "+ 5 cm", w - 83f, 556f, w - 24f, 596f, Color.rgb(34, 112, 143))
        txt(c, "Rentang latihan: 5–200 cm", 28f, 617f, 9f, muted)

        rr(c, rect(16f, 649f, w - 16f, 779f), 12f, panel, border)
        txt(c, "OUTPUT AKTUATOR", 28f, 674f, 11f, text, true)
        txt(c, "SERVO SG90", 28f, 700f, 10f, muted, true)
        txt(c, "$servoAngle°", 28f, 733f, 24f, if (servoAngle == 90) green else cyan, true)
        simButton(c, "servo-toggle", "UJI SERVO", w - 133f, 687f, w - 24f, 726f, Color.rgb(52, 72, 94))
        txt(c, "BUZZER", 28f, 758f, 10f, muted, true)
        txt(c, if (buzzerActive) "AKTIF" else "MATI", 103f, 758f, 10f, if (buzzerActive) yellow else muted, true)
        simButton(c, "buzzer-toggle", if (buzzerActive) "MATIKAN" else "NYALAKAN", w - 133f, 739f, w - 24f, 771f, Color.rgb(52, 72, 94))

        rr(c, rect(16f, 791f, w - 16f, 964f), 12f, Color.rgb(9, 16, 27), border)
        txt(c, "LOGIKA DEMO ARDUINO", 28f, 816f, 10f, cyan, true)
        txt(c, "if (distanceCm < 20) {", 28f, 842f, 10f, text)
        txt(c, "  servo.write(90);", 28f, 861f, 10f, text)
        txt(c, "  digitalWrite(BUZZER, HIGH);", 28f, 880f, 10f, text)
        txt(c, "} else {", 28f, 899f, 10f, text)
        txt(c, "  servo.write(0);", 28f, 918f, 10f, text)
        txt(c, "  digitalWrite(BUZZER, LOW);", 28f, 937f, 10f, text)
        txt(c, "}", 28f, 954f, 10f, text)

        rr(c, rect(16f, 976f, w - 16f, 1058f), 12f, if (simulationRunning) Color.rgb(15, 49, 45) else panel, if (simulationRunning) Color.rgb(35, 128, 98) else border)
        txt(c, if (simulationRunning) "DEMO DIJALANKAN" else "STATUS SIMULASI", 28f, 1002f, 10f, if (simulationRunning) green else muted, true)
        txt(c, simulationLog.take(52), 28f, 1027f, 10f, text)
        txt(c, "Catatan: demo perilaku aplikasi, bukan eksekusi sketch C++.", 28f, 1045f, 8f, muted)
        contentHeight = 1090f
    }

    private fun simButton(c: Canvas, id: String, label: String, l: Float, t: Float, r: Float, b: Float, color: Int) {
        val bounds = rect(l, t, r, b)
        simButtonRects[id] = bounds
        rr(c, bounds, 8f, color, border)
        centerTxt(c, label, bounds, 9f, text)
    }

    private fun runDemo() {
        val missing = expected.filter { need -> wires.none { same(it, need) } }
        val extra = wires.filter { wire -> expected.none { same(wire, it) } }
        if (missing.isNotEmpty() || extra.isNotEmpty()) {
            simulationRunning = false
            simulationError = true
            simulationLog = "Perlu 15 koneksi benar; kurang ${missing.size}, salah ${extra.size}."
            statusMessage = simulationLog
            invalidate()
            return
        }
        simulationError = false
        simulationRunning = true
        if (distanceCm < 20) {
            servoAngle = 90
            buzzerActive = true
            oledLine1 = "HALANGAN!"
            simulationLog = "Jarak $distanceCm cm: servo buka, buzzer aktif."
        } else {
            servoAngle = 0
            buzzerActive = false
            oledLine1 = "JALUR AMAN"
            simulationLog = "Jarak $distanceCm cm: servo tutup, buzzer mati."
        }
        oledLine2 = "Jarak: $distanceCm cm"
        statusMessage = simulationLog
        invalidate()
    }

    private fun drawEsp32(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        rr(c, rect(x, y, x + w, y + h), 14f, Color.rgb(18, 57, 55), Color.rgb(47, 119, 108))
        txt(c, "ESP32-WROOM-32  •  DEVKIT", x + 12f, y + 23f, 12f, text, true)
        txt(c, "PAPAN MIKROKONTROLER", x + 12f, y + 39f, 9f, Color.rgb(160, 207, 194))
        val chip = rect(x + w * .34f, y + 76f, x + w * .66f, y + 148f)
        rr(c, chip, 8f, Color.rgb(14, 36, 42), Color.rgb(87, 143, 137))
        centerTxt(c, "ESP32", chip, 14f, Color.rgb(165, 231, 214))
        centerTxt(c, "WROOM", rect(chip.left, chip.top + 22f, chip.right, chip.bottom), 9f, muted, false)
        txt(c, "USB", x + w * .46f, y + 179f, 9f, muted, true)

        val startY = y + 57f
        leftPins.forEachIndexed { i, name ->
            val r = rect(x + 8f, startY + i * 25f, x + 66f, startY + i * 25f + 20f)
            pinRects["esp-$name"] = r
            drawPin(c, r, name, if (name == "GND") "ground" else if (name == "3V3") "power" else "gpio", "esp-$name" == selected)
        }
        rightPins.forEachIndexed { i, name ->
            val r = rect(x + w - 66f, startY + i * 25f, x + w - 8f, startY + i * 25f + 20f)
            pinRects["esp-$name"] = r
            drawPin(c, r, name, if (name == "GND2") "ground" else if (name == "VIN5V") "power" else "gpio", "esp-$name" == selected)
        }
    }

    private fun drawPin(c: Canvas, r: RectF, label: String, kind: String, isSelected: Boolean) {
        val color = when (kind) { "power" -> yellow; "ground" -> Color.rgb(68, 81, 98); else -> Color.rgb(190, 213, 221) }
        rr(c, r, 5f, if (isSelected) Color.rgb(255, 221, 139) else color, if (isSelected) Color.WHITE else null)
        centerTxt(c, label, r, 8f, if (kind == "ground") Color.WHITE else Color.rgb(19, 34, 45))
    }

    private fun drawModule(c: Canvas, m: Module, x: Float, y: Float, w: Float, index: Int) {
        rr(c, rect(x, y, x + w, y + m.height), 12f, panel2, border)
        txt(c, m.title, x + 12f, y + 22f, 11f, text, true)
        txt(c, m.description.take(64), x + 12f, y + 39f, 9f, muted)
        val count = m.terminals.size
        val gap = 7f
        val usable = w - 24f
        val tw = min(usable / count - gap, 75f)
        val total = count * tw + (count - 1) * gap
        val sx = x + (w - total) / 2f
        m.terminals.forEachIndexed { i, t ->
            val l = sx + i * (tw + gap)
            val r = rect(l, y + 53f, l + tw, y + 82f)
            terminalRects[t.id] = r
            val fillColor = when (t.kind) {
                "power" -> Color.rgb(226, 184, 91)
                "ground" -> Color.rgb(67, 82, 99)
                else -> Color.rgb(127, 190, 218)
            }
            rr(c, r, 6f, if (selected == t.id) Color.rgb(255, 224, 144) else fillColor, if (selected == t.id) Color.WHITE else null)
            centerTxt(c, t.label, r, if (t.label.length > 7) 8f else 9f, if (t.kind == "ground") Color.WHITE else Color.rgb(18, 35, 48))
        }
    }

    private fun drawWires(c: Canvas) {
        wires.forEach { wire ->
            val a = pinRects[wire.from] ?: terminalRects[wire.from]
            val b = pinRects[wire.to] ?: terminalRects[wire.to]
            if (a != null && b != null) {
                val (ax, ay) = point(a); val (bx, by) = point(b)
                val color = wireColor(wire)
                val path = Path().apply {
                    moveTo(ax, ay)
                    val mid = (ay + by) / 2f
                    cubicTo(ax, mid, bx, mid, bx, by)
                }
                stroke(Color.argb(90, 0, 0, 0), 7f); c.drawPath(path, p)
                stroke(color, 3f); c.drawPath(path, p)
                fill(color); c.drawCircle(ax, ay, 3f, p); c.drawCircle(bx, by, 3f, p)
            }
        }
    }

    private fun drawWireList(c: Canvas) {
        val y = wireListTop
        txt(c, "KABEL TERPASANG  •  ${wires.size}", 16f, y, 11f, cyan, true)
        if (wires.isEmpty()) {
            txt(c, "Belum ada kabel. Mulai dengan OLED.", 16f, y + 23f, 10f, muted)
            return
        }
        wires.forEachIndexed { i, wire ->
            val row = rect(16f, y + 11f + i * 31f, screenW - 16f, y + 38f + i * 31f)
            wireRects.add(Pair(row, i))
            rr(c, row, 7f, panel, border)
            fill(wireColor(wire)); c.drawCircle(27f, row.centerY(), 3f, p)
            txt(c, "${pretty(wire.from)}  ↔  ${pretty(wire.to)}", 37f, row.centerY() + 3.5f, 9f, text)
            txt(c, "×", screenW - 31f, row.centerY() + 4f, 16f, red, true)
        }
    }

    private fun pretty(id: String): String = when {
        id.startsWith("esp-") -> id.removePrefix("esp-")
        id == "oled-vcc" -> "OLED VCC"; id == "oled-gnd" -> "OLED GND"
        id == "oled-sda" -> "OLED SDA"; id == "oled-scl" -> "OLED SCL"
        id == "sonar-vcc" -> "SONAR VCC"; id == "sonar-gnd" -> "SONAR GND"
        id == "sonar-trig" -> "TRIG"; id == "sonar-echo" -> "ECHO SAFE"
        id == "servo-vcc" -> "SERVO 5V"; id == "servo-gnd" -> "SERVO GND"
        id == "servo-sig" -> "SERVO SIG"; id == "buzz-vcc" -> "BUZZER VCC"
        id == "buzz-gnd" -> "BUZZER GND"; id == "buzz-sig" -> "BUZZER IN"
        id == "ext5-vcc" -> "SUPLAI +5V"; id == "ext5-gnd" -> "SUPLAI GND"; else -> id
    }

    private fun wireColor(w: Wire): Int {
        val both = "${w.from} ${w.to}".lowercase()
        return when {
            both.contains("gnd") || both.contains("minus") -> Color.rgb(129, 145, 164)
            both.contains("vcc") || both.contains("3v3") || both.contains("vin5v") || both.contains("plus") -> Color.rgb(235, 91, 91)
            else -> Color.rgb(54, 183, 230)
        }
    }

    private fun hit(r: RectF, x: Float, y: Float) = r.contains(x, y)

    private fun handleTap(x: Float, y: Float) {
        val w = screenW
        val contentY = y
        if (contentY in 130f..174f) {
            when {
                x < w * .50f -> if (activeTab == 0) checkCircuit() else runDemo()
                x < w * .73f -> {
                    if (activeTab == 0) selected = null
                    else {
                        servoAngle = if (servoAngle == 0) 90 else 0
                        simulationRunning = false
                        simulationLog = "Uji manual servo: $servoAngle derajat."
                        statusMessage = simulationLog
                    }
                    invalidate()
                }
                else -> {
                    if (activeTab == 0) {
                        wires.clear(); selected = null; checked = false; passed = false; statusMessage = "Semua kabel sudah dihapus."
                    } else {
                        distanceCm = 45; servoAngle = 0; buzzerActive = false; simulationRunning = false; simulationError = false
                        oledLine1 = "NOVAL SIAP"; oledLine2 = "Jarak: 45 cm"
                        simulationLog = "Simulasi direset."
                        statusMessage = simulationLog
                    }
                    invalidate()
                }
            }
            return
        }
        if (contentY in 264f..306f) {
            activeTab = if (x < w / 2f) 0 else 1
            selected = null
            scrollY = 0f
            invalidate()
            return
        }
        if (activeTab == 1) {
            val action = simButtonRects.entries.firstOrNull { hit(it.value, x, contentY) }?.key
            when (action) {
                "distance-minus" -> { distanceCm = (distanceCm - 5).coerceAtLeast(5); simulationRunning = false; simulationError = false; oledLine1 = "INPUT DIUBAH"; oledLine2 = "Jarak: $distanceCm cm"; simulationLog = "Jarak sensor diubah."; statusMessage = simulationLog; invalidate(); return }
                "distance-plus" -> { distanceCm = (distanceCm + 5).coerceAtMost(200); simulationRunning = false; simulationError = false; oledLine1 = "INPUT DIUBAH"; oledLine2 = "Jarak: $distanceCm cm"; simulationLog = "Jarak sensor diubah."; statusMessage = simulationLog; invalidate(); return }
                "servo-toggle" -> { servoAngle = if (servoAngle == 0) 90 else 0; simulationRunning = false; simulationLog = "Uji manual servo: $servoAngle derajat."; statusMessage = simulationLog; invalidate(); return }
                "buzzer-toggle" -> { buzzerActive = !buzzerActive; simulationRunning = false; simulationLog = if (buzzerActive) "Buzzer virtual diaktifkan." else "Buzzer virtual dimatikan."; statusMessage = simulationLog; invalidate(); return }
            }
        }
        wireRects.firstOrNull { hit(it.first, x, contentY) }?.let {
            wires.removeAt(it.second); selected = null; checked = false; statusMessage = "Kabel dihapus."; invalidate(); return
        }
        val tapped = (pinRects.entries + terminalRects.entries).firstOrNull { hit(it.value, x, contentY) }?.key
        if (tapped != null) {
            if (selected == null) {
                selected = tapped
                statusMessage = "Pilih terminal tujuan untuk ${pretty(tapped)}."
            } else if (selected == tapped) {
                selected = null
                statusMessage = "Pilihan terminal dibatalkan."
            } else {
                val a = selected!!
                val exists = wires.any { (it.from == a && it.to == tapped) || (it.from == tapped && it.to == a) }
                if (!exists) wires.add(Wire(a, tapped))
                selected = null
                checked = false
                statusMessage = if (exists) "Kabel tersebut sudah ada." else "Kabel berhasil dipasang."
            }
            invalidate()
        }
    }

    private fun checkCircuit() {
        selected = null
        val missing = expected.filter { need -> wires.none { same(it, need) } }
        val extra = wires.filter { wire -> expected.none { same(wire, it) } }
        checked = true
        passed = missing.isEmpty() && extra.isEmpty()
        statusMessage = when {
            passed -> "15 koneksi sesuai rancangan latihan. Status hijau."
            missing.isNotEmpty() && extra.isEmpty() -> "${missing.size} koneksi belum benar. Periksa daftar kabel."
            else -> "${missing.size} koneksi kurang, ${extra.size} kabel tidak sesuai."
        }
        invalidate()
    }

    private fun same(a: Wire, b: Wire) =
        (a.from == b.from && a.to == b.to) || (a.from == b.to && a.to == b.from)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x / density
        val y = event.y / density
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y; lastY = y; moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = y - lastY
                if (abs(y - downY) > 7f) moved = true
                if (moved) {
                    val maxScroll = max(0f, contentHeight + 70f - screenH)
                    scrollY = (scrollY - dy).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastY = y
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && abs(x - downX) < 12f) handleTap(x, y + scrollY)
                performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
