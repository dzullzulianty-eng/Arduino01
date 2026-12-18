package id.noval.robotlab

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException

class ArduinoSketchActivity : Activity() {
    private lateinit var editor: EditText
    private lateinit var status: TextView
    private lateinit var console: TextView
    private lateinit var runButton: Button
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("noval_3d_workspace", MODE_PRIVATE) }
    private val refreshConsole = object : Runnable {
        override fun run() {
            if (!::console.isInitialized) return
            val output = prefs.getString("sketch_console", "") ?: ""
            console.text = if (output.isBlank()) "Serial Monitor siap. Tekan BUILD lalu RUN." else output
            if (::status.isInitialized) {
                status.text = if (SketchRuntimeSession.isRunning()) {
                    "RUNNING • Virtual GPIO engine • setup()/loop() aktif"
                } else if (status.text.toString().startsWith("RUNNING")) {
                    "STOPPED • Output virtual dikembalikan ke LOW."
                } else status.text
            }
            handler.postDelayed(this, 350L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.statusBarColor = Color.rgb(7, 14, 25)
        window.navigationBarColor = Color.rgb(7, 14, 25)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(9, 17, 29))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(10), 0)
            setBackgroundColor(Color.rgb(15, 29, 45))
        }
        val title = TextView(this).apply {
            text = "NOVAL SKETCH IDE"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(43), 1f))
        header.addView(makeButton("KEMBALI 3D") { saveSource(); finish() },
            LinearLayout.LayoutParams(dp(112), dp(34)))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(43)))

        val notice = TextView(this).apply {
            text = "SIMULASI GPIO • kode mengendalikan pin dan komponen pada rangkaian 3D. Ini virtual hardware model, bukan emulator binary Xtensa."
            setTextColor(Color.rgb(244, 195, 91))
            textSize = 10f
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setBackgroundColor(Color.rgb(39, 34, 24))
        }
        root.addView(notice, LinearLayout.LayoutParams(-1, dp(34)))

        editor = EditText(this).apply {
            setText(SketchRuntimeSession.loadSavedSource(this@ArduinoSketchActivity))
            setTextColor(Color.rgb(224, 238, 250))
            setHintTextColor(Color.rgb(120, 139, 160))
            setHint("Tulis sketch Arduino di sini...")
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(Color.rgb(12, 22, 36))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = false
            setHorizontallyScrolling(true)
        }
        root.addView(editor, LinearLayout.LayoutParams(-1, 0, 1.0f))

        val actions = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(13, 24, 39))
        }
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        actionRow.addView(makeButton("CONTOH") {
            editor.setText(SketchRuntimeSession.DEFAULT_SKETCH)
            status.text = "Contoh sketch dimuat. Tekan BUILD untuk memeriksa."
            saveSource()
        }, lp())
        actionRow.addView(makeButton("BUILD") {
            saveSource()
            val result = SketchRuntimeSession.build(editor.text.toString())
            status.text = result.message
            if (!result.success) appendConsole("BUILD ERROR: " + result.message)
            else appendConsole(result.message + " (bukan file firmware ESP32)")
        }, lp())
        runButton = makeButton("RUN") {
            saveSource()
            val result = SketchRuntimeSession.start(
                this,
                editor.text.toString(),
                { prefs.getInt("distance_cm", 45) },
                { prefs.getBoolean("hardware_button_pressed", false) }
            )
            status.text = result.message
            if (!result.success) appendConsole("RUN ERROR: " + result.message)
            else appendConsole(result.message)
        }
        actionRow.addView(runButton, lp())
        actionRow.addView(makeButton("STOP") {
            SketchRuntimeSession.stop()
            status.text = "Sketch dihentikan."
            appendConsole("STOP: loop() dihentikan.")
        }, lp())
        actionRow.addView(makeButton("WOKWI MCU") {
            saveSource()
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("NOVAL_Sketch.ino", editor.text.toString()))
            status.text = "Kode disalin. Wokwi ESP32 dibuka; tempel kode di sketch.ino untuk compile dan simulasi MCU."
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wokwi.com/projects/new/esp32")))
            } catch (_: Exception) {
                status.text = "Kode disalin, tetapi browser tidak dapat dibuka."
            }
        }, lp())
        actionRow.addView(makeButton("API / PETUNJUK") {
            AlertDialog.Builder(this)
                .setTitle("NOVAL Virtual Arduino API")
                .setMessage(
                    "Struktur sketch: setup() dan loop().\n\n" +
                    "GPIO: pinMode(INPUT/INPUT_PULLUP/INPUT_PULLDOWN/OUTPUT), digitalWrite(), digitalRead().\n" +
                    "ADC/PWM: analogRead(), analogWrite(), ledcWrite(). ADC virtual dibaca dari nilai input pin; default 0. PWM 8-bit.\n" +
                    "Waktu/sensor: delay(), delayMicroseconds(), millis(), micros(), pulseIn(). HC-SR04 GPIO26 TRIG / GPIO34 ECHO memakai pulsa TRIG minimal 10 µs.\n" +
                    "Serial: Serial.begin(), print(), println().\n" +
                    "Aktuator model NOVAL: Servo.attach()/write(), tone()/noTone(), oledPrint().\n" +
                    "Matematika: map(), constrain(), min(), max(), abs(), sqrt(), round().\n" +
                    "Kontrol: if/else, for, while, break, fungsi, variabel dan operator dasar.\n\n" +
                    "Batasan: interpreter di APK belum menjalankan semua C++ Arduino, library pihak ketiga, array/struct/class, interrupt, FreeRTOS atau binary ESP32. Tombol WOKWI MCU menyalin sketch dan membuka simulator ESP32 online untuk compile firmware dan library di MCU virtual. Untuk perangkat nyata, gunakan build Arduino ESP32 lalu FLASH ESP32."
                )
                .setPositiveButton("MENGERTI", null)
                .show()
        }, lp())
        actionRow.addView(makeButton("EKSPOR .INO") {
            saveSource()
            exportSketch()
        }, lp())
        actionRow.addView(makeButton("FLASH ESP32") {
            saveSource()
            startActivity(Intent(this, Esp32FirmwareActivity::class.java))
        }, lp())
        actions.addView(actionRow)
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(44)))

        val consoleHeader = TextView(this).apply {
            text = "SERIAL MONITOR / OUTPUT"
            setTextColor(Color.rgb(109, 205, 225))
            textSize = 9f
            setPadding(dp(10), dp(4), dp(10), dp(2))
            setBackgroundColor(Color.rgb(15, 29, 45))
        }
        root.addView(consoleHeader, LinearLayout.LayoutParams(-1, dp(22)))
        val consoleScroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(6, 13, 23))
            isFillViewport = true
        }
        console = TextView(this).apply {
            text = "Serial Monitor siap. Tekan BUILD lalu RUN."
            setTextColor(Color.rgb(155, 221, 178))
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        consoleScroll.addView(console, ViewGroup.LayoutParams(-1, -2))
        root.addView(consoleScroll, LinearLayout.LayoutParams(-1, dp(100)))

        status = TextView(this).apply {
            text = "Siap. BUILD memeriksa sintaks subset; RUN menjalankan sketch virtual."
            setTextColor(Color.rgb(168, 190, 211))
            textSize = 9f
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Color.rgb(15, 29, 45))
            maxLines = 2
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(30)))
        setContentView(root)
        handler.post(refreshConsole)
    }

    private fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
        marginEnd = dp(5)
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 9f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding(dp(8), 0, dp(8), 0)
            setBackgroundColor(Color.rgb(34, 75, 99))
            setOnClickListener { action() }
        }

    private fun saveSource() {
        if (::editor.isInitialized) {
            prefs.edit().putString("sketch_source", editor.text.toString()).apply()
        }
    }

    private fun appendConsole(line: String) {
        if (!::console.isInitialized) return
        val current = console.text.toString()
        console.text = (current + "\n" + line).takeLast(7_000)
    }

    private fun exportSketch() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/x-c++src"
            putExtra(Intent.EXTRA_TITLE, "NOVAL_Sketch.ino")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (_: Exception) {
            status.text = "Penyimpanan file tidak tersedia pada perangkat ini."
        }
    }

    @Deprecated("Activity result is retained for Android API 24 compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(editor.text.toString().toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Tidak dapat membuka file tujuan.")
            status.text = "File .ino berhasil diekspor. File ini dapat dibuka di toolchain Arduino yang mendukung ESP32."
        } catch (e: Exception) {
            status.text = "Ekspor gagal: ${e.message}"
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        saveSource()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(refreshConsole)
        saveSource()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_EXPORT = 4127
    }
}
