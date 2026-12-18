package id.noval.robotlab

import android.app.Activity
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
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
    R4("Resistor R4 • 1kΩ", 0.98f, 0.30f, Color.rgb(204, 173, 119), true)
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
        header.addView(heading, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(makeButton("KEMBALI") { finish() }, LinearLayout.LayoutParams(dp(94), dp(38)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            scene = Noval3DRenderer()
            setRenderer(scene)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, event ->
                handleSceneTouch(event)
                true
            }
        }
        root.addView(glView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            text = "Pilih komponen di bawah, lalu ketuk area kosong pada papan."
            setTextColor(Color.rgb(111, 222, 203))
            textSize = 11f
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setBackgroundColor(Color.rgb(15, 29, 45))
        }
        root.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        val hint = TextView(this).apply {
            text = "Geser untuk memutar • cubit untuk zoom • ketuk untuk memasang"
            setTextColor(Color.rgb(167, 184, 205))
            textSize = 10f
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        root.addView(hint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(27)))

        val componentScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val componentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(7), dp(5), dp(7), dp(5))
        }
        PartKind.values().forEach { kind ->
            componentRow.addView(makeButton(kind.title) {
                scene.select(kind)
                setStatus("Dipilih: " + kind.title + ". Ketuk titik kosong untuk memasang.")
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).apply {
                marginEnd = dp(6)
            })
        }
        componentScroll.addView(componentRow)
        root.addView(componentScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(7), dp(3), dp(7), dp(6))
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        controls.addView(makeButton("PUTAR 90°") { scene.rotateSelected() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(5) })
        controls.addView(makeButton("BATAL") {
            scene.cancelSelection()
            setStatus("Pemilihan komponen dibatalkan.")
        }, LinearLayout.LayoutParams(0, dp(40), 0.8f).apply { marginEnd = dp(5) })
        controls.addView(makeButton("RESET POSISI") {
            scene.resetParts()
            setStatus("Semua komponen dikembalikan ke baki.")
        }, LinearLayout.LayoutParams(0, dp(40), 1.1f))
        root.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        scene.onStatus = { message -> runOnUiThread { setStatus(message) } }
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, dp(8), 0)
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
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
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
                    if (abs(event.x - downX) > dp(5).toFloat() || abs(event.y - downY) > dp(5).toFloat()) dragging = true
                    if (dragging) scene.orbit(dx, dy)
                    lastX = event.x
                    lastY = event.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging && abs(event.x - downX) < dp(12) && abs(event.y - downY) < dp(12)) {
                    scene.placeAtScreen(event.x, event.y, glView.width, glView.height)
                }
                lastPinch = 0f
            }
            MotionEvent.ACTION_CANCEL -> {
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
        if (::glView.isInitialized) glView.onPause()
        super.onPause()
    }
}

private class Noval3DRenderer : GLSurfaceView.Renderer {
    var onStatus: ((String) -> Unit)? = null
    private val parts = defaultParts()
    private var selectedKind: PartKind? = null
    private var dirty = true
    private var vertexBuffer: FloatBuffer? = null
    private var vertexCount = 0
    private var program = 0
    private var positionHandle = 0
    private var normalHandle = 0
    private var colorHandle = 0
    private var matrixHandle = 0
    private var yaw = 0.42f
    private var pitch = 0.88f
    private var distance = 17.5f
    private var aspect = 1f

    private val holeRows = floatArrayOf(-1.40f, -1.08f, -0.76f, -0.44f, -0.12f, 0.44f, 0.76f, 1.08f, 1.40f, 1.72f)
    private val columnStep = 0.32f
    private val holeStartX = -2.24f

    @Synchronized
    fun select(kind: PartKind) {
        selectedKind = kind
        dirty = true
        report("Dipilih: " + kind.title + ". Ketuk lokasi pemasangan pada adegan 3D.")
    }

    @Synchronized
    fun cancelSelection() {
        selectedKind = null
        report("Pemilihan komponen dibatalkan.")
    }

