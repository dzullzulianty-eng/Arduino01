#!/usr/bin/env python3
"""Cross-check NOVAL's Android model, Wokwi diagram, firmware and documentation.

This is a project consistency test, not a general-purpose circuit solver.
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


def require(condition: bool, message: str) -> None:
    if not condition:
        fail(message)


def read(relative: str) -> str:
    path = ROOT / relative
    require(path.is_file(), f"missing file: {relative}")
    return path.read_text(encoding="utf-8")


def expect_constant(sketch: str, name: str, expected: int, filename: str) -> None:
    pattern = rf"\b{re.escape(name)}\s*=\s*(\d+)\s*;"
    match = re.search(pattern, sketch)
    require(match is not None, f"{filename}: missing constant {name}")
    require(int(match.group(1)) == expected,
            f"{filename}: {name} should be {expected}, got {match.group(1)}")


def audit_wokwi() -> None:
    try:
        diagram = json.loads(read("wokwi/diagram.json"))
    except json.JSONDecodeError as error:
        fail(f"wokwi/diagram.json is invalid JSON: {error}")

    parts = diagram.get("parts", [])
    ids = [part.get("id") for part in parts]
    require(len(ids) == len(set(ids)), "diagram.json: duplicate part IDs")
    by_id = {part["id"]: part for part in parts}
    required_types = {
        "esp": "wokwi-esp32-devkit-v1",
        "sonar": "wokwi-hc-sr04",
        "oled": "board-ssd1306",
        "servo": "wokwi-servo",
        "buzzer": "wokwi-buzzer",
        "r_top": "wokwi-resistor",
        "r_bottom": "wokwi-resistor",
        "r_base": "wokwi-resistor",
        "q_npn": "chip-noval-npn",
        "led_status": "wokwi-led",
        "r_led": "wokwi-resistor",
        "btn_status": "wokwi-pushbutton",
    }
    for part_id, part_type in required_types.items():
        require(part_id in by_id, f"diagram.json: missing component {part_id}")
        require(by_id[part_id].get("type") == part_type,
                f"diagram.json: {part_id} must be {part_type}")

    fixed_esp_pins = {"TX0", "RX0", "3V3", "VIN", "GND.1", "GND.2"}
    pins = {
        "wokwi-hc-sr04": {"VCC", "GND", "TRIG", "ECHO"},
        "board-ssd1306": {"VCC", "GND", "SDA", "SCL"},
        "wokwi-servo": {"V+", "GND", "PWM"},
        "wokwi-buzzer": {"1", "2"},
        "wokwi-resistor": {"1", "2"},
        "wokwi-led": {"A", "C"},
        "wokwi-pushbutton": {"1.l", "1.r", "2.l", "2.r"},
        "chip-noval-npn": {"B", "C", "E"},
    }
    links: set[frozenset[str]] = set()
    for connection in diagram.get("connections", []):
        require(isinstance(connection, list) and len(connection) == 4,
                "diagram.json: connection record must have four fields")
        a, b = connection[0], connection[1]
        require(isinstance(a, str) and isinstance(b, str),
                "diagram.json: endpoint must be a string")
        links.add(frozenset((a, b)))
        for endpoint in (a, b):
            if endpoint.startswith("$serialMonitor:"):
                require(endpoint in {"$serialMonitor:RX", "$serialMonitor:TX"},
                        f"diagram.json: invalid serial endpoint {endpoint}")
                continue
            require(":" in endpoint, f"diagram.json: malformed endpoint {endpoint}")
            component, pin = endpoint.split(":", 1)
            require(component in by_id,
                    f"diagram.json: endpoint references missing component {component}")
            part_type = by_id[component]["type"]
            if component == "esp":
                valid = pin in fixed_esp_pins or re.fullmatch(r"D\d+", pin) is not None
            else:
                valid = pin in pins.get(part_type, set())
            require(valid, f"diagram.json: unsupported pin {endpoint}")

    def connected(a: str, b: str) -> bool:
        return frozenset((a, b)) in links

    expected_links = [
        ("sonar:TRIG", "esp:D26"),
        ("sonar:ECHO", "r_top:1"),
        ("r_top:2", "esp:D34"),
        ("esp:D34", "r_bottom:1"),
        ("r_bottom:2", "esp:GND.1"),
        ("esp:VIN", "r_led:1"),
        ("r_led:2", "led_status:A"),
        ("led_status:C", "q_npn:C"),
        ("q_npn:E", "esp:GND.1"),
        ("esp:D27", "r_base:1"),
        ("r_base:2", "q_npn:B"),
        ("btn_status:1.l", "esp:D33"),
        ("btn_status:2.l", "esp:GND.1"),
        ("servo:PWM", "esp:D18"),
        ("oled:SDA", "esp:D21"),
        ("oled:SCL", "esp:D22"),
        ("buzzer:2", "esp:D23"),
    ]
    for a, b in expected_links:
        require(connected(a, b), f"diagram.json: missing wire {a} <-> {b}")

    expected_values = {"r_top": "1000", "r_bottom": "1500", "r_led": "1000", "r_base": "1000"}
    for component, expected in expected_values.items():
        actual = by_id[component].get("attrs", {}).get("value")
        require(str(actual) == expected,
                f"diagram.json: {component} must be {expected} ohms, got {actual}")


def audit_firmware() -> None:
    files = {
        "physical": "examples/ESP32_NOVAL_ObstacleDemo/ESP32_NOVAL_ObstacleDemo.ino",
        "wokwi": "wokwi/sketch.ino",
    }
    expected = {
        "TRIG_PIN": 26,
        "ECHO_PIN": 34,
        "SERVO_PIN": 18,
        "BUZZER_PIN": 23,
        "NPN_BASE_PIN": 27,
        "BUTTON_PIN": 33,
        "OLED_SDA": 21,
        "OLED_SCL": 22,
    }
    sketches: dict[str, str] = {}
    for label, relative in files.items():
        sketch = read(relative)
        sketches[label] = sketch
        for name, value in expected.items():
            expect_constant(sketch, name, value, relative)
        require("pinMode(BUTTON_PIN, INPUT_PULLUP)" in sketch,
                f"{relative}: pushbutton must use INPUT_PULLUP")
        require("BUTTON_DEBOUNCE_MS" in sketch and "readButtonPressed()" in sketch,
                f"{relative}: debounced button reader missing")
        require("1k/1.5k" in sketch,
                f"{relative}: ECHO divider comment must say 1k/1.5k")

    require("digitalWrite(BUZZER_PIN, obstacleDetected ? HIGH : LOW)" in sketches["physical"],
            "physical active buzzer must use digitalWrite")
    require("tone(BUZZER_PIN, 2200)" in sketches["wokwi"]
            and "noTone(BUZZER_PIN)" in sketches["wokwi"],
            "Wokwi passive piezo must use tone/noTone")
    for label in ("physical", "wokwi"):
        require("digitalWrite(NPN_BASE_PIN, ledOn ? HIGH : LOW)" in sketches[label],
                f"{files[label]}: NPN base must be driven from GPIO27")


def audit_android_and_docs() -> None:
    app = read("app/src/main/java/id/noval/robotlab/MainActivity.kt")
    scene3d = read("app/src/main/java/id/noval/robotlab/Noval3DActivity.kt")
    gradle = read("app/build.gradle.kts")
    manifest = read("app/src/main/AndroidManifest.xml")
    firmware_ui = read("app/src/main/java/id/noval/robotlab/Esp32FirmwareActivity.kt")
    firmware_flasher = read("app/src/main/java/id/noval/robotlab/Esp32RomFlasher.kt")
    firmware_workflow = read(".github/workflows/esp32-firmware.yml")
    android_workflow = read(".github/workflows/android-build.yml")
    firmware_packager = read("tools/package_esp32_firmware.py")
    readme = read("README.md")
    wokwi_readme = read("wokwi/README.md")
    chip_json_text = read("wokwi/noval-npn.chip.json")
    chip_c = read("wokwi/noval-npn.chip.c")
    sketch_ui = read("app/src/main/java/id/noval/robotlab/ArduinoSketchActivity.kt")
    exporter = read("app/src/main/java/id/noval/robotlab/WokwiProjectExporter.kt")
    wokwi_sketch = read("wokwi/sketch.ino")
    android_wokwi_assets = {
        name: read("app/src/main/assets/wokwi/" + name)
        for name in ("diagram.json", "libraries.txt", "noval-npn.chip.json", "noval-npn.chip.c")
    }

    require('versionCode = 35' in gradle and 'versionName = "2.9.0"' in gradle,
            "Android project version should be 2.9.0")
    require('"EN", "GPIO39", "GPIO36"' in app,
            "ESP32 DevKit left header order should place GPIO39 before GPIO36")
    require('"esp-GPIO26", "sonar-trig"' in app,
            "Android circuit checker must map TRIG to GPIO26")
    require('"esp-GPIO5", "sonar-trig"' not in app,
            "old GPIO5 TRIG mapping remains in app")
    require('it.id == "R2" && it.value == "1.5kΩ"' in app,
            "Android checker must require R2 = 1.5 kΩ")
    require('c.drawRect(offset - 0.8f, -3.5f, offset + 0.8f, 3.5f, p)' in app,
            "resistor color bands must use Canvas-local coordinates")
    require("CircuitSnapshot" in app and "undoCircuitEdit()" in app,
            "snapshot-based Undo missing")
    require("checkedValidation?.checkedNets" in app,
            "checked wire colors must use every validated network")
    require('Module("TRANSISTOR NPN • 2N2222"' in app and 'Terminal("npn-base"' in app,
            "Android NPN module or base terminal missing")
    require('"NPN BASE DRIVER / GPIO27"' in app and 'it.id == "R4" && it.value == "1kΩ"' in app,
            "Android NPN base resistor path missing")
    try:
        chip_definition = json.loads(chip_json_text)
    except json.JSONDecodeError as error:
        fail(f"noval-npn.chip.json is invalid: {error}")
    require(chip_definition.get("pins") == ["C", "B", "E"],
            "NPN custom chip must define C/B/E pins")
    require("pin_mode(chip->collector, OUTPUT_LOW)" in chip_c and "pin_watch(chip->base" in chip_c,
            "NPN custom chip switch code missing")
    require('android:label="NOVAL Robot Lab"' in manifest,
            "Android app label mismatch")
    require('.Esp32FirmwareActivity' in manifest and 'android.hardware.usb.host' in manifest,
            "USB OTG firmware activity/host feature is missing")
    require("usb-serial-for-android:3.12.0" in read("app/build.gradle.kts"),
            "USB serial transport dependency is missing")
    require("import com.hoho.android.usbserial.driver.UsbSerialProber" in firmware_ui,
            "UsbSerialProber must use the usb-serial driver package")
    require("internal data class FirmwareImage" in firmware_ui,
            "FirmwareImage visibility must allow the ROM flasher to consume it")
    require("ContextCompat.registerReceiver" in firmware_ui
            and "ContextCompat.RECEIVER_NOT_EXPORTED" in firmware_ui,
            "USB permission receiver must be explicitly non-exported")
    require("expectedOffsets" in firmware_ui and 'item.optLong("size", -1L)' in firmware_ui,
            "Firmware bundle reader must validate known offsets and declared image sizes")
    require("noval-esp32-flash-bundle-v1" in firmware_ui and "SHA-256" in firmware_ui,
            "Firmware bundle format or checksum validation is missing")
    require("CMD_FLASH_BEGIN" in firmware_flasher and "CMD_FLASH_DATA" in firmware_flasher
            and "CMD_SPI_FLASH_MD5" in firmware_flasher,
            "ESP32 ROM flash protocol or MD5 verification is missing")
    require("responseDataLength + 2" in firmware_flasher
            and "responseDataLength = 32" in firmware_flasher
            and "validateStatus = false" in firmware_flasher,
            "ESP32 ROM response status and 32-byte MD5 data parsing are incorrect")
    require("val eraseSize = image.bytes.size" in firmware_flasher,
            "ESP32 ROM flash erase size must not overlap the next 16 KiB image block")
    require("CMD_SPI_SET_PARAMS" in firmware_flasher
            and "flashSizeBytes" in firmware_flasher
            and "uint32(64 * 1024)" in firmware_flasher,
            "ESP32 ROM flasher must configure the 8 MB SPI flash geometry")
    require("FLASH_SIZE_MB = 8" in firmware_ui
            and "imageFlashSizeCode != 3" in firmware_ui
            and "validatePartitionTable" in firmware_ui
            and "default_8MB" in firmware_ui,
            "Android must reject non-8MB bootloaders or out-of-range partitions")
    require("arduino-cli compile" in firmware_workflow
            and "FlashSize=8M,PartitionScheme=default_8MB" in firmware_workflow,
            "Real Arduino ESP32 compile workflow must target 8 MB flash and its partition scheme")
    require("pull_request:" in firmware_workflow
            and "branches: [\"main\"]" in firmware_workflow,
            "Real ESP32 firmware build must run on pull requests before merge")
    require("build/NOVAL-ESP32-Firmware.zip" in firmware_workflow
            and "build/NOVAL-ESP32-Firmware.zip.sha256" in firmware_workflow,
            "Firmware workflow must upload the ZIP package and its checksum for direct use in the Android flasher")
    require("pull_request:" in android_workflow,
            "Android compile checks must run for pull requests too")
    require("bootloader.bin" in firmware_packager and "partitions.bin" in firmware_packager,
            "Multi-image ESP32 firmware bundler is missing")
    require("FLASH_SIZE_MB = 8" in firmware_packager and "FLASH_SIZE_MB * 1024 * 1024" in firmware_packager
            and "validate_bootloader_flash_header" in firmware_packager
            and "validate_partition_table" in firmware_packager
            and '"flash_size_mb": args.flash_size_mb' in firmware_packager
            and '"partition_scheme": args.partition_scheme' in firmware_packager,
            "Firmware packaging must validate and declare the 8 MB image/partition profile")
    require('.Noval3DActivity' in manifest and 'android:glEsVersion="0x00020000"' in manifest,
            "Native OpenGL ES 2.0 3D activity must be declared in the manifest")
    require('android:screenOrientation="landscape"' in manifest,
            "3D workbench must use landscape layout")
    require("class Noval3DRenderer" in scene3d and "GLSurfaceView" in scene3d,
            "Native OpenGL ES 3D renderer is missing")
    require("Matrix.perspectiveM" in scene3d and "GLES20.GL_TRIANGLES" in scene3d,
            "3D perspective camera or triangle rendering is missing")
    require("placeAtScreen" in scene3d and "holeStartX" in scene3d and "val overlap = parts.any" in scene3d,
            "3D component placement, breadboard snapping, or collision check is missing")
    require("beginPartDrag" in scene3d and "dragPartToScreen" in scene3d
            and "finishPartGesture" in scene3d and "boardPointAtScreen" in scene3d,
            "3D touch drag, screen-to-board ray mapping, or drag commit is missing")
    require("uCameraPosition" in scene3d and "uLightDirection" in scene3d
            and "specular" in scene3d and "vLitColor" in scene3d,
            "3D camera-relative specular lighting is missing")
    require("resetCamera()" in scene3d and "setTopView()" in scene3d,
            "3D camera presets are missing")
    require("private val glyphRows" in scene3d and "fun text(" in scene3d
            and "glyphHeight" in scene3d,
            "3D procedural silkscreen mesh font is missing")
    require("leftSilkscreenPins" in scene3d and "rightSilkscreenPins" in scene3d
            and "ESP-WROOM-32" in scene3d and "USB UART" in scene3d
            and "3V3 REG" in scene3d and "DEVKIT V1" in scene3d,
            "ESP32 header silkscreen or PCB component details are missing")
    require("m.text((col + 1).toString()" in scene3d and "rowIndex" in scene3d
            and 'if (positive) "+" else "-"' in scene3d,
            "Breadboard row, column, or rail-polarity silkscreen is missing")
    for marker in ('m.text("SSD1306"', 'm.text("HC-SR04"', 'm.text("ACTIVE"',
                   'm.text("5V REG"', 'm.text("SG90"', '0.105f, 0.018f, 16'):
        require(marker in scene3d, f"3D module silkscreen/detail missing: {marker}")
    require("toggleWireMode" in scene3d and "addCableMesh" in scene3d and "pickEndpoint" in scene3d,
            "3D jumper wiring tool or visible cable rendering is missing")
    require("checkCircuitInternal" in scene3d and "CircuitUnionFind" in scene3d,
            "3D electrical connectivity checker is missing")
    require("SharedPreferences" in scene3d and "saveState()" in scene3d,
            "3D placement/wiring persistence is missing")
    require("runDemo()" in scene3d and "updateOutputs()" in scene3d and "servoAngle" in scene3d,
            "Interactive 3D component simulation behavior is missing")
    sketch_engine = read("app/src/main/java/id/noval/robotlab/ArduinoSketchEngine.kt")
    semiconductor_model = read("app/src/main/java/id/noval/robotlab/NovalSemiconductorModel.kt")
    semiconductor_tests = read("app/src/test/java/id/noval/robotlab/NovalSemiconductorModelTest.kt")
    servo_model = read("app/src/main/java/id/noval/robotlab/NovalServoModel.kt")
    servo_tests = read("app/src/test/java/id/noval/robotlab/NovalServoModelTest.kt")
    buzzer_model = read("app/src/main/java/id/noval/robotlab/NovalBuzzerModel.kt")
    buzzer_tests = read("app/src/test/java/id/noval/robotlab/NovalBuzzerModelTest.kt")
    transient_model = read("app/src/main/java/id/noval/robotlab/NovalTransientElectricalModel.kt")
    transient_tests = read("app/src/test/java/id/noval/robotlab/NovalTransientElectricalModelTest.kt")
    live_monitor = read("app/src/main/java/id/noval/robotlab/NovalLiveMonitor.kt")
    pwm_model = read("app/src/main/java/id/noval/robotlab/NovalPwmModel.kt")
    pwm_tests = read("app/src/test/java/id/noval/robotlab/NovalPwmModelTest.kt")
    simulation_clock = read("app/src/main/java/id/noval/robotlab/NovalSimulationClock.kt")
    loop_timing = read("app/src/main/java/id/noval/robotlab/NovalLoopTiming.kt")
    hc_sr04_model = read("app/src/main/java/id/noval/robotlab/NovalHcSr04Model.kt")
    gpio_model = read("app/src/main/java/id/noval/robotlab/NovalGpioLogic.kt")
    simulation_tests = read("app/src/test/java/id/noval/robotlab/NovalSimulationModelsTest.kt")
    sketch_ui = read("app/src/main/java/id/noval/robotlab/ArduinoSketchActivity.kt")
    require("scopes.descendingIterator()" in sketch_engine and "scopes.reversed()" not in sketch_engine,
            "Sketch scope traversal must remain compatible with minSdk 24")
    require(".ArduinoSketchActivity" in manifest and "SketchRuntimeSession" in sketch_ui,
            "Native Arduino sketch IDE activity is missing")
    for marker in ("RESOLUTION_BITS = 8", "MAX_DUTY = 255", "fun dutyFraction", "fun dutyPercent", "fun mixRgb"):
        require(marker in pwm_model, f"PWM model missing: {marker}")
    for marker in ("dutyFractionClampsAndMapsTheFullEightBitRange",
                   "dutyPercentRoundsToWholePercent",
                   "mixedColorUsesOffColorAtZeroDuty",
                   "mixedColorUsesFullColorAtMaximumDuty",
                   "mixedColorProducesIntermediateChannelsAtHalfDuty"):
        require(marker in pwm_tests, f"PWM regression test missing: {marker}")
    require("pwmValues.remove(pin)" in sketch_engine,
            "Pin mode and digital writes must clear stale PWM duty values")
    require("HandlerThread(\"NOVAL-SketchRuntime\")" in sketch_engine
            and "Handler(workerThread.looper)" in sketch_engine
            and "Handler(Looper.getMainLooper())" not in sketch_engine,
            "Sketch runtime must execute on its dedicated worker thread, not Android UI thread")
    require("setupDelay" in sketch_engine and "handler.postDelayed(loopTask" in sketch_engine
            and "requestedGeneration" in sketch_engine,
            "Sketch setup delays and cancellation generation must be honored")
    require("sketch_runtime_status" in sketch_engine and "setup() selesai pada worker simulasi" in sketch_engine
            and "runtimeStatus.startsWith(\"ERROR\")" in sketch_ui
            and "runtimeStatus.startsWith(\"STARTING\")" in sketch_ui
            and sketch_ui.index('runtimeStatus.startsWith("STARTING")') <
                sketch_ui.index("SketchRuntimeSession.isRunning()"),
            "Sketch editor must expose asynchronous STARTING/RUNNING/STOPPED/ERROR lifecycle in execution order")
    require("NovalGpioLogic.initialLevel(normalized)" in sketch_engine,
            "Sketch GPIO mode changes must initialize the correct pull/output logic level")
    require("NovalHcSr04Model.measurePulseMicros" in sketch_engine
            and 'getFloat(\n                "air_temp_c"' in sketch_engine,
            "HC-SR04 pulse generation must use the physical timing model and selected air temperature")
    for marker in ("fun reset()", "fun advanceMicros", "fun micros()", "fun millis()", "maxOf(wallMicros, explicitMicros)"):
        require(marker in simulation_clock, f"Monotonic simulation clock missing: {marker}")
    for marker in ("fun addMicros", "fun addMillis", "fun waitMillis",
                   "blockedMicros / 1_000L", "maximumWaitMillis"):
        require(marker in loop_timing, f"Precise loop timing accumulator missing: {marker}")
    require("loopTiming.addMicros(elapsedMicros)" in sketch_engine
            and "loopTiming.addMicros(microseconds)" in sketch_engine
            and "loopTiming.addMillis(milliseconds)" in sketch_engine,
            "delay and pulseIn time must accumulate at microsecond precision before scheduler rounding")
    for marker in ("MIN_DISTANCE_CM = 2", "MAX_DISTANCE_CM = 400",
                   "331.3 + 0.606 * temperatureC", "fun echoPulseMicros",
                   "fun measurePulseMicros"):
        require(marker in hc_sr04_model, f"HC-SR04 timing model missing: {marker}")
    for marker in ('"INPUT_PULLUP" -> 1', '"INPUT_PULLDOWN" -> 0', '"OUTPUT" -> 0'):
        require(marker in gpio_model, f"GPIO input/output defaults missing: {marker}")
    for marker in ("clockStartsAtZeroAndTracksMonotonicWallTime",
                   "explicitDelayAndWallTimeUseTheGreaterTimelineWithoutDoubleCounting",
                   "clockIgnoresNegativeAdvanceAndSaturatesInsteadOfOverflowing",
                   "hcSr04EchoWidthMatchesRoundTripTravelTimeAtTwentyCelsius",
                   "hcSr04TimingChangesWithAirTemperature",
                   "hcSr04RejectsOutOfRangeTargetsAndInvalidTemperatures",
                   "hcSr04HonorsPulseInTimeout",
                   "gpioModeInitialLevelsRespectPullupAndPulldown",
                   "loopTimingAggregatesMicrosecondWaitsBeforeRounding",
                   "loopTimingCombinesDelayAndPulseInTimeWithoutPerCallRounding",
                   "loopTimingSaturatesAndCapsWorkerWait",
                   "loopTimingResetClearsThePreviousInvocation"):
        require(marker in simulation_tests, f"Simulation-model regression test missing: {marker}")
    for api in ("fun setup(): Long", "fun loopOnce()", "digitalWrite", "digitalRead", "pulseIn",
                "Serial.println", "servoWrite", "delayMicroseconds", "ForStmt", "IfStmt",
                "requireOutputGpio", "device_sensor_connected", "pulseWidth >= 10L",
                "override fun micros()", "analog_input_$pin", "INPUT_PULLDOWN",
                "simulationClock.advanceMicros(timeout)", '"millis" -> ((io.micros() / 1_000L) and 0xFFFF_FFFFL).toDouble()',
                "ESP32 Arduino uses 32-bit unsigned long", "SystemClock.elapsedRealtimeNanos()",
                "simulationClock.micros()"):
        require(api in sketch_engine, f"Sketch runtime API/grammar missing: {api}")
    electrical_model = read("app/src/main/java/id/noval/robotlab/NovalElectricalModel.kt")
    electrical_tests = read("app/src/test/java/id/noval/robotlab/NovalElectricalModelTest.kt")
    require("circuit_revision" in scene3d and "appliedCircuitRevision" in scene3d,
            "3D outputs must refresh when circuit wiring changes without a sketch revision")
    require("powerDomainFaults" in scene3d and "device_power_fault" in scene3d,
            "3D checker/runtime must detect incompatible 3V3-to-5V power-domain wiring")
    require("solveDcNetwork" in scene3d and "DcResistor(\"R1\"" in scene3d,
            "3D assembly must feed actual resistor branches into the DC network solver")
    require("externalSupplyGrounded" in scene3d and 'same("ext5-gnd", "esp-GND")' in scene3d,
            "External supply must not be assumed common-ground before its GND wire is connected")
    require("echoSourceActive" in scene3d and "echoInputFault" in scene3d and "3.3 + 1e-6" in scene3d,
            "Unprotected 5 V HC-SR04 ECHO input must be detected before GPIO34")
    require('uf.union(nodeForEndpoint("esp-GND"), nodeForEndpoint("esp-GND2"))' in scene3d,
            "ESP32 board GND pins must share their internal ground net")
    for marker in ("currentMilliAmps", "upperPowerMilliwatts", "lowerPowerMilliwatts",
                   "isFinite()", "powerDomainFaults", "solveDcNetwork", "solveLinearSystem",
                   "DcVoltageSource", "DcResistor", "DcBranchResult", "floatingNodes",
                   "sourceConflicts", "BYPASSED", "FLOATING", "powerMilliwatts"):
        require(marker in electrical_model, f"Electrical calculation model missing: {marker}")
    for marker in ("hcSr04EchoDividerMatchesExpectedSafeLevel",
                   "dividerRejectsInvalidResistanceAndNonFiniteSource",
                   "zeroVoltSourceProducesZeroOutputAndDissipation",
                   "powerDomainCrossConnectionIsReported",
                   "separatedPowerDomainsAreNotReportedAsFault",
                   "dcSolverCalculatesDividerFromActualResistorBranches",
                   "dcSolverAllowsDifferentFixedVoltagesThroughAResistor",
                   "dcSolverDetectsFixedSourcesCollapsedOntoOneNet",
                   "dcSolverMarksUnpoweredResistorNetworkAsFloating",
                   "dcSolverReportsResistorBypassedByIdealWire",
                   "dcSolverRejectsImpossibleResistors",
                   "dcSolverHandlesAThreeResistorBridgeWithoutLosingKcl",
                   "dcSolverReportsBranchVoltageDropAndPowerForEachResistor",
                   "dcSolverCanExposeAnUnprotectedFiveVoltEchoInput",
                   "dcSolverAllowsTwoSupplyRailsToBeResistorConnectedWithoutCallingItAShort"):
        require(marker in electrical_tests, f"Electrical JVM regression test missing: {marker}")
    require("testDebugUnitTest" in read(".github/workflows/android-build.yml"),
            "Android CI must execute the electrical model JVM tests")
    live_monitor = read("app/src/main/java/id/noval/robotlab/NovalLiveMonitor.kt")
    require("NovalLiveMonitor.render(prefs)" in sketch_ui and "LIVE GPIO / CIRCUIT MONITOR" in sketch_ui,
            "Sketch IDE live GPIO/circuit monitor UI is missing")
    for field in ("device_oled_connected", "device_sensor_connected", "device_servo_connected",
                  "device_buzzer_connected", "device_button_connected", "device_led_direct_connected",
                  "device_power_fault", "device_echo_input_fault", "device_dc_network_node_count",
                  "device_dc_network_resistor_count", "device_dc_network_floating_count"):
        require(field in live_monitor or field in scene3d, f"Live monitor/circuit model is missing: {field}")
    for marker in ("pin(25)", "pin(26)", "pin(27)", "buttonState", "echoState",
                   'optInt("18"', 'optInt("23"', "analog_input_32", "device_echo_divider_voltage_v", "DC NETWORK:", "BRANCH:", "ECHO INPUT OVER 3.3V"):
        require(marker in live_monitor, f"Live monitor is missing GPIO channel: {marker}")
    require("API / PETUNJUK" in sketch_ui and "Kotlin GPIO preview (subset)" in sketch_ui,
            "Sketch IDE must clearly label its limited native preview engine")
    require("FULL C++ MCU" in sketch_ui and "ClipboardManager" in sketch_ui
            and "wokwi.com/projects/new/esp32" in sketch_ui,
            "Sketch IDE must provide a copy-and-open path to the full ESP32 MCU simulator")
    require("EKSPOR PROYEK ZIP" in sketch_ui and "REQUEST_EXPORT_WOKWI_PROJECT" in sketch_ui
            and "WokwiProjectExporter.writeZip" in sketch_ui,
            "Sketch IDE must export a complete Wokwi project from Android")
    require("assetFiles" in exporter and "context.assets.open(path)" in exporter,
            "Wokwi exporter must package Android-bundled project assets")
    for name, asset in android_wokwi_assets.items():
        require(asset == read("wokwi/" + name),
                f"Android Wokwi asset is out of sync: {name}")
    require("#include <ESP32Servo.h>" in wokwi_sketch
            and "#include <Adafruit_SSD1306.h>" in wokwi_sketch
            and "Servo gateServo" in wokwi_sketch
            and "gateServo.attach" in wokwi_sketch,
            "Wokwi tutorial must use real Arduino C++ objects and third-party libraries")
    require("Compile full Wokwi Arduino C++ source with the real ESP32 toolchain" in firmware_workflow
            and "arduino-cli compile" in firmware_workflow
            and "build/NovalWokwi/NovalWokwi.ino" in firmware_workflow,
            "CI must compile the full Wokwi sketch with Arduino CLI")
    require("extractBitmaps" in sketch_engine and '"drawBitmap", "drawXBitmap" ->' in sketch_engine
            and "lcdDrawBitmap" in sketch_engine and "lcdDrawXBitmap" in sketch_engine,
            "Native OLED bitmap extraction/drawing is missing")
    for api in ("lcdDrawRoundRect", "lcdDrawTriangle", "lcdDrawXBitmap",
                "lcdInvertDisplay", "lcdFillScreen", "LCD_ANIMATION_MAIN",
                "CONTOH ANIMASI", "millis() / 35"):
        require(api in sketch_engine or api in sketch_ui,
                f"Expanded OLED graphics/animation API missing: {api}")
    require("NovalLcdDisplay" in sketch_engine and "lcdFrame" in sketch_engine,
            "Native sketch runner must publish the LCD framebuffer")
    require("KODE 2" in sketch_ui and "combinedSource()" in sketch_ui,
            "The two sketch tabs must be combined for BUILD/RUN")
    require("oledFrameBytes" in scene3d and "isLit(sx, sy)" in scene3d,
            "3D OLED must render the live framebuffer")
    require("analog_input_32" in scene3d and "ADC32:" in scene3d,
            "3D workbench must expose a controllable ADC input for analogRead(GPIO32)")
    require("syncSketchState()" in scene3d and "sketch_revision" in scene3d,
            "3D view does not consume live sketch I/O")
    require("publishElectricalModel()" in scene3d and "device_sensor_connected" in scene3d
            and "device_led_direct_connected" in scene3d,
            "Sketch outputs must be gated by the actual 3D circuit connection model")
    require("gpio25High" in scene3d and "gpio27High" in scene3d
            and "NovalSemiconductorModel.solveDirectLed" in scene3d
            and "NovalSemiconductorModel.solveNpnLed" in scene3d
            and "ledBrightness" in scene3d and "NovalPwmModel.mixRgb" in scene3d,
            "3D LED renderer must use calculated LED/NPN current rather than PWM duty alone")
    require('same("ext5-gnd", "esp-GND")' in scene3d
            and "resistorBridge(\"esp-GPIO27\", \"npn-base\", \"r4-a\", \"r4-b\")" in scene3d,
            "NPN LED branch must require a common external/ESP32 ground and the real base resistor")
    for marker in ("DEFAULT_RED_LED_FORWARD_VOLTS", "DEFAULT_LED_DYNAMIC_RESISTANCE_OHMS",
                   "DEFAULT_LED_MAX_CONTINUOUS_CURRENT_MA", "fun solveDirectLed",
                   "fun solveNpnLed", "collectorEmitterSaturationVolts",
                   "baseEmitterVoltageVolts", "brightnessFraction", "resistorPowerMilliwatts"):
        require(marker in semiconductor_model, f"Semiconductor component model missing: {marker}")
    for marker in ("directRedLedCalculatesPeakAverageVoltageAndResistorPower",
                   "pwmChangesAverageCurrentAndPowerButNotOnPulsePeakCurrent",
                   "ledDoesNotConductBelowItsForwardKnee",
                   "ledFlagsPeakCurrentAboveNominalContinuousRating",
                   "invalidLedElectricalInputsAreRejected",
                   "npnWithAdequateBaseDriveEntersSaturation",
                   "npnRemainsOffBelowBaseEmitterKnee",
                   "npnEntersActiveRegionWhenBaseCurrentLimitsCollectorCurrent",
                   "npnPwmReducesAverageLoadCurrentWhilePreservingPulsePeak",
                   "npnRejectsInvalidResistorsAndGain",
                   "npnWithNoLoadVoltageRemainsOff",
                   "semiconductorModelsRejectExtremeInputsBeforeOverflow"):
        require(marker in semiconductor_tests, f"Semiconductor JVM test missing: {marker}")
    for field in ("device_led_direct_peak_current_ma", "device_led_direct_average_current_ma",
                  "device_led_direct_forward_voltage_v", "device_led_direct_resistor_power_mw",
                  "device_led_npn_base_average_current_ma", "device_led_npn_collector_average_current_ma",
                  "device_led_npn_vce_v", "device_led_npn_base_resistor_power_mw"):
        require(field in scene3d, f"Electrical LED/NPN telemetry missing: {field}")
    for marker in ("LED GPIO25:", "NPN:", "Iavg", "Ic(avg)", "Vce"):
        require(marker in live_monitor, f"Live monitor missing nonlinear semiconductor telemetry: {marker}")
    for marker in ("FRAME_PERIOD_MICROS = 20_000L", "MIN_PULSE_MICROS = 500",
                   "MAX_PULSE_MICROS = 2_500", "NOMINAL_SPEED_DEGREES_PER_SECOND",
                   "fun pulseWidthMicros", "fun signalHighAt", "fun advancePosition", "fun estimate"):
        require(marker in servo_model, f"Servo motion model missing: {marker}")
    for marker in ("angleMapsToGenericServoPulseEndpointsAndCenter",
                   "angleCommandIsClampedBeforePulseGeneration",
                   "pulseWidthConvertsBackToClampedAngle",
                   "servoControlPulseRepeatsEveryTwentyMilliseconds",
                   "servoMovesAtNominalRateAndDoesNotTeleport",
                   "servoMotionDoesNotOvershootTarget",
                   "zeroOrNegativeElapsedTimeDoesNotMoveServo",
                   "invalidSpeedAndNonFiniteInputsAreHandledSafely",
                   "estimateReportsMotionAndRemainingTime"):
        require(marker in servo_tests, f"Servo regression test missing: {marker}")
    require("advanceServoMotion()" in scene3d
            and "SystemClock.elapsedRealtimeNanos()" in scene3d
            and "NovalServoModel.advancePosition" in scene3d
            and "servoPositionDegrees" in scene3d,
            "3D servo horn must interpolate from monotonic time instead of teleporting to its target")
    for field in ("device_servo_angle_deg", "device_servo_target_angle_deg",
                  "device_servo_command_pulse_us", "device_servo_frame_period_us",
                  "device_servo_remaining_ms",
                  "device_servo_motion_status"):
        require(field in scene3d, f"Servo motion telemetry missing: {field}")
    for marker in ("MAX_SIGNAL_FREQUENCY_HZ = 20_000", "fun waveform",
                   "fun isHighAt", "fun isInputActive", "DEFAULT_DUTY_PERCENT = 50"):
        require(marker in buzzer_model, f"Buzzer waveform model missing: {marker}")
    for marker in ("zeroFrequencyProducesSilentOutput",
                   "oneKilohertzProducesOneMillisecondPeriodAndHalfDuty",
                   "oddPeriodFrequencyStillRoundsToFiftyPercentDuty",
                   "waveformAlternatesHighAndLowWithinEachPeriod",
                   "supportedFrequencyBoundariesHaveFinitePeriods",
                   "unsupportedFrequencyIsReportedInsteadOfInventingWaveform",
                   "unsupportedToneDoesNotEnergizeActiveBuzzerInput",
                   "activeBuzzerAcceptsDigitalHighOrToneDrive"):
        require(marker in buzzer_tests, f"Buzzer regression test missing: {marker}")
    require("NovalBuzzerModel.waveform" in scene3d
            and "publishBuzzerTelemetry" in scene3d
            and "The installed module is an active buzzer" in scene3d,
            "3D buzzer must expose an active-module-aware logic waveform model")
    for field in ("device_buzzer_signal_frequency_hz", "device_buzzer_signal_period_us",
                  "device_buzzer_signal_high_us", "device_buzzer_signal_low_us",
                  "device_buzzer_signal_duty_percent", "device_buzzer_signal_status"):
        require(field in scene3d, f"Buzzer waveform telemetry missing: {field}")
    require("GPIO18 SERVO" in live_monitor and "GPIO23 BUZZ" in live_monitor
            and "device_servo_motion_status" in live_monitor
            and "device_buzzer_signal_period_us" in live_monitor,
            "Live monitor must show actual servo position and buzzer waveform telemetry")
    for marker in ("MIN_CAPACITANCE_FARADS", "MAX_CAPACITANCE_FARADS",
                   "fun digitalOutputVoltage", "fun stepBackwardEuler", "capacitanceFarads / dtSeconds",
                   "leakageResistanceOhms", "leakageConductance",
                   "esrOhms", "MAX_ESR_OHMS", "fun coreNode",
                   "terminalVoltageVolts", "seriesBranchCurrentMilliAmps",
                   "esrVoltageDropVolts", "esrPowerMilliwatts",
                   "DEFAULT_OUTPUT_RESISTANCE_OHMS = 40.0",
                   "WARNING_CURRENT_MILLIAMPS = 20.0", "pin !in 0..33",
                   "fun exceedsWarningCurrent",
                   "val leakageCurrentAmps = capacitor.leakageResistanceOhms?.let { voltage / it } ?: 0.0",
                   "currentAmps = capacitor.capacitanceFarads * (voltage - previous) / dtSeconds",
                   "storedEnergyMilliJoules", "TransientResistorResult",
                   "powerMilliwatts = drop * drop / resistor.resistanceOhms * 1_000.0"):
        require(marker in transient_model, f"Transient RC solver missing: {marker}")
    for marker in ("gpioOutputSourceTracksDigitalHighAndLowLevels",
                   "gpioPwmUsesAverageDutyVoltageForSlowRcLoads",
                   "rcChargingFirstBackwardEulerStepMatchesCompanionModel",
                   "rcChargingIsMonotonicAndApproachesSupplyWithoutOvershoot",
                   "rcDischargeUsesStoredCapacitorVoltageAndCorrectCurrentDirection",
                   "capacitorRetainsChargeWhenNoLeakagePathExists",
                   "capacitorDielectricLeakageCausesMeasuredSelfDischarge",
                   "capacitorSelfDischargeDecreasesMonotonicallyOverTime",
                   "capacitorEsrSeparatesTerminalVoltageCoreVoltageAndDissipation",
                   "capacitorEsrBranchCurrentBalancesCapacitorAndLeakageCurrents",
                   "internalDielectricLeakageDischargesCoreWithOpenExternalLeadBehindEsr",
                   "gpioOutputResistanceCausesLoadDependentVoltageDropAndCurrentWarning",
                   "gpioElectricalFactoryRejectsInvalidPinsAndVoltages",
                   "twoCapacitorsShareTheSameNodalNetwork",
                   "capacitorWithoutVoltageReferenceIsMarkedFloating",
                   "invalidCapacitanceAndInvalidPreviousStateAreRejected",
                   "invalidOrExtremeTimeStepsAreRejected",
                   "capacitorNodeShortMarksBranchAsBypassed"):
        require(marker in transient_tests, f"Transient RC regression test missing: {marker}")
    require('CAPACITOR("Kapasitor C1 • 100µF"' in scene3d
            and 'Triple("cap-plus"' in scene3d and 'Triple("cap-minus"' in scene3d,
            "3D workbench must expose a polarized capacitor with two distinct terminals")
    require("leakageResistanceOhms = 1_000_000.0" in scene3d
            and "esrOhms = NovalTransientElectricalModel.ILLUSTRATIVE_C1_ESR_OHMS" in scene3d
            and "NovalGpioElectricalModel.source(pin, outputVoltage)" in scene3d
            and "NovalGpioElectricalModel.seriesResistor(" in scene3d
            and "device_transient_c1_esr_power_mw" in scene3d
            and "device_transient_c1_terminal_voltage_v" in scene3d
            and "device_gpio_output_max_current_ma" in scene3d
            and "GPIO_OVERCURRENT" in scene3d
            and "device_transient_c1_leakage_ma" in scene3d
            and "digitalOutputVoltage(" in scene3d
            and "toneIsSupported" in scene3d
            and "NovalBuzzerModel.MIN_SIGNAL_FREQUENCY_HZ" in scene3d,
            "RC solver must receive live digital GPIO and averaged PWM/tone output levels")
    require("advanceTransientCircuit()" in scene3d
            and "NovalTransientElectricalModel.stepBackwardEuler" in scene3d
            and "buildUnionFind()" in scene3d
            and "previousCapacitorVoltages" in scene3d,
            "RC transient solver must consume live circuit topology and retain charge state")
    require("lastTransientStepMicros = stepMicros" in scene3d
            and "device_transient_step_us" in scene3d
            and "device_transient_step_us" in live_monitor,
            "RC telemetry must expose its actual bounded integration time step")
    require('"INVALID", "INVALID_DT" -> issues.add("C1 atau langkah waktu RC memiliki nilai tidak valid.")' in scene3d
            and '"INVALID", "INVALID_DT" -> "RC C1: INPUT / LANGKAH WAKTU INVALID"' in live_monitor,
            "RC invalid-time-step state must be visible and block circuit validation")
    for field in ("device_transient_c1_status", "device_transient_c1_voltage_v",
                  "device_transient_c1_terminal_voltage_v", "device_transient_c1_esr_drop_v",
                  "device_transient_c1_esr_power_mw", "device_transient_c1_branch_current_ma",
                  "device_transient_c1_current_ma", "device_transient_c1_leakage_ma",
                  "device_gpio_output_max_current_ma", "device_gpio_output_status",
                  "device_transient_c1_energy_mj"):
        require(field in scene3d, f"Transient capacitor telemetry missing: {field}")
    require("RC C1:" in live_monitor and "C1 CHG" in live_monitor
            and "C1 DIS" in live_monitor and " Il" in live_monitor
            and "GPIO Imax" in live_monitor and "ESR" in live_monitor
            and "REVERSED" in live_monitor,
            "Live monitor must expose RC capacitor state and safety diagnostics")
    require("maxLines = 10" in sketch_ui and "dp(150)" in sketch_ui,
            "Sketch IDE live monitor must fit the RC diagnostics row")
    require("MAX_DISTANCE_CM" in scene3d and "temperatureSlider" in scene3d
            and 'putFloat("air_temp_c"' in scene3d,
            "3D workbench must expose the 2–400 cm HC-SR04 distance and ambient temperature controls")
    require("device_buzzer_connected" in scene3d and "device_servo_connected" in scene3d,
            "3D renderer must map buzzer and servo GPIOs to their connected components")
    require("ACTION_CREATE_DOCUMENT" in sketch_ui and "NOVAL_Sketch.ino" in sketch_ui,
            "Sketch source .ino export is missing")
    require("ARDUINO C++" in sketch_ui and "Xtensa compiler" in sketch_engine,
            "Virtual GPIO runtime and physical firmware limitations must be disclosed")
    for label in ("HC-SR04", "Servo SG90", "Transistor 2N2222", "Tombol 4 kaki",
                  "OLED SSD1306", "Kapasitor C1"):
        require(label in scene3d, f"3D component model missing: {label}")
    require("Current development stage: 2.9.0" in readme
            and "FlashSize=8M" in readme and "default_8MB" in readme
            and "SPI flash fisik 8 MB" in readme
            and "Silkscreen PCB dan detail komponen 3D" in readme
            and "glyph vektor 3×5" in readme
            and "Interaksi sentuh dan visualisasi meja kerja 3D" in readme
            and "ray casting layar-ke-bidang meja" in readme
            and "ESR kapasitor dan resistansi keluaran GPIO" in readme
            and "resistansi keluaran nominal ilustratif 40 Ω" in readme
            and "GPIO34–39 pada ESP32 klasik ditolak sebagai keluaran" in readme
            and "ambang peringatan simulasi 20 mA" in readme
            and "Kebocoran internal dan pelepasan muatan kapasitor" in readme
            and "resistansi ekuivalen ilustratif 1 MΩ" in readme
            and "Solver transien RC dan kapasitor nyata" in readme
            and "Batas model transien v2.2.0" in readme
            and "Respons gerak servo dan gelombang buzzer" in readme
            and "Batas model aktuator v2.1.0" in readme
            and "Model semikonduktor LED dan transistor NPN" in readme
            and "Batas model semikonduktor v2.0.0" in readme,
            "README v2.1.0 actuator / v2.0.0 electrical-model documentation mismatch")
    require("NOVAL SKETCH IDE" in readme and "setup()" in readme and "EKSPOR .INO" in readme
            and "FULL C++ MCU" in readme and "EKSPOR PROYEK ZIP" in readme
            and "BUILD PREVIEW / RUN PREVIEW" in readme,
            "README must document full Arduino C++, Wokwi export, and preview limitations")
    require("FLASH ESP32" in readme and "USB OTG" in readme and "Build ESP32 firmware" in readme,
            "README must document ESP32 physical firmware build and flash workflow")
    require("Kabel jumper 3D" in readme and "Pemeriksaan 3D menguji" in readme,
            "README must document 3D cable and circuit checks")
    require("Meja kerja 3D" in readme and "collision" in readme.lower(),
            "README must document 3D placement and collision behavior")
    require("Contoh latihan RC C1 100 µF" in readme
            and "Backward Euler" in readme
            and "GPIO25 HIGH" in readme
            and "tegangan rata-rata" in readme
            and "RC C1" in readme,
            "README must document the transient RC lesson and limitations")
    for name, content in (("README.md", readme), ("wokwi/README.md", wokwi_readme)):
        require("GPIO26" in content, f"{name}: GPIO26 trigger mapping missing")
        require("1.5 kΩ" in content or "1.5k" in content,
                f"{name}: divider R2 value missing")


def main() -> None:
    audit_wokwi()
    audit_firmware()
    audit_android_and_docs()
    print("NOVAL repository audit: PASS")
    print("Verified Wokwi component pins/wires and resistor values;")
    print("firmware GPIO constants and input mode; Android mappings,")
    print("resistor art, NPN B/C/E connections and custom-chip switch,")
    print("Undo, documentation and version.")


if __name__ == "__main__":
    main()
