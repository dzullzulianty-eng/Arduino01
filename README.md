# NOVAL Robot Lab — Native Android Simulator

NOVAL Robot Lab is an **Android application project** for learning how to assemble a small robot around an ESP32-WROOM-32. It is not a browser page or HTML app.

## Current development stage: 0.1

The first native Android build contains:
- ESP32-style development board and component terminal layout.
- Touch-to-connect virtual jumper wires.
- Visible colored wire paths and a connection list.
- Run/check function that checks the training circuit's 13 expected connections.
- Green result for a correct wiring layout and red result when connections are missing or incorrect.
- Scrollable workspace for phone screens.

## Build the Android APK

The GitHub Actions workflow builds a debug APK when code is pushed.

1. Open the repository's **Actions** tab.
2. Open the latest **Build NOVAL Android APK** run.
3. Download the artifact named **NOVAL-Robot-Lab-debug-apk**.
4. Extract the ZIP on Android and install the APK. Android may ask you to allow installation from that source.

## Training circuit used by the checker

| Module terminal | ESP32 pin |
| --- | --- |
| OLED VCC / GND | 3V3 / GND |
| OLED SDA / SCL | GPIO21 / GPIO22 |
| HC-SR04 VCC / GND | VIN5V / GND2 |
| HC-SR04 TRIG / ECHO SAFE | GPIO5 / GPIO34 |
| SG90 VCC / GND / SIGNAL | VIN5V / GND2 / GPIO18 |
| Active buzzer + / − | GPIO23 / GND |

The checker expects 13 connections in total. It currently validates the training wiring, not arbitrary circuit designs.

## Electrical safety

- ESP32 GPIO pins are **not 5V tolerant**. HC-SR04 ECHO must pass through a voltage divider or level shifter before reaching GPIO34.
- Power the SG90 from a suitable external 5V supply. Connect its ground to ESP32 ground.
- Do not use the virtual green result as proof that a physical circuit is safe.

## Important simulator scope

This is the beginning of a native app and a wiring-validation engine. It currently does **not** emulate the ESP32 processor, run Arduino sketches, or model analog electrical behavior. Those require a separate firmware/MCU simulation engine and are planned as later development, not features claimed by version 0.1.