    @Synchronized
    fun rotateSelected() {
        val kind = selectedKind
        if (kind == null) {
            report("Pilih komponen terlebih dahulu sebelum memutar.")
            return
        }
        parts.firstOrNull { it.kind == kind }?.let { it.rotation = (it.rotation + 90) % 180 }
        dirty = true
        report("Orientasi " + kind.title + " diputar 90°. Ketuk lokasi pemasangan.")
    }

    @Synchronized
    fun resetParts() {
        parts.forEach {
            it.x = it.trayX
            it.z = it.trayZ
            it.placed = false
            it.onBreadboard = false
            it.rotation = 0
        }
        selectedKind = null
        dirty = true
        report("Semua komponen kembali ke baki komponen.")
    }

    @Synchronized
    fun orbit(dx: Float, dy: Float) {
        yaw += dx * 0.008f
        pitch = (pitch + dy * 0.006f).coerceIn(0.34f, 1.38f)
    }

    @Synchronized
    fun zoom(factor: Float) {
        if (factor > 0f) distance = (distance / factor).coerceIn(11.5f, 25f)
    }

    @Synchronized
    fun placeAtScreen(screenX: Float, screenY: Float, width: Int, height: Int) {
        val kind = selectedKind
        if (kind == null) {
            report("Pilih komponen pada baki terlebih dahulu.")
            return
        }
        if (width <= 0 || height <= 0) return

        val view = FloatArray(16)
        val projection = FloatArray(16)
        val viewProjection = FloatArray(16)
        val inverse = FloatArray(16)
        buildCamera(view, projection, width.toFloat() / height.toFloat())
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
        if (!Matrix.invertM(inverse, 0, viewProjection, 0)) {
            report("Kamera belum siap. Coba ketuk lagi.")
            return
        }

        val ndcX = (2f * screenX / width.toFloat()) - 1f
        val ndcY = 1f - (2f * screenY / height.toFloat())
        val near = FloatArray(4)
        val far = FloatArray(4)
        Matrix.multiplyMV(near, 0, inverse, 0, floatArrayOf(ndcX, ndcY, -1f, 1f), 0)
        Matrix.multiplyMV(far, 0, inverse, 0, floatArrayOf(ndcX, ndcY, 1f, 1f), 0)
        if (abs(near[3]) < 0.0001f || abs(far[3]) < 0.0001f) return
        val nx = near[0] / near[3]
        val ny = near[1] / near[3]
        val nz = near[2] / near[3]
        val fx = far[0] / far[3]
        val fy = far[1] / far[3]
        val fz = far[2] / far[3]
        val dx = fx - nx
        val dy = fy - ny
        val dz = fz - nz
        val planeY = if (kind.needsBreadboard) 0.225f else 0.015f
        if (abs(dy) < 0.0001f) return
        val t = (planeY - ny) / dy
        if (t < 0f) return
        var targetX = nx + dx * t
        var targetZ = nz + dz * t

        val item = parts.firstOrNull { it.kind == kind } ?: return
        val widthPart = if (item.rotation % 180 == 90) kind.depth else kind.width
        val depthPart = if (item.rotation % 180 == 90) kind.width else kind.depth

        if (kind.needsBreadboard) {
            val nearestColumn = ((targetX - holeStartX) / columnStep).roundToInt().coerceIn(0, 14)
            targetX = holeStartX + nearestColumn * columnStep
            targetZ = holeRows.minByOrNull { abs(it - targetZ) } ?: targetZ
            if (abs(targetX) + widthPart / 2f > 3.05f || abs(targetZ) + depthPart / 2f > 1.93f) {
                report("Tidak muat: kaki komponen harus berada di area lubang breadboard.")
                return
            }
            if (targetZ in -0.32f..0.32f) {
                report("Area tengah adalah celah pemisah. Pilih baris lubang A–E atau F–J.")
                return
            }
        } else {
            if (abs(targetX) > 7.8f || abs(targetZ) > 3.8f) {
                report("Posisi berada di luar meja kerja.")
                return
            }
            if (abs(targetX) < 3.55f && abs(targetZ) < 2.25f) {
                report("SG90 berada di luar breadboard. Letakkan di ruang meja kosong.")
                return
            }
            if (targetX > 3.55f) {
                report("Jangan letakkan servo di atas baki komponen.")
                return
            }
            if (targetX < -3.5f && abs(targetZ) < 1.0f) {
                report("Area tersebut ditempati papan ESP32.")
                return
            }
        }

        val overlaps = parts.any { other ->
            other.kind != kind && other.placed &&
                abs(other.x - targetX) < (widthPart + if (other.rotation % 180 == 90) other.kind.depth else other.kind.width) / 2f + 0.13f &&
                abs(other.z - targetZ) < (depthPart + if (other.rotation % 180 == 90) other.kind.width else other.kind.depth) / 2f + 0.13f
        }
        if (overlaps) {
            report("Benturan terdeteksi. Lokasi menimpa komponen lain; pilih lubang yang lebih jauh.")
            return
        }

        item.x = targetX
        item.z = targetZ
        item.placed = true
        item.onBreadboard = kind.needsBreadboard
        selectedKind = null
        dirty = true
        report(kind.title + " terpasang. Jarak aman terhadap komponen lain terjaga.")
    }

