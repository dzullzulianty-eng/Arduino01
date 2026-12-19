package id.noval.robotlab

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.content.Intent
import android.content.SharedPreferences
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

private enum class PartKind(
    val title: String,
    val width: Float,
    val depth: Float,
    val boardColor: Int,
    val needsBreadboard: Boolean
) {
    OLED("OLED SSD1306", 1.38f, 0.92f, Color.rgb(32, 111, 117), true),
    HC_SR04("HC-SR04", 1.95f, 1.42f, Color.rgb(37, 111, 151), true),
    SERVO("Servo SG90", 1.82f, 1.32f, Color.rgb(42, 105, 178), false),
    BUZZER("Buzzer aktif", 1.08f, 0.88f, Color.rgb(34, 112, 73), true),
    POWER("Modul suplai 5V", 1.26f, 0.94f, Color.rgb(38, 86, 143), true),
    LED("LED 5 mm", 0.48f, 0.48f, Color.rgb(180, 54, 48), true),
    NPN("Transistor 2N2222", 0.56f, 0.52f, Color.rgb(37, 39, 43), true),
    BUTTON("Tombol 4 kaki", 0.82f, 0.82f, Color.rgb(160, 169, 174), true),
    R1("Resistor R1 • 1kΩ", 0.98f, 0.30f, Color.rgb(204, 173, 119), true),
    R2("Resistor R2 • 1.5kΩ", 0.98f, 0.30f, Color.rgb(204, 173, 119), true),
    R3("Resistor R3 • 1kΩ", 0.98f, 0.30f, Color.rgb(204, 173, 119), true),
    R4("Resistor R4 • 1kΩ", 0.98f, 0.30f, Color.rgb(204, 173, 119), true),
    CAPACITOR("Kapasitor C1 • 100µF", 0.82f, 0.62f, Color.rgb(35, 105, 167), true)
}

private data class Wire3D(val from: String, val to: String)
private data class Point3D(val x: Float, val y: Float, val z: Float)
private data class Endpoint3D(val id: String, val label: String, val point: Point3D, val priority: Int)
private data class Check3DResult(val missing: List<String>, val resistorIssues: List<String>, val shorts: List<String>) {
    val passed: Boolean get() = missing.isEmpty() && resistorIssues.isEmpty() && shorts.isEmpty()
}
private class CircuitUnionFind {
    private val parent = mutableMapOf<String, String>()
    fun find(value: String): String {
        val p = parent[value] ?: value.also { parent[value] = it }
        if (p == value) return value
        val root = find(p)
        parent[value] = root
        return root
    }
    fun union(a: String, b: String) {
        val ra = find(a)
        val rb = find(b)
        if (ra != rb) parent[ra] = rb
    }
    fun same(a: String, b: String): Boolean = find(a) == find(b)
}

private data class ScenePart(
    val kind: PartKind,
    val trayX: Float,
    val trayZ: Float,
    var x: Float = trayX,
    var z: Float = trayZ,
    var placed: Boolean = false,
    var onBreadboard: Boolean = false,
    var rotation: Int = 0
)

class Noval3DActivity : Activity() {
    private lateinit var glView: GLSurfaceView
    private lateinit var scene: Noval3DRenderer
    private lateinit var status: TextView
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var lastPinch = 0f
    private var partDragGesture = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 14, 25)
        window.navigationBarColor = Color.rgb(7, 14, 25)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 17, 29))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(10), 0)
            setBackgroundColor(Color.rgb(15, 29, 45))
        }
        val heading = TextView(this).apply {
            text = "NOVAL • MEJA KERJA 3D"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        header.addView(heading, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(makeButton("KEMBALI") { finish() }, LinearLayout.LayoutParams(dp(92), dp(34)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        scene = Noval3DRenderer(getSharedPreferences("noval_3d_workspace", MODE_PRIVATE))
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(scene)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, event ->
                handleSceneTouch(event)
                true
            }
        }
        root.addView(glView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            text = "Pilih komponen lalu seret ke meja. Seret komponen terpasang untuk memindahkannya; cubit untuk zoom."
            setTextColor(Color.rgb(111, 222, 203))
            textSize = 10.5f
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Color.rgb(15, 29, 45))
            maxLines = 2
        }
        root.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))

        val workspacePrefs = getSharedPreferences("noval_3d_workspace", MODE_PRIVATE)
        val initialDistanceCm = workspacePrefs.getInt(
            "distance_cm", 45
        ).coerceIn(NovalHcSr04Model.MIN_DISTANCE_CM, NovalHcSr04Model.MAX_DISTANCE_CM)
        val distanceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val distanceLabel = TextView(this).apply {
            text = "JARAK ${initialDistanceCm} cm"
            setTextColor(Color.WHITE)
            textSize = 10f
        }
        distanceRow.addView(distanceLabel, LinearLayout.LayoutParams(dp(90), dp(30)))
        val distanceSlider = SeekBar(this).apply {
            max = NovalHcSr04Model.MAX_DISTANCE_CM - NovalHcSr04Model.MIN_DISTANCE_CM
            progress = initialDistanceCm - NovalHcSr04Model.MIN_DISTANCE_CM
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val cm = progress + NovalHcSr04Model.MIN_DISTANCE_CM
                    distanceLabel.text = "JARAK ${cm} cm"
                    scene.setDistanceCm(cm)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        distanceRow.addView(distanceSlider, LinearLayout.LayoutParams(0, dp(30), 1f))
        root.addView(distanceRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)))

        // The speed of sound changes with air temperature; this influences
        // the simulated HC-SR04 ECHO pulse width just like a physical sensor.
        val temperatureRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val initialAirTemperature = workspacePrefs.getFloat("air_temp_c", 20f).coerceIn(
            NovalHcSr04Model.MIN_AIR_TEMPERATURE_C.toFloat(),
            NovalHcSr04Model.MAX_AIR_TEMPERATURE_C.toFloat()
        )
        val temperatureLabel = TextView(this).apply {
            text = "SUHU ${initialAirTemperature.toInt()}°C"
            setTextColor(Color.WHITE)
            textSize = 10f
        }
        temperatureRow.addView(temperatureLabel, LinearLayout.LayoutParams(dp(90), dp(30)))
        val temperatureSlider = SeekBar(this).apply {
            max = (NovalHcSr04Model.MAX_AIR_TEMPERATURE_C -
                NovalHcSr04Model.MIN_AIR_TEMPERATURE_C).toInt()
            progress = (initialAirTemperature -
                NovalHcSr04Model.MIN_AIR_TEMPERATURE_C.toFloat()).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val celsius = progress + NovalHcSr04Model.MIN_AIR_TEMPERATURE_C.toInt()
                    temperatureLabel.text = "SUHU ${celsius}°C"
                    if (fromUser) workspacePrefs.edit().putFloat("air_temp_c", celsius.toFloat()).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        temperatureRow.addView(temperatureSlider, LinearLayout.LayoutParams(0, dp(30), 1f))
        root.addView(temperatureRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)))

        // Adjustable ADC input for sketches that call analogRead(GPIO32).
        val adcRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val adcLabel = TextView(this).apply {
            text = "ADC32: " + workspacePrefs.getInt("analog_input_32", 0)
            setTextColor(Color.WHITE)
            textSize = 10f
        }
        adcRow.addView(adcLabel, LinearLayout.LayoutParams(dp(90), dp(30)))
        val adcSlider = SeekBar(this).apply {
            max = 4095
            progress = workspacePrefs.getInt("analog_input_32", 0).coerceIn(0, 4095)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    adcLabel.text = "ADC32: $progress"
                    if (fromUser) workspacePrefs.edit().putInt("analog_input_32", progress).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        adcRow.addView(adcSlider, LinearLayout.LayoutParams(0, dp(30), 1f))
        root.addView(adcRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)))

        val componentScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val componentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(3), dp(6), dp(3))
        }
        PartKind.values().forEach { kind ->
            componentRow.addView(makeButton(kind.title) {
                scene.select(kind)
                setStatus("Dipilih: ${kind.title}. Ketuk lokasi pemasangan di papan.")
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                marginEnd = dp(5)
            })
        }
        componentScroll.addView(componentRow)
        root.addView(componentScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        val toolScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val toolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(3), dp(6), dp(3))
        }
        val controls = listOf(
            "PAPAN TUTORIAL" to { showTutorialBoards() },
            "KODE" to { startActivity(Intent(this, ArduinoSketchActivity::class.java)) },
            "MODE KABEL" to { scene.toggleWireMode() },
            "PERIKSA" to { scene.checkCircuit() },
            "RUN DEMO" to { scene.runDemo() },
            "TEKAN TOMBOL" to { scene.toggleButton() },
            "RESET KAMERA" to { scene.resetCamera() },
            "TAMPIL ATAS" to { scene.setTopView() },
            "PUTAR 90°" to { scene.rotateSelected() },
            "UNDO KABEL" to { scene.undoWire() },
            "RESET SEMUA" to { scene.resetAll() }
        )
        controls.forEach { (label, action) ->
            toolRow.addView(makeButton(label, action), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                marginEnd = dp(5)
            })
        }
        toolScroll.addView(toolRow)
        root.addView(toolScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        scene.onStatus = { message -> runOnUiThread { setStatus(message) } }
        setContentView(root)
    }

    private fun showTutorialBoards() {
        AlertDialog.Builder(this)
            .setTitle("PAPAN TUTORIAL SIAP PAKAI")
            .setMessage(
                "ROBOT PENGHINDAR HALANGAN\\n\\n" +
                    "Papan akan dipasang otomatis dengan ESP32, HC-SR04, OLED, buzzer, servo SG90, modul suplai 5V, resistor pembagi ECHO 1 kΩ dan 1.5 kΩ, serta seluruh kabel yang diperlukan.\\n\\n" +
                    "Kode Arduino C++ penuh dimuat otomatis. Buka KODE lalu pilih FULL C++ MCU untuk menjalankannya pada Wokwi, atau EKSPOR PROYEK ZIP untuk menyimpan semua file. BUILD/RUN PREVIEW hanya mendukung subset.\\n\\n" +
                    "Papan tutorial ini adalah rangkaian virtual. Untuk board ESP32 fisik, gunakan firmware Arduino C++ pada folder examples dan periksa kembali pinout serta catu daya sebelum menghubungkan perangkat."
            )
            .setPositiveButton("PASANG PAPAN") { _, _ ->
                SketchRuntimeSession.stop()
                scene.installObstacleTutorial()
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun makeButton(label: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 9f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding(dp(7), 0, dp(7), 0)
            setBackgroundColor(Color.rgb(34, 75, 99))
            setOnClickListener { action() }
        }
    }

    private fun setStatus(message: String) {
        if (::status.isInitialized) status.text = message
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun handleSceneTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                downX = event.x
                downY = event.y
                dragging = false
                lastPinch = 0f
                partDragGesture = scene.beginPartDrag(event.x, event.y, glView.width, glView.height)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (partDragGesture) {
                    scene.cancelPartDrag()
                    partDragGesture = false
                }
                if (event.pointerCount >= 2) lastPinch = pointerDistance(event)
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = pointerDistance(event)
                    if (lastPinch > 0f && distance > 0f) scene.zoom(distance / lastPinch)
                    lastPinch = distance
                    dragging = true
                } else {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    if (kotlin.math.abs(event.x - downX) > dp(5) || kotlin.math.abs(event.y - downY) > dp(5)) dragging = true
                    if (dragging) {
                        if (partDragGesture) {
                            scene.dragPartToScreen(event.x, event.y, glView.width, glView.height)
                        } else {
                            scene.orbit(dx, dy)
                        }
                    }
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (partDragGesture) {
                    scene.finishPartGesture(event.x, event.y, glView.width, glView.height, dragging)
                } else if (!dragging && kotlin.math.abs(event.x - downX) < dp(12) &&
                    kotlin.math.abs(event.y - downY) < dp(12)) {
                    scene.handleTapScreen(event.x, event.y, glView.width, glView.height)
                }
                partDragGesture = false
                lastPinch = 0f
            }
            MotionEvent.ACTION_CANCEL -> {
                if (partDragGesture) scene.cancelPartDrag()
                partDragGesture = false
                lastPinch = 0f
                dragging = false
            }
        }
    }

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    override fun onResume() {
        super.onResume()
        if (::glView.isInitialized) glView.onResume()
    }

    override fun onPause() {
        if (::glView.isInitialized) {
            scene.saveState()
            glView.onPause()
        }
        super.onPause()
    }
}

