package id.noval.robotlab

import android.app.Activity
import android.content.Intent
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
private data class ResistorPlacement(val id: String, val value: String, val firstHole: String, val secondHole: String)
private data class CircuitSnapshot(val wires: List<Wire>, val resistors: List<ResistorPlacement>)
private data class CircuitValidation(
    val missingNets: List<String>,
    val shortedNets: List<String>,
    val resistorIssues: List<String>,
    val checkedNets: List<Pair<String, List<String>>>
) {
    val passed: Boolean get() = missingNets.isEmpty() && shortedNets.isEmpty() && resistorIssues.isEmpty()
}

private class NovalSimulatorView(context: android.content.Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinRects = mutableMapOf<String, RectF>()
    private val terminalRects = mutableMapOf<String, RectF>()
    private val breadboardHoleRects = mutableMapOf<String, RectF>()
    private val breadboardButtonRects = mutableMapOf<String, RectF>()
    private val wireRects = mutableListOf<Pair<RectF, Int>>()
    private val simButtonRects = mutableMapOf<String, RectF>()
    private val wires = mutableListOf<Wire>()
    private val resistorPlacements = mutableListOf<ResistorPlacement>()
    private val undoHistory = mutableListOf<CircuitSnapshot>()
    private var checkedValidation: CircuitValidation? = null
    private var placingResistorValue: String? = null
    private var placingResistorId: String? = null
    private var resistorFirstHole: String? = null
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
    private var ledActive = false
    private var buttonPressed = false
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

    // 30-pin ESP32 DevKit V1 style layout. GPIO34/35/36/39 are input-only.
    // Physical order for common DOIT ESP32 DevKit V1 30-pin boards, antenna at top / USB at bottom.
    private val leftPins = listOf("EN", "GPIO39", "GPIO36", "GPIO34", "GPIO35", "GPIO32", "GPIO33", "GPIO25", "GPIO26", "GPIO27", "GPIO14", "GPIO12", "GPIO13", "GND", "VIN5V")
    private val rightPins = listOf("GPIO23", "GPIO22", "GPIO1", "GPIO3", "GPIO21", "GPIO19", "GPIO18", "GPIO5", "GPIO17", "GPIO16", "GPIO4", "GPIO2", "GPIO15", "GND2", "3V3")

    private val modules = listOf(
        Module("OLED 0.96 INCI • SSD1306 I²C", "Layar status NOVAL • alamat umum 0x3C", listOf(
            Terminal("oled-vcc", "VCC", "power"), Terminal("oled-gnd", "GND", "ground"),
            Terminal("oled-sda", "SDA", "signal"), Terminal("oled-scl", "SCL", "signal")
        ), 126f),
        Module("HC-SR04 • SENSOR JARAK", "VCC 5V • ECHO 5V wajib melalui pembagi tegangan", listOf(
            Terminal("sonar-vcc", "VCC 5V", "power"), Terminal("sonar-gnd", "GND", "ground"),
            Terminal("sonar-trig", "TRIG", "signal"), Terminal("sonar-echo", "ECHO 5V", "signal")
        ), 132f),
        Module("SERVO MICRO SG90", "Kabel cokelat GND • merah +5V eksternal • oranye SIGNAL", listOf(
            Terminal("servo-vcc", "VCC 5V", "power"), Terminal("servo-gnd", "GND", "ground"),
            Terminal("servo-sig", "SIGNAL", "signal")
        ), 126f),
        Module("ACTIVE BUZZER MODULE • 3 PIN", "Modul aktif VCC/GND/IN • berbeda dari piezo 2-pin", listOf(
            Terminal("buzz-vcc", "VCC", "power"), Terminal("buzz-gnd", "GND", "ground"),
            Terminal("buzz-sig", "IN", "signal")
        ), 126f),
        Module("SUPLAI REGULATED DC 5V", "Catu eksternal servo • GND wajib disatukan dengan ESP32", listOf(
            Terminal("ext5-vcc", "+5V", "power"), Terminal("ext5-gnd", "GND", "ground")
        ), 116f),
        Module("LED INDIKATOR 5MM", "GPIO25 direct OR +5V → R3 → LED → NPN collector", listOf(
            Terminal("led-anode", "ANODA +", "signal"), Terminal("led-cathode", "KATODA −", "ground")
        ), 126f),
        Module("TRANSISTOR NPN • 2N2222", "B = basis • C = kolektor • E = emitor • saklar sisi GND", listOf(
            Terminal("npn-base", "B / BASIS", "signal"),
            Terminal("npn-collector", "C / KOLEKTOR", "signal"),
            Terminal("npn-emitter", "E / EMITOR", "ground")
        ), 132f),
        Module("TACTILE PUSH BUTTON 4-KAKI", "A1–A2 satu kontak • B1–B2 kontak lawan", listOf(
            Terminal("btn-a1", "A1", "signal"), Terminal("btn-a2", "A2", "signal"),
            Terminal("btn-b1", "B1", "signal"), Terminal("btn-b2", "B2", "signal")
        ), 126f)
    )

    // Required electrical nets. Breadboard holes on one internal metal strip resolve to one node.
    private val requiredNets = listOf(
        "3V3 / OLED + BUZZER" to listOf("esp-3V3", "oled-vcc", "buzz-vcc"),
        "COMMON GND / OLED + BUZZER + SENSOR + SERVO" to listOf(
            "esp-GND", "esp-GND2", "oled-gnd", "buzz-gnd", "sonar-gnd", "ext5-gnd", "servo-gnd"
        ),
        "I2C SDA" to listOf("esp-GPIO21", "oled-sda"),
        "I2C SCL" to listOf("esp-GPIO22", "oled-scl"),
        "HC-SR04 +5V" to listOf("esp-VIN5V", "sonar-vcc"),
        "HC-SR04 TRIG" to listOf("esp-GPIO26", "sonar-trig"),
        "SERVO +5V" to listOf("ext5-vcc", "servo-vcc"),
        "SERVO SIGNAL" to listOf("esp-GPIO18", "servo-sig"),
        "BUZZER SIGNAL" to listOf("esp-GPIO23", "buzz-sig")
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
        c.drawText(s, x, y, p)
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
        pinRects.clear(); terminalRects.clear(); breadboardHoleRects.clear()
        breadboardButtonRects.clear(); wireRects.clear(); simButtonRects.clear()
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
        txt(c, "ANDROID ROBOT SIMULATOR  •  v0.9.0", 64f, 45f, 9f, muted)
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

        val wiringTab = rect(16f, 264f, w / 3f - 6f, 306f)
        val simTab = rect(w / 3f + 3f, 264f, w * 2f / 3f - 3f, 306f)
        val threeDTab = rect(w * 2f / 3f + 6f, 264f, w - 16f, 306f)
        rr(c, wiringTab, 9f, if (activeTab == 0) Color.rgb(31, 109, 137) else panel, border)
        rr(c, simTab, 9f, if (activeTab == 1) Color.rgb(31, 109, 137) else panel, border)
        rr(c, threeDTab, 9f, Color.rgb(28, 85, 105), Color.rgb(53, 133, 157))
        centerTxt(c, "RANGKAIAN", wiringTab, 9f, text)
        centerTxt(c, "SIMULASI", simTab, 9f, text)
        centerTxt(c, "MEJA 3D", threeDTab, 9f, Color.WHITE)

        if (activeTab == 0) {
            txt(c, "MEJA PERAKITAN", 16f, 329f, 11f, cyan, true)
            txt(c, "Pasang kabel ke titik kontak, atau pilih resistor lalu dua lubang.", 16f, 346f, 9f, muted)
            drawEsp32(c, 16f, 359f, w - 32f, 218f)
            drawBreadboard(c, 16f, 592f, w - 32f, 240f)

            var y = 849f
            modules.forEachIndexed { index, module ->
                drawModule(c, module, 16f, y, w - 32f, index)
                y += module.height + 10f
            }
            txt(c, "PETUNJUK KESELAMATAN", 16f, y + 7f, 11f, yellow, true)
            rr(c, rect(16f, y + 18f, w - 16f, y + 152f), 10f, Color.rgb(37, 34, 27), Color.rgb(104, 83, 48))
            txt(c, "GPIO ESP32 memakai logika 3.3V; jangan beri sinyal 5V.", 28f, y + 40f, 9.2f, text, true)
            txt(c, "ECHO: R1 1kΩ seri → GPIO34; R2 1.5kΩ ke GND.", 28f, y + 58f, 8.2f, muted)
            txt(c, "Pembagi nominal 5V menghasilkan sekitar 3.0V.", 28f, y + 76f, 8.7f, muted)
            txt(c, "NPN: GPIO27 → R4 1kΩ → B; E → GND; C → LED.", 28f, y + 94f, 8.1f, muted)
            txt(c, "LED beban: +5V → R3 1kΩ → LED → kolektor.", 28f, y + 112f, 8.2f, muted)
            txt(c, "Servo tetap memakai 5V eksternal dan GND bersama.", 28f, y + 130f, 8.0f, muted)
            wireListTop = y + 200f
            contentHeight = wireListTop + max(1, wires.size) * 31f + resistorPlacements.size * 27f + 112f
        } else {
            drawSimulation(c, w)
        }
    }

    private fun breadboardNode(id: String): String? {
        val parts = id.split("-")
        if (parts.size < 3 || parts[0] != "bb") return null
        return when (parts[1]) {
            "hole" -> {
                if (parts.size != 4) return null
                val row = parts[2].uppercase()
                val column = parts[3].toIntOrNull() ?: return null
                when (row) {
                    "A", "B", "C", "D", "E" -> "strip-upper-$column"
                    "F", "G", "H", "I", "J" -> "strip-lower-$column"
                    else -> null
                }
            }
            "rail" -> {
                if (parts.size != 5) return null
                val section = parts[2]
                val polarity = parts[3]
                val column = parts[4].toIntOrNull() ?: return null
                val segment = if (column <= 7) 1 else 2
                "rail-$section-$polarity-$segment"
            }
            else -> null
        }
    }

    private fun drawBreadboard(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        // Mini solderless breadboard: 15 columns, two isolated 5-hole terminal banks,
        // and four power rails. Every rail is split between columns 7 and 8.
        val body = rect(x, y, x + w, y + h)
        rr(c, body, 13f, Color.rgb(221, 225, 220), Color.rgb(148, 160, 158))
        rr(c, rect(x + 5f, y + 5f, x + w - 5f, y + h - 5f), 10f, Color.rgb(235, 237, 232), Color.rgb(197, 204, 200))
        txt(c, "BREADBOARD MINI", x + 12f, y + 20f, 8.5f, Color.rgb(49, 66, 71), true)
        txt(c, "15 KOLOM • R1 1kΩ / R2 1.5kΩ / R3 & R4 1kΩ", x + 12f, y + 35f, 5.4f, Color.rgb(96, 109, 106))

        val r1 = rect(x + w - 158f, y + 7f, x + w - 123f, y + 29f)
        val r2 = rect(x + w - 119f, y + 7f, x + w - 84f, y + 29f)
        val r3 = rect(x + w - 80f, y + 7f, x + w - 45f, y + 29f)
        val r4 = rect(x + w - 41f, y + 7f, x + w - 6f, y + 29f)
        breadboardButtonRects["place-r1"] = r1
        breadboardButtonRects["place-r2"] = r2
        breadboardButtonRects["place-r3"] = r3
        breadboardButtonRects["place-r4"] = r4
        listOf("R1" to r1, "R2" to r2, "R3" to r3, "R4" to r4).forEach { (id, area) ->
            rr(c, area, 5f, if (placingResistorId == id) Color.rgb(219, 157, 79) else Color.rgb(193, 203, 198), Color.rgb(138, 151, 145))
            centerTxt(c, id, area, 7f, Color.rgb(33, 48, 52))
        }

        val gridLeft = x + 39f
        val gridRight = x + w - 25f
        val colStep = (gridRight - gridLeft) / 14f
        fun cx(col: Int) = gridLeft + (col - 1) * colStep

        // Four rail rows. Red is positive, blue is ground/negative. Each row has a physical break.
        val rails = listOf(
            Triple("top", "plus", y + 48f),
            Triple("top", "minus", y + 61f),
            Triple("bottom", "plus", y + 218f),
            Triple("bottom", "minus", y + 231f)
        )
        rails.forEach { (section, polarity, cy) ->
            val color = if (polarity == "plus") Color.rgb(205, 67, 65) else Color.rgb(65, 121, 170)
            for (segmentStart in listOf(1, 8)) {
                val segmentEnd = if (segmentStart == 1) 7 else 15
                stroke(Color.rgb(170, 180, 177), 0.8f)
                c.drawLine(cx(segmentStart), cy, cx(segmentEnd), cy, p)
                for (col in segmentStart..segmentEnd) {
                    val id = "bb-rail-$section-$polarity-$col"
                    val hit = rect(cx(col) - 5f, cy - 5f, cx(col) + 5f, cy + 5f)
                    breadboardHoleRects[id] = hit
                    terminalRects[id] = hit
                    fill(color); c.drawCircle(cx(col), cy, 2.7f, p)
                }
            }
            txt(c, if (polarity == "plus") "+" else "−", x + 12f, cy + 3f, 11f, color, true)
        }
        // Printed numbers along the upper terminal bank.
        for (col in 1..15 step 1) {
            txt(c, col.toString(), cx(col) - 2f, y + 77f, 5.5f, Color.rgb(102, 115, 113))
        }

        val topRows = listOf("A", "B", "C", "D", "E")
        val bottomRows = listOf("F", "G", "H", "I", "J")
        val topStart = y + 88f
        val bottomStart = y + 158f
        val rowStep = 10f

        topRows.forEachIndexed { index, row ->
            val cy = topStart + index * rowStep
            txt(c, row, x + 13f, cy + 2.5f, 7f, Color.rgb(85, 101, 100), true)
            for (col in 1..15) {
                val id = "bb-hole-$row-$col"
                val hit = rect(cx(col) - 4.7f, cy - 4.7f, cx(col) + 4.7f, cy + 4.7f)
                breadboardHoleRects[id] = hit
                terminalRects[id] = hit
                fill(if (selected == id || resistorFirstHole == id) Color.rgb(238, 153, 49) else Color.rgb(104, 116, 112))
                c.drawCircle(cx(col), cy, 2.5f, p)
                stroke(Color.rgb(250, 251, 246), 0.6f); c.drawCircle(cx(col), cy, 3.2f, p)
            }
        }

        // Deep center channel isolates A-E from F-J and visually represents the IC trench.
        rr(c, rect(x + 28f, y + 143f, x + w - 12f, y + 152f), 2f, Color.rgb(183, 190, 185))
        stroke(Color.rgb(135, 145, 141), 0.7f); c.drawLine(x + 32f, y + 147.5f, x + w - 15f, y + 147.5f, p)

        bottomRows.forEachIndexed { index, row ->
            val cy = bottomStart + index * rowStep
            txt(c, row, x + 13f, cy + 2.5f, 7f, Color.rgb(85, 101, 100), true)
            for (col in 1..15) {
                val id = "bb-hole-$row-$col"
                val hit = rect(cx(col) - 4.7f, cy - 4.7f, cx(col) + 4.7f, cy + 4.7f)
                breadboardHoleRects[id] = hit
                terminalRects[id] = hit
                fill(if (selected == id || resistorFirstHole == id) Color.rgb(238, 153, 49) else Color.rgb(104, 116, 112))
                c.drawCircle(cx(col), cy, 2.5f, p)
                stroke(Color.rgb(250, 251, 246), 0.6f); c.drawCircle(cx(col), cy, 3.2f, p)
            }
        }

        // Small red/blue ticks at the middle split: rails are NOT assumed continuous end-to-end.
        val splitX = (cx(7) + cx(8)) / 2f
        stroke(Color.rgb(220, 225, 219), 2.3f)
        rails.forEach { (_, _, cy) -> c.drawLine(splitX, cy - 4f, splitX, cy + 4f, p) }
        txt(c, "RAIL TERPISAH DI TENGAH", x + 12f, y + h - 4f, 5.5f, Color.rgb(96, 109, 106))

        resistorPlacements.forEach { drawResistorOnBreadboard(c, it) }
        if (resistorFirstHole != null) {
            val center = breadboardHoleRects[resistorFirstHole!!]?.let { point(it) }
            if (center != null) {
                fill(Color.rgb(246, 174, 65)); c.drawCircle(center.first, center.second, 5f, p)
            }
        }
        if (placingResistorValue != null) {
            txt(c, "PILIH 2 LUBANG UNTUK $placingResistorId $placingResistorValue", x + 12f, y + h - 16f, 7f, Color.rgb(150, 89, 31), true)
        }
    }

    private fun drawResistorOnBreadboard(c: Canvas, placement: ResistorPlacement) {
        val first = breadboardHoleRects[placement.firstHole] ?: return
        val second = breadboardHoleRects[placement.secondHole] ?: return
        val (x1, y1) = point(first)
        val (x2, y2) = point(second)
        val dx = x2 - x1
        val dy = y2 - y1
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        if (distance < 1f) return
        val angle = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val cx = (x1 + x2) / 2f
        val cy = (y1 + y2) / 2f
        val bodyLength = min(24f, max(12f, distance * 0.56f))
        c.save()
        c.translate(cx, cy)
        c.rotate(angle)
        stroke(Color.rgb(158, 123, 72), 1.2f)
        c.drawLine(-distance / 2f, 0f, -bodyLength / 2f, 0f, p)
        c.drawLine(bodyLength / 2f, 0f, distance / 2f, 0f, p)
        rr(c, rect(-bodyLength / 2f, -3.7f, bodyLength / 2f, 3.7f), 3f, Color.rgb(210, 185, 139), Color.rgb(138, 112, 77))
        val bands = when (placement.value) {
            "1kΩ" -> listOf(Color.rgb(115, 69, 39), Color.rgb(38, 42, 43), Color.rgb(185, 55, 42), Color.rgb(197, 157, 61))
            "1.5kΩ" -> listOf(Color.rgb(115, 69, 39), Color.rgb(74, 138, 74), Color.rgb(185, 55, 42), Color.rgb(197, 157, 61))
            else -> listOf(Color.rgb(185, 55, 42), Color.rgb(38, 42, 43), Color.rgb(185, 55, 42), Color.rgb(197, 157, 61))
        }
        val offsets = listOf(-bodyLength * .30f, -bodyLength * .10f, bodyLength * .10f, bodyLength * .30f)
        offsets.forEachIndexed { index, offset ->
            fill(bands[index])
            c.drawRect(offset - 0.8f, -3.5f, offset + 0.8f, 3.5f, p)
        }
        c.restore()
        txt(c, placement.id, cx - 4f, cy - 6f, 5f, Color.rgb(65, 70, 58), true)
    }

    private fun buildConnectivity(): Map<String, String> {
        val allIds = mutableSetOf<String>()
        wires.forEach { allIds.add(it.from); allIds.add(it.to) }
        requiredNets.forEach { allIds.addAll(it.second) }
        allIds.addAll(modules.flatMap { module -> module.terminals.map { it.id } })
        allIds.addAll(listOf("esp-GPIO25", "esp-GPIO27", "esp-GPIO33"))
        // Register every actual terminal on the mini breadboard.
        for (column in 1..15) {
            listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J").forEach { row ->
                allIds.add("bb-hole-$row-$column")
            }
            listOf(
                "bb-rail-top-plus-$column", "bb-rail-top-minus-$column",
                "bb-rail-bottom-plus-$column", "bb-rail-bottom-minus-$column"
            ).forEach { allIds.add(it) }
        }

        val parent = mutableMapOf<String, String>()
        allIds.forEach { parent[it] = it }

        fun root(value: String): String {
            val current = parent[value] ?: value
            if (current == value) return value
            val resolved = root(current)
            parent[value] = resolved
            return resolved
        }
        fun join(a: String, b: String) {
            if (!parent.containsKey(a)) parent[a] = a
            if (!parent.containsKey(b)) parent[b] = b
            val rootA = root(a)
            val rootB = root(b)
            if (rootA != rootB) parent[rootB] = rootA
        }

        // The five upper holes and five lower holes in each numbered column form separate strips.
        val boardGroups = allIds.mapNotNull { id -> breadboardNode(id)?.let { it to id } }
            .groupBy({ it.first }, { it.second })
        boardGroups.values.forEach { holes ->
            if (holes.size > 1) {
                val first = holes.first()
                holes.drop(1).forEach { join(first, it) }
            }
        }
        // Multiple GND header pins on the same ESP32 DevKit PCB are internally common.
        join("esp-GND", "esp-GND2")
        // The duplicate pins on each side of a 4-leg tactile switch are internally common.
        // The normally-open contact between the two sides is not joined during validation.
        join("btn-a1", "btn-a2")
        join("btn-b1", "btn-b2")
        // Jumper wires make the two endpoints electrically continuous.
        wires.forEach { join(it.from, it.to) }
        return allIds.associateWith { root(it) }
    }

    private fun isConnected(roots: Map<String, String>, a: String, b: String): Boolean =
        (roots[a] ?: a) == (roots[b] ?: b)

    private fun activeButtonOrientation(roots: Map<String, String>): Pair<String, String>? {
        val buttonRequested = wires.any { it.from.startsWith("btn-") || it.to.startsWith("btn-") }
        if (!buttonRequested) return null
        val options = listOf("btn-a1" to "btn-b1", "btn-b1" to "btn-a1")
        fun score(option: Pair<String, String>): Int {
            var result = 0
            if (isConnected(roots, "esp-GPIO33", option.first)) result++
            if (isConnected(roots, option.second, "esp-GND2")) result++
            return result
        }
        return options.maxByOrNull { score(it) }
    }

    private fun activeOptionalNets(roots: Map<String, String>): List<Pair<String, List<String>>> {
        val extra = mutableListOf<Pair<String, List<String>>>()
        val npnRequested = resistorPlacements.any { it.id == "R4" } ||
            wires.any { it.from.startsWith("npn-") || it.to.startsWith("npn-") }
        val ledRequested = npnRequested || resistorPlacements.any { it.id == "R3" } ||
            wires.any { it.from.startsWith("led-") || it.to.startsWith("led-") }
        val r3 = resistorPlacements.firstOrNull { it.id == "R3" && it.value == "1kΩ" }
        if (npnRequested) {
            if (r3 != null && breadboardNode(r3.firstHole) != breadboardNode(r3.secondHole)) {
                val loadOptions = listOf(listOf(r3.firstHole, r3.secondHole), listOf(r3.secondHole, r3.firstHole))
                fun loadScore(option: List<String>): Int {
                    var score = 0
                    if (isConnected(roots, "ext5-vcc", option[0])) score++
                    if (isConnected(roots, option[1], "led-anode")) score++
                    return score
                }
                val load = loadOptions.maxByOrNull { loadScore(it) }
                if (load != null) {
                    extra.add("NPN LOAD SUPPLY / R3 INPUT" to listOf("ext5-vcc", load[0]))
                    extra.add("NPN LOAD / LED ANODE" to listOf(load[1], "led-anode"))
                }
            }
            val r4 = resistorPlacements.firstOrNull { it.id == "R4" && it.value == "1kΩ" }
            if (r4 != null && breadboardNode(r4.firstHole) != breadboardNode(r4.secondHole)) {
                val baseOptions = listOf(listOf(r4.firstHole, r4.secondHole), listOf(r4.secondHole, r4.firstHole))
                fun baseScore(option: List<String>): Int {
                    var score = 0
                    if (isConnected(roots, "esp-GPIO27", option[0])) score++
                    if (isConnected(roots, option[1], "npn-base")) score++
                    return score
                }
                val base = baseOptions.maxByOrNull { baseScore(it) }
                if (base != null) {
                    extra.add("NPN BASE DRIVER / GPIO27" to listOf("esp-GPIO27", base[0]))
                    extra.add("NPN BASE / R4 OUTPUT" to listOf(base[1], "npn-base"))
                }
            }
            extra.add("NPN COLLECTOR / LED CATHODE" to listOf("npn-collector", "led-cathode"))
        } else if (ledRequested) {
            if (r3 != null && breadboardNode(r3.firstHole) != breadboardNode(r3.secondHole)) {
                val options = listOf(listOf(r3.firstHole, r3.secondHole), listOf(r3.secondHole, r3.firstHole))
                fun score(option: List<String>): Int {
                    var result = 0
                    if (isConnected(roots, "esp-GPIO25", option[0])) result++
                    if (isConnected(roots, option[1], "led-anode")) result++
                    return result
                }
                val best = options.maxByOrNull { score(it) }
                if (best != null) {
                    extra.add("LED DRIVER / GPIO25" to listOf("esp-GPIO25", best[0]))
                    extra.add("LED ANODE / R3 OUTPUT" to listOf(best[1], "led-anode"))
                }
            }
        }
        activeButtonOrientation(roots)?.let { orientation ->
            extra.add("BUTTON INPUT / GPIO33" to listOf("esp-GPIO33", orientation.first))
        }
        return extra
    }

    private fun validateCircuit(): CircuitValidation {
        val roots = buildConnectivity()
        val resistorIssues = mutableListOf<String>()
        val r1 = resistorPlacements.firstOrNull { it.id == "R1" && it.value == "1kΩ" }
        val r2 = resistorPlacements.firstOrNull { it.id == "R2" && it.value == "1.5kΩ" }
        val r3 = resistorPlacements.firstOrNull { it.id == "R3" }
        val r4 = resistorPlacements.firstOrNull { it.id == "R4" }
        val npnRequested = resistorPlacements.any { it.id == "R4" } ||
            wires.any { it.from.startsWith("npn-") || it.to.startsWith("npn-") }
        val ledRequested = npnRequested || resistorPlacements.any { it.id == "R3" } ||
            wires.any { it.from.startsWith("led-") || it.to.startsWith("led-") }
        val buttonOrientation = activeButtonOrientation(roots)
        val buttonRequested = buttonOrientation != null

        if (r1 == null) resistorIssues.add("Resistor R1 1kΩ belum dipasang.")
        if (r2 == null) resistorIssues.add("Resistor R2 1.5kΩ belum dipasang.")
        if (resistorPlacements.count { it.id == "R1" } > 1) resistorIssues.add("R1 terpasang lebih dari satu kali.")
        if (resistorPlacements.count { it.id == "R2" } > 1) resistorIssues.add("R2 terpasang lebih dari satu kali.")
        if (ledRequested) {
            if (r3 == null) resistorIssues.add("Resistor R3 1kΩ seri LED belum dipasang.")
            else {
                if (r3.value != "1kΩ") resistorIssues.add("Nilai R3 untuk LED harus 1kΩ pada latihan ini.")
                if (breadboardNode(r3.firstHole) == breadboardNode(r3.secondHole)) {
                    resistorIssues.add("Kedua kaki R3 berada pada strip yang sama; resistor tersingkat.")
                }
            }
            if (resistorPlacements.count { it.id == "R3" } > 1) resistorIssues.add("R3 terpasang lebih dari satu kali.")
        }
        if (npnRequested) {
            if (r4 == null) resistorIssues.add("Resistor R4 1kΩ untuk basis transistor belum dipasang.")
            else {
                if (r4.value != "1kΩ") resistorIssues.add("Nilai R4 untuk basis NPN harus 1kΩ.")
                if (breadboardNode(r4.firstHole) == breadboardNode(r4.secondHole)) {
                    resistorIssues.add("Kedua kaki R4 berada pada strip yang sama; resistor basis tersingkat.")
                }
            }
            if (resistorPlacements.count { it.id == "R4" } > 1) resistorIssues.add("R4 terpasang lebih dari satu kali.")
        }

        var dividerOption: List<String>? = null
        if (r1 != null && r2 != null) {
            val a1 = breadboardNode(r1.firstHole)
            val b1 = breadboardNode(r1.secondHole)
            val a2 = breadboardNode(r2.firstHole)
            val b2 = breadboardNode(r2.secondHole)
            if (a1 == b1) resistorIssues.add("Kedua kaki R1 berada pada strip yang sama; resistor tersingkat.")
            if (a2 == b2) resistorIssues.add("Kedua kaki R2 berada pada strip yang sama; resistor tersingkat.")

            val options = listOf(
                listOf(r1.firstHole, r1.secondHole, r2.firstHole, r2.secondHole),
                listOf(r1.firstHole, r1.secondHole, r2.secondHole, r2.firstHole),
                listOf(r1.secondHole, r1.firstHole, r2.firstHole, r2.secondHole),
                listOf(r1.secondHole, r1.firstHole, r2.secondHole, r2.firstHole)
            )
            fun score(option: List<String>): Int {
                var result = 0
                if (isConnected(roots, "sonar-echo", option[0])) result++
                if (isConnected(roots, option[1], "esp-GPIO34")) result++
                if (isConnected(roots, option[1], option[2])) result++
                if (isConnected(roots, option[3], "esp-GND2")) result++
                return result
            }
            dividerOption = options.maxByOrNull { score(it) }
            if (dividerOption == null || score(dividerOption!!) < 4) {
                resistorIssues.add("Jalur pembagi belum lengkap: ECHO → R1 → GPIO34/titik tengah → R2 → GND.")
            }
        }

        // The resistor's two legs remain separate electrical nets. A resistor is not a wire/short.
        val netsForCheck = requiredNets.toMutableList()
        if (dividerOption != null) {
            val option = dividerOption!!
            val groundIndex = netsForCheck.indexOfFirst { it.first == "COMMON GND / OLED + BUZZER + SENSOR + SERVO" }
            if (groundIndex >= 0) {
                val groundNet = netsForCheck[groundIndex]
                netsForCheck[groundIndex] = groundNet.first to (groundNet.second + option[3])
            }
            netsForCheck.add("HC-SR04 ECHO / R1 INPUT" to listOf("sonar-echo", option[0]))
            netsForCheck.add("DIVIDER MIDPOINT / GPIO34" to listOf(option[1], option[2], "esp-GPIO34"))
        }

        // Direct LED mode returns its cathode to GND. NPN low-side mode returns emitter to GND.
        val commonGroundIndex = netsForCheck.indexOfFirst { it.first == "COMMON GND / OLED + BUZZER + SENSOR + SERVO" }
        if (commonGroundIndex >= 0 && (ledRequested || buttonRequested || npnRequested)) {
            val groundNet = netsForCheck[commonGroundIndex]
            val extraGroundPins = mutableListOf<String>()
            if (ledRequested && !npnRequested) extraGroundPins.add("led-cathode")
            if (npnRequested) extraGroundPins.add("npn-emitter")
            buttonOrientation?.let { extraGroundPins.add(it.second) }
            netsForCheck[commonGroundIndex] = groundNet.first to (groundNet.second + extraGroundPins)
        }
        netsForCheck.addAll(activeOptionalNets(roots))

        val missing = netsForCheck.filter { (_, members) ->
            members.drop(1).any { !isConnected(roots, members.first(), it) }
        }.map { it.first }

        val shorts = mutableListOf<String>()
        for (i in netsForCheck.indices) {
            for (j in i + 1 until netsForCheck.size) {
                val rootsA = netsForCheck[i].second.map { roots[it] ?: it }.toSet()
                val rootsB = netsForCheck[j].second.map { roots[it] ?: it }.toSet()
                if (rootsA.intersect(rootsB).isNotEmpty()) {
                    shorts.add("${netsForCheck[i].first} terhubung singkat dengan ${netsForCheck[j].first}")
                }
            }
        }

        if (isConnected(roots, "sonar-echo", "esp-GPIO34")) {
            shorts.add("ECHO 5V HC-SR04 tersambung langsung ke GPIO34; pembagi tegangan ter-bypass.")
        }
        if (isConnected(roots, "sonar-echo", "esp-GND2")) {
            shorts.add("Sinyal ECHO tersambung ke GND.")
        }

        return CircuitValidation(missing, shorts.distinct(), resistorIssues, netsForCheck)
    }

    private fun wireCheckedColor(wire: Wire): Int? {
        val roots = buildConnectivity()
        val wireRootA = roots[wire.from] ?: wire.from
        val wireRootB = roots[wire.to] ?: wire.to
        val activeNets = checkedValidation?.checkedNets ?: requiredNets
        val touchedNets = activeNets.indices.filter { index ->
            activeNets[index].second.any { member ->
                val root = roots[member] ?: member
                root == wireRootA || root == wireRootB
            }
        }
        return when {
            touchedNets.size > 1 -> red
            touchedNets.size == 1 -> green
            else -> null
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

        rr(c, rect(16f, 791f, w - 16f, 896f), 12f, panel, border)
        txt(c, "INPUT DIGITAL • LED / DRIVER NPN", 28f, 816f, 10f, cyan, true)
        fill(if (ledActive) Color.rgb(248, 190, 54) else Color.rgb(78, 91, 108))
        c.drawCircle(39f, 852f, 9f, p)
        stroke(if (ledActive) Color.rgb(255, 224, 130) else Color.rgb(126, 140, 157), 1.5f)
        c.drawCircle(39f, 852f, 10.5f, p)
        txt(c, if (ledActive) "LED ON" else "LED OFF", 57f, 856f, 10f, if (ledActive) yellow else muted, true)
        txt(c, "NPN GPIO27: ${if (ledActive) "BASE HIGH / ON" else "BASE LOW / OFF"}", 57f, 874f, 7.6f, if (ledActive) green else muted, true)
        txt(c, "TOMBOL GPIO33", w * .48f, 842f, 8f, muted, true)
        simButton(c, "button-toggle", if (buttonPressed) "LEPASKAN" else "TEKAN", w - 119f, 850f, w - 24f, 883f, Color.rgb(52, 72, 94))
        txt(c, "INPUT_PULLUP • ditekan = LOW", 28f, 889f, 7.5f, muted)

        rr(c, rect(16f, 908f, w - 16f, 1081f), 12f, Color.rgb(9, 16, 27), border)
        txt(c, "LOGIKA DEMO ARDUINO", 28f, 933f, 10f, cyan, true)
        txt(c, "bool obstacle = distanceCm < 20;", 28f, 959f, 9f, text)
        txt(c, "servo.write(obstacle ? 90 : 0);", 28f, 978f, 9f, text)
        txt(c, "digitalWrite(BUZZER, obstacle);", 28f, 997f, 9f, text)
        txt(c, "digitalWrite(NPN_BASE, obstacle || buttonPressed);", 28f, 1016f, 8.1f, text)
        txt(c, "// INPUT_PULLUP: tombol ditekan = LOW", 28f, 1035f, 8.4f, muted)

        rr(c, rect(16f, 1093f, w - 16f, 1175f), 12f, if (simulationRunning) Color.rgb(15, 49, 45) else panel, if (simulationRunning) Color.rgb(35, 128, 98) else border)
        txt(c, if (simulationRunning) "DEMO DIJALANKAN" else "STATUS SIMULASI", 28f, 1119f, 10f, if (simulationRunning) green else muted, true)
        txt(c, simulationLog.take(52), 28f, 1144f, 10f, text)
        txt(c, "Catatan: demo Kotlin, bukan eksekusi sketch C++.", 28f, 1162f, 8f, muted)
        contentHeight = 1205f
    }

    private fun simButton(c: Canvas, id: String, label: String, l: Float, t: Float, r: Float, b: Float, color: Int) {
        val bounds = rect(l, t, r, b)
        simButtonRects[id] = bounds
        rr(c, bounds, 8f, color, border)
        centerTxt(c, label, bounds, 9f, text)
    }

    private fun runDemo() {
        val validation = validateCircuit()
        if (!validation.passed) {
            simulationRunning = false
            simulationError = true
            simulationLog = validation.shortedNets.firstOrNull()
                ?: validation.resistorIssues.firstOrNull()
                ?: "Jaringan belum lengkap: ${validation.missingNets.joinToString(", ")}."
            statusMessage = simulationLog
            invalidate()
            return
        }
        simulationError = false
        simulationRunning = true
        val obstacleDetected = distanceCm < 20
        ledActive = obstacleDetected || buttonPressed
        if (obstacleDetected) {
            servoAngle = 90
            buzzerActive = true
            oledLine1 = "HALANGAN!"
            simulationLog = "Jarak $distanceCm cm: servo buka, buzzer dan LED aktif."
        } else {
            servoAngle = 0
            buzzerActive = false
            oledLine1 = if (buttonPressed) "TOMBOL AKTIF" else "JALUR AMAN"
            simulationLog = if (buttonPressed) "Tombol GPIO33 ditekan: LED indikator ON." else "Jarak $distanceCm cm: servo tutup, buzzer mati."
        }
        oledLine2 = "Jarak: $distanceCm cm"
        statusMessage = simulationLog
        invalidate()
    }

    private fun drawEsp32(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        // Detailed native 2D top-view artwork inspired by a 30-pin ESP32 DevKit V1.
        rr(c, rect(x, y, x + w, y + h), 12f, Color.rgb(19, 91, 76), Color.rgb(78, 158, 135))
        rr(c, rect(x + 5f, y + 5f, x + w - 5f, y + h - 5f), 9f, Color.rgb(17, 78, 67), Color.rgb(37, 119, 102))
        listOf(Pair(x + 12f, y + 12f), Pair(x + w - 12f, y + 12f),
            Pair(x + 12f, y + h - 12f), Pair(x + w - 12f, y + h - 12f)).forEach {
            fill(Color.rgb(199, 180, 124)); c.drawCircle(it.first, it.second, 4.2f, p)
            fill(Color.rgb(17, 28, 35)); c.drawCircle(it.first, it.second, 2.2f, p)
        }
        txt(c, "ESP32 DEVKIT V1", x + 28f, y + 20f, 11f, text, true)
        txt(c, "ESP-WROOM-32 • 30 PIN", x + 28f, y + 33f, 8f, Color.rgb(174, 221, 201), true)

        val shield = rect(x + w * .365f, y + 49f, x + w * .635f, y + 143f)
        rr(c, shield, 6f, Color.rgb(142, 151, 153), Color.rgb(218, 222, 217))
        rr(c, rect(shield.left + 4f, shield.top + 4f, shield.right - 4f, shield.bottom - 4f), 4f, Color.rgb(112, 123, 127), Color.rgb(183, 190, 187))
        txt(c, "ESP-WROOM", shield.left + 10f, shield.top + 28f, 8f, Color.rgb(27, 38, 43), true)
        txt(c, "32", shield.left + 30f, shield.top + 43f, 15f, Color.rgb(26, 39, 43), true)
        stroke(Color.rgb(220, 201, 130), 1f)
        for (i in 0..4) c.drawLine(shield.left + 11f, shield.bottom - 10f + i * 1.5f, shield.right - 11f, shield.bottom - 10f + i * 1.5f, p)
        fill(Color.rgb(35, 47, 54)); c.drawCircle(x + w * .32f, y + 95f, 6f, p)
        fill(Color.rgb(35, 47, 54)); c.drawCircle(x + w * .68f, y + 95f, 6f, p)

        val usb = rect(x + w * .425f, y + h - 33f, x + w * .575f, y + h - 8f)
        rr(c, usb, 4f, Color.rgb(183, 190, 194), Color.rgb(236, 239, 237))
        rr(c, rect(usb.left + 5f, usb.top + 5f, usb.right - 5f, usb.bottom - 4f), 2f, Color.rgb(58, 68, 74))
        val en = rect(x + w * .29f, y + h - 28f, x + w * .35f, y + h - 18f)
        val boot = rect(x + w * .65f, y + h - 28f, x + w * .71f, y + h - 18f)
        rr(c, en, 2f, Color.rgb(38, 48, 53), Color.rgb(165, 177, 173))
        rr(c, boot, 2f, Color.rgb(38, 48, 53), Color.rgb(165, 177, 173))
        txt(c, "EN", en.left, en.top - 3f, 6f, muted, true)
        txt(c, "BOOT", boot.left - 2f, boot.top - 3f, 6f, muted, true)

        val startY = y + 49f
        val pitch = 9.3f
        leftPins.forEachIndexed { i, name ->
            val cy = startY + i * pitch
            pinRects["esp-$name"] = rect(x + 3f, cy - 5f, x + 24f, cy + 5f)
            val isGnd = name == "GND"
            val isPower = name == "VIN5V"
            rr(c, rect(x + 8f, cy - 3.2f, x + 15f, cy + 3.2f), 2f,
                if ("esp-$name" == selected) Color.WHITE else if (isGnd) Color.rgb(94, 100, 107) else if (isPower) Color.rgb(220, 174, 77) else Color.rgb(201, 177, 111))
            txt(c, if (name == "VIN5V") "VIN/5V" else name, x + 19f, cy + 2.6f, if (name.length > 5) 6.2f else 7f,
                if ("esp-$name" == selected) Color.WHITE else Color.rgb(228, 239, 221), isPower)
        }
        rightPins.forEachIndexed { i, name ->
            val cy = startY + i * pitch
            pinRects["esp-$name"] = rect(x + w - 24f, cy - 5f, x + w - 3f, cy + 5f)
            val isGround = name.startsWith("GND")
            val isPower = name == "3V3"
            rr(c, rect(x + w - 15f, cy - 3.2f, x + w - 8f, cy + 3.2f), 2f,
                if ("esp-$name" == selected) Color.WHITE else if (isGround) Color.rgb(94, 100, 107) else if (isPower) Color.rgb(220, 174, 77) else Color.rgb(201, 177, 111))
            val label = if (name == "VIN5V") "VIN/5V" else name
            p.textAlign = Paint.Align.RIGHT
            txt(c, label, x + w - 19f, cy + 2.6f, if (name.length > 5) 6.2f else 7f,
                if ("esp-$name" == selected) Color.WHITE else Color.rgb(228, 239, 221), isPower)
            p.textAlign = Paint.Align.LEFT
        }
        txt(c, "GPIO34/35/36/39: INPUT ONLY", x + 28f, y + h - 10f, 6f, Color.rgb(171, 210, 189))
    }

    private fun drawPin(c: Canvas, r: RectF, label: String, kind: String, isSelected: Boolean) {
        val color = when (kind) { "power" -> yellow; "ground" -> Color.rgb(68, 81, 98); else -> Color.rgb(190, 213, 221) }
        rr(c, r, 5f, if (isSelected) Color.rgb(255, 221, 139) else color, if (isSelected) Color.WHITE else null)
        centerTxt(c, label, r, 8f, if (kind == "ground") Color.WHITE else Color.rgb(19, 34, 45))
    }

    private fun drawModule(c: Canvas, m: Module, x: Float, y: Float, w: Float, index: Int) {
        rr(c, rect(x, y, x + w, y + m.height), 11f, Color.rgb(20, 31, 43), border)
        rr(c, rect(x + 3f, y + 3f, x + w - 3f, y + m.height - 3f), 9f, Color.rgb(18, 29, 41), Color.rgb(37, 54, 70))
        txt(c, m.title, x + 11f, y + 18f, 10f, text, true)
        txt(c, m.description.take(72), x + 11f, y + 32f, 7.5f, muted)
        drawModuleArtwork(c, m, x, y, w)
        val count = m.terminals.size
        val gap = 5f
        val usable = w - 20f
        val tw = min((usable - (count - 1) * gap) / count, if (count == 4) 69f else 82f)
        val total = count * tw + (count - 1) * gap
        val sx = x + (w - total) / 2f
        m.terminals.forEachIndexed { i, t ->
            val l = sx + i * (tw + gap)
            val r = rect(l, y + m.height - 30f, l + tw, y + m.height - 7f)
            terminalRects[t.id] = r
            val fillColor = when (t.kind) {
                "power" -> Color.rgb(218, 166, 71)
                "ground" -> Color.rgb(66, 78, 91)
                else -> Color.rgb(61, 137, 160)
            }
            rr(c, r, 5f, if (selected == t.id) Color.rgb(255, 224, 144) else fillColor,
                if (selected == t.id) Color.WHITE else Color.rgb(104, 139, 151))
            centerTxt(c, t.label, r, if (t.label.length > 7) 6.8f else 8f,
                if (t.kind == "ground") Color.WHITE else Color.rgb(12, 28, 38))
        }
    }

    private fun drawModuleArtwork(c: Canvas, m: Module, x: Float, y: Float, w: Float) {
        val key = m.title
        when {
            key.startsWith("OLED") -> {
                val board = rect(x + w * .32f, y + 45f, x + w * .68f, y + m.height - 39f)
                rr(c, board, 5f, Color.rgb(27, 72, 83), Color.rgb(73, 151, 158))
                rr(c, rect(board.left + 9f, board.top + 4f, board.right - 9f, board.bottom - 7f), 3f, Color.rgb(1, 13, 21), Color.rgb(38, 102, 118))
                txt(c, "NOVAL", board.left + 17f, board.top + 20f, 9f, Color.rgb(83, 226, 231), true)
                txt(c, "0.96 OLED", board.left + 13f, board.top + 30f, 5.5f, Color.rgb(111, 183, 195))
                fill(Color.rgb(213, 184, 118))
                c.drawCircle(board.left + 4f, board.top + 4f, 1.6f, p)
                c.drawCircle(board.right - 4f, board.top + 4f, 1.6f, p)
            }
            key.startsWith("HC-SR04") -> {
                val board = rect(x + w * .30f, y + 49f, x + w * .70f, y + m.height - 39f)
                rr(c, board, 4f, Color.rgb(30, 110, 133), Color.rgb(93, 183, 196))
                for (i in 0..1) {
                    val cx = board.left + 26f + i * (board.width() - 52f)
                    fill(Color.rgb(150, 161, 166)); c.drawCircle(cx, board.centerY(), 18f, p)
                    stroke(Color.rgb(220, 225, 225), 2f); c.drawCircle(cx, board.centerY(), 15f, p)
                    stroke(Color.rgb(92, 103, 111), 1f); c.drawCircle(cx, board.centerY(), 10f, p)
                    fill(Color.rgb(77, 87, 94)); c.drawCircle(cx, board.centerY(), 4f, p)
                }
                txt(c, "ULTRASONIC", board.left + 8f, board.bottom - 3f, 5f, Color.WHITE, true)
            }
            key.startsWith("PEMBAGI") -> {
                val card = rect(x + 26f, y + 50f, x + w - 26f, y + m.height - 39f)
                rr(c, card, 5f, Color.rgb(48, 67, 59), Color.rgb(105, 138, 115))
                drawResistor(c, x + w * .32f, card.top + 9f, "1kΩ")
                drawResistor(c, x + w * .68f, card.bottom - 9f, "2kΩ")
                txt(c, "ECHO → GPIO34", card.left + 10f, card.centerY() + 2f, 6f, Color.rgb(216, 233, 218), true)
            }
            key.startsWith("SERVO") -> {
                val body = rect(x + w * .39f, y + 48f, x + w * .61f, y + m.height - 39f)
                rr(c, body, 6f, Color.rgb(42, 101, 169), Color.rgb(116, 173, 223))
                rr(c, rect(body.left + 5f, body.top + 5f, body.right - 5f, body.bottom - 5f), 4f, Color.rgb(54, 123, 193), Color.rgb(147, 190, 226))
                fill(Color.rgb(224, 226, 217)); c.drawCircle(body.centerX(), body.top + 8f, 7f, p)
                stroke(Color.rgb(250, 250, 242), 3f)
                c.drawLine(body.centerX() - 12f, body.top + 8f, body.centerX() + 12f, body.top + 8f, p)
                c.drawLine(body.centerX(), body.top - 2f, body.centerX(), body.top + 18f, p)
                fill(Color.rgb(223, 169, 63)); c.drawCircle(body.centerX(), body.top + 8f, 2f, p)
            }
            key.startsWith("ACTIVE BUZZER") -> {
                val board = rect(x + w * .34f, y + 48f, x + w * .66f, y + m.height - 39f)
                rr(c, board, 4f, Color.rgb(27, 105, 71), Color.rgb(86, 156, 113))
                rr(c, rect(board.centerX() - 18f, board.top + 3f, board.centerX() + 18f, board.bottom - 3f), 15f, Color.rgb(31, 37, 40), Color.rgb(157, 164, 159))
                stroke(Color.rgb(98, 111, 113), 1f)
                for (i in -1..1) c.drawLine(board.centerX() - 10f, board.centerY() + i * 4f, board.centerX() + 10f, board.centerY() + i * 4f, p)
                fill(Color.rgb(221, 68, 57)); c.drawCircle(board.right - 7f, board.top + 7f, 2.5f, p)
            }
            key.startsWith("SUPLAI") -> {
                val board = rect(x + w * .34f, y + 48f, x + w * .66f, y + m.height - 39f)
                rr(c, board, 4f, Color.rgb(34, 72, 109), Color.rgb(92, 148, 189))
                rr(c, rect(board.left + 3f, board.top + 5f, board.left + 18f, board.bottom - 5f), 2f, Color.rgb(199, 144, 49), Color.rgb(235, 189, 92))
                rr(c, rect(board.right - 18f, board.top + 5f, board.right - 3f, board.bottom - 5f), 2f, Color.rgb(199, 144, 49), Color.rgb(235, 189, 92))
                txt(c, "DC 5V", board.left + 22f, board.centerY() + 3f, 7f, Color.WHITE, true)
            }
            key.startsWith("TRANSISTOR NPN") -> {
                val body = rect(x + w * .43f, y + 48f, x + w * .57f, y + m.height - 42f)
                rr(c, body, 13f, Color.rgb(31, 35, 40), Color.rgb(120, 133, 142))
                fill(Color.rgb(213, 219, 208)); c.drawCircle(body.centerX() - 7f, body.top + 12f, 2f, p)
                stroke(Color.rgb(183, 193, 190), 2f)
                val baseY = body.centerY()
                c.drawLine(body.left - 16f, baseY, body.left + 2f, baseY, p)
                c.drawLine(body.centerX() - 4f, body.bottom - 4f, body.centerX() - 4f, y + m.height - 29f, p)
                c.drawLine(body.centerX() + 4f, body.bottom - 4f, body.centerX() + 4f, y + m.height - 29f, p)
                txt(c, "2N2222 • B C E", x + w * .34f, y + m.height - 35f, 6f, muted, true)
                txt(c, if (ledActive) "SWITCH ON" else "SWITCH OFF", x + w * .36f, y + 43f, 6f, if (ledActive) green else muted, true)
            }
            key.startsWith("LED INDIKATOR") -> {
                val cx = x + w / 2f
                val cy = y + 68f
                stroke(Color.rgb(181, 192, 198), 2f)
                c.drawLine(cx - 7f, cy + 10f, cx - 12f, y + m.height - 35f, p)
                c.drawLine(cx + 7f, cy + 10f, cx + 12f, y + m.height - 35f, p)
                fill(if (ledActive) Color.rgb(255, 205, 67) else Color.rgb(178, 54, 51))
                c.drawCircle(cx, cy, 13f, p)
                stroke(Color.rgb(255, 227, 166), 1.5f); c.drawCircle(cx, cy, 13f, p)
                fill(Color.argb(150, 255, 255, 255)); c.drawCircle(cx - 4f, cy - 5f, 3f, p)
                txt(c, if (ledActive) "MENYALA" else "LED 5MM", cx - 23f, cy + 25f, 6f, muted, true)
            }
            key.startsWith("TACTILE PUSH BUTTON") -> {
                val board = rect(x + w * .34f, y + 48f, x + w * .66f, y + m.height - 42f)
                rr(c, board, 5f, Color.rgb(65, 72, 81), Color.rgb(142, 153, 163))
                rr(c, rect(board.centerX() - 16f, board.top + 3f, board.centerX() + 16f, board.bottom - 3f), 5f, Color.rgb(185, 58, 54), Color.rgb(235, 123, 109))
                fill(Color.rgb(239, 143, 124)); c.drawCircle(board.centerX(), board.centerY(), 5f, p)
                stroke(Color.rgb(187, 196, 200), 2f)
                val leadXs = listOf(x + w * .35f, x + w * .43f, x + w * .57f, x + w * .65f)
                leadXs.forEach { lx -> c.drawLine(lx, board.bottom, lx, y + m.height - 30f, p) }
                txt(c, "A", board.left - 3f, board.bottom + 7f, 6f, muted, true)
                txt(c, "B", board.right - 4f, board.bottom + 7f, 6f, muted, true)
            }
        }
    }

    private fun drawResistor(c: Canvas, cx: Float, cy: Float, label: String) {
        stroke(Color.rgb(205, 185, 132), 1.3f)
        c.drawLine(cx - 45f, cy, cx - 30f, cy, p)
        c.drawLine(cx + 30f, cy, cx + 45f, cy, p)
        val body = rect(cx - 30f, cy - 4.5f, cx + 30f, cy + 4.5f)
        rr(c, body, 4f, Color.rgb(205, 180, 129), Color.rgb(236, 218, 177))
        val bands = when (label) {
            "1kΩ" -> listOf(Color.rgb(115, 69, 39), Color.rgb(38, 42, 43), Color.rgb(185, 55, 42), Color.rgb(197, 157, 61))
            "1.5kΩ" -> listOf(Color.rgb(115, 69, 39), Color.rgb(74, 138, 74), Color.rgb(185, 55, 42), Color.rgb(197, 157, 61))
            else -> listOf(Color.rgb(185, 55, 42), Color.rgb(38, 42, 43), Color.rgb(185, 55, 42), Color.rgb(197, 157, 61))
        }
        listOf(-14f, -5f, 5f, 14f).forEachIndexed { index, offset ->
            fill(bands[index])
            c.drawRect(cx + offset - 1.2f, body.top, cx + offset + 1.2f, body.bottom, p)
        }
        txt(c, label, cx - 12f, cy + 13f, 6f, Color.rgb(221, 232, 220), true)
    }

    private fun drawWires(c: Canvas) {
        wires.forEach { wire ->
            val a = pinRects[wire.from] ?: terminalRects[wire.from]
            val b = pinRects[wire.to] ?: terminalRects[wire.to]
            if (a != null && b != null) {
                val (ax, ay) = point(a); val (bx, by) = point(b)
                val checkedColor = if (checked) wireCheckedColor(wire) else null
                val color = checkedColor ?: wireColor(wire)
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
            txt(c, "Belum ada kabel. Hubungkan terminal ke lubang breadboard.", 16f, y + 23f, 9f, muted)
        } else {
            wires.forEachIndexed { i, wire ->
                val row = rect(16f, y + 11f + i * 31f, screenW - 16f, y + 38f + i * 31f)
                wireRects.add(Pair(row, i))
                rr(c, row, 7f, panel, border)
                fill(if (checked) wireCheckedColor(wire) ?: wireColor(wire) else wireColor(wire))
                c.drawCircle(27f, row.centerY(), 3f, p)
                txt(c, "${pretty(wire.from)}  ↔  ${pretty(wire.to)}", 37f, row.centerY() + 3.5f, 8.5f, text)
                txt(c, "×", screenW - 31f, row.centerY() + 4f, 16f, red, true)
            }
        }
        val resistorTop = y + 19f + max(1, wires.size) * 31f
        txt(c, "RESISTOR PADA BREADBOARD  •  ${resistorPlacements.size}/4", 16f, resistorTop, 10f, cyan, true)
        if (resistorPlacements.isEmpty()) {
            txt(c, "R1 1kΩ • R2 1.5kΩ • R3/R4 1kΩ • pasang di dua strip.", 16f, resistorTop + 19f, 8.5f, muted)
        } else {
            resistorPlacements.forEachIndexed { index, placement ->
                val rowY = resistorTop + 7f + index * 27f
                rr(c, rect(16f, rowY, screenW - 16f, rowY + 23f), 6f, panel, border)
                txt(c, "${placement.id}  •  ${placement.value}  •  ${pretty(placement.firstHole)} ↔ ${pretty(placement.secondHole)}",
                    25f, rowY + 15f, 8f, text)
            }
        }
    }

    private fun pretty(id: String): String = when {
        id.startsWith("esp-") -> id.removePrefix("esp-")
        id == "oled-vcc" -> "OLED VCC"; id == "oled-gnd" -> "OLED GND"
        id == "oled-sda" -> "OLED SDA"; id == "oled-scl" -> "OLED SCL"
        id == "sonar-vcc" -> "SONAR VCC"; id == "sonar-gnd" -> "SONAR GND"
        id == "sonar-trig" -> "TRIG"; id == "sonar-echo" -> "ECHO 5V"
        id.startsWith("bb-hole-") -> "BREADBOARD ${id.removePrefix("bb-hole-").replace("-", "")}"
        id.startsWith("bb-rail-") -> "RAIL ${id.removePrefix("bb-rail-").replace("-", " ").uppercase()}"
        id == "servo-vcc" -> "SERVO 5V"; id == "servo-gnd" -> "SERVO GND"
        id == "servo-sig" -> "SERVO SIG"; id == "buzz-vcc" -> "BUZZER VCC"
        id == "buzz-gnd" -> "BUZZER GND"; id == "buzz-sig" -> "BUZZER IN"
        id == "ext5-vcc" -> "SUPLAI +5V"; id == "ext5-gnd" -> "SUPLAI GND"
        id == "led-anode" -> "LED ANODA"; id == "led-cathode" -> "LED KATODA"
        id == "npn-base" -> "NPN BASE"; id == "npn-collector" -> "NPN KOLEKTOR"; id == "npn-emitter" -> "NPN EMITOR"
        id == "btn-a1" -> "TOMBOL A1"; id == "btn-a2" -> "TOMBOL A2"
        id == "btn-b1" -> "TOMBOL B1"; id == "btn-b2" -> "TOMBOL B2"; else -> id
    }

    private fun wireColor(w: Wire): Int {
        val both = "${w.from} ${w.to}".lowercase()
        return when {
            both.contains("gnd") || both.contains("minus") -> Color.rgb(65, 121, 170)
            both.contains("vcc") || both.contains("3v3") || both.contains("vin5v") || both.contains("plus") -> Color.rgb(205, 67, 65)
            both.contains("echo") -> Color.rgb(239, 154, 76)
            both.contains("servo") || both.contains("gpio18") -> Color.rgb(184, 131, 231)
            both.contains("led-") -> Color.rgb(237, 180, 61)
            both.contains("btn-") || both.contains("gpio33") -> Color.rgb(91, 190, 143)
            else -> Color.rgb(54, 183, 230)
        }
    }

    private fun hit(r: RectF, x: Float, y: Float) = r.contains(x, y)

    private fun saveCircuitUndo() {
        undoHistory.add(CircuitSnapshot(wires.toList(), resistorPlacements.toList()))
        if (undoHistory.size > 40) undoHistory.removeAt(0)
    }

    private fun undoCircuitEdit() {
        if (placingResistorValue != null) {
            placingResistorValue = null
            placingResistorId = null
            resistorFirstHole = null
            statusMessage = "Pemasangan resistor dibatalkan."
        } else if (undoHistory.isEmpty()) {
            selected = null
            statusMessage = "Belum ada perubahan rangkaian untuk dibatalkan."
        } else {
            val previous = undoHistory.removeAt(undoHistory.lastIndex)
            wires.clear(); wires.addAll(previous.wires)
            resistorPlacements.clear(); resistorPlacements.addAll(previous.resistors)
            selected = null
            checked = false
            passed = false
            checkedValidation = null
            statusMessage = "Perubahan rangkaian terakhir dibatalkan."
        }
        invalidate()
    }

    private fun handleTap(x: Float, y: Float) {
        val w = screenW
        val contentY = y
        if (contentY in 130f..174f) {
            when {
                x < w * .50f -> if (activeTab == 0) checkCircuit() else runDemo()
                x < w * .73f -> {
                    if (activeTab == 0) {
                        undoCircuitEdit()
                        return
                    } else {
                        servoAngle = if (servoAngle == 0) 90 else 0
                        simulationRunning = false
                        simulationLog = "Uji manual servo: $servoAngle derajat."
                        statusMessage = simulationLog
                    }
                    invalidate()
                    invalidate()
                }
                else -> {
                    if (activeTab == 0) {
                        if (wires.isNotEmpty() || resistorPlacements.isNotEmpty()) saveCircuitUndo()
                        wires.clear(); resistorPlacements.clear(); selected = null
                        placingResistorValue = null; placingResistorId = null; resistorFirstHole = null
                        checked = false; passed = false; checkedValidation = null
                        statusMessage = "Kabel dan resistor breadboard direset."
                    } else {
                        distanceCm = 45; servoAngle = 0; buzzerActive = false; ledActive = false; buttonPressed = false; simulationRunning = false; simulationError = false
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
            when {
                x < w / 3f -> activeTab = 0
                x < w * 2f / 3f -> activeTab = 1
                else -> {
                    context.startActivity(Intent(context, Noval3DActivity::class.java))
                    return
                }
            }
            selected = null
            scrollY = 0f
            invalidate()
            return
        }
        if (activeTab == 1) {
            val action = simButtonRects.entries.firstOrNull { hit(it.value, x, contentY) }?.key
            when (action) {
                "distance-minus" -> { distanceCm = (distanceCm - 5).coerceAtLeast(5); ledActive = distanceCm < 20 || buttonPressed; simulationRunning = false; simulationError = false; oledLine1 = "INPUT DIUBAH"; oledLine2 = "Jarak: $distanceCm cm"; simulationLog = "Jarak sensor diubah."; statusMessage = simulationLog; invalidate(); return }
                "distance-plus" -> { distanceCm = (distanceCm + 5).coerceAtMost(200); ledActive = distanceCm < 20 || buttonPressed; simulationRunning = false; simulationError = false; oledLine1 = "INPUT DIUBAH"; oledLine2 = "Jarak: $distanceCm cm"; simulationLog = "Jarak sensor diubah."; statusMessage = simulationLog; invalidate(); return }
                "servo-toggle" -> { servoAngle = if (servoAngle == 0) 90 else 0; simulationRunning = false; simulationLog = "Uji manual servo: $servoAngle derajat."; statusMessage = simulationLog; invalidate(); return }
                "buzzer-toggle" -> { buzzerActive = !buzzerActive; simulationRunning = false; simulationLog = if (buzzerActive) "Buzzer virtual diaktifkan." else "Buzzer virtual dimatikan."; statusMessage = simulationLog; invalidate(); return }
                "button-toggle" -> {
                    buttonPressed = !buttonPressed
                    ledActive = distanceCm < 20 || buttonPressed
                    simulationRunning = false
                    simulationError = false
                    oledLine1 = if (buttonPressed) "TOMBOL DITEKAN" else if (distanceCm < 20) "HALANGAN!" else "JALUR AMAN"
                    oledLine2 = if (buttonPressed) "GPIO33: LOW" else "GPIO33: HIGH"
                    simulationLog = if (buttonPressed) "Tombol GPIO33 ditekan; LED indikator ON." else "Tombol dilepas; input GPIO33 HIGH."
                    statusMessage = simulationLog
                    invalidate()
                    return
                }
            }
        }
        breadboardButtonRects.entries.firstOrNull { hit(it.value, x, contentY) }?.let { entry ->
            placingResistorId = entry.key.removePrefix("place-").uppercase()
            placingResistorValue = if (entry.key == "place-r2") "1.5kΩ" else "1kΩ"
            resistorFirstHole = null
            selected = null
            checked = false
            statusMessage = "Pilih dua lubang berbeda untuk memasang $placingResistorId $placingResistorValue."
            invalidate()
            return
        }
        wireRects.firstOrNull { hit(it.first, x, contentY) }?.let {
            saveCircuitUndo()
            wires.removeAt(it.second); selected = null; checked = false; passed = false; checkedValidation = null
            statusMessage = "Kabel dihapus."; invalidate(); return
        }
        val tappedBreadboardHole = breadboardHoleRects.entries.firstOrNull { hit(it.value, x, contentY) }?.key
        if (placingResistorValue != null && tappedBreadboardHole != null) {
            val first = resistorFirstHole
            if (first == null) {
                resistorFirstHole = tappedBreadboardHole
                statusMessage = "Kaki pertama resistor di ${pretty(tappedBreadboardHole)}. Pilih lubang kedua."
            } else {
                val firstNode = breadboardNode(first)
                val secondNode = breadboardNode(tappedBreadboardHole)
                if (first == tappedBreadboardHole || firstNode == secondNode) {
                    statusMessage = "Tidak valid: kedua kaki resistor tidak boleh berada pada strip yang sama."
                    resistorFirstHole = null
                } else {
                    val id = placingResistorId ?: "R1"
                    val value = placingResistorValue ?: "1kΩ"
                    saveCircuitUndo()
                    resistorPlacements.removeAll { it.id == id }
                    resistorPlacements.add(ResistorPlacement(id, value, first, tappedBreadboardHole))
                    statusMessage = "$id $value dipasang pada breadboard."
                    placingResistorValue = null
                    placingResistorId = null
                    resistorFirstHole = null
                }
            }
            checked = false
            passed = false
            checkedValidation = null
            invalidate()
            return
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
                if (!exists) {
                    saveCircuitUndo()
                    wires.add(Wire(a, tapped))
                }
                selected = null
                checked = false
                checkedValidation = null
                statusMessage = if (exists) "Kabel tersebut sudah ada." else "Kabel berhasil dipasang."
                passed = false
            }
            invalidate()
        }
    }

    private fun checkCircuit() {
        selected = null
        placingResistorValue = null
        placingResistorId = null
        resistorFirstHole = null
        val validation = validateCircuit()
        checkedValidation = validation
        checked = true
        passed = validation.passed
        statusMessage = when {
            validation.passed -> "Semua jaringan wajib dan komponen opsional sesuai. Breadboard OK."
            validation.shortedNets.isNotEmpty() -> "Ada potensi hubung singkat: ${validation.shortedNets.first()}."
            validation.resistorIssues.isNotEmpty() -> validation.resistorIssues.first()
            else -> "Jaringan belum lengkap: ${validation.missingNets.joinToString(", ")}."
        }
        invalidate()
    }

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
