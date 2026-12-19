package id.noval.robotlab

import android.os.SystemClock
import com.hoho.android.usbserial.driver.UsbSerialPort
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest

/**
 * Minimal ROM-loader flasher for the original ESP32 family.
 *
 * Implements Espressif SLIP framing and FLASH_BEGIN/FLASH_DATA/FLASH_END.
 * It intentionally does not claim support for ESP32-C/S/H/P variants.
 */
internal class Esp32RomFlasher(
    private val port: UsbSerialPort,
    private val log: (String) -> Unit
) {
    private val blockSize = 0x4000

    fun flash(images: List<FirmwareImage>, flashSizeBytes: Long) {
        require(images.isNotEmpty()) { "Paket firmware kosong." }
        require(flashSizeBytes == 8L * 1024L * 1024L) {
            "Flasher NOVAL saat ini dikonfigurasi untuk ESP32 dengan flash 8 MB."
        }
        resetToBootloader()
        log("Sinkronisasi bootloader ROM ESP32...")
        synchronize()
        log("ROM bootloader merespons.")
        command(CMD_SPI_ATTACH, ByteArray(8))
        log("SPI flash terhubung.")
        val flashParameters =
            uint32(0) +
            uint32(flashSizeBytes) +
            uint32(64 * 1024) +
            uint32(4 * 1024) +
            uint32(256) +
            uint32(0xFFFF)
        command(CMD_SPI_SET_PARAMS, flashParameters)
        log("Parameter ROM-loader disetel untuk flash 8 MB.")

        for (image in images.sortedBy { it.offset }) {
            flashImage(image)
        }

        command(CMD_FLASH_END, uint32(0))
        log("Perintah akhir flash diterima.")
    }

    private fun resetToBootloader() {
        try {
            port.setDTR(false)
            port.setRTS(true)
            SystemClock.sleep(100)
            port.setDTR(true)
            port.setRTS(false)
            SystemClock.sleep(50)
            port.setDTR(false)
            port.setRTS(false)
            SystemClock.sleep(100)
        } catch (_: Exception) {
            log("Kontrol reset otomatis tidak tersedia; bootloader mungkin perlu tombol BOOT/EN.")
        }
    }

    private fun synchronize() {
        val syncData = byteArrayOf(0x07, 0x07, 0x12, 0x20) + ByteArray(32) { 0x55 }
        var lastError: Exception? = null
        repeat(8) {
            try {
                command(CMD_SYNC, syncData, timeoutMs = 1800, validateStatus = false)
                return
            } catch (error: Exception) {
                lastError = error
                SystemClock.sleep(180)
            }
        }
        throw IOException(
            "ESP32 tidak menjawab SYNC. Periksa kabel OTG/adapter dan tahan BOOT sambil reset board.",
            lastError
        )
    }

    private fun flashImage(image: FirmwareImage) {
        val blocks = (image.bytes.size + blockSize - 1) / blockSize
        // Match esptool's original ESP32 ROM behavior: erase exactly the image size.
        // Rounding this up to a 16 KiB write block can erase the next image at 0x10000. 
        val eraseSize = image.bytes.size
        if (image.offset % 0x1000L != 0L) {
            throw IOException("Offset " + image.name + " tidak sejajar sektor flash.")
        }
        log("Menulis " + image.name + " pada 0x" + image.offset.toString(16) + "...")
        val begin = uint32(eraseSize) + uint32(blocks) + uint32(blockSize) + uint32(image.offset)
        val eraseTimeout = (15_000L + eraseSize.toLong() * 40_000L / (1024L * 1024L))
            .coerceAtMost(120_000L).toInt()
        command(CMD_FLASH_BEGIN, begin, timeoutMs = eraseTimeout)

        for (index in 0 until blocks) {
            val chunk = ByteArray(blockSize) { 0xFF.toByte() }
            val start = index * blockSize
            val length = minOf(blockSize, image.bytes.size - start)
            System.arraycopy(image.bytes, start, chunk, 0, length)
            val payload = uint32(blockSize) + uint32(index) + uint32(0) + uint32(0) + chunk
            var lastError: Exception? = null
            var written = false
            repeat(3) {
                if (!written) {
                    try {
                        command(CMD_FLASH_DATA, payload, checksum(chunk), timeoutMs = 20000)
                        written = true
                    } catch (error: Exception) {
                        lastError = error
                        SystemClock.sleep(120)
                    }
                }
            }
            if (!written) {
                throw IOException(
                    "Gagal menulis blok $index untuk " + image.name + " setelah 3 percobaan.",
                    lastError
                )
            }
            val done = minOf(image.bytes.size, start + length)
            log(image.name + ": " + done + "/" + image.bytes.size + " byte")
        }

        verifyMd5(image)
        log("Checksum flash cocok: " + image.name)
    }

    private fun verifyMd5(image: FirmwareImage) {
        val request = uint32(image.offset) + uint32(image.bytes.size) + uint32(0) + uint32(0)
        val response = command(
            CMD_SPI_FLASH_MD5,
            request,
            timeoutMs = 15000,
            responseDataLength = 32
        )
        if (response.size < 32) {
            throw IOException("Respons verifikasi MD5 terlalu pendek untuk " + image.name)
        }
        val remote = String(response.copyOfRange(0, 32), Charsets.US_ASCII).trim()
        val localBytes = MessageDigest.getInstance("MD5").digest(image.bytes)
        val local = localBytes.joinToString("") { "%02x".format(it) }
        if (!remote.equals(local, ignoreCase = true)) {
            throw IOException("Verifikasi MD5 gagal untuk " + image.name)
        }
    }

    private fun command(
        command: Int,
        payload: ByteArray = ByteArray(0),
        checksum: Long = 0L,
        timeoutMs: Int = 5000,
        responseDataLength: Int = 0,
        validateStatus: Boolean = true
    ): ByteArray {
        val raw = ByteArrayOutputStream()
        raw.write(0)
        raw.write(command)
        raw.write(payload.size and 0xFF)
        raw.write((payload.size ushr 8) and 0xFF)
        raw.write(uint32(checksum))
        raw.write(payload)
        port.write(slipEncode(raw.toByteArray()), 20000)

        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val packet = readSlipPacket((deadline - SystemClock.elapsedRealtime()).toInt().coerceAtLeast(100))
            if (packet.size < 8) continue
            val responseCommand = packet[1].toInt() and 0xFF
            if (responseCommand != command) continue
            if ((packet[0].toInt() and 0xFF) != 1) {
                throw IOException("Arah paket balasan bootloader tidak valid.")
            }
            val dataLength = (packet[2].toInt() and 0xFF) or
                ((packet[3].toInt() and 0xFF) shl 8)
            if (packet.size < 8 + dataLength) {
                throw IOException("Paket balasan ESP32 terpotong.")
            }
            val response = packet.copyOfRange(8, 8 + dataLength)
            if (!validateStatus) return response

            // ESP32 ROM responses append two status bytes after command-specific data.
            // The ROM SPI_FLASH_MD5 reply is 32 ASCII hexadecimal characters.
            val minimumLength = responseDataLength + 2
            if (response.size < minimumLength) {
                throw IOException(
                    "Respons bootloader terlalu pendek: " + response.size +
                        " byte, minimal " + minimumLength + " byte."
                )
            }
            val status = response[responseDataLength].toInt() and 0xFF
            val errorCode = response[responseDataLength + 1].toInt() and 0xFF
            if (status != 0) {
                throw IOException(
                    "Bootloader menolak perintah 0x" + command.toString(16) +
                        " (status " + status + ", error " + errorCode + ")."
                )
            }
            return response.copyOfRange(0, responseDataLength)
        }
        throw IOException("Timeout menunggu respons perintah 0x" + command.toString(16) + ".")
    }

    private fun readSlipPacket(timeoutMs: Int): ByteArray {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        val raw = ByteArrayOutputStream()
        var started = false
        val buffer = ByteArray(1024)
        while (SystemClock.elapsedRealtime() < deadline) {
            val count = port.read(buffer, 100)
            if (count <= 0) continue
            for (index in 0 until count) {
                val value = buffer[index].toInt() and 0xFF
                if (value == SLIP_END) {
                    if (started && raw.size() > 0) return slipDecode(raw.toByteArray())
                    started = true
                    raw.reset()
                } else if (started) {
                    raw.write(value)
                }
            }
        }
        throw IOException("Tidak menerima paket serial dari ESP32.")
    }

    private fun slipEncode(raw: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(raw.size + 8)
        output.write(SLIP_END)
        for (value in raw) {
            when (value.toInt() and 0xFF) {
                SLIP_END -> { output.write(SLIP_ESC); output.write(SLIP_ESC_END) }
                SLIP_ESC -> { output.write(SLIP_ESC); output.write(SLIP_ESC_ESC) }
                else -> output.write(value.toInt() and 0xFF)
            }
        }
        output.write(SLIP_END)
        return output.toByteArray()
    }

    private fun slipDecode(raw: ByteArray): ByteArray {
        val output = ByteArrayOutputStream(raw.size)
        var index = 0
        while (index < raw.size) {
            val value = raw[index].toInt() and 0xFF
            if (value == SLIP_ESC && index + 1 < raw.size) {
                index++
                when (raw[index].toInt() and 0xFF) {
                    SLIP_ESC_END -> output.write(SLIP_END)
                    SLIP_ESC_ESC -> output.write(SLIP_ESC)
                    else -> throw IOException("Escape SLIP bootloader rusak.")
                }
            } else {
                output.write(value)
            }
            index++
        }
        return output.toByteArray()
    }

    private fun checksum(data: ByteArray): Long {
        var value = 0xEF
        data.forEach { value = value xor (it.toInt() and 0xFF) }
        return value.toLong()
    }

    private fun uint32(value: Long): ByteArray {
        val output = ByteArray(4)
        for (index in 0..3) output[index] = ((value ushr (index * 8)) and 0xFF).toByte()
        return output
    }

    private fun uint32(value: Int): ByteArray = uint32(value.toLong())

    companion object {
        private const val SLIP_END = 0xC0
        private const val SLIP_ESC = 0xDB
        private const val SLIP_ESC_END = 0xDC
        private const val SLIP_ESC_ESC = 0xDD
        private const val CMD_FLASH_BEGIN = 0x02
        private const val CMD_FLASH_DATA = 0x03
        private const val CMD_FLASH_END = 0x04
        private const val CMD_SYNC = 0x08
        private const val CMD_SPI_SET_PARAMS = 0x0B
        private const val CMD_SPI_ATTACH = 0x0D
        private const val CMD_SPI_FLASH_MD5 = 0x13
    }
}
