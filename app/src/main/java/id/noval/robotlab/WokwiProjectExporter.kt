package id.noval.robotlab

import android.content.Context
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Creates a portable Wokwi ESP32 project. The code is kept exactly as entered;
 * this class never rewrites or downgrades the user's Arduino C++ source.
 */
internal object WokwiProjectExporter {
    private val assetFiles = listOf(
        "diagram.json",
        "libraries.txt",
        "noval-npn.chip.json",
        "noval-npn.chip.c"
    )

    fun writeZip(context: Context, output: OutputStream, sketchSource: String) {
        require(sketchSource.isNotBlank()) { "Sketch masih kosong." }
        require(sketchSource.length <= 250_000) { "Source terlalu besar untuk diekspor." }

        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            addText(zip, "sketch.ino", sketchSource)
            assetFiles.forEach { fileName ->
                val path = "wokwi/$fileName"
                zip.putNextEntry(ZipEntry(fileName))
                context.assets.open(path).use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
            addText(zip, "README.txt", PROJECT_README)
        }
    }

    private fun addText(zip: ZipOutputStream, name: String, value: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(value.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private const val PROJECT_README = """
NOVAL Robot Lab - Wokwi ESP32 Project

1. Extract every file in this ZIP into one project folder.
2. Open https://wokwi.com/projects/new/esp32 in Chrome.
3. Replace sketch.ino and diagram.json with the supplied files.
4. Add the libraries listed in libraries.txt using Wokwi Library Manager.
5. Keep noval-npn.chip.json and noval-npn.chip.c beside diagram.json.
6. Press Run. The Wokwi project compiles the Arduino source for a virtual ESP32.

FULL C++ source is retained. Add more dependency names to libraries.txt when
your sketch needs additional Arduino libraries supported by Wokwi.

The custom NPN chip is a digital-switch teaching approximation, not an analog
transistor or SPICE model. The Wokwi diagram uses a passive piezo buzzer;
physical NOVAL hardware uses a separate active-buzzer wiring example.

The Kotlin BUILD PREVIEW / RUN PREVIEW controls inside the Android app are a
limited teaching interpreter and are not a full C++ compiler or MCU emulator.
For physical ESP32 firmware, use the GitHub Actions Build ESP32 firmware
workflow and verify the board wiring and supply requirements before flashing.
"""
}
