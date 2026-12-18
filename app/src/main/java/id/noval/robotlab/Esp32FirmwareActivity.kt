package id.noval.robotlab

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

internal data class FirmwareImage(
    val name: String,
    val offset: Long,
    val bytes: ByteArray
)

private data class FirmwareBundle(
    val board: String,
    val images: List<FirmwareImage>
)

private object FirmwareBundleReader {
    private const val MAX_BUNDLE_BYTES = 8 * 1024 * 1024
    private val expectedOffsets = mapOf(
        "bootloader.bin" to 0x1000L,
        "partitions.bin" to 0x8000L,
        "boot_app0.bin" to 0xE000L,
        "application.bin" to 0x10000L
    )

    fun read(context: Context, uri: Uri): FirmwareBundle {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("File ZIP tidak dapat dibuka.")
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val name = entry.name
                    if (name.startsWith("/") || name.contains("..") || name.contains("\\")) {
                        throw IOException("Nama file di dalam ZIP tidak aman.")
                    }
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BUNDLE_BYTES) {
                            throw IOException("Paket firmware melebihi batas 8 MB.")
                        }
                        output.write(buffer, 0, count)
                    }
                    if (entries.containsKey(name)) {
                        throw IOException("Nama file duplikat di dalam ZIP: " + name)
                    }
                    entries[name] = output.toByteArray()
                }
                zip.closeEntry()
                if (entries.size > 32) throw IOException("Terlalu banyak file di dalam paket.")
            }
        }

        val manifestBytes = entries["flash_manifest.json"]
            ?: throw IOException("flash_manifest.json tidak ditemukan.")
        val manifest = JSONObject(String(manifestBytes, Charsets.UTF_8))
        if (manifest.optString("format") != "noval-esp32-flash-bundle-v1") {
            throw IOException("Format paket firmware NOVAL tidak dikenali.")
        }
        if (!manifest.optString("chip").equals("esp32", ignoreCase = true)) {
            throw IOException("Paket ini bukan firmware untuk ESP32 klasik.")
        }
        val fqbn = manifest.optString("fqbn")
        if (fqbn != "esp32:esp32:esp32") {
            throw IOException("Target board tidak didukung: " + fqbn)
        }

        val fileList = manifest.optJSONArray("files")
            ?: throw IOException("Daftar file firmware tidak ada.")
        if (fileList.length() != expectedOffsets.size) {
            throw IOException("Paket harus berisi tepat empat image ESP32.")
        }
        val allowedEntries = expectedOffsets.keys.toSet() + setOf("flash_manifest.json", "README.txt")
        val unexpectedEntry = entries.keys.firstOrNull { it !in allowedEntries }
        if (unexpectedEntry != null) {
            throw IOException("File tidak dikenal di dalam paket: " + unexpectedEntry)
        }

        val images = ArrayList<FirmwareImage>()
        val seenPaths = HashSet<String>()
        val seenOffsets = HashSet<Long>()
        for (index in 0 until fileList.length()) {
            val item = fileList.getJSONObject(index)
            val path = item.getString("path")
            if (path.startsWith("/") || path.contains("..") || path.contains("\\")) {
                throw IOException("Path file firmware tidak aman.")
            }
            val expectedOffset = expectedOffsets[path]
                ?: throw IOException("Image firmware tidak dikenal: " + path)
            if (!seenPaths.add(path)) throw IOException("Image firmware duplikat: " + path)

            val data = entries[path] ?: throw IOException("File firmware hilang: " + path)
            if (data.isEmpty() || item.optLong("size", -1L) != data.size.toLong()) {
                throw IOException("Ukuran file firmware tidak cocok: " + path)
            }
            val offsetText = item.getString("offset").removePrefix("0x").removePrefix("0X")
            val offset = offsetText.toLongOrNull(16)
                ?: throw IOException("Alamat flash tidak valid: " + offsetText)
            if (offset != expectedOffset || !seenOffsets.add(offset)) {
                throw IOException("Offset flash salah atau duplikat untuk " + path)
            }
            val expectedHash = item.optString("sha256").lowercase()
            val actualHash = sha256(data)
            if (expectedHash.isBlank() || expectedHash != actualHash) {
                throw IOException("Checksum SHA-256 tidak cocok untuk " + path)
            }
            images.add(FirmwareImage(path, offset, data))
        }
        if (seenPaths != expectedOffsets.keys) {
            throw IOException("Paket firmware tidak memiliki seluruh image bootloader/partition/aplikasi.")
        }
        return FirmwareBundle(fqbn, images.sortedBy { it.offset })
    }

    private fun sha256(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }
}

