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
    private lateinit var lcdPreview: NovalLcdPreviewView
    private lateinit var liveMonitor: TextView
    private lateinit var runButton: Button
    private var activeTab = 1
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("noval_3d_workspace", MODE_PRIVATE) }
    private val refreshConsole = object : Runnable {
        override fun run() {
            if (!::console.isInitialized) return
            val output = prefs.getString("sketch_console", "") ?: ""
            console.text = if (output.isBlank()) "Serial Monitor pratinjau siap. Untuk Arduino C++ penuh gunakan FULL C++ MCU." else output
            if (::lcdPreview.isInitialized) lcdPreview.refresh()
            if (::liveMonitor.isInitialized) liveMonitor.text = NovalLiveMonitor.render(prefs)
            if (::status.isInitialized) {
                val runtimeStatus = prefs.getString("sketch_runtime_status", "") ?: ""
                status.text = when {
                    runtimeStatus.startsWith("ERROR") -> runtimeStatus
                    runtimeStatus.startsWith("STARTING") -> runtimeStatus
                    SketchRuntimeSession.isRunning() ->
                        "RUNNING • Kotlin GPIO preview (subset) • setup()/loop() aktif"
                    runtimeStatus.startsWith("STOPPED") &&
                        (status.text.toString().startsWith("RUNNING") ||
                            status.text.toString().startsWith("SKETCH DIJADWALKAN")) -> runtimeStatus
                    else -> status.text
                }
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
            text = "ARDUINO C++ • FULL C++ MCU menjalankan firmware Arduino pada MCU ESP32 virtual. BUILD/RUN PREVIEW di APK hanya subset latihan."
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
        actionRow.addView(makeButton("KODE 1") { switchCodeTab(1) }, lp())
        actionRow.addView(makeButton("KODE 2") { switchCodeTab(2) }, lp())
        actionRow.addView(makeButton("CONTOH") {
            prefs.edit().putString("sketch_source", SketchRuntimeSession.DEFAULT_SKETCH)
                .putString("sketch_source_2", "").apply()
            activeTab = 1
            editor.setText(SketchRuntimeSession.DEFAULT_SKETCH)
            status.text = "Contoh GPIO dimuat ke KODE 1."
        }, lp())
        actionRow.addView(makeButton("CONTOH LCD") {
            loadExample(LCD_SAMPLE_MAIN, LCD_SAMPLE_BITMAP,
                "Demo LCD dimuat: KODE 1 berisi program dan KODE 2 berisi bitmap.")
        }, lp())
        actionRow.addView(makeButton("CONTOH ANIMASI") {
            loadExample(LCD_ANIMATION_MAIN, LCD_SAMPLE_BITMAP,
                "Demo animasi dimuat. Posisi bitmap bergerak berdasarkan millis().")
        }, lp())
        actionRow.addView(makeButton("BUILD PREVIEW") {
            saveSource()
            val result = SketchRuntimeSession.build(combinedSource())
            status.text = result.message
            if (!result.success) appendConsole("BUILD ERROR: " + result.message)
            else appendConsole(result.message + " (bukan file firmware ESP32)")
        }, lp())
        runButton = makeButton("RUN PREVIEW") {
            saveSource()
            val result = SketchRuntimeSession.start(
                this,
                combinedSource(),
                { prefs.getInt("distance_cm", 45) },
                { prefs.getBoolean("hardware_button_pressed", false) }
            )
            status.text = result.message
            if (!result.success) appendConsole("RUN ERROR: " + result.message)
            else appendConsole(result.message)
        }
        actionRow.addView(runButton, lp())
        actionRow.addView(makeButton("STOP PREVIEW") {
            SketchRuntimeSession.stop()
            status.text = "Sketch dihentikan."
            appendConsole("STOP: loop() dihentikan.")
        }, lp())
        actionRow.addView(makeButton("FULL C++ MCU") {
            saveSource()
            SketchRuntimeSession.stop()
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("sketch.ino", combinedSource()))
            AlertDialog.Builder(this)
                .setTitle("SIMULASI ARDUINO C++ PENUH")
                .setMessage(
                    "Kode lengkap sudah disalin. Wokwi mengompilasi firmware Arduino dan menjalankannya pada MCU ESP32 virtual, bukan interpreter Kotlin NOVAL.\n\n" +
                        "Buka proyek ESP32 Wokwi, tempel source ke sketch.ino, lalu tekan Run. Untuk diagram dan dependensi NOVAL, gunakan EKSPOR PROYEK ZIP.\n\n" +
                        "Library dan komponen virtual harus didukung Wokwi. Untuk board fisik, kompilasi firmware melalui GitHub Actions lalu flash dengan USB OTG."
                )
                .setPositiveButton("BUKA WOKWI") { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wokwi.com/projects/new/esp32")))
                    } catch (_: Exception) {
                        status.text = "Kode tersalin, tetapi browser tidak dapat dibuka."
                    }
                }
                .setNegativeButton("TUTUP", null)
                .show()
            status.text = "Kode Arduino C++ penuh disalin. Gunakan FULL C++ MCU untuk menjalankannya pada Wokwi."
        }, lp())
        actionRow.addView(makeButton("EKSPOR PROYEK ZIP") {
            saveSource()
            exportWokwiProject()
        }, lp())
        actionRow.addView(makeButton("API / PETUNJUK") {
            AlertDialog.Builder(this)
                .setTitle("MODE KODE NOVAL")
                .setMessage(
                    "FULL C++ MCU: mode utama untuk Arduino C++ sungguhan. Kode dikompilasi dengan Arduino-ESP32 Core dan dijalankan sebagai firmware pada MCU ESP32 virtual Wokwi. Gunakan #include, class/struct, array, template, pointer, interrupt, FreeRTOS, Wi-Fi, filesystem, dan library Arduino selama API sesuai dengan board/core dan komponen simulator yang tersedia.\n\n" +
                    "EKSPOR PROYEK ZIP membuat sketch.ino, diagram.json, libraries.txt, dan file custom chip NOVAL. Tambahkan nama library lain ke libraries.txt jika diperlukan.\n\n" +
                    "BUILD PREVIEW / RUN PREVIEW: mesin Kotlin di APK hanya subset latihan untuk GPIO, sensor, OLED, servo, dan buzzer. Mode ini bukan compiler C++ penuh atau emulator CPU ESP32. Kode C++ penuh mungkin tidak berjalan pada mode preview.\n\n" +
                    "Perangkat fisik: gunakan Build ESP32 firmware pada GitHub Actions untuk mengompilasi dengan Arduino CLI dan Arduino-ESP32 Core. Setelah firmware dibuat, gunakan FLASH ESP32 melalui USB OTG. Flasher bawaan ditargetkan pada ESP32 klasik/WROOM-32.\n\n" +
                    "Batas dukungan: tidak ada simulator yang menjalankan semua library dan peripheral tanpa batas. Wokwi hanya dapat mensimulasikan komponen/peripheral yang modelnya tersedia. Uji akhir tetap harus dilakukan pada board fisik."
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

        val liveHeader = TextView(this).apply {
            text = "LIVE GPIO / CIRCUIT MONITOR"
            setTextColor(Color.rgb(109, 205, 225))
            textSize = 9f
            setPadding(dp(10), dp(4), dp(10), dp(2))
            setBackgroundColor(Color.rgb(15, 29, 45))
        }
        root.addView(liveHeader, LinearLayout.LayoutParams(-1, dp(18)))
        liveMonitor = TextView(this).apply {
            text = NovalLiveMonitor.render(prefs)
            setTextColor(Color.rgb(177, 224, 210))
            textSize = 8f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(Color.rgb(6, 13, 23))
            maxLines = 10
        }
        root.addView(liveMonitor, LinearLayout.LayoutParams(-1, dp(150)))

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
            text = "Serial Monitor pratinjau siap. Untuk Arduino C++ penuh gunakan FULL C++ MCU."
            setTextColor(Color.rgb(155, 221, 178))
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        consoleScroll.addView(console, ViewGroup.LayoutParams(-1, -2))
        lcdPreview = NovalLcdPreviewView(this)
        val monitorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(6, 13, 23))
        }
        monitorRow.addView(consoleScroll, LinearLayout.LayoutParams(0, dp(84), 1f))
        monitorRow.addView(lcdPreview, LinearLayout.LayoutParams(dp(220), dp(84)))
        root.addView(monitorRow, LinearLayout.LayoutParams(-1, dp(84)))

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

    private fun loadExample(main: String, data: String, message: String) {
        SketchRuntimeSession.stop()
        prefs.edit().putString("sketch_source", main).putString("sketch_source_2", data).apply()
        activeTab = 1
        editor.setText(main)
        status.text = message
    }

    private fun sourceKey(tab: Int) = if (tab == 2) "sketch_source_2" else "sketch_source"

    private fun switchCodeTab(tab: Int) {
        if (tab == activeTab || !::editor.isInitialized) return
        saveSource()
        activeTab = tab
        editor.setText(SketchRuntimeSession.loadSavedSource(this, tab))
        status.text = "Mengedit KODE $tab. BUILD/RUN menggabungkan kedua tab."
    }

    private fun combinedSource(): String {
        saveSource()
        val first = prefs.getString("sketch_source", SketchRuntimeSession.DEFAULT_SKETCH) ?: ""
        val second = prefs.getString("sketch_source_2", "") ?: ""
        return listOf(first, second).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    private fun saveSource() {
        if (::editor.isInitialized) {
            prefs.edit().putString(sourceKey(activeTab), editor.text.toString()).apply()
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

    private fun exportWokwiProject() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "NOVAL_Wokwi_Arduino_ESP32_Project.zip")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT_WOKWI_PROJECT)
        } catch (_: Exception) {
            status.text = "Penyimpanan proyek ZIP tidak tersedia pada perangkat ini."
        }
    }

    @Deprecated("Activity result is retained for Android API 24 compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            when (requestCode) {
                REQUEST_EXPORT -> {
                    contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(combinedSource().toByteArray(Charsets.UTF_8))
                    } ?: throw IOException("Tidak dapat membuka file tujuan.")
                    status.text = "File .ino diekspor. Kompilasi dengan Arduino-ESP32 atau Wokwi untuk memakai C++ penuh."
                }
                REQUEST_EXPORT_WOKWI_PROJECT -> {
                    contentResolver.openOutputStream(uri)?.use { stream ->
                        WokwiProjectExporter.writeZip(this, stream, combinedSource())
                    } ?: throw IOException("Tidak dapat membuka file ZIP tujuan.")
                    status.text = "Proyek Wokwi lengkap diekspor. Ekstrak semua file ZIP ke satu proyek ESP32 Wokwi."
                }
            }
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
        private const val REQUEST_EXPORT_WOKWI_PROJECT = 4128
        private const val LCD_SAMPLE_MAIN = """#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#define SCREEN_WIDTH 128
#define SCREEN_HEIGHT 64
#define OLED_RESET -1
Adafruit_SSD1306 display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, OLED_RESET);

void setup() {
  Serial.begin(115200);
  Wire.begin(21, 22);
  if (!display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) return;
  display.clearDisplay();
  display.setTextSize(1);
  display.setTextColor(SSD1306_WHITE);
  display.setCursor(0, 0);
  display.println("NOVAL ROBOT LAB");
  display.drawLine(0, 10, 127, 10, SSD1306_WHITE);
  display.drawBitmap(8, 22, novalLogo, 16, 16, SSD1306_WHITE);
  display.drawRect(34, 20, 88, 21, SSD1306_WHITE);
  display.setCursor(39, 27);
  display.print("LCD REAL");
  display.drawCircle(18, 52, 7, SSD1306_WHITE);
  display.fillCircle(18, 52, 2, SSD1306_WHITE);
  display.setCursor(36, 48);
  display.print("KODE 1 + 2");
  display.display();
}

void loop() {
  delay(250);
}"""
        private const val LCD_ANIMATION_MAIN = """#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#define SCREEN_WIDTH 128
#define SCREEN_HEIGHT 64
#define OLED_RESET -1
Adafruit_SSD1306 display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, OLED_RESET);

void setup() {
  Serial.begin(115200);
  Wire.begin(21, 22);
  if (!display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) return;
}

void loop() {
  int x = (millis() / 35) % 112;
  display.clearDisplay();
  display.drawRoundRect(0, 0, 128, 64, 6, SSD1306_WHITE);
  display.drawLine(4, 12, 123, 12, SSD1306_WHITE);
  display.fillTriangle(64, 17, 59, 8, 69, 8, SSD1306_WHITE);
  display.drawBitmap(x, 27, novalLogo, 16, 16, SSD1306_WHITE, SSD1306_BLACK);
  display.setTextSize(1);
  display.setTextColor(SSD1306_WHITE);
  display.setCursor(27, 48);
  display.print("MILLIS ANIMATION");
  display.display();
  delay(35);
}"""
        private const val LCD_SAMPLE_BITMAP = """// KODE 2: gambar bitmap 16x16, format Adafruit_GFX MSB-first.
const unsigned char novalLogo[] PROGMEM = {
  0x00,0x00, 0x06,0x60, 0x1F,0xF8, 0x3F,0xFC,
  0x7F,0xFE, 0x7F,0xFE, 0x7F,0xFE, 0x3F,0xFC,
  0x1F,0xF8, 0x0F,0xF0, 0x07,0xE0, 0x03,0xC0,
  0x01,0x80, 0x00,0x00, 0x00,0x00, 0x00,0x00
};"""
    }
}
