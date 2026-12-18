/*
 * NOVAL Robot Lab - obstacle demo for ESP32-WROOM-32
 *
 * Required Arduino libraries:
 *   - ESP32Servo
 *   - Adafruit GFX Library
 *   - Adafruit SSD1306
 *
 * IMPORTANT WIRING:
 *   HC-SR04 ECHO -> 1k/1.5k divider -> GPIO34 (~3.0V at nominal 5V ECHO)
 *   HC-SR04 TRIG -> GPIO26 (avoids GPIO5 strapping-pin use)
 *   SG90 servo -> regulated external 5V supply; share GND with ESP32
 *   3-pin active buzzer module: VCC=3V3, GND=GND, IN=GPIO23
 *   NPN LED load: +5V -> 1kΩ R3 -> LED anode; LED cathode -> Q1 collector
 *   2N2222 emitter -> GND; GPIO27 -> 1kΩ R4 -> Q1 base
 *   4-pin button: one internally common pair -> GPIO33; other pair -> GND
 *   Button uses INPUT_PULLUP; do not connect it to 5V.
 */

#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <ESP32Servo.h>

constexpr uint8_t TRIG_PIN = 26;
constexpr uint8_t ECHO_PIN = 34;
constexpr uint8_t SERVO_PIN = 18;
constexpr uint8_t BUZZER_PIN = 23;
constexpr uint8_t NPN_BASE_PIN = 27;
constexpr uint8_t BUTTON_PIN = 33;
constexpr uint8_t OLED_SDA = 21;
constexpr uint8_t OLED_SCL = 22;

constexpr float OBSTACLE_LIMIT_CM = 20.0f;
constexpr uint32_t ECHO_TIMEOUT_US = 30000UL;
constexpr uint32_t BUTTON_DEBOUNCE_MS = 30UL;
constexpr int SCREEN_WIDTH = 128;
constexpr int SCREEN_HEIGHT = 64;

Adafruit_SSD1306 display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, -1);
Servo gateServo;
bool displayReady = false;

bool readButtonPressed() {
  static bool stableState = HIGH;
  static bool lastReading = HIGH;
  static uint32_t lastChangeMs = 0;
  const bool reading = digitalRead(BUTTON_PIN);
  if (reading != lastReading) {
    lastReading = reading;
    lastChangeMs = millis();
  }
  if (millis() - lastChangeMs >= BUTTON_DEBOUNCE_MS) {
    stableState = reading;
  }
  return stableState == LOW;
}

float readDistanceCm() {
  digitalWrite(TRIG_PIN, LOW);
  delayMicroseconds(3);
  digitalWrite(TRIG_PIN, HIGH);
  delayMicroseconds(10);
  digitalWrite(TRIG_PIN, LOW);
  const unsigned long duration = pulseIn(ECHO_PIN, HIGH, ECHO_TIMEOUT_US);
  if (duration == 0) {
    return -1.0f;
  }
  return (duration * 0.0343f) / 2.0f;
}

void showStatus(float distanceCm, bool obstacleDetected, bool buttonIsPressed, bool ledOn) {
  if (!displayReady) {
    return;
  }
  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  display.setTextSize(1);
  display.setCursor(0, 0);
  display.println(F("NOVAL ROBOT LAB"));
  display.println(F("----------------"));
  if (distanceCm < 0.0f) {
    display.println(F("Sensor timeout"));
  } else {
    display.print(F("Distance: "));
    display.print(distanceCm, 1);
    display.println(F(" cm"));
    display.println(obstacleDetected ? F("OBSTACLE!") : F("PATH CLEAR"));
  }
  display.print(F("Servo: "));
  display.print(obstacleDetected ? 90 : 0);
  display.println(F(" deg"));
  display.print(F("Buzzer: "));
  display.println(obstacleDetected ? F("ON") : F("OFF"));
  display.print(F("LED: "));
  display.println(ledOn ? F("ON") : F("OFF"));
  display.print(F("Button: "));
  display.println(buttonIsPressed ? F("PRESSED") : F("RELEASED"));
  display.display();
}

void setup() {
  Serial.begin(115200);
  pinMode(TRIG_PIN, OUTPUT);
  pinMode(ECHO_PIN, INPUT);
  pinMode(BUZZER_PIN, OUTPUT);
  pinMode(NPN_BASE_PIN, OUTPUT);
  pinMode(BUTTON_PIN, INPUT_PULLUP);
  digitalWrite(TRIG_PIN, LOW);
  digitalWrite(BUZZER_PIN, LOW);
  digitalWrite(NPN_BASE_PIN, LOW);

  Wire.begin(OLED_SDA, OLED_SCL);
  displayReady = display.begin(SSD1306_SWITCHCAPVCC, 0x3C);
  if (!displayReady) {
    Serial.println(F("OLED initialization failed"));
  } else {
    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);
    display.setCursor(0, 0);
    display.println(F("NOVAL starting..."));
    display.display();
  }
  gateServo.setPeriodHertz(50);
  gateServo.attach(SERVO_PIN, 500, 2400);
  gateServo.write(0);
}

void loop() {
  const float distanceCm = readDistanceCm();
  const bool obstacleDetected =
      (distanceCm >= 0.0f && distanceCm < OBSTACLE_LIMIT_CM);
  const bool buttonIsPressed = readButtonPressed();
  const bool ledOn = obstacleDetected || buttonIsPressed;

  gateServo.write(obstacleDetected ? 90 : 0);
  digitalWrite(BUZZER_PIN, obstacleDetected ? HIGH : LOW);
  digitalWrite(NPN_BASE_PIN, ledOn ? HIGH : LOW);

  if (distanceCm < 0.0f) {
    Serial.println(F("HC-SR04 timeout"));
  } else {
    Serial.print(F("Distance: "));
    Serial.print(distanceCm, 1);
    Serial.println(F(" cm"));
  }
  showStatus(distanceCm, obstacleDetected, buttonIsPressed, ledOn);
  delay(120);
}