class Esp32FirmwareActivity : Activity() {
    private val usbManager by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }
    private val executor = Executors.newSingleThreadExecutor()
    private var waitingDriver: UsbSerialDriver? = null
    private var connection: UsbDeviceConnection? = null
    private var serialPort: UsbSerialPort? = null
    private var bundle: FirmwareBundle? = null
    private lateinit var status: TextView
    private lateinit var console: TextView
    private lateinit var flashButton: Button
    private var receiverRegistered = false

    private val permissionAction = "id.noval.robotlab.USB_PERMISSION"

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != permissionAction) return
            val driver = waitingDriver ?: return
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                openSerial(driver)
            } else {
                status.text = "Izin USB ditolak. Izinkan NOVAL mengakses adapter USB."
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.statusBarColor = android.graphics.Color.rgb(7, 14, 25)
        window.navigationBarColor = android.graphics.Color.rgb(7, 14, 25)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(android.graphics.Color.rgb(9, 17, 29))
        }
        val header = TextView(this).apply {
            text = "NOVAL • ESP32 FIRMWARE FLASHER"
            textSize = 16f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(42)))

        val explanation = TextView(this).apply {
            text = "BUILD FISIK: gunakan ZIP hasil Arduino ESP32 build. Pilih paket, sambungkan ESP32 melalui kabel OTG + USB-UART, lalu FLASH. Mode ini memprogram chip melalui bootloader serial ESP32."
            textSize = 10f
            setTextColor(android.graphics.Color.rgb(238, 196, 105))
            setPadding(dp(9), dp(7), dp(9), dp(7))
            setBackgroundColor(android.graphics.Color.rgb(42, 35, 22))
        }
        root.addView(explanation, LinearLayout.LayoutParams(-1, dp(66)))

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        buttons.addView(makeButton("PILIH BUILD ZIP") { chooseBundle() }, buttonLp())
        buttons.addView(makeButton("BUKA BUILD ONLINE") { openBuildWorkflow() }, buttonLp())
        buttons.addView(makeButton("DETEKSI USB") { detectUsb() }, buttonLp())
        flashButton = makeButton("FLASH ESP32") { flashFirmware() }
        buttons.addView(flashButton, buttonLp())
        buttons.addView(makeButton("KEMBALI") { finish() }, buttonLp())
        root.addView(buttons, LinearLayout.LayoutParams(-1, dp(48)))

        status = TextView(this).apply {
            text = "Belum ada paket firmware. Jalankan build Arduino ESP32 lalu pilih ZIP hasil build."
            textSize = 10f
            setTextColor(android.graphics.Color.rgb(179, 207, 227))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            maxLines = 3
        }
        root.addView(status, LinearLayout.LayoutParams(-1, dp(48)))

        val consoleScroll = ScrollView(this).apply {
            setBackgroundColor(android.graphics.Color.rgb(5, 12, 21))
            isFillViewport = true
        }
        console = TextView(this).apply {
            text = "LOG FIRMWARE\nMenunggu aksi..."
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(android.graphics.Color.rgb(151, 220, 176))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        consoleScroll.addView(console, ViewGroup.LayoutParams(-1, -2))
        root.addView(consoleScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        val filter = IntentFilter(permissionAction)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(permissionReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun chooseBundle() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_BUNDLE)
    }

    @Deprecated("Activity result kept for Android API 24 compatibility.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_BUNDLE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            bundle = FirmwareBundleReader.read(this, uri)
            val selected = bundle!!
            status.text = "Paket siap • " + selected.images.size + " bagian • " + selected.board
            appendLog("Paket firmware tervalidasi:")
            selected.images.forEach {
                appendLog(it.name + " @ 0x" + it.offset.toString(16) + " • " + it.bytes.size + " byte")
            }
        } catch (error: Exception) {
            bundle = null
            status.text = "Paket tidak dapat digunakan: " + (error.message ?: "kesalahan file")
            appendLog("PACKAGE ERROR: " + (error.message ?: error.javaClass.simpleName))
        }
    }

    private fun detectUsb() {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        if (drivers.isEmpty()) {
            status.text = "Adapter USB serial belum terdeteksi. Gunakan kabel OTG dan USB-UART CP2102/CH340/FTDI."
            appendLog("Tidak ada adapter USB serial terdeteksi.")
            return
        }
        waitingDriver = drivers.first()
        val driver = waitingDriver!!
        appendLog("Adapter: " + driver.javaClass.simpleName + " • " + driver.device.deviceName)
        if (usbManager.hasPermission(driver.device)) {
            openSerial(driver)
        } else {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val permissionIntent = PendingIntent.getBroadcast(
                this, 0, Intent(permissionAction).setPackage(packageName), flags
            )
            usbManager.requestPermission(driver.device, permissionIntent)
            status.text = "Menunggu izin akses USB dari Android."
        }
    }

    private fun openSerial(driver: UsbSerialDriver) {
        try {
            closeSerial()
            val usbConnection = usbManager.openDevice(driver.device)
                ?: throw IOException("Android tidak dapat membuka perangkat USB.")
            val port = driver.ports.firstOrNull()
                ?: throw IOException("Adapter tidak memiliki serial port.")
            port.open(usbConnection)
            port.setParameters(
                115200,
                8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE
            )
            try {
                port.setDTR(false)
                port.setRTS(false)
            } catch (_: Exception) {
                // Some serial adapters do not expose modem control lines.
            }
            connection = usbConnection
            serialPort = port
            status.text = "USB serial siap • " + driver.device.deviceName + " • 115200 baud"
            appendLog("Serial port terbuka pada 115200 8N1.")
            appendLog("Jika auto-boot gagal, tahan BOOT saat proses koneksi lalu tekan EN/RESET.")
        } catch (error: Exception) {
            status.text = "Koneksi USB gagal: " + (error.message ?: "kesalahan serial")
            appendLog("USB ERROR: " + (error.message ?: error.javaClass.simpleName))
            closeSerial()
        }
    }

    private fun flashFirmware() {
        val activeBundle = bundle
        val activePort = serialPort
        if (activeBundle == null) {
            status.text = "Pilih ZIP firmware yang valid terlebih dahulu."
            return
        }
        if (activePort == null) {
            status.text = "Hubungkan adapter USB serial terlebih dahulu."
            return
        }
        flashButton.isEnabled = false
        status.text = "Mengunggah firmware. Jangan cabut kabel atau matikan daya."
        appendLog("Memulai proses flash ESP32.")
        executor.execute {
            try {
                Esp32RomFlasher(activePort) { line -> appendLog(line) }.flash(activeBundle.images)
                runOnUiThread {
                    status.text = "FLASH SELESAI • semua bagian dikirim dan checksum flash diperiksa."
                    appendLog("Selesai. ESP32 akan restart.")
                    flashButton.isEnabled = true
                }
            } catch (error: Exception) {
                runOnUiThread {
                    status.text = "FLASH GAGAL: " + (error.message ?: "kesalahan bootloader/USB")
                    appendLog("FLASH ERROR: " + (error.message ?: error.javaClass.simpleName))
                    flashButton.isEnabled = true
                }
            }
        }
    }

    private fun openBuildWorkflow() {
        val uri = Uri.parse("https://github.com/dzullzulianty-eng/Arduino01/actions/workflows/esp32-firmware.yml")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            status.text = "Tidak dapat membuka GitHub Actions."
        }
    }

    private fun appendLog(line: String) {
        runOnUiThread {
            val current = if (::console.isInitialized) console.text.toString() else ""
            if (::console.isInitialized) console.text = (current + "\n" + line).takeLast(12000)
        }
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 9f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            setPadding(dp(5), 0, dp(5), 0)
            setBackgroundColor(android.graphics.Color.rgb(34, 75, 99))
            setOnClickListener { action() }
        }

    private fun buttonLp() = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
        marginEnd = dp(3)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun closeSerial() {
        try { serialPort?.close() } catch (_: Exception) {}
        try { connection?.close() } catch (_: Exception) {}
        serialPort = null
        connection = null
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try { unregisterReceiver(permissionReceiver) } catch (_: Exception) {}
        }
        closeSerial()
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_BUNDLE = 6231
    }
}