private class Noval3DRenderer(
    private val preferences: SharedPreferences
) : GLSurfaceView.Renderer {
    var onStatus: ((String) -> Unit)? = null
    private val parts = defaultParts()
    private val wires = mutableListOf<Wire3D>()
    private var selectedKind: PartKind? = null
    private var wireMode = false
    private var firstWireEndpoint: String? = null
    private var dirty = true
    private var vertexBuffer: FloatBuffer? = null
    private var vertexCount = 0
    private var program = 0
    private var positionHandle = 0
    private var normalHandle = 0
    private var colorHandle = 0
    private var matrixHandle = 0
    private var cameraPositionHandle = 0
    private var lightDirectionHandle = 0
    private var yaw = 0.42f
    private var pitch = 0.88f
    private var distance = 17.5f
    private var aspect = 1f
    private var movingPartKind: PartKind? = null
    private var movingPartStartX = 0f
    private var movingPartStartZ = 0f
    private var movingPartWasPlaced = false
    private var movingPartWasOnBreadboard = false

    private val holeRows = floatArrayOf(-1.40f, -1.08f, -0.76f, -0.44f, -0.12f, 0.44f, 0.76f, 1.08f, 1.40f, 1.72f)
    private val rowNames = listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J")
    private val columnStep = 0.32f
    private val holeStartX = -2.24f
    private val espX = -5.70f

    private var simulationRunning = false
    private var appliedSketchRevision = -1L
    private var appliedCircuitRevision = -1L
    private var lastSketchWiringNotice = ""
    private var distanceCm = 45
    private var servoAngle = 0
    private var servoPositionDegrees = 0.0
    private var servoTargetAngle = 0
    private var servoCommandPulseMicros = NovalServoModel.MIN_PULSE_MICROS
    private var servoConnectedActive = false
    private var servoMotionLastNanos = 0L
    private var lastServoTelemetryNanos = 0L
    private var lastServoTelemetrySignature = ""
    private var lastBuzzerTelemetrySignature = ""
    private var transientCircuitRevision = -1L
    private var transientLastStepNanos = 0L
    private var lastTransientTelemetryNanos = 0L
    private var lastTransientStepMicros = 0L
    private val previousCapacitorVoltages = mutableMapOf<String, Double>()
    private var transientCapacitorVoltage = 0.0
    private var transientCapacitorTerminalVoltage = 0.0
    private var transientCapacitorCurrentMilliAmps = 0.0
    private var transientCapacitorLeakageCurrentMilliAmps = 0.0
    private var transientCapacitorSeriesCurrentMilliAmps = 0.0
    private var transientCapacitorEsrDropVolts = 0.0
    private var transientCapacitorEsrPowerMilliwatts = 0.0
    private var transientCapacitorEnergyMilliJoules = 0.0
    private var transientCapacitorStatus = "OPEN"
    private var transientGpioOutputMaxCurrentMilliAmps = 0.0
    private var transientGpioOutputStatus = "IDLE"
    private var transientGpioOutputFaultPin = -1
    private var buzzerActive = false
    private var ledActive = false
    private var ledBrightness = 0f
    private var buttonPressed = false
    private var oledLine1 = "NOVAL SIAP"
    private var oledLine2 = "Jarak: 45 cm"
    private var oledFrameBytes = ByteArray(1024)

    init {
        distanceCm = preferences.getInt("distance_cm", 45).coerceIn(
            NovalHcSr04Model.MIN_DISTANCE_CM, NovalHcSr04Model.MAX_DISTANCE_CM
        )
        previousCapacitorVoltages["C1"] = preferences.getFloat(
            "device_transient_c1_voltage_v", 0f
        ).toDouble().coerceIn(-100.0, 100.0)
        transientCapacitorVoltage = previousCapacitorVoltages["C1"] ?: 0.0
        transientCapacitorTerminalVoltage = preferences.getFloat(
            "device_transient_c1_terminal_voltage_v",
            transientCapacitorVoltage.toFloat()
        ).toDouble()
        transientCapacitorLeakageCurrentMilliAmps = preferences.getFloat(
            "device_transient_c1_leakage_ma", 0f
        ).toDouble()
        transientCapacitorSeriesCurrentMilliAmps = preferences.getFloat(
            "device_transient_c1_branch_current_ma", 0f
        ).toDouble()
        transientCapacitorEsrDropVolts = preferences.getFloat(
            "device_transient_c1_esr_drop_v", 0f
        ).toDouble()
        transientCapacitorEsrPowerMilliwatts = preferences.getFloat(
            "device_transient_c1_esr_power_mw", 0f
        ).toDouble()
        transientGpioOutputMaxCurrentMilliAmps = preferences.getFloat(
            "device_gpio_output_max_current_ma", 0f
        ).toDouble()
        transientGpioOutputStatus = preferences.getString("device_gpio_output_status", "IDLE") ?: "IDLE"
        transientGpioOutputFaultPin = preferences.getInt("device_gpio_output_fault_pin", -1)
        loadState()
        publishElectricalModel()
    }

    @Synchronized fun select(kind: PartKind) {
        selectedKind = kind
        wireMode = false
        firstWireEndpoint = null
        dirty = true
        report("Dipilih: ${kind.title}. Ketuk lokasi pemasangan.")
    }

    @Synchronized fun toggleWireMode() {
        selectedKind = null
        wireMode = !wireMode
        firstWireEndpoint = null
        dirty = true
        report(if (wireMode) "MODE KABEL AKTIF. Pilih dua pin, terminal, atau lubang." else "MODE KABEL dimatikan.")
    }

    @Synchronized fun rotateSelected() {
        val kind = selectedKind
        if (kind == null) {
            report("Pilih komponen dari baki sebelum memutar.")
            return
        }
        val item = parts.firstOrNull { it.kind == kind } ?: return
        item.rotation = (item.rotation + 90) % 180
        saveState()
        dirty = true
        report("Komponen diputar 90°. Ketuk titik pemasangan; kaki akan mengikuti kisi.")
    }

    @Synchronized fun setDistanceCm(value: Int) {
        distanceCm = value.coerceIn(
            NovalHcSr04Model.MIN_DISTANCE_CM, NovalHcSr04Model.MAX_DISTANCE_CM
        )
        preferences.edit().putInt("distance_cm", distanceCm).apply()
        oledLine2 = "Jarak: ${distanceCm} cm"
        if (simulationRunning && !preferences.getBoolean("sketch_running", false)) updateOutputs()
        dirty = true
    }

    @Synchronized fun toggleButton() {
        val sketchActive = preferences.getBoolean("sketch_running", false)
        if (!simulationRunning && !sketchActive) {
            report("Jalankan RUN DEMO atau sketch pada tab KODE terlebih dahulu.")
            return
        }
        if (parts.none { it.kind == PartKind.BUTTON && it.placed }) {
            report("Pasang tombol tactile dan sambungkan GPIO33/GND dahulu.")
            return
        }
        buttonPressed = !buttonPressed
        preferences.edit().putBoolean("hardware_button_pressed", buttonPressed).apply()
        publishElectricalModel()
        if (!sketchActive) updateOutputs()
        report(if (buttonPressed) "Tombol virtual ditekan: GPIO33 LOW." else "Tombol dilepas: GPIO33 HIGH.")
    }

    @Synchronized fun runDemo() {
        val result = checkCircuitInternal()
        if (!result.passed) {
            report(checkMessage(result))
            return
        }
        simulationRunning = true
        buttonPressed = false
        updateOutputs()
        dirty = true
        report("SIMULASI AKTIF • sensor, OLED, servo, buzzer, LED, tombol dan GPIO memakai model NOVAL.")
    }

    private fun updateOutputs() {
        val obstacle = distanceCm < 20
        val alarm = obstacle || buttonPressed
        ledActive = alarm && parts.any { it.kind == PartKind.LED && it.placed }
        buzzerActive = alarm && parts.any { it.kind == PartKind.BUZZER && it.placed }
        servoConnectedActive = preferences.getBoolean("device_servo_connected", false) &&
            !preferences.getBoolean("device_power_fault", false)
        if (servoConnectedActive) requestServoAngle(if (alarm) 90 else 0)
        publishBuzzerTelemetry(0, digitalHigh = buzzerActive)
        oledLine1 = when {
            buttonPressed -> "TOMBOL DITEKAN"
            obstacle -> "HALANGAN!"
            else -> "JALUR AMAN"
        }
        oledLine2 = if (buttonPressed) "GPIO33: LOW" else "Jarak: ${distanceCm} cm"
        dirty = true
    }

    private fun requestServoAngle(angleDegrees: Int) {
        servoTargetAngle = angleDegrees.coerceIn(
            NovalServoModel.MIN_ANGLE_DEGREES, NovalServoModel.MAX_ANGLE_DEGREES
        )
        servoCommandPulseMicros = NovalServoModel.pulseWidthMicros(servoTargetAngle)
        if (servoMotionLastNanos == 0L) {
            servoMotionLastNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    /** Advance the virtual SG90 shaft from monotonic frame time, not sketch-loop speed. */
    private fun advanceServoMotion() {
        val now = SystemClock.elapsedRealtimeNanos()
        if (servoMotionLastNanos == 0L) {
            servoMotionLastNanos = now
            publishServoTelemetry(now)
            return
        }
        // Cap a long pause/resume gap so returning to the 3D tab cannot teleport the horn.
        val elapsedMicros = ((now - servoMotionLastNanos).coerceAtLeast(0L) / 1_000L)
            .coerceAtMost(100_000L)
        servoMotionLastNanos = now

        if (servoConnectedActive && elapsedMicros > 0L) {
            val next = NovalServoModel.advancePosition(
                currentAngleDegrees = servoPositionDegrees,
                targetAngleDegrees = servoTargetAngle.toDouble(),
                elapsedMicros = elapsedMicros
            )
            if (kotlin.math.abs(next - servoPositionDegrees) > 0.001) {
                servoPositionDegrees = next
                servoAngle = servoPositionDegrees.roundToInt().coerceIn(0, 180)
                dirty = true
            }
        }

        val moving = NovalServoModel.estimate(
            servoPositionDegrees, servoTargetAngle.toDouble()
        ).moving
        if (now - lastServoTelemetryNanos >= 100_000_000L || !moving) {
            publishServoTelemetry(now)
        }
    }

    private fun publishServoTelemetry(nowNanos: Long = SystemClock.elapsedRealtimeNanos()) {
        val powerFault = preferences.getBoolean("device_power_fault", false)
        val connected = preferences.getBoolean("device_servo_connected", false)
        val estimate = NovalServoModel.estimate(
            servoPositionDegrees, servoTargetAngle.toDouble()
        )
        val status = when {
            powerFault -> "POWER_FAULT"
            !connected -> "OPEN"
            estimate.moving -> "MOVING"
            else -> "HOLDING"
        }
        val remainingBucket = (estimate.estimatedRemainingMillis + 50L) / 100L
        val signature = listOf(
            servoAngle, servoTargetAngle, servoCommandPulseMicros, remainingBucket, status
        ).joinToString(":")
        if (signature != lastServoTelemetrySignature) {
            lastServoTelemetrySignature = signature
            preferences.edit()
                .putInt("device_servo_angle_deg", servoAngle)
                .putFloat("device_servo_position_deg", servoPositionDegrees.toFloat())
                .putInt("device_servo_target_angle_deg", servoTargetAngle)
                .putInt("device_servo_command_pulse_us", servoCommandPulseMicros)
                .putInt("device_servo_frame_period_us", NovalServoModel.FRAME_PERIOD_MICROS.toInt())
                .putLong("device_servo_remaining_ms", estimate.estimatedRemainingMillis)
                .putString("device_servo_motion_status", status)
                .apply()
        }
        lastServoTelemetryNanos = nowNanos
    }

    /**
     * The installed module is an active buzzer: HIGH turns it on, while tone()
     * describes the GPIO square wave. Its internal oscillator—not this model—
     * determines the acoustic pitch.
     */
    private fun publishBuzzerTelemetry(toneFrequencyHz: Int, digitalHigh: Boolean) {
        val connected = preferences.getBoolean("device_buzzer_connected", false)
        val powerFault = preferences.getBoolean("device_power_fault", false)
        val safeFrequency = toneFrequencyHz.coerceAtLeast(0)
        val waveform = NovalBuzzerModel.waveform(safeFrequency)
        val driveActive = NovalBuzzerModel.isInputActive(digitalHigh, safeFrequency)
        buzzerActive = connected && !powerFault && driveActive
        val status = when {
            powerFault -> "POWER_FAULT"
            !connected -> "OPEN"
            digitalHigh -> "DIGITAL"
            safeFrequency == 0 -> "OFF"
            !waveform.supported -> "OUT_OF_RANGE"
            !driveActive -> "OFF"
            else -> "TONE_SIGNAL"
        }
        val signature = listOf(
            status, safeFrequency, waveform.periodMicros, waveform.highMicros,
            waveform.lowMicros, waveform.dutyPercent, buzzerActive
        ).joinToString(":")
        if (signature == lastBuzzerTelemetrySignature) return
        lastBuzzerTelemetrySignature = signature
        preferences.edit()
            .putString("device_buzzer_signal_status", status)
            .putInt("device_buzzer_signal_frequency_hz", safeFrequency)
            .putInt("device_buzzer_signal_period_us", waveform.periodMicros)
            .putInt("device_buzzer_signal_high_us", waveform.highMicros)
            .putInt("device_buzzer_signal_low_us", waveform.lowMicros)
            .putInt("device_buzzer_signal_duty_percent", waveform.dutyPercent)
            .putBoolean("device_buzzer_input_active", buzzerActive)
            .apply()
    }

    @Synchronized fun resetAll() {
        parts.forEach {
            it.x = it.trayX
            it.z = it.trayZ
            it.placed = false
            it.onBreadboard = false
            it.rotation = 0
        }
        wires.clear()
        selectedKind = null
        wireMode = false
        firstWireEndpoint = null
        simulationRunning = false
        buttonPressed = false
        buzzerActive = false
        ledActive = false
        servoAngle = 0
        servoPositionDegrees = 0.0
        servoTargetAngle = 0
        servoCommandPulseMicros = NovalServoModel.MIN_PULSE_MICROS
        servoConnectedActive = false
        servoMotionLastNanos = SystemClock.elapsedRealtimeNanos()
        lastServoTelemetryNanos = 0L
        publishBuzzerTelemetry(0, digitalHigh = false)
        previousCapacitorVoltages["C1"] = 0.0
        transientCapacitorVoltage = 0.0
        transientCapacitorTerminalVoltage = 0.0
        transientCapacitorCurrentMilliAmps = 0.0
        transientCapacitorLeakageCurrentMilliAmps = 0.0
        transientCapacitorSeriesCurrentMilliAmps = 0.0
        transientCapacitorEsrDropVolts = 0.0
        transientCapacitorEsrPowerMilliwatts = 0.0
        transientCapacitorEnergyMilliJoules = 0.0
        transientGpioOutputMaxCurrentMilliAmps = 0.0
        transientGpioOutputStatus = "IDLE"
        transientGpioOutputFaultPin = -1
        transientCapacitorStatus = "OPEN"
        transientCircuitRevision = -1L
        transientLastStepNanos = 0L
        lastTransientTelemetryNanos = 0L
        lastTransientStepMicros = 0L
        preferences.edit()
            .putFloat("device_transient_c1_voltage_v", 0f)
            .putFloat("device_transient_c1_terminal_voltage_v", 0f)
            .putFloat("device_transient_c1_current_ma", 0f)
            .putFloat("device_transient_c1_leakage_ma", 0f)
            .putFloat("device_transient_c1_branch_current_ma", 0f)
            .putFloat("device_transient_c1_esr_drop_v", 0f)
            .putFloat("device_transient_c1_esr_power_mw", 0f)
            .putFloat("device_transient_c1_energy_mj", 0f)
            .putFloat("device_gpio_output_max_current_ma", 0f)
            .putString("device_gpio_output_status", "IDLE")
            .putInt("device_gpio_output_fault_pin", -1)
            .putString("device_transient_c1_status", "OPEN")
            .apply()
        oledLine1 = "NOVAL SIAP"
        oledLine2 = "Jarak: ${distanceCm} cm"
        saveState()
        dirty = true
        report("Semua posisi komponen dan kabel direset.")
    }

    @Synchronized fun installObstacleTutorial() {
        parts.forEach {
            it.x = it.trayX
            it.z = it.trayZ
            it.placed = false
            it.onBreadboard = false
            it.rotation = 0
        }
        wires.clear()

        fun place(kind: PartKind, x: Float, z: Float, onBreadboard: Boolean = kind.needsBreadboard) {
            val part = parts.first { it.kind == kind }
            part.x = x
            part.z = z
            part.placed = true
            part.onBreadboard = onBreadboard
            part.rotation = 0
        }

        // Coordinates are aligned with the virtual breadboard's 0.32-unit grid.
        // The external servo is placed beside the breadboard; the supply module
        // and all through-hole components are already seated on the board.
        place(PartKind.OLED, -1.76f, 1.13f)
        place(PartKind.BUZZER, 1.92f, 1.13f)
        place(PartKind.HC_SR04, 0.16f, -1.03f)
        place(PartKind.R1, 1.44f, 0.44f)
        place(PartKind.R2, 1.44f, -0.12f)
        place(PartKind.POWER, 1.92f, -1.03f)
        place(PartKind.SERVO, 5.20f, -1.20f, onBreadboard = false)

        wires.addAll(
            listOf(
                Wire3D("esp-3V3", "oled-vcc"),
                Wire3D("esp-3V3", "buzz-vcc"),
                Wire3D("esp-GND", "oled-gnd"),
                Wire3D("esp-GND", "buzz-gnd"),
                Wire3D("esp-GND", "sonar-gnd"),
                Wire3D("esp-GND", "ext5-gnd"),
                Wire3D("esp-GND", "servo-gnd"),
                Wire3D("esp-GPIO21", "oled-sda"),
                Wire3D("esp-GPIO22", "oled-scl"),
                Wire3D("esp-VIN5V", "sonar-vcc"),
                Wire3D("esp-GPIO26", "sonar-trig"),
                Wire3D("ext5-vcc", "servo-vcc"),
                Wire3D("esp-GPIO18", "servo-sig"),
                Wire3D("esp-GPIO23", "buzz-sig"),
                Wire3D("sonar-echo", "r1-a"),
                Wire3D("r1-b", "esp-GPIO34"),
                Wire3D("r1-b", "r2-a"),
                Wire3D("r2-b", "esp-GND")
            )
        )

        selectedKind = null
        wireMode = false
        firstWireEndpoint = null
        simulationRunning = false
        buttonPressed = false
        buzzerActive = false
        ledActive = false
        servoAngle = 0
        servoPositionDegrees = 0.0
        servoTargetAngle = 0
        servoCommandPulseMicros = NovalServoModel.MIN_PULSE_MICROS
        servoConnectedActive = false
        distanceCm = 45
        oledLine1 = "NOVAL SIAP"
        oledLine2 = "Jarak: 45 cm"

        preferences.edit()
            .putString("active_tutorial_id", "robot_penghindar_halangan")
            .putString("sketch_source", NovalTutorialBoards.OBSTACLE_ROBOT_SKETCH)
            .putString("sketch_source_2", "")
            .putInt("distance_cm", distanceCm)
            .putBoolean("hardware_button_pressed", false)
            .putBoolean("sketch_running", false)
            .apply()

        yaw = 0.42f
        pitch = 0.88f
        distance = 17.5f
        saveState()

        val validation = checkCircuitInternal()
        dirty = true
        report(
            if (validation.passed) {
                "PAPAN TUTORIAL TERPASANG • komponen dan kabel siap. Koneksi lulus pemeriksaan. Buka KODE → FULL C++ MCU atau EKSPOR PROYEK ZIP."
            } else {
                "Papan tutorial dipasang, tetapi pemeriksaan menemukan: ${checkMessage(validation)}"
            }
        )
    }

    @Synchronized fun undoWire() {
        if (wires.isEmpty()) {
            firstWireEndpoint = null
            report("Belum ada kabel untuk dibatalkan.")
            return
        }
        val removed = wires.removeAt(wires.lastIndex)
        firstWireEndpoint = null
        simulationRunning = false
        saveState()
        dirty = true
        report("Kabel terakhir dihapus: ${removed.from} ↔ ${removed.to}.")
    }

    @Synchronized fun orbit(dx: Float, dy: Float) {
        yaw += dx * 0.008f
        pitch = (pitch + dy * 0.006f).coerceIn(0.34f, 1.38f)
    }

    @Synchronized fun zoom(factor: Float) {
        if (factor > 0f) distance = (distance / factor).coerceIn(9.5f, 25f)
    }

    @Synchronized fun resetCamera() {
        yaw = 0.42f
        pitch = 0.88f
        distance = 17.5f
        report("Kamera kembali ke sudut kerja awal.")
    }

    @Synchronized fun setTopView() {
        yaw = 0.42f
        pitch = 1.34f
        distance = 14.5f
        report("Tampilan atas aktif. Seret satu jari untuk mengubah sudut pandang.")
    }

    @Synchronized fun beginPartDrag(x: Float, y: Float, width: Int, height: Int): Boolean {
        if (wireMode || movingPartKind != null) return false

        // A component selected from the tray can be dragged directly onto the workbench.
        val paletteKind = selectedKind
        if (paletteKind != null) {
            val palettePart = parts.firstOrNull { it.kind == paletteKind }
            if (palettePart != null && !palettePart.placed) {
                startPartMove(palettePart)
                return true
            }
        }

        val hit = pickPlacedPart(x, y, width, height) ?: return false
        selectedKind = hit.kind
        startPartMove(hit)
        report("${hit.kind.title} dipilih. Seret untuk memindahkan; lepaskan untuk snap ke kisi.")
        dirty = true
        return true
    }

    private fun startPartMove(part: ScenePart) {
        movingPartKind = part.kind
        movingPartStartX = part.x
        movingPartStartZ = part.z
        movingPartWasPlaced = part.placed
        movingPartWasOnBreadboard = part.onBreadboard
    }

    @Synchronized fun dragPartToScreen(x: Float, y: Float, width: Int, height: Int) {
        val kind = movingPartKind ?: return
        val point = boardPointAtScreen(x, y, width, height) ?: return
        val part = parts.firstOrNull { it.kind == kind } ?: return
        part.x = point.first
        part.z = point.second
        part.placed = true
        part.onBreadboard = kind.needsBreadboard
        dirty = true
    }

    @Synchronized fun finishPartGesture(
        x: Float,
        y: Float,
        width: Int,
        height: Int,
        moved: Boolean
    ) {
        val kind = movingPartKind ?: return
        val part = parts.firstOrNull { it.kind == kind } ?: run {
            movingPartKind = null
            return
        }
        selectedKind = kind
        if (!moved && movingPartWasPlaced) {
            report("${kind.title} dipilih. Seret komponen untuk memindahkannya atau gunakan PUTAR 90°.")
            dirty = true
            movingPartKind = null
            return
        }

        val placed = placeAtScreen(x, y, width, height)
        if (!placed) {
            part.x = movingPartStartX
            part.z = movingPartStartZ
            part.placed = movingPartWasPlaced
            part.onBreadboard = movingPartWasOnBreadboard
            selectedKind = kind
            dirty = true
        }
        movingPartKind = null
    }

    @Synchronized fun cancelPartDrag() {
        val kind = movingPartKind ?: return
        val part = parts.firstOrNull { it.kind == kind }
        if (part != null) {
            part.x = movingPartStartX
            part.z = movingPartStartZ
            part.placed = movingPartWasPlaced
            part.onBreadboard = movingPartWasOnBreadboard
            dirty = true
        }
        movingPartKind = null
    }

    private fun pickPlacedPart(x: Float, y: Float, width: Int, height: Int): ScenePart? {
        if (width <= 0 || height <= 0) return null
        val view = FloatArray(16)
        val projection = FloatArray(16)
        val vp = FloatArray(16)
        buildCamera(view, projection, width.toFloat() / height.toFloat())
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)

        fun project(px: Float, py: Float, pz: Float): Pair<Float, Float>? {
            val clip = FloatArray(4)
            Matrix.multiplyMV(clip, 0, vp, 0, floatArrayOf(px, py, pz, 1f), 0)
            if (clip[3] <= 0.001f) return null
            val ndcX = clip[0] / clip[3]
            val ndcY = clip[1] / clip[3]
            return Pair((ndcX + 1f) * width * 0.5f, (1f - ndcY) * height * 0.5f)
        }

        return parts.asSequence().filter { it.placed }.mapNotNull { part ->
            val kind = part.kind
            val center = project(part.x, if (part.onBreadboard) 0.48f else 0.42f, part.z) ?: return@mapNotNull null
            val edgeX = project(part.x + kind.width * 0.5f, if (part.onBreadboard) 0.48f else 0.42f, part.z)
            val edgeZ = project(part.x, if (part.onBreadboard) 0.48f else 0.42f, part.z + kind.depth * 0.5f)
            val halfWidthPx = edgeX?.let { kotlin.math.abs(it.first - center.first) } ?: 0f
            val halfDepthPx = edgeZ?.let { kotlin.math.abs(it.second - center.second) } ?: 0f
            val hitRadius = max(34f, max(halfWidthPx, halfDepthPx) + 22f)
            val deltaX = x - center.first
            val deltaY = y - center.second
            val distanceSquared = deltaX * deltaX + deltaY * deltaY
            if (distanceSquared <= hitRadius * hitRadius) Pair(part, distanceSquared) else null
        }.minByOrNull { it.second }?.first
    }

    private fun boardPointAtScreen(screenX: Float, screenY: Float, width: Int, height: Int): Pair<Float, Float>? {
        if (width <= 0 || height <= 0) return null
        val view = FloatArray(16)
        val projection = FloatArray(16)
        val vp = FloatArray(16)
        val inverse = FloatArray(16)
        buildCamera(view, projection, width.toFloat() / height.toFloat())
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
        if (!Matrix.invertM(inverse, 0, vp, 0)) return null
        val ndcX = 2f * screenX / width - 1f
        val ndcY = 1f - 2f * screenY / height
        val near = FloatArray(4)
        val far = FloatArray(4)
        Matrix.multiplyMV(near, 0, inverse, 0, floatArrayOf(ndcX, ndcY, -1f, 1f), 0)
        Matrix.multiplyMV(far, 0, inverse, 0, floatArrayOf(ndcX, ndcY, 1f, 1f), 0)
        if (kotlin.math.abs(near[3]) < 0.0001f || kotlin.math.abs(far[3]) < 0.0001f) return null
        val nx = near[0] / near[3]
        val ny = near[1] / near[3]
        val nz = near[2] / near[3]
        val fx = far[0] / far[3]
        val fy = far[1] / far[3]
        val fz = far[2] / far[3]
        val dx = fx - nx
        val dy = fy - ny
        val dz = fz - nz
        if (kotlin.math.abs(dy) < 0.0001f) return null
        val t = (0.225f - ny) / dy
        if (t < 0f) return null
        return Pair(nx + dx * t, nz + dz * t)
    }

    @Synchronized fun handleTapScreen(x: Float, y: Float, width: Int, height: Int) {
        if (wireMode) {
            val target = pickEndpoint(x, y, width, height)
            if (target == null) {
                report("Titik tidak terdeteksi. Perbesar papan dan ketuk pin/lubang lebih tepat.")
                return
            }
            val first = firstWireEndpoint
            if (first == null) {
                firstWireEndpoint = target.id
                dirty = true
                report("Titik awal: ${target.label}. Sekarang ketuk titik tujuan.")
            } else if (first == target.id) {
                firstWireEndpoint = null
                dirty = true
                report("Pemilihan kabel dibatalkan.")
            } else {
                val uf = buildUnionFind()
                if (uf.same(nodeForEndpoint(first), nodeForEndpoint(target.id))) {
                    firstWireEndpoint = null
                    dirty = true
                    report("Kedua titik sudah satu strip listrik.")
                } else if (wires.any {
                    (it.from == first && it.to == target.id) || (it.to == first && it.from == target.id)
                }) {
                    firstWireEndpoint = null
                    report("Kabel itu sudah terpasang.")
                } else {
                    wires.add(Wire3D(first, target.id))
                    firstWireEndpoint = null
                    simulationRunning = false
                    saveState()
                    dirty = true
                    report("Jumper terpasang: ${prettyEndpoint(first)} ↔ ${target.label}.")
                }
            }
            return
        }
        if (selectedKind != null) placeAtScreen(x, y, width, height)
    }

    @Synchronized private fun placeAtScreen(screenX: Float, screenY: Float, width: Int, height: Int): Boolean {
        val kind = selectedKind ?: return false
        val item = parts.firstOrNull { it.kind == kind } ?: return false
        val boardPoint = boardPointAtScreen(screenX, screenY, width, height) ?: run {
            report("Kamera belum siap atau titik sentuh berada di luar meja.")
            return false
        }
        var targetX = boardPoint.first
        var targetZ = boardPoint.second
        val widthPart = if (item.rotation % 180 == 90) kind.depth else kind.width
        val depthPart = if (item.rotation % 180 == 90) kind.width else kind.depth

        if (kind.needsBreadboard) {
            val probe = ScenePart(kind, 0f, 0f, rotation = item.rotation)
            val firstOffset = terminalPattern(probe).first()
            val snappedX = nearestHoleX(targetX + firstOffset.second) ?: run {
                report("Kaki pertama berada di luar kisi kolom.")
                return false
            }
            val snappedZ = nearestHoleZ(targetZ + firstOffset.third) ?: run {
                report("Kaki pertama berada di luar kisi baris.")
                return false
            }
            targetX = snappedX - firstOffset.second
            targetZ = snappedZ - firstOffset.third

            val pins = terminalPattern(ScenePart(kind, targetX, targetZ, rotation = item.rotation))
            if (pins.any { nearestHoleX(it.second) == null || nearestHoleZ(it.third) == null }) {
                report("Tidak semua kaki sejajar dengan lubang breadboard pada orientasi ini.")
                return false
            }
            if (abs(targetX) + widthPart / 2f > 3.08f || abs(targetZ) + depthPart / 2f > 2.02f) {
                report("Tapak komponen keluar dari batas breadboard.")
                return false
            }
        } else {
            if (abs(targetX) > 7.8f || abs(targetZ) > 3.8f ||
                (abs(targetX) < 3.55f && abs(targetZ) < 2.25f) ||
                targetX > 3.55f || (targetX < -3.5f && abs(targetZ) < 1.0f)) {
                report("Pilih ruang meja kosong di luar ESP32, breadboard, dan baki komponen.")
                return false
            }
        }

        val overlap = parts.any { other ->
            other.kind != kind && other.placed &&
                abs(other.x - targetX) < (widthPart + if (other.rotation % 180 == 90) other.kind.depth else other.kind.width) / 2f + 0.13f &&
                abs(other.z - targetZ) < (depthPart + if (other.rotation % 180 == 90) other.kind.width else other.kind.depth) / 2f + 0.13f
        }
        if (overlap) {
            report("Benturan: tapak komponen menimpa komponen lain.")
            return false
        }

        item.x = targetX
        item.z = targetZ
        item.placed = true
        item.onBreadboard = kind.needsBreadboard
        selectedKind = null
        simulationRunning = false
        saveState()
        dirty = true
        report("${kind.title} terpasang; seluruh kaki disnap ke kisi breadboard.")
        return true
    }

    private fun nearestHoleX(x: Float): Float? {
        val col = ((x - holeStartX) / columnStep).roundToInt()
        if (col !in 0..14) return null
        val snap = holeStartX + col * columnStep
        return if (abs(x - snap) <= 0.08f) snap else null
    }

    private fun nearestHoleZ(z: Float): Float? {
        val row = holeRows.minByOrNull { abs(it - z) } ?: return null
        return if (abs(row - z) <= 0.08f) row else null
    }

    @Synchronized fun checkCircuit() {
        val result = checkCircuitInternal()
        report(checkMessage(result))
    }

    private fun checkMessage(result: Check3DResult): String = when {
        result.passed -> "RANGKAIAN 3D LULUS • jalur wajib, resistor dan catu terpisah sesuai."
        result.shorts.isNotEmpty() -> "BAHAYA: ${result.shorts.first()}."
        result.resistorIssues.isNotEmpty() -> result.resistorIssues.first()
        else -> "Jaringan belum lengkap: ${result.missing.take(3).joinToString("; ")}."
    }

    private fun checkCircuitInternal(): Check3DResult {
        val uf = buildUnionFind()
        val missing = mutableListOf<String>()
        val issues = mutableListOf<String>()
        val shorts = mutableListOf<String>()
        fun same(a: String, b: String) = uf.same(nodeForEndpoint(a), nodeForEndpoint(b))
        fun group(label: String, ids: List<String>) {
            if (ids.drop(1).any { !same(ids[0], it) }) missing.add(label)
        }

        group("3V3 → OLED VCC + BUZZER VCC", listOf("esp-3V3", "oled-vcc", "buzz-vcc"))
        group("GND bersama OLED/BUZZER/SENSOR/SERVO", listOf("esp-GND", "oled-gnd", "buzz-gnd", "sonar-gnd", "ext5-gnd", "servo-gnd"))
        group("GPIO21 → OLED SDA", listOf("esp-GPIO21", "oled-sda"))
        group("GPIO22 → OLED SCL", listOf("esp-GPIO22", "oled-scl"))
        group("VIN/5V → HC-SR04 VCC", listOf("esp-VIN5V", "sonar-vcc"))
        group("GPIO26 → sensor TRIG", listOf("esp-GPIO26", "sonar-trig"))
        group("+5V eksternal → servo VCC", listOf("ext5-vcc", "servo-vcc"))
        group("GPIO18 → servo SIGNAL", listOf("esp-GPIO18", "servo-sig"))
        group("GPIO23 → buzzer IN", listOf("esp-GPIO23", "buzz-sig"))

        val r1 = parts.first { it.kind == PartKind.R1 }
        val r2 = parts.first { it.kind == PartKind.R2 }
        if (!r1.placed) issues.add("Pasang R1 1 kΩ untuk pembagi ECHO.")
        if (!r2.placed) issues.add("Pasang R2 1.5 kΩ untuk pembagi ECHO.")
        val r1EchoSide = listOf("r1-a", "r1-b").firstOrNull { same("sonar-echo", it) }
        val r1MidSide = when (r1EchoSide) {
            "r1-a" -> "r1-b"
            "r1-b" -> "r1-a"
            else -> null
        }
        if (r1MidSide == null) {
            missing.add("ECHO → salah satu kaki R1")
        } else {
            if (!same(r1MidSide, "esp-GPIO34")) missing.add("Kaki R1 sisi tengah → GPIO34")
            val r2MidSide = listOf("r2-a", "r2-b").firstOrNull { same(r1MidSide, it) }
            if (r2MidSide == null) {
                missing.add("Titik tengah R1/R2")
            } else {
                val r2GroundSide = if (r2MidSide == "r2-a") "r2-b" else "r2-a"
                if (!same(r2GroundSide, "esp-GND")) missing.add("Kaki R2 sisi luar → GND")
            }
        }
        if (same("r1-a", "r1-b")) issues.add("R1 tersingkat: kedua kaki berada pada satu jaringan.")
        if (same("r2-a", "r2-b")) issues.add("R2 tersingkat: kedua kaki berada pada satu jaringan.")

        val capacitorRequested = parts.any { it.kind == PartKind.CAPACITOR && it.placed } ||
            wires.any { it.from.startsWith("cap-") || it.to.startsWith("cap-") }
        if (capacitorRequested) {
            if (parts.none { it.kind == PartKind.CAPACITOR && it.placed }) {
                issues.add("Pasang kapasitor C1 100 µF.")
            } else {
                if (same("cap-plus", "cap-minus")) {
                    issues.add("C1 tersingkat: kaki positif dan negatif berada pada satu jaringan.")
                }
                when (preferences.getString("device_transient_c1_status", "OPEN")) {
                    "REVERSED" -> issues.add("C1 terpasang terbalik: periksa polaritas kapasitor elektrolit.")
                    "OVER_VOLTAGE" -> issues.add("C1 menerima tegangan di atas rating model 6.3 V.")
                    "POWER_FAULT" -> shorts.add("Sumber rangkaian RC bertabrakan; periksa GPIO dan rail suplai.")
                    "GPIO_OVERCURRENT" -> issues.add(
                        "Arus GPIO${preferences.getInt("device_gpio_output_fault_pin", -1)} melewati ambang peringatan model 20 mA."
                    )
                    "INVALID", "INVALID_DT" -> issues.add("C1 atau langkah waktu RC memiliki nilai tidak valid.")
                    "BYPASSED" -> issues.add("C1 ter-bypass: kedua terminal berada pada node yang sama.")
                    "FLOATING", "OPEN" -> missing.add("C1 belum berada pada jaringan RC yang memiliki referensi tegangan.")
                }
            }
        }

        // A loose R3/R4 may be used as a general-purpose resistor in an RC
        // exercise. Only a placed/wired LED or NPN makes its driver branch mandatory.
        val ledRequested = parts.any { it.kind == PartKind.LED && it.placed } ||
            wires.any { it.from.startsWith("led-") || it.to.startsWith("led-") }
        val npnRequested = parts.any { it.kind == PartKind.NPN && it.placed } ||
            wires.any { it.from.startsWith("npn-") || it.to.startsWith("npn-") }

        if (ledRequested) {
            if (parts.none { it.kind == PartKind.LED && it.placed }) issues.add("Pasang LED 5 mm.")
            if (parts.none { it.kind == PartKind.R3 && it.placed }) issues.add("Pasang R3 1 kΩ pembatas arus LED.")
            if (same("r3-a", "r3-b")) issues.add("R3 tersingkat: kedua kaki berada pada satu jaringan.")
            if (npnRequested) {
                if (parts.none { it.kind == PartKind.NPN && it.placed }) issues.add("Pasang transistor NPN 2N2222.")
                if (parts.none { it.kind == PartKind.R4 && it.placed }) issues.add("Pasang R4 1 kΩ untuk basis NPN.")
                if (!((same("ext5-vcc", "r3-a") && same("r3-b", "led-anode")) ||
                        (same("ext5-vcc", "r3-b") && same("r3-a", "led-anode")))) {
                    missing.add("+5V → R3 → LED anoda (kedua orientasi resistor diperbolehkan)")
                }
                if (!((same("esp-GPIO27", "r4-a") && same("r4-b", "npn-base")) ||
                        (same("esp-GPIO27", "r4-b") && same("r4-a", "npn-base")))) {
                    missing.add("GPIO27 → R4 → NPN basis (kedua orientasi resistor diperbolehkan)")
                }
                if (!same("npn-collector", "led-cathode")) missing.add("NPN kolektor → LED katoda")
                if (!same("npn-emitter", "esp-GND")) missing.add("NPN emitor → GND")
                if (same("r4-a", "r4-b")) issues.add("R4 tersingkat: kedua kaki berada pada satu jaringan.")
            } else {
                if (!((same("esp-GPIO25", "r3-a") && same("r3-b", "led-anode")) ||
                        (same("esp-GPIO25", "r3-b") && same("r3-a", "led-anode")))) {
                    missing.add("GPIO25 → R3 → LED anoda (kedua orientasi resistor diperbolehkan)")
                }
                if (!same("led-cathode", "esp-GND")) missing.add("LED katoda → GND")
            }
        }

        val buttonRequested = parts.any { it.kind == PartKind.BUTTON && it.placed } ||
            wires.any { it.from.startsWith("btn-") || it.to.startsWith("btn-") }
        if (buttonRequested) {
            if (parts.none { it.kind == PartKind.BUTTON && it.placed }) issues.add("Pasang tombol tactile 4 kaki.")
            val gpioA = same("esp-GPIO33", "btn-a1") || same("esp-GPIO33", "btn-a2")
            val gpioB = same("esp-GPIO33", "btn-b1") || same("esp-GPIO33", "btn-b2")
            val gndA = same("esp-GND", "btn-a1") || same("esp-GND", "btn-a2")
            val gndB = same("esp-GND", "btn-b1") || same("esp-GND", "btn-b2")
            if (!(gpioA && gndB) && !(gpioB && gndA)) missing.add("Tombol: satu sisi GPIO33, sisi lawan GND")
        }

        if (same("esp-3V3", "esp-GND")) shorts.add("3V3 tersambung langsung ke GND")
        if (same("ext5-vcc", "esp-GND")) shorts.add("+5V tersambung langsung ke GND")
        if (same("esp-VIN5V", "esp-GND")) shorts.add("VIN/5V tersambung langsung ke GND")
        if (parts.any { it.kind == PartKind.POWER && it.placed } && same("ext5-vcc", "ext5-gnd")) {
            shorts.add("Suplai eksternal +5V tersingkat langsung ke GND modul.")
        }
        shorts.addAll(NovalElectricalModel.powerDomainFaults { a, b -> same(a, b) })
        return Check3DResult(missing.distinct(), issues.distinct(), shorts.distinct())
    }

    private fun buildUnionFind(includeButtonPress: Boolean = true): CircuitUnionFind {
        val uf = CircuitUnionFind()
        wires.forEach { uf.union(nodeForEndpoint(it.from), nodeForEndpoint(it.to)) }
        // Both GND pins on the same ESP32 development board share the PCB ground plane.
        uf.union(nodeForEndpoint("esp-GND"), nodeForEndpoint("esp-GND2"))
        if (parts.any { it.kind == PartKind.BUTTON && it.placed }) {
            uf.union(nodeForEndpoint("btn-a1"), nodeForEndpoint("btn-a2"))
            uf.union(nodeForEndpoint("btn-b1"), nodeForEndpoint("btn-b2"))
            if (buttonPressed && includeButtonPress) uf.union(nodeForEndpoint("btn-a1"), nodeForEndpoint("btn-b1"))
        }
        return uf
    }

    private fun nodeForEndpoint(id: String): String {
        breadboardNode(id)?.let { return it }
        val endpoint = componentEndpoint(id)
        if (endpoint != null) {
            val owner = parts.firstOrNull { part -> terminalPattern(part).any { it.first == id } }
            if (owner != null && owner.placed && owner.onBreadboard) {
                breadboardNodeAtWorld(endpoint.point.x, endpoint.point.z)?.let { return it }
            }
        }
        return id
    }

    private fun breadboardNode(id: String): String? {
        if (id.startsWith("bb-hole-")) {
            val p = id.split("-")
            if (p.size != 4) return null
            val row = p[2].uppercase()
            val col = p[3].toIntOrNull() ?: return null
            if (col !in 1..15 || row !in rowNames) return null
            return if (row in listOf("A", "B", "C", "D", "E")) "strip-upper-$col" else "strip-lower-$col"
        }
        if (id.startsWith("bb-rail-")) {
            val p = id.split("-")
            if (p.size != 5) return null
            val col = p[4].toIntOrNull() ?: return null
            if (col !in 1..15) return null
            return "rail-${p[2]}-${p[3]}-${if (col <= 7) 1 else 2}"
        }
        return null
    }

    private fun breadboardNodeAtWorld(x: Float, z: Float): String? {
        val col = ((x - holeStartX) / columnStep).roundToInt() + 1
        if (col !in 1..15 || abs(x - (holeStartX + (col - 1) * columnStep)) > 0.08f) return null
        val row = holeRows.indices.minByOrNull { abs(holeRows[it] - z) } ?: return null
        if (abs(holeRows[row] - z) > 0.08f) return null
        return if (row < 5) "strip-upper-$col" else "strip-lower-$col"
    }

    private fun baseTerminalPattern(kind: PartKind): List<Triple<String, Float, Float>> {
        val p = columnStep
        return when (kind) {
            PartKind.OLED -> listOf(
                Triple("oled-vcc", -1.5f * p, 0.27f), Triple("oled-gnd", -0.5f * p, 0.27f),
                Triple("oled-sda", 0.5f * p, 0.27f), Triple("oled-scl", 1.5f * p, 0.27f)
            )
            PartKind.HC_SR04 -> listOf(
                Triple("sonar-vcc", -1.5f * p, 0.27f), Triple("sonar-trig", -0.5f * p, 0.27f),
                Triple("sonar-echo", 0.5f * p, 0.27f), Triple("sonar-gnd", 1.5f * p, 0.27f)
            )
            PartKind.BUZZER -> listOf(
                Triple("buzz-vcc", -p, 0.27f), Triple("buzz-gnd", 0f, 0.27f), Triple("buzz-sig", p, 0.27f)
            )
            PartKind.POWER -> listOf(Triple("ext5-vcc", -p, 0.27f), Triple("ext5-gnd", p, 0.27f))
            PartKind.SERVO -> listOf(
                Triple("servo-gnd", -0.38f, 0.85f), Triple("servo-vcc", 0f, 0.85f), Triple("servo-sig", 0.38f, 0.85f)
            )
            PartKind.LED -> listOf(Triple("led-anode", -0.5f * p, 0f), Triple("led-cathode", 0.5f * p, 0f))
            PartKind.NPN -> listOf(
                Triple("npn-base", -p, 0.18f), Triple("npn-collector", 0f, 0.18f), Triple("npn-emitter", p, 0.18f)
            )
            PartKind.BUTTON -> listOf(
                Triple("btn-a1", -0.5f * p, -0.28f), Triple("btn-a2", 0.5f * p, -0.28f),
                Triple("btn-b1", -0.5f * p, 0.28f), Triple("btn-b2", 0.5f * p, 0.28f)
            )
            PartKind.R1 -> listOf(Triple("r1-a", -1.5f * p, 0f), Triple("r1-b", 1.5f * p, 0f))
            PartKind.R2 -> listOf(Triple("r2-a", -1.5f * p, 0f), Triple("r2-b", 1.5f * p, 0f))
            PartKind.R3 -> listOf(Triple("r3-a", -1.5f * p, 0f), Triple("r3-b", 1.5f * p, 0f))
            PartKind.R4 -> listOf(Triple("r4-a", -1.5f * p, 0f), Triple("r4-b", 1.5f * p, 0f))
            PartKind.CAPACITOR -> listOf(
                Triple("cap-plus", -0.5f * p, 0f), Triple("cap-minus", 0.5f * p, 0f)
            )
        }
    }

    private fun terminalPattern(part: ScenePart): List<Triple<String, Float, Float>> =
        baseTerminalPattern(part.kind).map { (id, dx, dz) ->
            val ox = if (part.rotation % 180 == 90) -dz else dx
            val oz = if (part.rotation % 180 == 90) dx else dz
            Triple(id, part.x + ox, part.z + oz)
        }

    private fun componentEndpoint(id: String): Endpoint3D? {
        val owner = parts.firstOrNull { p -> p.placed && terminalPattern(p).any { it.first == id } } ?: return null
        val def = terminalPattern(owner).first { it.first == id }
        val y = when (owner.kind) {
            PartKind.SERVO -> 0.22f
            PartKind.NPN, PartKind.BUTTON, PartKind.LED, PartKind.CAPACITOR -> 0.25f
            PartKind.R1, PartKind.R2, PartKind.R3, PartKind.R4 -> 0.26f
            else -> 0.275f
        }
        return Endpoint3D(id, prettyEndpoint(id), Point3D(def.second, y, def.third), 5)
    }

    private fun endpointCatalog(includeHoles: Boolean): List<Endpoint3D> {
        val out = mutableListOf<Endpoint3D>()
        val left = listOf("EN", "GPIO39", "GPIO36", "GPIO34", "GPIO35", "GPIO32", "GPIO33", "GPIO25",
            "GPIO26", "GPIO27", "GPIO14", "GPIO12", "GPIO13", "GND", "VIN5V")
        val right = listOf("GPIO23", "GPIO22", "GPIO1", "GPIO3", "GPIO21", "GPIO19", "GPIO18", "GPIO5",
            "GPIO17", "GPIO16", "GPIO4", "GPIO2", "GPIO15", "GND2", "3V3")
        for (i in 0..14) {
            val x = espX - 2.24f + i * columnStep
            out.add(Endpoint3D("esp-${left[i]}", left[i], Point3D(x, 0.405f, -0.57f), 4))
            out.add(Endpoint3D("esp-${right[i]}", right[i], Point3D(x, 0.405f, 0.57f), 4))
        }
        parts.filter { it.placed }.forEach { part ->
            terminalPattern(part).forEach { (id, x, z) ->
                val y = when (part.kind) {
                    PartKind.SERVO -> 0.22f
                    PartKind.NPN, PartKind.BUTTON, PartKind.LED, PartKind.CAPACITOR -> 0.25f
                    PartKind.R1, PartKind.R2, PartKind.R3, PartKind.R4 -> 0.26f
                    else -> 0.275f
                }
                out.add(Endpoint3D(id, prettyEndpoint(id), Point3D(x, y, z), 5))
            }
        }
        if (includeHoles) {
            for (col in 1..15) {
                val x = holeStartX + (col - 1) * columnStep
                for (row in rowNames.indices) {
                    val id = "bb-hole-${rowNames[row]}-$col"
                    out.add(Endpoint3D(id, "Lubang ${rowNames[row]}$col", Point3D(x, 0.27f, holeRows[row]), 1))
                }
                listOf(
                    Triple("top", "plus", -1.91f), Triple("top", "minus", -1.70f),
                    Triple("bottom", "plus", 1.70f), Triple("bottom", "minus", 1.91f)
                ).forEach { (section, polarity, z) ->
                    val id = "bb-rail-$section-$polarity-$col"
                    out.add(Endpoint3D(id, "Rail $section $polarity $col", Point3D(x, 0.27f, z), 1))
                }
            }
        }
        return out
    }

    private fun pickEndpoint(x: Float, y: Float, width: Int, height: Int): Endpoint3D? {
        if (width <= 0 || height <= 0) return null
        val view = FloatArray(16)
        val projection = FloatArray(16)
        val vp = FloatArray(16)
        buildCamera(view, projection, width.toFloat() / height.toFloat())
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
        var best: Endpoint3D? = null
        var bestDistance = 18f * 18f
        endpointCatalog(true).forEach { ep ->
            val clip = FloatArray(4)
            Matrix.multiplyMV(clip, 0, vp, 0, floatArrayOf(ep.point.x, ep.point.y, ep.point.z, 1f), 0)
            if (clip[3] <= 0.001f) return@forEach
            val sx = (clip[0] / clip[3] + 1f) * 0.5f * width
            val sy = (1f - clip[1] / clip[3]) * 0.5f * height
            val dx = sx - x
            val dy = sy - y
            val d = dx * dx + dy * dy
            if (d < bestDistance || (abs(d - bestDistance) < 0.01f && ep.priority > (best?.priority ?: 0))) {
                bestDistance = d
                best = ep
            }
        }
        return best
    }

    private fun endpointWorld(id: String): Point3D? {
        endpointCatalog(true).firstOrNull { it.id == id }?.let { return it.point }
        if (id.startsWith("bb-hole-")) {
            val p = id.split("-")
            val row = rowNames.indexOf(p.getOrNull(2))
            val col = p.getOrNull(3)?.toIntOrNull() ?: return null
            if (row !in holeRows.indices || col !in 1..15) return null
            return Point3D(holeStartX + (col - 1) * columnStep, 0.27f, holeRows[row])
        }
        if (id.startsWith("bb-rail-")) {
            val p = id.split("-")
            val col = p.getOrNull(4)?.toIntOrNull() ?: return null
            if (col !in 1..15) return null
            val z = when ("${p.getOrNull(2)}-${p.getOrNull(3)}") {
                "top-plus" -> -1.91f
                "top-minus" -> -1.70f
                "bottom-plus" -> 1.70f
                "bottom-minus" -> 1.91f
                else -> return null
            }
            return Point3D(holeStartX + (col - 1) * columnStep, 0.27f, z)
        }
        return null
    }

    private fun prettyEndpoint(id: String): String = when {
        id.startsWith("esp-") -> id.removePrefix("esp-")
        id.startsWith("bb-hole-") -> "Lubang " + id.removePrefix("bb-hole-").replace("-", "")
        id.startsWith("bb-rail-") -> "Rail " + id.removePrefix("bb-rail-").replace("-", " ")
        else -> id.uppercase().replace("-", " ")
    }

    private fun wireColor(wire: Wire3D): Int {
        val t = (wire.from + " " + wire.to).lowercase()
        return when {
            t.contains("gnd") || t.contains("minus") -> Color.rgb(68, 132, 192)
            t.contains("vcc") || t.contains("3v3") || t.contains("vin5v") || t.contains("plus") || t.contains("ext5") ->
                Color.rgb(219, 72, 68)
            t.contains("echo") -> Color.rgb(235, 151, 76)
            t.contains("servo") -> Color.rgb(186, 133, 230)
            t.contains("led") || t.contains("npn") -> Color.rgb(242, 188, 65)
            else -> Color.rgb(54, 190, 231)
        }
    }

    private fun addCableMesh(m: SceneMeshBuilder) {
        wires.forEach { wire ->
            val a = endpointWorld(wire.from) ?: return@forEach
            val b = endpointWorld(wire.to) ?: return@forEach
            val lift = max(0.42f, max(a.y, b.y) + 0.32f)
            var previous = a
            for (i in 1..8) {
                val t = i / 8f
                val arch = 4f * (lift - max(a.y, b.y)) * t * (1f - t)
                val next = Point3D(
                    a.x + (b.x - a.x) * t,
                    a.y + (b.y - a.y) * t + arch,
                    a.z + (b.z - a.z) * t
                )
                m.rod(previous.x, previous.y, previous.z, next.x, next.y, next.z, 0.026f, wireColor(wire), 8)
                previous = next
            }
        }
    }

    private fun addTerminalMarkers(m: SceneMeshBuilder) {
        endpointCatalog(false).forEach { ep ->
            val selected = ep.id == firstWireEndpoint
            val radius = if (selected) 0.09f else if (wireMode) 0.064f else 0.046f
            val color = if (selected) Color.rgb(255, 213, 85)
                else if (ep.id.startsWith("esp-")) Color.rgb(222, 177, 91)
                else if (ep.id.contains("gnd")) Color.rgb(90, 133, 181)
                else if (ep.id.contains("vcc") || ep.id.contains("5v")) Color.rgb(214, 87, 78)
                else Color.rgb(70, 198, 224)
            m.cylinder(ep.point.x, ep.point.y - 0.025f, ep.point.z, radius, 0.045f, 10, color)
        }
        if (wireMode) {
            for (col in 1..15) {
                val x = holeStartX + (col - 1) * columnStep
                holeRows.forEach { z -> m.cylinder(x, 0.265f, z, 0.052f, 0.012f, 8, Color.rgb(94, 155, 171)) }
            }
        }
    }

    private fun publishElectricalModel() {
        val uf = buildUnionFind(includeButtonPress = false)
        fun same(a: String, b: String): Boolean =
            uf.same(nodeForEndpoint(a), nodeForEndpoint(b))
        fun placed(kind: PartKind): Boolean = parts.any { it.kind == kind && it.placed }

        val r1EchoSide = listOf("r1-a", "r1-b").firstOrNull { same("sonar-echo", it) }
        val r1MidSide = when (r1EchoSide) {
            "r1-a" -> "r1-b"
            "r1-b" -> "r1-a"
            else -> null
        }
        val r2MidSide = r1MidSide?.let { middle ->
            listOf("r2-a", "r2-b").firstOrNull { same(middle, it) }
        }
        val r2GroundSide = when (r2MidSide) {
            "r2-a" -> "r2-b"
            "r2-b" -> "r2-a"
            else -> null
        }
        val sensorConnected = placed(PartKind.HC_SR04) && placed(PartKind.R1) && placed(PartKind.R2) &&
            same("esp-VIN5V", "sonar-vcc") &&
            same("esp-GND", "sonar-gnd") &&
            same("esp-GPIO26", "sonar-trig") &&
            r1MidSide != null &&
            same(r1MidSide, "esp-GPIO34") &&
            r2MidSide != null &&
            same(r1MidSide, r2MidSide) &&
            r2GroundSide != null &&
            same(r2GroundSide, "esp-GND")

        val buttonGpioA = same("esp-GPIO33", "btn-a1") || same("esp-GPIO33", "btn-a2")
        val buttonGpioB = same("esp-GPIO33", "btn-b1") || same("esp-GPIO33", "btn-b2")
        val buttonGndA = same("esp-GND", "btn-a1") || same("esp-GND", "btn-a2")
        val buttonGndB = same("esp-GND", "btn-b1") || same("esp-GND", "btn-b2")
        val buttonConnected = placed(PartKind.BUTTON) &&
            ((buttonGpioA && buttonGndB) || (buttonGpioB && buttonGndA))

        val buzzerConnected = placed(PartKind.BUZZER) &&
            same("esp-3V3", "buzz-vcc") &&
            same("esp-GND", "buzz-gnd") &&
            same("esp-GPIO23", "buzz-sig")

        val servoConnected = placed(PartKind.SERVO) && placed(PartKind.POWER) &&
            same("ext5-vcc", "servo-vcc") &&
            same("ext5-gnd", "servo-gnd") &&
            same("ext5-gnd", "esp-GND") &&
            same("esp-GPIO18", "servo-sig")

        val oledConnected = placed(PartKind.OLED) &&
            same("esp-3V3", "oled-vcc") &&
            same("esp-GND", "oled-gnd") &&
            same("esp-GPIO21", "oled-sda") &&
            same("esp-GPIO22", "oled-scl")

        fun resistorBridge(source: String, target: String, first: String, second: String): Boolean =
            (same(source, first) && same(target, second)) ||
                (same(source, second) && same(target, first))

        val ledDirectConnected = placed(PartKind.LED) && placed(PartKind.R3) &&
            resistorBridge("esp-GPIO25", "led-anode", "r3-a", "r3-b") &&
            same("led-cathode", "esp-GND")

        val ledNpnConnected = placed(PartKind.LED) && placed(PartKind.R3) &&
            placed(PartKind.R4) && placed(PartKind.NPN) && placed(PartKind.POWER) &&
            same("ext5-gnd", "esp-GND") &&
            resistorBridge("ext5-vcc", "led-anode", "r3-a", "r3-b") &&
            same("led-cathode", "npn-collector") &&
            same("npn-emitter", "esp-GND") &&
            resistorBridge("esp-GPIO27", "npn-base", "r4-a", "r4-b")

        fun node(id: String): String = uf.find(nodeForEndpoint(id))
        val fixedVoltages = mutableListOf(
            DcVoltageSource(node("esp-3V3"), 3.3, "ESP32 3V3"),
            DcVoltageSource(node("esp-VIN5V"), 5.0, "ESP32 VIN/5V"),
            DcVoltageSource(node("esp-GND"), 0.0, "ESP32 GND"),
            DcVoltageSource(node("esp-GND2"), 0.0, "ESP32 GND2")
        )
        // External 5 V only becomes a valid shared-reference source when its GND is
        // physically joined to the ESP32 ground network.
        val externalSupplyGrounded = placed(PartKind.POWER) && same("ext5-gnd", "esp-GND")
        if (externalSupplyGrounded) {
            fixedVoltages += DcVoltageSource(node("ext5-vcc"), 5.0, "Suplai eksternal +5V")
        }
        // The sensor ECHO output is modelled at nominal 5 V HIGH when its supply is wired.
        val echoSourceActive = placed(PartKind.HC_SR04) &&
            same("esp-VIN5V", "sonar-vcc") && same("esp-GND", "sonar-gnd")
        if (echoSourceActive) {
            fixedVoltages += DcVoltageSource(node("sonar-echo"), 5.0, "HC-SR04 ECHO HIGH")
        }

        val resistorElements = mutableListOf<DcResistor>()
        if (placed(PartKind.R1)) resistorElements += DcResistor("R1", node("r1-a"), node("r1-b"), 1_000.0)
        if (placed(PartKind.R2)) resistorElements += DcResistor("R2", node("r2-a"), node("r2-b"), 1_500.0)
        if (placed(PartKind.R3)) resistorElements += DcResistor("R3", node("r3-a"), node("r3-b"), 1_000.0)
        if (placed(PartKind.R4)) resistorElements += DcResistor("R4", node("r4-a"), node("r4-b"), 1_000.0)

        val dc = NovalElectricalModel.solveDcNetwork(fixedVoltages, resistorElements)
        val externalSupplyShorts = if (placed(PartKind.POWER) && same("ext5-vcc", "ext5-gnd")) {
            listOf("Suplai eksternal +5V tersingkat langsung ke GND modul.")
        } else emptyList()
        val powerFaults = (
            NovalElectricalModel.powerDomainFaults { a, b -> same(a, b) } +
                dc.sourceConflicts + externalSupplyShorts
            ).distinct()
        val powerFaultMessage = powerFaults.firstOrNull().orEmpty()
        val echoNodeVoltage = dc.nodeVoltages[node("esp-GPIO34")]
        val echoInputFault = echoSourceActive && echoNodeVoltage != null && echoNodeVoltage > 3.3 + 1e-6
        val echoInputFaultMessage = if (echoInputFault) {
            "GPIO34 menerima ECHO HIGH ${"%.2f".format(java.util.Locale.US, echoNodeVoltage)} V; periksa pembagi tegangan."
        } else ""
        val r1Branch = dc.branches["R1"]
        val r2Branch = dc.branches["R2"]
        val dividerSolved = sensorConnected && powerFaults.isEmpty() && !echoInputFault &&
            echoNodeVoltage != null && r1Branch?.status == "SOLVED" && r2Branch?.status == "SOLVED"
        val circuitRevision = preferences.getLong("circuit_revision", 0L) + 1L
        val dcNodeCount = dc.nodeVoltages.size + dc.floatingNodes.size
        val dcBranchSummary = dc.branches.entries
            .sortedBy { it.key }
            .joinToString(" • ") { (id, branch) ->
                if (branch.status == "SOLVED") {
                    "$id ${"%.2f".format(java.util.Locale.US, kotlin.math.abs(branch.currentMilliAmps ?: 0.0))}mA"
                } else "$id ${branch.status}"
            }

        preferences.edit()
            .putBoolean("device_sensor_connected", sensorConnected)
            .putBoolean("device_button_connected", buttonConnected)
            .putBoolean("device_buzzer_connected", buzzerConnected)
            .putBoolean("device_servo_connected", servoConnected)
            .putBoolean("device_oled_connected", oledConnected)
            .putBoolean("device_led_direct_connected", ledDirectConnected)
            .putBoolean("device_led_npn_connected", ledNpnConnected)
            .putBoolean("device_power_fault", powerFaults.isNotEmpty())
            .putString("device_power_fault_message", powerFaultMessage)
            .putFloat("device_echo_divider_voltage_v", if (dividerSolved) echoNodeVoltage!!.toFloat() else 0f)
            .putFloat("device_echo_input_voltage_v", (echoNodeVoltage ?: 0.0).toFloat())
            .putBoolean("device_echo_input_fault", echoInputFault)
            .putString("device_echo_input_fault_message", echoInputFaultMessage)
            .putFloat("device_echo_divider_current_ma", if (dividerSolved) kotlin.math.abs(r1Branch!!.currentMilliAmps ?: 0.0).toFloat() else 0f)
            .putFloat("device_echo_r1_power_mw", if (dividerSolved) (r1Branch!!.powerMilliwatts ?: 0.0).toFloat() else 0f)
            .putFloat("device_echo_r2_power_mw", if (dividerSolved) (r2Branch!!.powerMilliwatts ?: 0.0).toFloat() else 0f)
            .putInt("device_dc_network_node_count", dcNodeCount)
            .putInt("device_dc_network_resistor_count", resistorElements.size)
            .putInt("device_dc_network_floating_count", dc.floatingNodes.size)
            .putString("device_dc_network_branch_summary", dcBranchSummary)
            .putString("device_dc_network_fault", (dc.sourceConflicts + dc.invalidResistors).joinToString(" • "))
            .putString("device_echo_divider_status", if (dividerSolved) "SOLVED" else if (echoInputFault) "INPUT_OVER_3V3" else if (sensorConnected) "NOT_SOLVED" else "OPEN")
            .putLong("circuit_revision", circuitRevision)
            .apply()
    }

    @Synchronized fun saveState() {
        val ps = JSONArray()
        parts.forEach {
            ps.put(JSONObject().put("kind", it.kind.name).put("x", it.x).put("z", it.z)
                .put("placed", it.placed).put("rotation", it.rotation))
        }
        val ws = JSONArray()
        wires.forEach { ws.put(JSONObject().put("from", it.from).put("to", it.to)) }
        preferences.edit().putString("parts", ps.toString()).putString("wires", ws.toString()).apply()
        publishElectricalModel()
    }

    private fun loadState() {
        try {
            val ps = JSONArray(preferences.getString("parts", "[]") ?: "[]")
            for (i in 0 until ps.length()) {
                val j = ps.optJSONObject(i) ?: continue
                val kind = runCatching { PartKind.valueOf(j.optString("kind")) }.getOrNull() ?: continue
                val part = parts.firstOrNull { it.kind == kind } ?: continue
                part.x = j.optDouble("x", part.trayX.toDouble()).toFloat()
                part.z = j.optDouble("z", part.trayZ.toDouble()).toFloat()
                part.placed = j.optBoolean("placed", false)
                part.onBreadboard = part.placed && kind.needsBreadboard
                part.rotation = j.optInt("rotation", 0) % 180
            }
            val ws = JSONArray(preferences.getString("wires", "[]") ?: "[]")
            for (i in 0 until ws.length()) {
                val j = ws.optJSONObject(i) ?: continue
                val from = j.optString("from")
                val to = j.optString("to")
                if (from.isNotBlank() && to.isNotBlank()) wires.add(Wire3D(from, to))
            }
        } catch (_: Exception) {
            parts.forEach { it.placed = false; it.onBreadboard = false }
            wires.clear()
        }
    }

    private fun report(message: String) { onStatus?.invoke(message) }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.035f, 0.065f, 0.105f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val vertexShader = """
            uniform mat4 uMvp;
            uniform vec3 uCameraPosition;
            uniform vec3 uLightDirection;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vLitColor;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vec3 n = normalize(aNormal);
                vec3 lightDir = normalize(uLightDirection);
                vec3 viewDir = normalize(uCameraPosition - aPosition);
                vec3 halfDir = normalize(lightDir + viewDir);
                float diffuse = max(dot(n, lightDir), 0.0);
                float specular = pow(max(dot(n, halfDir), 0.0), 32.0) *
                    (0.08 + 0.16 * diffuse);
                float rim = pow(1.0 - max(dot(n, viewDir), 0.0), 3.0) * 0.045;
                vLitColor = aColor * (0.31 + 0.69 * diffuse) + vec3(specular + rim);
            }
        """.trimIndent()
        val fragmentShader = """
            precision mediump float;
            varying vec3 vLitColor;
            void main() {
                gl_FragColor = vec4(clamp(vLitColor, 0.0, 1.0), 1.0);
            }
        """.trimIndent()
        program = createProgram(vertexShader, fragmentShader)
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        normalHandle = GLES20.glGetAttribLocation(program, "aNormal")
        colorHandle = GLES20.glGetAttribLocation(program, "aColor")
        matrixHandle = GLES20.glGetUniformLocation(program, "uMvp")
        cameraPositionHandle = GLES20.glGetUniformLocation(program, "uCameraPosition")
        lightDirectionHandle = GLES20.glGetUniformLocation(program, "uLightDirection")
        synchronized(this) {
            rebuildMesh()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aspect = width.toFloat() / max(1, height).toFloat()
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val snapshot = synchronized(this) {
            syncSketchState()
            advanceServoMotion()
            advanceTransientCircuit()
            if (dirty || vertexBuffer == null) rebuildMesh()
            Pair(vertexBuffer, vertexCount)
        }
        val buffer = snapshot.first ?: return
        if (snapshot.second == 0) return

        val view = FloatArray(16)
        val projection = FloatArray(16)
        val vp = FloatArray(16)
        val cameraPosition = FloatArray(3)
        synchronized(this) {
            buildCamera(view, projection, aspect)
            val horizontal = distance * cos(pitch)
            cameraPosition[0] = horizontal * sin(yaw)
            cameraPosition[1] = distance * sin(pitch)
            cameraPosition[2] = horizontal * cos(yaw)
        }
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, vp, 0)
        GLES20.glUniform3f(cameraPositionHandle, cameraPosition[0], cameraPosition[1], cameraPosition[2])
        GLES20.glUniform3f(lightDirectionHandle, -0.45f, 0.85f, 0.55f)
        val stride = 9 * 4
        val pBuffer = buffer.duplicate()
        pBuffer.position(0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, stride, pBuffer)

        val nBuffer = buffer.duplicate()
        nBuffer.position(3)
        GLES20.glEnableVertexAttribArray(normalHandle)
        GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, stride, nBuffer)

        val cBuffer = buffer.duplicate()
        cBuffer.position(6)
        GLES20.glEnableVertexAttribArray(colorHandle)
        GLES20.glVertexAttribPointer(colorHandle, 3, GLES20.GL_FLOAT, false, stride, cBuffer)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, snapshot.second)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(normalHandle)
        GLES20.glDisableVertexAttribArray(colorHandle)
    }

    private fun buildCamera(view: FloatArray, projection: FloatArray, currentAspect: Float) {
        val horizontal = distance * cos(pitch)
        val eyeX = horizontal * sin(yaw)
        val eyeY = distance * sin(pitch)
        val eyeZ = horizontal * cos(yaw)
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, 0f, 0.10f, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(projection, 0, 39f, max(0.3f, currentAspect), 0.1f, 55f)
    }

    /**
     * Advance the physical RC state once per rendered frame. The electrical
     * network is rebuilt from the same wire + breadboard union-find topology
     * used by the circuit checker; capacitor charge survives topology edits.
     */
    private fun advanceTransientCircuit() {
        val capacitorPlaced = parts.any { it.kind == PartKind.CAPACITOR && it.placed }
        if (!capacitorPlaced) {
            val telemetryChanged = transientCapacitorStatus != "OPEN" ||
                transientGpioOutputStatus != "IDLE" ||
                transientGpioOutputMaxCurrentMilliAmps != 0.0 ||
                transientGpioOutputFaultPin != -1
            transientCapacitorStatus = "OPEN"
            transientGpioOutputStatus = "IDLE"
            transientGpioOutputMaxCurrentMilliAmps = 0.0
            transientGpioOutputFaultPin = -1
            if (telemetryChanged) publishTransientCapacitorTelemetry(force = true)
            return
        }

        val now = SystemClock.elapsedRealtimeNanos()
        val revision = preferences.getLong("circuit_revision", 0L)
        if (revision != transientCircuitRevision) {
            // Wiring changes do not erase stored capacitor charge. Only reset the
            // time origin so an edit/pause cannot become one artificial huge step.
            transientCircuitRevision = revision
            transientLastStepNanos = now
            publishTransientCapacitorTelemetry(force = true)
            return
        }
        if (transientLastStepNanos == 0L) {
            transientLastStepNanos = now
            return
        }

        val elapsedMicros = ((now - transientLastStepNanos).coerceAtLeast(0L) / 1_000L)
        if (elapsedMicros < 500L) return
        // Limit a frame gap to 50 ms. Android rendering is not a deterministic
        // simulator clock; do not integrate a long pause as one enormous step.
        val stepMicros = elapsedMicros.coerceAtMost(50_000L)
        transientLastStepNanos = now
        lastTransientStepMicros = stepMicros

        val uf = buildUnionFind()
        fun node(id: String): String = uf.find(nodeForEndpoint(id))
        fun placed(kind: PartKind): Boolean = parts.any { it.kind == kind && it.placed }

        val sources = mutableListOf(
            DcVoltageSource(node("esp-3V3"), 3.3, "ESP32 3V3"),
            DcVoltageSource(node("esp-VIN5V"), 5.0, "ESP32 VIN/5V"),
            DcVoltageSource(node("esp-GND"), 0.0, "ESP32 GND"),
            DcVoltageSource(node("esp-GND2"), 0.0, "ESP32 GND2")
        )
        val externalSupplyGrounded = placed(PartKind.POWER) && node("ext5-gnd") == node("esp-GND")
        if (externalSupplyGrounded) {
            sources += DcVoltageSource(node("ext5-vcc"), 5.0, "Suplai eksternal +5V")
        }
        val echoSourceActive = placed(PartKind.HC_SR04) &&
            node("esp-VIN5V") == node("sonar-vcc") &&
            node("esp-GND") == node("sonar-gnd")
        if (echoSourceActive) {
            sources += DcVoltageSource(node("sonar-echo"), 5.0, "HC-SR04 ECHO HIGH")
        }

        // GPIO output is represented as a Thevenin source behind a nominal
        // series resistance, rather than an ideal voltage imposed on the breadboard net.
        // PWM/tone is still averaged; individual switching edges are not solved.
        val resistors = mutableListOf<DcResistor>()
        val sketchState = runCatching {
            JSONObject(preferences.getString("sketch_live_state", "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        val pinModes = sketchState.optJSONObject("pinModes") ?: JSONObject()
        val gpio = sketchState.optJSONObject("gpio") ?: JSONObject()
        val pwm = sketchState.optJSONObject("pwm") ?: JSONObject()
        val tone = sketchState.optJSONObject("toneHz") ?: JSONObject()
        for (pin in 0..39) {
            val key = pin.toString()
            val mode = pinModes.optString(key, "")
            val toneFrequency = tone.optInt(key, 0)
            val toneIsSupported = toneFrequency in
                NovalBuzzerModel.MIN_SIGNAL_FREQUENCY_HZ..NovalBuzzerModel.MAX_SIGNAL_FREQUENCY_HZ
            val explicitPwmDuty = if (pwm.has(key)) pwm.optInt(key, 0).coerceIn(0, 255)
                else if (toneIsSupported) 128 else null
            val outputVoltage = NovalTransientElectricalModel.digitalOutputVoltage(
                mode = mode,
                logicLevel = gpio.optInt(key, 0),
                pwmDuty = explicitPwmDuty
            ) ?: continue
            val outputSource = NovalGpioElectricalModel.source(pin, outputVoltage) ?: continue
            val outputResistor = NovalGpioElectricalModel.seriesResistor(
                pin,
                node("esp-GPIO$pin")
            ) ?: continue
            sources += outputSource
            resistors += outputResistor
        }

        if (placed(PartKind.R1)) resistors += DcResistor("R1", node("r1-a"), node("r1-b"), 1_000.0)
        if (placed(PartKind.R2)) resistors += DcResistor("R2", node("r2-a"), node("r2-b"), 1_500.0)
        if (placed(PartKind.R3)) resistors += DcResistor("R3", node("r3-a"), node("r3-b"), 1_000.0)
        if (placed(PartKind.R4)) resistors += DcResistor("R4", node("r4-a"), node("r4-b"), 1_000.0)

        val capacitor = TransientCapacitor(
            id = "C1",
            nodeA = node("cap-plus"),
            nodeB = node("cap-minus"),
            capacitanceFarads = 100e-6,
            initialVoltageVolts = 0.0,
            // Generic teaching parameters, not measured or datasheet-specific values.
            leakageResistanceOhms = 1_000_000.0,
            esrOhms = NovalTransientElectricalModel.ILLUSTRATIVE_C1_ESR_OHMS
        )
        val previous = previousCapacitorVoltages["C1"]
            ?: preferences.getFloat("device_transient_c1_voltage_v", 0f).toDouble()
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = sources,
            resistors = resistors,
            capacitors = listOf(capacitor),
            previousCapacitorVoltages = mapOf("C1" to previous),
            dtSeconds = stepMicros / 1_000_000.0
        )
        val point = result.capacitors["C1"]
        val solvedVoltage = point?.voltageVolts
        val solvedTerminalVoltage = point?.terminalVoltageVolts
        val solvedCurrent = point?.currentMilliAmps
        val solvedLeakageCurrent = point?.leakageCurrentMilliAmps
        val solvedSeriesCurrent = point?.seriesBranchCurrentMilliAmps
        val solvedEsrDrop = point?.esrVoltageDropVolts
        val solvedEsrPower = point?.esrPowerMilliwatts
        val solvedEnergy = point?.storedEnergyMilliJoules

        val gpioBranchCurrents = (0..39).mapNotNull { pin ->
            result.resistors["GPIO${pin}_ROUT"]?.currentMilliAmps?.let { pin to it }
        }
        val overCurrent = gpioBranchCurrents.firstOrNull {
            NovalGpioElectricalModel.exceedsWarningCurrent(it.second)
        }
        transientGpioOutputMaxCurrentMilliAmps =
            gpioBranchCurrents.maxOfOrNull { abs(it.second) } ?: 0.0
        transientGpioOutputFaultPin = overCurrent?.first ?: -1
        transientGpioOutputStatus = when {
            overCurrent != null -> "OVERCURRENT"
            gpioBranchCurrents.isNotEmpty() -> "OK"
            else -> "IDLE"
        }

        transientCapacitorStatus = when {
            preferences.getBoolean("device_power_fault", false) || result.sourceConflicts.isNotEmpty() ->
                "POWER_FAULT"
            overCurrent != null -> "GPIO_OVERCURRENT"
            result.invalidTimeStep -> "INVALID_DT"
            result.invalidCapacitors.isNotEmpty() || result.invalidResistors.isNotEmpty() ->
                "INVALID"
            point == null -> "INVALID"
            point.status == "BYPASSED" && capacitor.esrOhms == 0.0 -> "BYPASSED"
            point.status != "SOLVED" && point.status != "BYPASSED" -> point.status
            solvedVoltage == null || solvedTerminalVoltage == null ||
                solvedCurrent == null || solvedLeakageCurrent == null ||
                solvedSeriesCurrent == null || solvedEsrDrop == null ||
                solvedEsrPower == null || solvedEnergy == null -> "INVALID"
            solvedVoltage < -0.10 -> "REVERSED"
            solvedVoltage > 6.3 + 1e-6 -> "OVER_VOLTAGE"
            solvedCurrent > 0.02 -> "CHARGING"
            solvedCurrent < -0.02 -> "DISCHARGING"
            else -> "HOLDING"
        }

        if ((point?.status == "SOLVED" || point?.status == "BYPASSED") &&
            solvedVoltage != null && solvedTerminalVoltage != null) {
            previousCapacitorVoltages["C1"] = solvedVoltage
            transientCapacitorVoltage = solvedVoltage
            transientCapacitorTerminalVoltage = solvedTerminalVoltage
            transientCapacitorCurrentMilliAmps = solvedCurrent ?: 0.0
            transientCapacitorLeakageCurrentMilliAmps = solvedLeakageCurrent ?: 0.0
            transientCapacitorSeriesCurrentMilliAmps = solvedSeriesCurrent ?: 0.0
            transientCapacitorEsrDropVolts = solvedEsrDrop ?: 0.0
            transientCapacitorEsrPowerMilliwatts = solvedEsrPower ?: 0.0
            transientCapacitorEnergyMilliJoules = solvedEnergy ?: 0.0
        }
        publishTransientCapacitorTelemetry()
    }

    private fun publishTransientCapacitorTelemetry(force: Boolean = false) {
        val voltage = transientCapacitorVoltage
        val terminalVoltage = transientCapacitorTerminalVoltage
        val current = transientCapacitorCurrentMilliAmps
        val leakageCurrent = transientCapacitorLeakageCurrentMilliAmps
        val seriesCurrent = transientCapacitorSeriesCurrentMilliAmps
        val esrDrop = transientCapacitorEsrDropVolts
        val esrPower = transientCapacitorEsrPowerMilliwatts
        val energy = transientCapacitorEnergyMilliJoules
        val now = SystemClock.elapsedRealtimeNanos()
        if (!force && now - lastTransientTelemetryNanos < 100_000_000L) return
        lastTransientTelemetryNanos = now
        preferences.edit()
            .putString("device_transient_c1_status", transientCapacitorStatus)
            .putFloat("device_transient_c1_voltage_v", voltage.toFloat())
            .putFloat("device_transient_c1_terminal_voltage_v", terminalVoltage.toFloat())
            .putFloat("device_transient_c1_current_ma", current.toFloat())
            .putFloat("device_transient_c1_leakage_ma", leakageCurrent.toFloat())
            .putFloat("device_transient_c1_branch_current_ma", seriesCurrent.toFloat())
            .putFloat("device_transient_c1_esr_drop_v", esrDrop.toFloat())
            .putFloat("device_transient_c1_esr_power_mw", esrPower.toFloat())
            .putFloat("device_transient_c1_energy_mj", energy.toFloat())
            .putFloat("device_transient_c1_capacitance_uf", 100f)
            .putFloat("device_gpio_output_max_current_ma", transientGpioOutputMaxCurrentMilliAmps.toFloat())
            .putString("device_gpio_output_status", transientGpioOutputStatus)
            .putInt("device_gpio_output_fault_pin", transientGpioOutputFaultPin)
            .putInt("device_transient_step_us", lastTransientStepMicros.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            .apply()
    }

    private fun syncSketchState() {
        val revision = preferences.getLong("sketch_revision", 0L)
        val circuitRevision = preferences.getLong("circuit_revision", 0L)
        if (revision == appliedSketchRevision && circuitRevision == appliedCircuitRevision) return
        appliedSketchRevision = revision
        appliedCircuitRevision = circuitRevision
        val json = runCatching {
            JSONObject(preferences.getString("sketch_live_state", "{}") ?: "{}")
        }.getOrNull() ?: return

        simulationRunning = json.optBoolean("running", false)
        val gpio = json.optJSONObject("gpio") ?: JSONObject()
        val pwm = json.optJSONObject("pwm") ?: JSONObject()
        val tone = json.optJSONObject("toneHz") ?: JSONObject()
        val pinModes = json.optJSONObject("pinModes") ?: JSONObject()
        val pwm25Duty = if (pwm.has("25")) pwm.optInt("25", 0) else null
        val pwm27Duty = if (pwm.has("27")) pwm.optInt("27", 0) else null
        val gpio25High = gpio.optInt("25", 0) != 0
        val gpio27High = gpio.optInt("27", 0) != 0
        val tone23Frequency = tone.optInt("23", 0).coerceAtLeast(0)
        val digitalBuzzerHigh = pinModes.optString("23") == "OUTPUT" &&
            gpio.optInt("23", 0) != 0

        // Pin output drives a load only while its net is connected and no incompatible
        // 3.3 V / 5 V power domains are shorted together.
        val powerFault = preferences.getBoolean("device_power_fault", false)
        val directLedConnected = preferences.getBoolean("device_led_direct_connected", false)
        val npnLedConnected = preferences.getBoolean("device_led_npn_connected", false)
        val directDuty = when {
            pwm25Duty != null -> NovalPwmModel.dutyFraction(pwm25Duty).toDouble()
            gpio25High && pinModes.optString("25") == "OUTPUT" -> 1.0
            else -> 0.0
        }
        val npnDuty = when {
            pwm27Duty != null -> NovalPwmModel.dutyFraction(pwm27Duty).toDouble()
            gpio27High && pinModes.optString("27") == "OUTPUT" -> 1.0
            else -> 0.0
        }
        val directLed = if (directLedConnected && !powerFault) {
            NovalSemiconductorModel.solveDirectLed(
                sourceVoltageVolts = 3.3,
                dutyFraction = directDuty,
                seriesResistanceOhms = 1_000.0
            )
        } else NovalSemiconductorModel.LedOperatingPoint(
            if (powerFault) "POWER_FAULT" else "OPEN"
        )
        val npnLed = if (npnLedConnected && !powerFault) {
            NovalSemiconductorModel.solveNpnLed(
                supplyVoltageVolts = 5.0,
                gpioDriveVoltageVolts = if (npnDuty > 0.0) 3.3 else 0.0,
                dutyFraction = npnDuty,
                ledSeriesResistanceOhms = 1_000.0,
                baseResistanceOhms = 1_000.0
            )
        } else NovalSemiconductorModel.NpnOperatingPoint(
            status = if (powerFault) "POWER_FAULT" else "OPEN"
        )
        val directBrightness = directLed.brightnessFraction.toFloat()
        val npnBrightness = npnLed.led.brightnessFraction.toFloat()
        ledBrightness = maxOf(directBrightness, npnBrightness).coerceIn(0f, 1f)
        ledActive = ledBrightness > 0f
        // Save electrical operating points for the live monitor. These values
        // are recalculated only when the sketch or circuit revision changes.
        preferences.edit()
            .putString("device_led_direct_model_status", directLed.status)
            .putFloat("device_led_direct_peak_current_ma", directLed.peakCurrentMilliAmps.toFloat())
            .putFloat("device_led_direct_average_current_ma", directLed.averageCurrentMilliAmps.toFloat())
            .putFloat("device_led_direct_forward_voltage_v", directLed.forwardVoltageVolts.toFloat())
            .putFloat("device_led_direct_resistor_power_mw", directLed.resistorPowerMilliwatts.toFloat())
            .putBoolean("device_led_direct_overcurrent", directLed.overCurrent)
            .putString("device_led_npn_model_status", npnLed.status)
            .putFloat("device_led_npn_base_peak_current_ma", npnLed.baseCurrentPeakMilliAmps.toFloat())
            .putFloat("device_led_npn_base_average_current_ma", npnLed.baseCurrentAverageMilliAmps.toFloat())
            .putFloat("device_led_npn_collector_peak_current_ma", npnLed.collectorCurrentPeakMilliAmps.toFloat())
            .putFloat("device_led_npn_collector_average_current_ma", npnLed.collectorCurrentAverageMilliAmps.toFloat())
            .putFloat("device_led_npn_vce_v", npnLed.collectorEmitterVoltageVolts.toFloat())
            .putFloat("device_led_npn_base_resistor_power_mw", npnLed.baseResistorPowerMilliwatts.toFloat())
            .putFloat("device_led_npn_forward_voltage_v", npnLed.led.forwardVoltageVolts.toFloat())
            .putFloat("device_led_npn_resistor_power_mw", npnLed.led.resistorPowerMilliwatts.toFloat())
            .putBoolean("device_led_npn_overcurrent", npnLed.led.overCurrent)
            .apply()
        publishBuzzerTelemetry(tone23Frequency, digitalBuzzerHigh)
        servoConnectedActive = !powerFault &&
            preferences.getBoolean("device_servo_connected", false)
        if (servoConnectedActive) {
            val servoByPin = json.optJSONObject("servoByPin") ?: JSONObject()
            val commandedAngle = servoByPin.optInt("18", json.optInt("servo", 0))
            requestServoAngle(commandedAngle)
        }
        publishServoTelemetry()

        if (!powerFault && preferences.getBoolean("device_oled_connected", false)) {
            oledLine1 = json.optString("oled1", "NOVAL SIAP")
            oledLine2 = json.optString("oled2", "")
            oledFrameBytes = runCatching {
                Base64.decode(json.optString("lcdFrame", ""), Base64.DEFAULT).copyOf(1024)
            }.getOrDefault(ByteArray(1024))
        } else {
            if (powerFault) {
                oledLine1 = "POWER DOMAIN FAULT"
                oledLine2 = "Periksa rail 3V3 / 5V"
            } else {
                oledLine1 = "OLED BELUM TERHUBUNG"
                oledLine2 = "Periksa GPIO21/22 dan daya"
            }
            oledFrameBytes = ByteArray(1024)
        }

        val missing = mutableListOf<String>()
        if (simulationRunning) {
            if (!preferences.getBoolean("device_sensor_connected", false)) missing.add("HC-SR04")
            if (!preferences.getBoolean("device_button_connected", false)) missing.add("tombol")
            if (!preferences.getBoolean("device_buzzer_connected", false)) missing.add("buzzer")
            if (!preferences.getBoolean("device_servo_connected", false)) missing.add("servo")
            if (!preferences.getBoolean("device_oled_connected", false)) missing.add("OLED")
        }
        val notice = when {
            powerFault -> preferences.getString("device_power_fault_message", "Kesalahan domain daya.") ?: "Kesalahan domain daya."
            missing.isNotEmpty() -> "Sketch berjalan; komponen belum terhubung: " + missing.joinToString(", ") + "."
            else -> ""
        }
        if (notice != lastSketchWiringNotice) {
            if (notice.isNotEmpty()) report(notice)
            lastSketchWiringNotice = notice
        }
        dirty = true
    }

    private fun rebuildMesh() {
        val builder = SceneMeshBuilder()
        addWorkbench(builder)
        addEsp32(builder)
        parts.forEach { part ->
            addPart(builder, part)
            if (selectedKind == part.kind) addSelectionOutline(builder, part)
        }
        addCableMesh(builder)
        addTerminalMarkers(builder)
        val data = builder.toFloatArray()
        vertexBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
        vertexCount = data.size / 9
        dirty = false
    }

    private fun addWorkbench(m: SceneMeshBuilder) {
        m.box(0f, -0.18f, 0f, 17f, 0.34f, 9f, Color.rgb(31, 42, 56))
        m.box(0f, -0.365f, 0f, 17.2f, 0.06f, 9.2f, Color.rgb(16, 24, 35))
        m.box(0f, 0.012f, 0f, 16.7f, 0.035f, 8.7f, Color.rgb(54, 66, 79))

        // Breadboard body and center trench
        m.box(0f, 0.12f, 0f, 6.6f, 0.22f, 4.2f, Color.rgb(223, 229, 224))
        m.box(0f, 0.236f, 0f, 6.48f, 0.018f, 4.08f, Color.rgb(239, 241, 234))
        m.box(0f, 0.249f, 0.16f, 6.0f, 0.014f, 0.28f, Color.rgb(179, 188, 183))
        m.box(0f, 0.258f, 0.16f, 5.88f, 0.006f, 0.035f, Color.rgb(133, 144, 138))

        // Four power rails and their printed polarity bands
        val railZ = floatArrayOf(-1.91f, -1.70f, 1.70f, 1.91f)
        for (i in railZ.indices) {
            val positive = i % 2 == 0
            val railColor = if (positive) Color.rgb(198, 62, 61) else Color.rgb(57, 113, 162)
            m.box(-1.28f, 0.253f, railZ[i], 1.92f, 0.009f, 0.025f, railColor)
            m.box(1.12f, 0.253f, railZ[i], 2.24f, 0.009f, 0.025f, railColor)
            for (col in 0..14) {
                val x = holeStartX + col * columnStep
                m.cylinder(x, 0.258f, railZ[i], 0.055f, 0.012f, 8, Color.rgb(73, 83, 85))
            }
        }

        // Two independent five-hole strips separated by the center channel
        for (col in 0..14) {
            val x = holeStartX + col * columnStep
            for (z in holeRows) {
                m.cylinder(x, 0.252f, z, 0.060f, 0.012f, 10, Color.rgb(67, 76, 78))
                m.cylinder(x, 0.260f, z, 0.036f, 0.006f, 10, Color.rgb(24, 33, 37))
            }
        }

        // Breadboard silkscreen: numbered columns, split-bank row letters, and rail polarity.
        for (rowIndex in holeRows.indices) {
            m.text(rowNames[rowIndex], -2.88f, 0.270f, holeRows[rowIndex],
                0.095f, Color.rgb(79, 92, 88), 1)
        }
        for (col in 0..14) {
            m.text((col + 1).toString(), holeStartX + col * columnStep, 0.270f, -1.56f,
                0.075f, Color.rgb(83, 94, 90), 2)
        }
        for (i in railZ.indices) {
            val positive = i % 2 == 0
            val railColor = if (positive) Color.rgb(198, 62, 61) else Color.rgb(57, 113, 162)
            m.text(if (positive) "+" else "-", 2.91f, 0.270f, railZ[i],
                0.12f, railColor, 1)
        }

        // Parts tray: each cell has clearance so the models are not stacked.
        m.box(5.7f, 0.045f, 0f, 4.25f, 0.10f, 7.85f, Color.rgb(67, 79, 93))
        m.box(5.7f, 0.101f, 0f, 4.13f, 0.018f, 7.72f, Color.rgb(42, 55, 70))
        for (z in floatArrayOf(-3.1f, -1.82f, -0.54f, 0.74f, 2.02f, 3.08f)) {
            m.box(5.7f, 0.116f, z, 3.98f, 0.008f, 0.018f, Color.rgb(93, 109, 122))
        }
        m.box(5.7f, 0.119f, 0f, 0.025f, 0.008f, 7.55f, Color.rgb(93, 109, 122))

        // Workbench edge trim, recessed fasteners, and a marked service area.
        m.box(0f, 0.037f, -4.31f, 16.45f, 0.025f, 0.055f, Color.rgb(82, 99, 115))
        m.box(0f, 0.037f, 4.31f, 16.45f, 0.025f, 0.055f, Color.rgb(82, 99, 115))
        m.box(-8.22f, 0.037f, 0f, 0.055f, 0.025f, 8.55f, Color.rgb(82, 99, 115))
        m.box(8.22f, 0.037f, 0f, 0.055f, 0.025f, 8.55f, Color.rgb(82, 99, 115))
        for (sx in floatArrayOf(-8.0f, 8.0f)) {
            for (sz in floatArrayOf(-4.0f, 4.0f)) {
                m.cylinder(sx, 0.031f, sz, 0.075f, 0.018f, 12, Color.rgb(151, 164, 174))
                m.box(sx, 0.050f, sz, 0.055f, 0.004f, 0.012f, Color.rgb(47, 57, 67))
            }
        }
        m.box(-7.1f, 0.035f, -3.55f, 1.45f, 0.012f, 0.34f, Color.rgb(29, 50, 65))
        m.box(-7.1f, 0.043f, -3.55f, 0.95f, 0.006f, 0.025f, Color.rgb(77, 181, 173))
    }

    private fun addEsp32(m: SceneMeshBuilder) {
        val x = espX
        val z = 0f
        m.box(x, 0.11f, z, 5.05f, 0.15f, 1.48f, Color.rgb(20, 105, 78))
        m.box(x, 0.191f, z, 4.93f, 0.018f, 1.36f, Color.rgb(23, 119, 88))

        // ESP-WROOM shield
        m.box(x, 0.245f, z - 0.04f, 1.23f, 0.12f, 0.94f, Color.rgb(150, 160, 161))
        m.box(x, 0.311f, z - 0.04f, 1.12f, 0.018f, 0.84f, Color.rgb(111, 124, 128))
        m.box(x, 0.324f, z - 0.04f, 0.92f, 0.008f, 0.60f, Color.rgb(133, 143, 144))

        // Pin-bank labels match the 30-pin DevKit V1 pin order used by the 2D reference.
        val leftSilkscreenPins = listOf("EN", "39", "36", "34", "35", "32", "33",
            "25", "26", "27", "14", "12", "13", "GND", "5V")
        val rightSilkscreenPins = listOf("23", "22", "TX0", "RX0", "21", "19", "18",
            "5", "17", "16", "4", "2", "15", "GND", "3V3")

        // Thirty plated header pads, black solder-mask sockets, and gold pin barrels.
        for (i in 0..14) {
            val px = x - 2.24f + i * columnStep
            for (side in listOf(-0.57f, 0.57f)) {
                m.cylinder(px, 0.194f, z + side, 0.067f, 0.014f, 14, Color.rgb(173, 132, 76))
                m.cylinder(px, 0.207f, z + side, 0.030f, 0.004f, 12, Color.rgb(25, 35, 32))
                m.box(px, 0.205f, z + side, 0.075f, 0.06f, 0.075f, Color.rgb(32, 39, 43))
                m.cylinder(px, 0.245f, z + side, 0.026f, 0.16f, 7, Color.rgb(204, 174, 105))
            }
            m.text(leftSilkscreenPins[i], px, 0.207f, z - 0.685f, 0.068f,
                Color.rgb(226, 235, 218), 4)
            m.text(rightSilkscreenPins[i], px, 0.207f, z + 0.685f, 0.068f,
                Color.rgb(226, 235, 218), 4)
        }

        // PCB-mounted USB-UART bridge, 3.3 V regulator, passives, and silkscreen.
        m.box(x - 1.42f, 0.218f, z - 0.02f, 0.48f, 0.045f, 0.34f, Color.rgb(35, 42, 44))
        for (pin in -1..1) {
            val pz = z - 0.02f + pin * 0.10f
            m.box(x - 1.68f, 0.214f, pz, 0.075f, 0.018f, 0.045f, Color.rgb(191, 177, 139))
            m.box(x - 1.16f, 0.214f, pz, 0.075f, 0.018f, 0.045f, Color.rgb(191, 177, 139))
        }
        m.text("USB UART", x - 1.42f, 0.242f, z - 0.02f, 0.062f,
            Color.rgb(226, 232, 218), 9)

        m.box(x + 1.35f, 0.218f, z - 0.05f, 0.36f, 0.045f, 0.30f, Color.rgb(39, 46, 48))
        for (pin in -1..1) {
            val px = x + 1.35f + pin * 0.105f
            m.box(px, 0.214f, z - 0.245f, 0.045f, 0.018f, 0.075f, Color.rgb(191, 177, 139))
            m.box(px, 0.214f, z + 0.145f, 0.045f, 0.018f, 0.075f, Color.rgb(191, 177, 139))
        }
        m.text("3V3 REG", x + 1.35f, 0.242f, z - 0.05f, 0.052f,
            Color.rgb(226, 232, 218), 8)
        m.text("DEVKIT V1", x + 1.62f, 0.207f, z - 0.43f, 0.062f,
            Color.rgb(226, 235, 218), 10)

        // Metal shield seam and module marking.
        m.rod(x - 0.55f, 0.331f, z - 0.49f, x + 0.55f, 0.331f, z - 0.49f,
            0.008f, Color.rgb(83, 94, 96), 8)
        m.rod(x - 0.55f, 0.331f, z + 0.41f, x + 0.55f, 0.331f, z + 0.41f,
            0.008f, Color.rgb(83, 94, 96), 8)
        m.text("ESP-WROOM-32", x, 0.332f, z - 0.04f, 0.085f,
            Color.rgb(230, 234, 226), 14)

        // USB connector, reset / boot switches and status LED
        m.box(x + 2.12f, 0.17f, z + 0.75f, 0.62f, 0.22f, 0.18f, Color.rgb(174, 184, 187))
        m.box(x + 2.12f, 0.18f, z + 0.85f, 0.40f, 0.12f, 0.08f, Color.rgb(47, 58, 65))
        m.box(x + 1.25f, 0.22f, z + 0.74f, 0.20f, 0.09f, 0.16f, Color.rgb(45, 54, 60))
        m.box(x + 1.65f, 0.22f, z + 0.74f, 0.20f, 0.09f, 0.16f, Color.rgb(45, 54, 60))
        m.cylinder(x + 0.82f, 0.25f, z - 0.73f, 0.065f, 0.035f, 10, Color.rgb(64, 189, 120))
        for (i in 0..3) {
            m.box(x - 0.40f + i * 0.27f, 0.205f, z - 0.75f, 0.11f, 0.025f, 0.05f, Color.rgb(194, 164, 91))
        }
    }

    private fun addPart(m: SceneMeshBuilder, part: ScenePart) {
        val kind = part.kind
        val x = part.x
        val z = part.z
        val width = kind.width
        val depth = kind.depth
        val surface = if (part.onBreadboard) 0.235f else 0.12f
        val bodyY = surface + 0.075f
        val board = kind.boardColor
        m.beginTransform(x, z, part.rotation)

        when (kind) {
            PartKind.OLED, PartKind.HC_SR04, PartKind.BUZZER, PartKind.POWER -> {
                m.box(x, bodyY, z, width, 0.09f, depth, board)
                m.box(x, bodyY + 0.049f, z, width * 0.94f, 0.012f, depth * 0.91f, board)
                when (kind) {
                    PartKind.OLED -> {
                        m.box(x, bodyY + 0.13f, z - 0.02f, width * 0.72f, 0.12f, depth * 0.65f, Color.rgb(6, 20, 29))
                        m.box(x, bodyY + 0.194f, z - 0.02f, width * 0.65f, 0.012f, depth * 0.56f,
                            if (simulationRunning) Color.rgb(19, 156, 166) else Color.rgb(21, 122, 133))
                        m.box(x, bodyY + 0.205f, z - 0.02f, width * 0.56f, 0.006f, 0.035f,
                            if (simulationRunning) Color.rgb(111, 255, 235) else Color.rgb(78, 225, 216))
                        m.text("SSD1306", x, bodyY + 0.057f, z + depth * 0.36f,
                            0.072f, Color.rgb(222, 235, 225), 8)
                        if (simulationRunning && preferences.getBoolean("device_oled_connected", false)) {
                            val screenWidth = width * 0.65f
                            val screenDepth = depth * 0.56f
                            val pixelWidth = screenWidth / 64f
                            val pixelDepth = screenDepth / 32f
                            fun isLit(px: Int, py: Int): Boolean {
                                if (px !in 0..127 || py !in 0..63) return false
                                val index = (py shr 3) * 128 + px
                                return index < oledFrameBytes.size &&
                                    (oledFrameBytes[index].toInt() and (1 shl (py and 7))) != 0
                            }
                            for (row in 0 until 32) for (col in 0 until 64) {
                                val sx = col * 2
                                val sy = row * 2
                                if (isLit(sx, sy) || isLit(sx + 1, sy) ||
                                    isLit(sx, sy + 1) || isLit(sx + 1, sy + 1)) {
                                    val pixelX = x - screenWidth / 2f + (col + 0.5f) * pixelWidth
                                    val pixelZ = z - screenDepth / 2f + (row + 0.5f) * pixelDepth
                                    m.box(pixelX, bodyY + 0.216f, pixelZ,
                                        pixelWidth * 0.78f, 0.004f, pixelDepth * 0.78f,
                                        Color.rgb(78, 255, 224))
                                }
                            }
                        }
                    }
                    PartKind.HC_SR04 -> {
                        for (side in listOf(-0.49f, 0.49f)) {
                            m.cylinder(x + side, bodyY + 0.09f, z - 0.12f, 0.37f, 0.31f, 24, Color.rgb(155, 165, 169))
                            m.cylinder(x + side, bodyY + 0.25f, z - 0.12f, 0.30f, 0.025f, 24, Color.rgb(80, 91, 99))
                            m.cylinder(x + side, bodyY + 0.265f, z - 0.12f, 0.22f, 0.018f, 24, Color.rgb(35, 45, 53))
                        }
                        m.box(x, bodyY + 0.11f, z + 0.52f, 0.78f, 0.08f, 0.22f, Color.rgb(24, 41, 54))
                        m.text("HC-SR04", x, bodyY + 0.154f, z + 0.52f,
                            0.082f, Color.rgb(224, 234, 228), 8)
                    }
                    PartKind.BUZZER -> {
                        m.cylinder(x, bodyY + 0.10f, z, min(width, depth) * 0.34f, 0.28f, 22, Color.rgb(31, 37, 40))
                        m.cylinder(x, bodyY + 0.245f, z, min(width, depth) * 0.26f, 0.018f, 22, Color.rgb(13, 20, 24))
                        // Recess-like dark acoustic vents on the buzzer cap.
                        for (ventX in listOf(-0.09f, 0f, 0.09f)) {
                            for (ventZ in listOf(-0.07f, 0.07f)) {
                                m.cylinder(x + ventX, bodyY + 0.265f, z + ventZ,
                                    0.018f, 0.004f, 8, Color.rgb(4, 8, 10))
                            }
                        }
                        m.cylinder(x + width * 0.34f, bodyY + 0.09f, z - depth * 0.31f, 0.045f, 0.07f, 10,
                            if (buzzerActive) Color.rgb(255, 74, 63) else Color.rgb(210, 59, 53))
                        m.text("ACTIVE", x, bodyY + 0.057f, z + depth * 0.35f,
                            0.068f, Color.rgb(222, 235, 225), 7)
                    }
                    PartKind.POWER -> {
                        m.box(x - width * 0.31f, bodyY + 0.13f, z, 0.22f, 0.22f, depth * 0.72f, Color.rgb(207, 165, 78))
                        m.box(x + width * 0.31f, bodyY + 0.13f, z, 0.22f, 0.22f, depth * 0.72f, Color.rgb(33, 43, 49))
                        m.box(x, bodyY + 0.10f, z - depth * 0.23f, 0.28f, 0.18f, 0.24f, Color.rgb(163, 176, 180))
                        m.text("5V REG", x, bodyY + 0.057f, z + depth * 0.34f,
                            0.068f, Color.rgb(222, 235, 225), 7)
                    }
                    else -> Unit
                }
            }
            PartKind.SERVO -> {
                m.box(x, bodyY + 0.03f, z, width * 0.72f, 0.46f, depth * 0.72f, Color.rgb(38, 96, 164))
                m.box(x, bodyY + 0.26f, z, width * 0.69f, 0.10f, depth * 0.68f, Color.rgb(52, 125, 195))
                m.box(x - width * 0.42f, bodyY - 0.02f, z, width * 0.22f, 0.08f, depth * 0.62f, Color.rgb(43, 106, 170))
                m.box(x + width * 0.42f, bodyY - 0.02f, z, width * 0.22f, 0.08f, depth * 0.62f, Color.rgb(43, 106, 170))
                m.cylinder(x, bodyY + 0.34f, z, 0.24f, 0.06f, 18, Color.rgb(228, 231, 220))
                m.cylinder(x, bodyY + 0.395f, z, 0.045f, 0.014f, 12, Color.rgb(181, 184, 173))
                val servoRad = Math.toRadians(servoPositionDegrees)
                val hornX = cos(servoRad).toFloat() * 0.39f
                val hornZ = sin(servoRad).toFloat() * 0.39f
                m.rod(x - hornX, bodyY + 0.41f, z - hornZ, x + hornX, bodyY + 0.41f, z + hornZ,
                    0.065f, Color.rgb(239, 239, 225), 12)
                for (side in listOf(-0.34f, 0.34f)) {
                    m.cylinder(x + side, bodyY + 0.02f, z, 0.075f, 0.018f, 12, Color.rgb(22, 31, 39))
                }
                m.rod(x - 0.38f, surface + 0.02f, z + 0.45f, x - 0.38f, surface + 0.06f, z + 0.85f, 0.035f, Color.rgb(112, 74, 49))
                m.rod(x, surface + 0.02f, z + 0.45f, x, surface + 0.06f, z + 0.85f, 0.035f, Color.rgb(205, 52, 49))
                m.rod(x + 0.38f, surface + 0.02f, z + 0.45f, x + 0.38f, surface + 0.06f, z + 0.85f, 0.035f, Color.rgb(222, 135, 49))
                m.text("SG90", x, bodyY + 0.314f, z - 0.25f, 0.065f,
                    Color.rgb(233, 239, 246), 4)
            }
            PartKind.LED -> {
                addTwoLeads(m, x, z, surface, columnStep)
                val duty = (ledBrightness * NovalPwmModel.MAX_DUTY + 0.5f).toInt()
                    .coerceIn(0, NovalPwmModel.MAX_DUTY)
                val bodyColor = NovalPwmModel.mixRgb(
                    Color.rgb(164, 48, 47), Color.rgb(255, 223, 82), duty
                )
                val lensColor = NovalPwmModel.mixRgb(
                    Color.rgb(204, 83, 70), Color.rgb(255, 249, 184), duty
                )
                m.cylinder(x, surface + 0.23f, z, 0.17f, 0.34f, 18, bodyColor)
                m.cylinder(x, surface + 0.40f, z, 0.14f, 0.025f, 18, lensColor)
            }
            PartKind.NPN -> {
                for (i in -1..1) {
                    val px = x + i * columnStep
                    m.rod(px, surface + 0.01f, z + 0.18f, px, surface + 0.17f, z + 0.18f, 0.025f, Color.rgb(203, 174, 111))
                }
                m.cylinder(x, surface + 0.29f, z, 0.22f, 0.38f, 18, Color.rgb(35, 38, 42))
                m.box(x, surface + 0.40f, z + 0.10f, 0.28f, 0.12f, 0.11f, Color.rgb(29, 32, 36))
            }
            PartKind.BUTTON -> {
                for (sideX in listOf(-0.5f * columnStep, 0.5f * columnStep)) {
                    for (sideZ in listOf(-0.28f, 0.28f)) {
                        m.rod(x + sideX, surface + 0.01f, z + sideZ, x + sideX, surface + 0.15f, z + sideZ, 0.026f, Color.rgb(205, 174, 111))
                    }
                }
                m.box(x, surface + 0.20f, z, 0.63f, 0.22f, 0.63f,
                    if (buttonPressed) Color.rgb(111, 132, 142) else Color.rgb(176, 184, 186))
                m.box(x, surface + (if (buttonPressed) 0.30f else 0.335f), z, 0.38f, 0.10f, 0.38f, Color.rgb(35, 42, 47))
                m.box(x, surface + (if (buttonPressed) 0.35f else 0.39f), z, 0.25f, 0.04f, 0.25f, Color.rgb(51, 59, 63))
                m.cylinder(x, surface + (if (buttonPressed) 0.37f else 0.405f), z,
                    0.105f, 0.018f, 16, Color.rgb(65, 77, 83))
            }
            PartKind.CAPACITOR -> {
                // Generic 100 µF polarized electrolytic capacitor (6.3 V model rating).
                val voltageFraction = (abs(transientCapacitorVoltage) / 6.3).toFloat().coerceIn(0f, 1f)
                val shellColor = NovalPwmModel.mixRgb(
                    Color.rgb(28, 75, 119), Color.rgb(54, 163, 207),
                    (voltageFraction * 255f).roundToInt()
                )
                m.rod(x - 0.5f * columnStep, surface + 0.005f, z,
                    x - 0.5f * columnStep, surface + 0.18f, z, 0.024f, Color.rgb(199, 179, 128))
                m.rod(x + 0.5f * columnStep, surface + 0.005f, z,
                    x + 0.5f * columnStep, surface + 0.18f, z, 0.024f, Color.rgb(199, 179, 128))
                m.cylinder(x, surface + 0.34f, z, 0.22f, 0.43f, 22, shellColor)
                m.cylinder(x, surface + 0.56f, z, 0.20f, 0.025f, 22, Color.rgb(177, 185, 188))
                // Negative-terminal stripe and positive-terminal marker are visible at a glance.
                m.box(x + 0.145f, surface + 0.37f, z, 0.035f, 0.30f, 0.018f, Color.rgb(220, 226, 225))
                m.box(x - 0.145f, surface + 0.57f, z, 0.07f, 0.025f, 0.07f, Color.rgb(232, 83, 69))
            }
            PartKind.R1, PartKind.R2, PartKind.R3, PartKind.R4 -> {
                val bodyStart = x - 0.22f
                val bodyEnd = x + 0.22f
                m.rod(bodyStart, surface + 0.20f, z, bodyEnd, surface + 0.20f, z, 0.12f, Color.rgb(207, 179, 127))
                for (offset in listOf(-0.12f, -0.035f, 0.07f)) {
                    m.rod(x + offset, surface + 0.095f, z, x + offset, surface + 0.305f, z, 0.018f,
                        if (offset < 0f) Color.rgb(111, 72, 43) else if (offset < 0.05f) Color.rgb(182, 70, 46) else Color.rgb(198, 151, 52))
                }
                m.rod(x - 1.5f * columnStep, surface + 0.055f, z, bodyStart, surface + 0.20f, z, 0.022f, Color.rgb(189, 190, 180))
                m.rod(bodyEnd, surface + 0.20f, z, x + 1.5f * columnStep, surface + 0.055f, z, 0.022f, Color.rgb(189, 190, 180))
            }
        }

        if (kind != PartKind.LED && kind != PartKind.NPN && kind != PartKind.BUTTON &&
            kind != PartKind.SERVO && kind != PartKind.R1 && kind != PartKind.R2 &&
            kind != PartKind.R3 && kind != PartKind.R4 && kind != PartKind.CAPACITOR) {
            addBoardLeads(m, part, surface)
        }
        m.endTransform()
    }

    private fun addTwoLeads(m: SceneMeshBuilder, x: Float, z: Float, surface: Float, spacing: Float) {
        for (side in listOf(-1f, 1f)) {
            val px = x + side * spacing / 2f
            m.rod(px, surface + 0.005f, z, px, surface + 0.23f, z, 0.025f, Color.rgb(202, 178, 115))
        }
    }

    private fun addBoardLeads(m: SceneMeshBuilder, part: ScenePart, surface: Float) {
        val offsets = when (part.kind) {
            PartKind.OLED, PartKind.HC_SR04 -> listOf(-1.5f, -0.5f, 0.5f, 1.5f).map { it * columnStep }
            PartKind.BUZZER -> listOf(-1f, 0f, 1f).map { it * columnStep }
            PartKind.POWER -> listOf(-1f, 1f).map { it * columnStep }
            else -> listOf(-1f, 0f, 1f).map { it * columnStep }
        }
        offsets.forEachIndexed { index, offset ->
            val px = part.x + offset
            m.rod(px, surface - 0.09f, part.z + 0.27f, px, surface + 0.04f, part.z + 0.27f, 0.022f,
                if (index == 0) Color.rgb(202, 174, 104) else Color.rgb(185, 190, 180))
        }
    }

    private fun addSelectionOutline(m: SceneMeshBuilder, part: ScenePart) {
        val width = part.kind.width
        val depth = part.kind.depth
        val y = if (part.onBreadboard) 0.58f else 0.52f
        val color = Color.rgb(248, 194, 76)
        m.beginTransform(part.x, part.z, part.rotation)
        m.box(part.x, y, part.z - depth / 2f, width + 0.10f, 0.025f, 0.025f, color)
        m.box(part.x, y, part.z + depth / 2f, width + 0.10f, 0.025f, 0.025f, color)
        m.box(part.x - width / 2f, y, part.z, 0.025f, 0.025f, depth + 0.10f, color)
        m.box(part.x + width / 2f, y, part.z, 0.025f, 0.025f, depth + 0.10f, color)
        m.endTransform()
    }

    private fun defaultParts(): MutableList<ScenePart> = mutableListOf(
        ScenePart(PartKind.OLED, 4.65f, -2.48f),
        ScenePart(PartKind.HC_SR04, 6.70f, -2.48f),
        ScenePart(PartKind.SERVO, 4.65f, -1.20f),
        ScenePart(PartKind.BUZZER, 6.70f, -1.20f),
        ScenePart(PartKind.POWER, 4.65f, 0.08f),
        ScenePart(PartKind.LED, 6.70f, 0.08f),
        ScenePart(PartKind.NPN, 4.65f, 1.36f),
        ScenePart(PartKind.BUTTON, 6.70f, 1.36f),
        ScenePart(PartKind.R1, 4.65f, 2.48f),
        ScenePart(PartKind.R2, 6.70f, 2.48f),
        ScenePart(PartKind.R3, 4.65f, 3.10f),
        ScenePart(PartKind.R4, 6.70f, 3.10f),
        ScenePart(PartKind.CAPACITOR, 6.70f, 3.42f)
    )

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        return GLES20.glCreateProgram().also { programId ->
            GLES20.glAttachShader(programId, vertex)
            GLES20.glAttachShader(programId, fragment)
            GLES20.glLinkProgram(programId)
            val status = IntArray(1)
            GLES20.glGetProgramiv(programId, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val message = GLES20.glGetProgramInfoLog(programId)
                GLES20.glDeleteProgram(programId)
                throw IllegalStateException("OpenGL program link failed: " + message)
            }
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val message = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("OpenGL shader compile failed: " + message)
        }
        return shader
    }
}

private class SceneMeshBuilder {
    private val vertices = ArrayList<Float>(140000)
    private var transformActive = false
    private var originX = 0f
    private var originZ = 0f
    private var rotation = 0

    private val glyphRows = mapOf(
        'A' to intArrayOf(2, 5, 7, 5, 5), 'B' to intArrayOf(6, 5, 6, 5, 6),
        'C' to intArrayOf(3, 4, 4, 4, 3), 'D' to intArrayOf(6, 5, 5, 5, 6),
        'E' to intArrayOf(7, 4, 6, 4, 7), 'F' to intArrayOf(7, 4, 6, 4, 4),
        'G' to intArrayOf(3, 4, 5, 5, 3), 'H' to intArrayOf(5, 5, 7, 5, 5),
        'I' to intArrayOf(7, 2, 2, 2, 7), 'J' to intArrayOf(1, 1, 1, 5, 2),
        'K' to intArrayOf(5, 5, 6, 5, 5), 'L' to intArrayOf(4, 4, 4, 4, 7),
        'M' to intArrayOf(5, 7, 7, 5, 5), 'N' to intArrayOf(5, 7, 7, 7, 5),
        'O' to intArrayOf(2, 5, 5, 5, 2), 'P' to intArrayOf(6, 5, 6, 4, 4),
        'Q' to intArrayOf(2, 5, 5, 7, 3), 'R' to intArrayOf(6, 5, 6, 5, 5),
        'S' to intArrayOf(3, 4, 2, 1, 6), 'T' to intArrayOf(7, 2, 2, 2, 2),
        'U' to intArrayOf(5, 5, 5, 5, 7), 'V' to intArrayOf(5, 5, 5, 5, 2),
        'W' to intArrayOf(5, 5, 7, 7, 5), 'X' to intArrayOf(5, 5, 2, 5, 5),
        'Y' to intArrayOf(5, 5, 2, 2, 2), 'Z' to intArrayOf(7, 1, 2, 4, 7),
        '0' to intArrayOf(7, 5, 5, 5, 7), '1' to intArrayOf(2, 6, 2, 2, 7),
        '2' to intArrayOf(6, 1, 2, 4, 7), '3' to intArrayOf(6, 1, 2, 1, 6),
        '4' to intArrayOf(5, 5, 7, 1, 1), '5' to intArrayOf(7, 4, 6, 1, 6),
        '6' to intArrayOf(3, 4, 6, 5, 2), '7' to intArrayOf(7, 1, 2, 2, 2),
        '8' to intArrayOf(2, 5, 2, 5, 2), '9' to intArrayOf(2, 5, 3, 1, 6),
        '+' to intArrayOf(0, 2, 7, 2, 0), '-' to intArrayOf(0, 0, 7, 0, 0),
        '/' to intArrayOf(1, 1, 2, 4, 4), '.' to intArrayOf(0, 0, 0, 0, 2),
        ':' to intArrayOf(0, 2, 0, 2, 0), '_' to intArrayOf(0, 0, 0, 0, 7),
        ' ' to intArrayOf(0, 0, 0, 0, 0), '?' to intArrayOf(6, 1, 2, 0, 2)
    )

    fun toFloatArray(): FloatArray = vertices.toFloatArray()

    /**
     * Draws a tiny 3x5 vector-mesh font directly onto the X/Z surface plane.
     * It is used for etched-looking silkscreen labels without external textures.
     */
    fun text(
        value: String,
        centerX: Float,
        y: Float,
        centerZ: Float,
        glyphHeight: Float,
        color: Int,
        maxChars: Int = 16
    ) {
        val content = value.uppercase().take(maxChars)
        if (content.isEmpty() || glyphHeight <= 0f) return
        val cellDepth = glyphHeight / 5f
        val cellWidth = cellDepth * 0.72f
        val charGap = cellWidth * 0.42f
        val charAdvance = cellWidth * 3f + charGap
        val totalWidth = content.length * charAdvance - charGap
        var cursorX = centerX - totalWidth / 2f

        for (character in content) {
            val rows = glyphRows[character] ?: glyphRows['?']!!
            for (row in rows.indices) {
                for (column in 0..2) {
                    if ((rows[row] and (1 shl (2 - column))) == 0) continue
                    val x0 = cursorX + column * cellWidth
                    val x1 = x0 + cellWidth * 0.82f
                    val z0 = centerZ - glyphHeight / 2f + row * cellDepth
                    val z1 = z0 + cellDepth * 0.82f
                    val p0 = transformPoint(x0, z0)
                    val p1 = transformPoint(x1, z0)
                    val p2 = transformPoint(x1, z1)
                    val p3 = transformPoint(x0, z1)
                    quad(
                        v(p0.first, y, p0.second),
                        v(p1.first, y, p1.second),
                        v(p2.first, y, p2.second),
                        v(p3.first, y, p3.second),
                        0f, 1f, 0f, color
                    )
                }
            }
            cursorX += charAdvance
        }
    }

    fun beginTransform(x: Float, z: Float, degrees: Int) {
        transformActive = true
        originX = x
        originZ = z
        rotation = degrees % 180
    }
    fun endTransform() {
        transformActive = false
        rotation = 0
    }
    private fun transformPoint(x: Float, z: Float): Pair<Float, Float> {
        if (!transformActive || rotation == 0) return Pair(x, z)
        return Pair(originX - (z - originZ), originZ + (x - originX))
    }
    fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, color: Int) {
        val center = transformPoint(cx, cz)
        val bx = center.first
        val bz = center.second
        val drawSx = if (transformActive && rotation == 90) sz else sx
        val drawSz = if (transformActive && rotation == 90) sx else sz
        val x0 = bx - drawSx / 2f
        val x1 = bx + drawSx / 2f
        val y0 = cy - sy / 2f
        val y1 = cy + sy / 2f
        val z0 = bz - drawSz / 2f
        val z1 = bz + drawSz / 2f

        quad(v(x0, y0, z0), v(x1, y0, z0), v(x1, y1, z0), v(x0, y1, z0), 0f, 0f, -1f, color)
        quad(v(x1, y0, z1), v(x0, y0, z1), v(x0, y1, z1), v(x1, y1, z1), 0f, 0f, 1f, color)
        quad(v(x0, y1, z0), v(x1, y1, z0), v(x1, y1, z1), v(x0, y1, z1), 0f, 1f, 0f, color)
        quad(v(x0, y0, z1), v(x1, y0, z1), v(x1, y0, z0), v(x0, y0, z0), 0f, -1f, 0f, color)
        quad(v(x0, y0, z1), v(x0, y0, z0), v(x0, y1, z0), v(x0, y1, z1), -1f, 0f, 0f, color)
        quad(v(x1, y0, z0), v(x1, y0, z1), v(x1, y1, z1), v(x1, y1, z0), 1f, 0f, 0f, color)
    }

    fun cylinder(cx: Float, baseY: Float, cz: Float, radius: Float, height: Float, segments: Int, color: Int) {
        rod(cx, baseY, cz, cx, baseY + height, cz, radius, color, segments)
    }

    fun rod(
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        radius: Float, color: Int, segments: Int = 10
    ) {
        val a = transformPoint(x1, z1)
        val b = transformPoint(x2, z2)
        val tx1 = a.first
        val tz1 = a.second
        val tx2 = b.first
        val tz2 = b.second
        val dx = tx2 - tx1
        val dy = y2 - y1
        val dz = tz2 - tz1
        val length = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        if (length < 0.0001f) return
        val ax = dx / length
        val ay = dy / length
        val az = dz / length
        val refX: Float
        val refY: Float
        val refZ: Float
        if (abs(ay) < 0.85f) {
            refX = 0f; refY = 1f; refZ = 0f
        } else {
            refX = 0f; refY = 0f; refZ = 1f
        }
        var ux = ay * refZ - az * refY
        var uy = az * refX - ax * refZ
        var uz = ax * refY - ay * refX
        val uLength = kotlin.math.sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(0.0001f)
        ux /= uLength; uy /= uLength; uz /= uLength
        val vx = ay * uz - az * uy
        val vy = az * ux - ax * uz
        val vz = ax * uy - ay * ux
        val count = max(6, segments)

        for (i in 0 until count) {
            val a0 = (2.0 * Math.PI * i / count).toFloat()
            val a1 = (2.0 * Math.PI * (i + 1) / count).toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val n0x = ux * c0 + vx * s0
            val n0y = uy * c0 + vy * s0
            val n0z = uz * c0 + vz * s0
            val n1x = ux * c1 + vx * s1
            val n1y = uy * c1 + vy * s1
            val n1z = uz * c1 + vz * s1
            val p0 = v(tx1 + n0x * radius, y1 + n0y * radius, tz1 + n0z * radius)
            val p1 = v(tx2 + n0x * radius, y2 + n0y * radius, tz2 + n0z * radius)
            val p2 = v(tx2 + n1x * radius, y2 + n1y * radius, tz2 + n1z * radius)
            val p3 = v(tx1 + n1x * radius, y1 + n1y * radius, tz1 + n1z * radius)
            triangle(p0, p1, p2, n0x, n0y, n0z, color)
            triangle(p0, p2, p3, n1x, n1y, n1z, color)
            triangle(v(tx1, y1, tz1), p3, p0, -ax, -ay, -az, color)
            triangle(v(tx2, y2, tz2), p1, p2, ax, ay, az, color)
        }
    }

    private fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    private fun quad(
        a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray,
        nx: Float, ny: Float, nz: Float, color: Int
    ) {
        triangle(a, b, c, nx, ny, nz, color)
        triangle(a, c, d, nx, ny, nz, color)
    }

    private fun triangle(
        a: FloatArray, b: FloatArray, c: FloatArray,
        nx: Float, ny: Float, nz: Float, color: Int
    ) {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val bColor = Color.blue(color) / 255f
        add(a, nx, ny, nz, r, g, bColor)
        add(b, nx, ny, nz, r, g, bColor)
        add(c, nx, ny, nz, r, g, bColor)
    }

    private fun add(p: FloatArray, nx: Float, ny: Float, nz: Float, r: Float, g: Float, b: Float) {
        vertices.add(p[0]); vertices.add(p[1]); vertices.add(p[2])
        vertices.add(nx); vertices.add(ny); vertices.add(nz)
        vertices.add(r); vertices.add(g); vertices.add(b)
    }
}
