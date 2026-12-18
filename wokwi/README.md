# NOVAL Wokwi Firmware Simulation

This folder contains a Wokwi-ready project that compiles and runs the ESP32 Arduino sketch on Wokwi's virtual ESP32. Wokwi supports ESP32 Arduino Core projects and provides a virtual HC-SR04 distance control, SSD1306 OLED, servo, and piezo buzzer.

## Open it on Android

1. Open https://wokwi.com/ in Chrome.
2. Create a new ESP32 project.
3. Replace the project's diagram.json and sketch.ino with the two matching files from this folder.
4. Add the libraries listed in libraries.txt using the Wokwi Library Manager.
5. Add `noval-npn.chip.json` and `noval-npn.chip.c` to the Wokwi project beside `diagram.json` and `sketch.ino`.
6. Press the green Run button.
7. Click the HC-SR04 sensor in the running diagram to change its distance value.

## Virtual circuit

- ESP32 GPIO26 -> HC-SR04 TRIG (GPIO5 is an ESP32 strapping pin and is avoided here)
- HC-SR04 ECHO -> 1 kΩ / 1.5 kΩ divider -> GPIO34 (about 3.0 V at nominal 5 V ECHO)
- ESP32 GPIO21 / GPIO22 -> OLED SDA / SCL
- ESP32 GPIO18 -> servo PWM
- ESP32 GPIO23 -> Wokwi piezo buzzer
- ESP32 GPIO27 -> 1 kΩ R4 base resistor -> custom NPN B pin
- ESP32 VIN -> 1 kΩ R3 -> LED anode; LED cathode -> custom NPN C pin; NPN E pin -> common GND
- ESP32 GPIO33 -> normally-open pushbutton -> GND (`INPUT_PULLUP`; pressed = LOW)
- The virtual VIN rail powers the HC-SR04, servo, and low-current LED load in this Wokwi-only diagram. The custom NPN chip is a digital on/off approximation, not an analog transistor model; it does not calculate base current, gain, saturation voltage, heat, or arbitrary load limits.

## Use the native Wokwi MCU runtime

The Android app's Kotlin RUN mode is a bounded teaching interpreter. It does not load an ESP32 ELF/BIN, emulate Xtensa instructions, run FreeRTOS, or execute arbitrary Arduino libraries.

For firmware-level simulation, this Wokwi project uses the Wokwi ESP32 virtual MCU. Open Wokwi in Chrome, create an ESP32 project, copy `diagram.json`, `sketch.ino`, `libraries.txt`, `noval-npn.chip.json`, and `noval-npn.chip.c`, then run it. This executes Arduino firmware on a virtual MCU rather than the app's Kotlin interpreter. It is an online simulator, not an embedded runtime inside NOVAL.

## Important differences from physical NOVAL

Wokwi's two-pin buzzer represents a passive piezo, so this sketch uses tone()/noTone(). The physical prototype sketch in examples/ESP32_NOVAL_ObstacleDemo uses a 3-pin active buzzer module with VCC/GND/IN and digitalWrite().

For a real SG90, use a suitable regulated external 5 V supply and share ground with ESP32. Do not assume a physical ESP32 board's VIN/USB rail can supply servo current. Always keep the HC-SR04 ECHO divider/level shifter: ESP32 GPIO is not 5 V tolerant. The current 1 kΩ / 1.5 kΩ divider produces about 3.0 V from a nominal 5 V ECHO signal. GPIO5 is a strapping pin, so the project uses GPIO26 for TRIG.

This Wokwi project runs Arduino firmware in a virtual MCU. The discrete NPN is supplied as a project custom chip (`noval-npn.chip.c` and `noval-npn.chip.json`); copy both into the Wokwi project to provide B/C/E pins. Its digital switch behavior is a teaching approximation. The load is a resistor-limited LED, not a motor or relay. The LED and pushbutton paths are included in the virtual diagram and sketch. The native NOVAL Android app's SIMULASI tab is still a separate Kotlin behavior demo and does not execute this sketch inside the APK.
