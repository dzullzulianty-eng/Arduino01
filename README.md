# NOVAL Robot Lab — Native Android Simulator

NOVAL Robot Lab is a native Android project for learning to assemble an ESP32-WROOM-32 robot. The interface is written in Kotlin and Canvas; it is **not an HTML/browser app**.

## Current development stage: 0.2

### Native app features
- ESP32-style board and virtual jumper wiring.
- Wiring validation against a 15-connection NOVAL training circuit.
- Dedicated **SIMULASI** screen with adjustable virtual HC-SR04 distance (5–200 cm).
- Demo behavior: after all 15 expected connections are correct, below 20 cm the simulated OLED reports an obstacle, the servo changes to 90°, and the buzzer module turns on; at 20 cm or more, the servo returns to 0° and the buzzer turns off.
- Manual servo and buzzer test controls.
- OLED-like status display and a simple simulation log.

### Important distinction
The in-app **RUN DEMO** runs the built-in Kotlin behavior model. It does not compile or execute arbitrary Arduino C++ sketches and is not a cycle-accurate ESP32 emulator. A real Arduino sketch is included separately under examples/ESP32_NOVAL_ObstacleDemo/ so it can be opened in Arduino IDE or adapted for Wokwi. The native app's Kotlin demo is intentionally labeled as a behavior demo, not real firmware execution. For actual ESP32 Arduino firmware execution, the repository now also includes a separate Wokwi project in the wokwi/ folder.


## Run actual ESP32 firmware with Wokwi

The repository includes a Wokwi project with an ESP32 DevKit V1, HC-SR04 sensor, SSD1306 OLED, servo, buzzer, and an ECHO voltage-divider network:

- Project instructions: wokwi/README.md
- Circuit: wokwi/diagram.json
- Arduino firmware: wokwi/sketch.ino
- Libraries: wokwi/libraries.txt

Open Wokwi in Chrome on Android, create a new ESP32 project, and replace its diagram/sketch files with the versions in the wokwi/ folder. Install the listed libraries, then press Run. The HC-SR04 part can be selected during simulation to change its virtual distance.

Wokwi documents ESP32 Arduino Core simulation and these virtual components; see the [ESP32 simulation guide](https://docs.wokwi.com/guides/esp32), [diagram format](https://docs.wokwi.com/diagram-format), [HC-SR04 part](https://docs.wokwi.com/parts/wokwi-hc-sr04), [SSD1306 part](https://docs.wokwi.com/parts/board-ssd1306), [servo part](https://docs.wokwi.com/parts/wokwi-servo), and [buzzer part](https://docs.wokwi.com/parts/wokwi-buzzer).

## Example Arduino firmware

File: examples/ESP32_NOVAL_ObstacleDemo/ESP32_NOVAL_ObstacleDemo.ino

Required libraries:
- ESP32Servo
- Adafruit GFX Library
- Adafruit SSD1306

The sketch reads an HC-SR04 distance, drives an SG90 servo, controls a 3-pin active-buzzer module, and displays status on an SSD1306 OLED.

## 15-connection training circuit

| Source | Destination | Purpose |
| --- | --- | --- |
| ESP32 3V3 | OLED VCC | OLED power |
| ESP32 GND | OLED GND | OLED ground |
| GPIO21 | OLED SDA | I²C data |
| GPIO22 | OLED SCL | I²C clock |
| ESP32 VIN5V | HC-SR04 VCC | Sensor supply |
| ESP32 GND2 | HC-SR04 GND | Sensor ground |
| GPIO5 | HC-SR04 TRIG | Trigger |
| GPIO34 | HC-SR04 ECHO SAFE | Echo through divider/level shifter |
| External regulated +5V | Servo VCC | Servo power |
| External supply GND | Servo GND | Servo ground |
| External supply GND | ESP32 GND2 | Common ground |
| GPIO18 | Servo SIGNAL | Servo control |
| ESP32 3V3 | Buzzer module VCC | Buzzer module power |
| ESP32 GND | Buzzer module GND | Buzzer ground |
| GPIO23 | Buzzer module IN | Buzzer control |

The wiring checker expects these 15 connections for the sample circuit. RUN DEMO is blocked until all 15 are connected correctly. It checks this one learning exercise; it is not yet a general-purpose electrical rule engine.

## Electrical safety

- ESP32 GPIO pins are **not 5V tolerant**. HC-SR04 ECHO must pass through a voltage divider or level shifter before GPIO34. A divider can use 1 kΩ from ECHO to the GPIO node and 2 kΩ from the GPIO node to GND, producing approximately 3.3 V from a 5 V signal.
- Power the SG90 from a suitable regulated external 5 V supply. Connect that supply's ground to ESP32 ground. Do not assume the ESP32 board's 5 V rail can handle servo current.
- Use a **3-pin active buzzer module** with VCC, GND, and IN. Do not connect a bare high-current buzzer directly to an ESP32 GPIO.
- Never treat the virtual green result as proof that a physical circuit is electrically safe.

## Build APK

The GitHub Actions workflow builds a debug APK on each push to main.

1. Open the repository's **Actions** tab.
2. Select the latest **Build NOVAL Android APK** run.
3. Download artifact **NOVAL-Robot-Lab-debug-apk**.
4. Extract the ZIP on Android and install the APK. Android may ask permission to install from that source.

Repository: https://github.com/dzullzulianty-eng/Arduino01
