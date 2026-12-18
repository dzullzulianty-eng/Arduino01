# NOVAL Robot Lab — Native Android Simulator

NOVAL Robot Lab is a native Android application project for learning to assemble an ESP32-WROOM-32 robot. The interface is drawn in Kotlin with Android Canvas; it is **not an HTML or browser application**.

## Current development stage: 0.3.0

### Native Android application
- A more detailed top-view illustration of a 30-pin ESP32 DevKit V1 reference board, including the ESP-WROOM-32 shield, USB connector, EN/BOOT buttons, mounting holes, and pin labels.
- Recognizable 2D component artwork for an SSD1306 OLED, HC-SR04 ultrasonic sensor, SG90 micro servo, 3-pin active buzzer module, regulated 5 V supply, and resistor divider.
- Tap-to-connect virtual jumper terminals, a connected-wire list, wire removal, reset, and a circuit checker.
- After checking, correct training wires are shown green and extra/incorrect wires red.
- A SIMULASI screen with adjustable HC-SR04 distance, OLED-like output, servo angle, buzzer state, and a behavior log.
- Improved text positioning on high-density Android displays.

**Board variation warning:** the illustration follows a common 30-pin ESP32 DevKit V1 layout. ESP32 development-board clones can have different pin orders, labels, or USB connectors. Always compare the actual board silkscreen and vendor pinout before wiring a physical board.

### 18-connection NOVAL training circuit

The training exercise includes an OLED, HC-SR04, a 1 kΩ / 2 kΩ ECHO divider, SG90 servo, 3-pin active buzzer module, and a separate regulated 5 V servo supply.

| # | From | To | Purpose |
|---:|---|---|---|
| 1 | ESP32 3V3 | OLED VCC | OLED supply |
| 2 | ESP32 GND | OLED GND | OLED ground |
| 3 | GPIO21 | OLED SDA | I²C data |
| 4 | GPIO22 | OLED SCL | I²C clock |
| 5 | ESP32 VIN/5V | HC-SR04 VCC | Sensor supply |
| 6 | ESP32 GND2 | HC-SR04 GND | Sensor ground |
| 7 | GPIO5 | HC-SR04 TRIG | Trigger signal |
| 8 | HC-SR04 ECHO | 1 kΩ resistor input | Start of voltage divider |
| 9 | 1 kΩ output | 2 kΩ resistor input | Divider midpoint jumper |
| 10 | Divider midpoint | GPIO34 | Protected echo input |
| 11 | 2 kΩ resistor output | ESP32 GND2 | Divider ground |
| 12 | External regulated +5 V | SG90 VCC | Servo supply |
| 13 | External supply GND | SG90 GND | Servo ground |
| 14 | External supply GND | ESP32 GND2 | Common ground |
| 15 | GPIO18 | SG90 SIGNAL | Servo PWM control |
| 16 | ESP32 3V3 | Active buzzer VCC | Buzzer module supply |
| 17 | ESP32 GND | Active buzzer GND | Buzzer ground |
| 18 | GPIO23 | Active buzzer IN | Buzzer control |

The expected ECHO divider is **1 kΩ in series** from HC-SR04 ECHO to the midpoint and **2 kΩ from the midpoint to GND**. With a nominal 5 V ECHO signal, the ideal unloaded midpoint is approximately 3.33 V. The app checks these exact 18 jumper connections for this learning exercise; it is not yet a general-purpose circuit solver and does not calculate arbitrary voltage/current networks.

### Electrical safety
- ESP32 GPIOs are **not 5 V tolerant**. Never connect HC-SR04 ECHO directly to GPIO34. Use the 1 kΩ / 2 kΩ divider or a suitable logic-level shifter.
- GPIO34, GPIO35, GPIO36, and GPIO39 are input-only pins on the ESP32. Do not use them as outputs.
- Power the SG90 from a suitable regulated external 5 V supply. Join the supply ground to ESP32 ground. Do not assume the DevKit's USB/5 V rail can provide the servo's peak current.
- Use a 3-pin active buzzer module for the native training circuit. A bare buzzer or a passive two-pin piezo is a different component.
- Virtual green status only means the training exercise's expected wire pairs match. It is not proof that a physical circuit is safe.

### Simulation limits
The in-app **RUN DEMO** executes a built-in Kotlin behavior model. It does not compile arbitrary Arduino C++ code and is not a cycle-accurate ESP32 processor emulator. Its sensor value and actuator outputs are virtual.

For actual ESP32 Arduino firmware execution, use the separate Wokwi project in `wokwi/`:
- Instructions: [wokwi/README.md](wokwi/README.md)
- Circuit: [wokwi/diagram.json](wokwi/diagram.json)
- Arduino firmware: [wokwi/sketch.ino](wokwi/sketch.ino)
- Libraries: [wokwi/libraries.txt](wokwi/libraries.txt)

The physical sample sketch is in [examples/ESP32_NOVAL_ObstacleDemo/ESP32_NOVAL_ObstacleDemo.ino](examples/ESP32_NOVAL_ObstacleDemo/ESP32_NOVAL_ObstacleDemo.ino).

### Build APK
The GitHub Actions workflow builds a debug APK on each push to `main`.

1. Open the repository's **Actions** tab.
2. Select the latest **Build NOVAL Android APK** run.
3. Download the `NOVAL-Robot-Lab-debug-apk` artifact.
4. Extract the ZIP on Android and install the APK. Android may ask permission to install from that source.

Repository: https://github.com/dzullzulianty-eng/Arduino01