    @Synchronized
    private fun report(message: String) {
        onStatus?.invoke(message)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.035f, 0.065f, 0.105f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        val vertexShader = """
            uniform mat4 uMvp;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            varying vec3 vColor;
            varying float vLight;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vec3 n = normalize(aNormal);
                vec3 lightDir = normalize(vec3(-0.45, 0.85, 0.55));
                vLight = 0.38 + 0.62 * max(dot(n, lightDir), 0.0);
                vColor = aColor;
            }
        """.trimIndent()
        val fragmentShader = """
            precision mediump float;
            varying vec3 vColor;
            varying float vLight;
            void main() {
                gl_FragColor = vec4(vColor * vLight, 1.0);
            }
        """.trimIndent()
        program = createProgram(vertexShader, fragmentShader)
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        normalHandle = GLES20.glGetAttribLocation(program, "aNormal")
        colorHandle = GLES20.glGetAttribLocation(program, "aColor")
        matrixHandle = GLES20.glGetUniformLocation(program, "uMvp")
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
            if (dirty || vertexBuffer == null) rebuildMesh()
            Pair(vertexBuffer, vertexCount)
        }
        val buffer = snapshot.first ?: return
        if (snapshot.second == 0) return

        val view = FloatArray(16)
        val projection = FloatArray(16)
        val vp = FloatArray(16)
        synchronized(this) {
            buildCamera(view, projection, aspect)
        }
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, vp, 0)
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

    private fun rebuildMesh() {
        val builder = SceneMeshBuilder()
        addWorkbench(builder)
        addEsp32(builder)
        parts.forEach { part ->
            addPart(builder, part)
            if (selectedKind == part.kind) addSelectionOutline(builder, part)
        }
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
            m.box(0f, 0.253f, railZ[i], 5.95f, 0.009f, 0.025f, railColor)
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

        // Parts tray: each cell has clearance so the models are not stacked.
        m.box(5.7f, 0.045f, 0f, 4.25f, 0.10f, 7.85f, Color.rgb(67, 79, 93))
        m.box(5.7f, 0.101f, 0f, 4.13f, 0.018f, 7.72f, Color.rgb(42, 55, 70))
        for (z in floatArrayOf(-3.1f, -1.82f, -0.54f, 0.74f, 2.02f, 3.08f)) {
            m.box(5.7f, 0.116f, z, 3.98f, 0.008f, 0.018f, Color.rgb(93, 109, 122))
        }
        m.box(5.7f, 0.119f, 0f, 0.025f, 0.008f, 7.55f, Color.rgb(93, 109, 122))
    }

    private fun addEsp32(m: SceneMeshBuilder) {
        val x = -5.25f
        val z = 0f
        m.box(x, 0.11f, z, 2.72f, 0.15f, 1.48f, Color.rgb(20, 105, 78))
        m.box(x, 0.191f, z, 2.60f, 0.018f, 1.36f, Color.rgb(23, 119, 88))

        // ESP-WROOM shield
        m.box(x, 0.245f, z - 0.04f, 1.23f, 0.12f, 0.94f, Color.rgb(150, 160, 161))
        m.box(x, 0.311f, z - 0.04f, 1.12f, 0.018f, 0.84f, Color.rgb(111, 124, 128))
        m.box(x, 0.324f, z - 0.04f, 0.92f, 0.008f, 0.60f, Color.rgb(133, 143, 144))

        // Thirty header pins, fifteen on each side
        for (i in 0..14) {
            val px = x - 1.02f + i * 0.145f
            for (side in listOf(-0.57f, 0.57f)) {
                m.box(px, 0.205f, z + side, 0.075f, 0.06f, 0.075f, Color.rgb(32, 39, 43))
                m.cylinder(px, 0.245f, z + side, 0.026f, 0.16f, 7, Color.rgb(204, 174, 105))
            }
        }

        // USB connector, reset / boot switches and status LED
        m.box(x, 0.17f, z + 0.75f, 0.62f, 0.22f, 0.18f, Color.rgb(174, 184, 187))
        m.box(x, 0.18f, z + 0.85f, 0.40f, 0.12f, 0.08f, Color.rgb(47, 58, 65))
        m.box(x - 0.93f, 0.22f, z + 0.74f, 0.20f, 0.09f, 0.16f, Color.rgb(45, 54, 60))
        m.box(x + 0.93f, 0.22f, z + 0.74f, 0.20f, 0.09f, 0.16f, Color.rgb(45, 54, 60))
        m.cylinder(x + 0.82f, 0.25f, z - 0.73f, 0.065f, 0.035f, 10, Color.rgb(64, 189, 120))
        for (i in 0..3) {
            m.box(x - 0.40f + i * 0.27f, 0.205f, z - 0.75f, 0.11f, 0.025f, 0.05f, Color.rgb(194, 164, 91))
        }
    }

    private fun addPart(m: SceneMeshBuilder, part: ScenePart) {
        val kind = part.kind
        val x = part.x
        val z = part.z
        val width = if (part.rotation % 180 == 90) kind.depth else kind.width
        val depth = if (part.rotation % 180 == 90) kind.width else kind.depth
        val surface = if (part.onBreadboard) 0.235f else 0.12f
        val bodyY = surface + 0.075f
        val board = kind.boardColor

        when (kind) {
            PartKind.OLED, PartKind.HC_SR04, PartKind.BUZZER, PartKind.POWER -> {
                m.box(x, bodyY, z, width, 0.09f, depth, board)
                m.box(x, bodyY + 0.049f, z, width * 0.94f, 0.012f, depth * 0.91f, board)
                when (kind) {
                    PartKind.OLED -> {
                        m.box(x, bodyY + 0.13f, z - 0.02f, width * 0.72f, 0.12f, depth * 0.65f, Color.rgb(6, 20, 29))
                        m.box(x, bodyY + 0.194f, z - 0.02f, width * 0.65f, 0.012f, depth * 0.56f, Color.rgb(21, 122, 133))
                        m.box(x, bodyY + 0.205f, z - 0.02f, width * 0.56f, 0.006f, 0.035f, Color.rgb(78, 225, 216))
                    }
                    PartKind.HC_SR04 -> {
                        for (side in listOf(-0.49f, 0.49f)) {
                            m.cylinder(x + side, bodyY + 0.09f, z - 0.12f, 0.37f, 0.31f, 24, Color.rgb(155, 165, 169))
                            m.cylinder(x + side, bodyY + 0.25f, z - 0.12f, 0.30f, 0.025f, 24, Color.rgb(80, 91, 99))
                            m.cylinder(x + side, bodyY + 0.265f, z - 0.12f, 0.22f, 0.018f, 24, Color.rgb(35, 45, 53))
                        }
                        m.box(x, bodyY + 0.11f, z + 0.52f, 0.78f, 0.08f, 0.22f, Color.rgb(24, 41, 54))
                    }
                    PartKind.BUZZER -> {
                        m.cylinder(x, bodyY + 0.10f, z, min(width, depth) * 0.34f, 0.28f, 22, Color.rgb(31, 37, 40))
                        m.cylinder(x, bodyY + 0.245f, z, min(width, depth) * 0.26f, 0.018f, 22, Color.rgb(13, 20, 24))
                        m.cylinder(x + width * 0.34f, bodyY + 0.09f, z - depth * 0.31f, 0.045f, 0.07f, 10, Color.rgb(210, 59, 53))
                    }
                    PartKind.POWER -> {
                        m.box(x - width * 0.31f, bodyY + 0.13f, z, 0.22f, 0.22f, depth * 0.72f, Color.rgb(207, 165, 78))
                        m.box(x + width * 0.31f, bodyY + 0.13f, z, 0.22f, 0.22f, depth * 0.72f, Color.rgb(33, 43, 49))
                        m.box(x, bodyY + 0.10f, z - depth * 0.23f, 0.28f, 0.18f, 0.24f, Color.rgb(163, 176, 180))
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
                m.box(x, bodyY + 0.39f, z, 0.78f, 0.035f, 0.15f, Color.rgb(239, 239, 225))
                for (side in listOf(-0.34f, 0.34f)) {
                    m.cylinder(x + side, bodyY + 0.02f, z, 0.075f, 0.018f, 12, Color.rgb(22, 31, 39))
                }
                m.rod(x - 0.38f, surface + 0.02f, z + 0.45f, x - 0.38f, surface + 0.06f, z + 0.85f, 0.035f, Color.rgb(112, 74, 49))
                m.rod(x, surface + 0.02f, z + 0.45f, x, surface + 0.06f, z + 0.85f, 0.035f, Color.rgb(205, 52, 49))
                m.rod(x + 0.38f, surface + 0.02f, z + 0.45f, x + 0.38f, surface + 0.06f, z + 0.85f, 0.035f, Color.rgb(222, 135, 49))
            }
            PartKind.LED -> {
                addTwoLeads(m, x, z, surface, 0.15f)
                m.cylinder(x, surface + 0.23f, z, 0.17f, 0.34f, 18, Color.rgb(199, 57, 53))
                m.cylinder(x, surface + 0.40f, z, 0.14f, 0.025f, 18, Color.rgb(238, 112, 92))
            }
            PartKind.NPN -> {
                for (i in -1..1) {
                    val px = x + i * 0.16f
                    m.rod(px, surface + 0.01f, z + 0.18f, px, surface + 0.17f, z + 0.18f, 0.025f, Color.rgb(203, 174, 111))
                }
                m.cylinder(x, surface + 0.29f, z, 0.22f, 0.38f, 18, Color.rgb(35, 38, 42))
                m.box(x, surface + 0.40f, z + 0.10f, 0.28f, 0.12f, 0.11f, Color.rgb(29, 32, 36))
            }
            PartKind.BUTTON -> {
                for (sideX in listOf(-0.24f, 0.24f)) {
                    for (sideZ in listOf(-0.24f, 0.24f)) {
                        m.rod(x + sideX, surface + 0.01f, z + sideZ, x + sideX, surface + 0.15f, z + sideZ, 0.026f, Color.rgb(205, 174, 111))
                    }
                }
                m.box(x, surface + 0.20f, z, 0.63f, 0.22f, 0.63f, Color.rgb(176, 184, 186))
                m.box(x, surface + 0.335f, z, 0.38f, 0.10f, 0.38f, Color.rgb(35, 42, 47))
                m.box(x, surface + 0.39f, z, 0.25f, 0.04f, 0.25f, Color.rgb(51, 59, 63))
            }
            PartKind.R1, PartKind.R2, PartKind.R3, PartKind.R4 -> {
                val bodyStart = x - 0.22f
                val bodyEnd = x + 0.22f
                m.rod(bodyStart, surface + 0.20f, z, bodyEnd, surface + 0.20f, z, 0.12f, Color.rgb(207, 179, 127))
                for (offset in listOf(-0.12f, -0.035f, 0.07f)) {
                    m.rod(x + offset, surface + 0.095f, z, x + offset, surface + 0.305f, z, 0.018f,
                        if (offset < 0f) Color.rgb(111, 72, 43) else if (offset < 0.05f) Color.rgb(182, 70, 46) else Color.rgb(198, 151, 52))
                }
                m.rod(x - 0.56f, surface + 0.055f, z, bodyStart, surface + 0.20f, z, 0.022f, Color.rgb(189, 190, 180))
                m.rod(bodyEnd, surface + 0.20f, z, x + 0.56f, surface + 0.055f, z, 0.022f, Color.rgb(189, 190, 180))
            }
        }

        if (kind != PartKind.LED && kind != PartKind.NPN && kind != PartKind.BUTTON &&
            kind != PartKind.SERVO && kind != PartKind.R1 && kind != PartKind.R2 &&
            kind != PartKind.R3 && kind != PartKind.R4) {
            addBoardLeads(m, x, z, surface, width)
        }
    }

    private fun addTwoLeads(m: SceneMeshBuilder, x: Float, z: Float, surface: Float, spacing: Float) {
        for (side in listOf(-1f, 1f)) {
            val px = x + side * spacing / 2f
            m.rod(px, surface + 0.005f, z, px, surface + 0.23f, z, 0.025f, Color.rgb(202, 178, 115))
        }
    }

    private fun addBoardLeads(m: SceneMeshBuilder, x: Float, z: Float, surface: Float, width: Float) {
        val offsets = when {
            width > 1.7f -> listOf(-0.48f, -0.16f, 0.16f, 0.48f)
            width > 1.2f -> listOf(-0.36f, -0.12f, 0.12f, 0.36f)
            else -> listOf(-0.30f, 0f, 0.30f)
        }
        offsets.forEachIndexed { index, offset ->
            val px = x + offset
            m.rod(px, surface - 0.09f, z + 0.27f, px, surface + 0.04f, z + 0.27f, 0.022f,
                if (index == 0) Color.rgb(202, 174, 104) else Color.rgb(185, 190, 180))
        }
    }

    private fun addSelectionOutline(m: SceneMeshBuilder, part: ScenePart) {
        val width = if (part.rotation % 180 == 90) part.kind.depth else part.kind.width
        val depth = if (part.rotation % 180 == 90) part.kind.width else part.kind.depth
        val y = if (part.onBreadboard) 0.58f else 0.52f
        val color = Color.rgb(248, 194, 76)
        m.box(part.x, y, part.z - depth / 2f, width + 0.10f, 0.025f, 0.025f, color)
        m.box(part.x, y, part.z + depth / 2f, width + 0.10f, 0.025f, 0.025f, color)
        m.box(part.x - width / 2f, y, part.z, 0.025f, 0.025f, depth + 0.10f, color)
        m.box(part.x + width / 2f, y, part.z, 0.025f, 0.025f, depth + 0.10f, color)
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
        ScenePart(PartKind.R4, 6.70f, 3.10f)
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
    private val vertices = ArrayList<Float>(90000)

    fun toFloatArray(): FloatArray = vertices.toFloatArray()

    fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, color: Int) {
        val x0 = cx - sx / 2f
        val x1 = cx + sx / 2f
        val y0 = cy - sy / 2f
        val y1 = cy + sy / 2f
        val z0 = cz - sz / 2f
        val z1 = cz + sz / 2f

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
        val dx = x2 - x1
        val dy = y2 - y1
        val dz = z2 - z1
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
            val p0 = v(x1 + n0x * radius, y1 + n0y * radius, z1 + n0z * radius)
            val p1 = v(x2 + n0x * radius, y2 + n0y * radius, z2 + n0z * radius)
            val p2 = v(x2 + n1x * radius, y2 + n1y * radius, z2 + n1z * radius)
            val p3 = v(x1 + n1x * radius, y1 + n1y * radius, z1 + n1z * radius)
            triangle(p0, p1, p2, n0x, n0y, n0z, color)
            triangle(p0, p2, p3, n1x, n1y, n1z, color)
            triangle(v(x1, y1, z1), p3, p0, -ax, -ay, -az, color)
            triangle(v(x2, y2, z2), p1, p2, ax, ay, az, color)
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
