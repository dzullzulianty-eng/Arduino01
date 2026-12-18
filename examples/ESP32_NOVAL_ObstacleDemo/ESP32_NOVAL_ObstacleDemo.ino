/*
 * NOVAL Robot Lab - obstacle demo for ESP32-WROOM-32
 *
 * Required Arduino libraries:
 *   - ESP32Servo
 *   - Adafruit GFX Library
 *   - Adafruit SSD1306
 *
 * IMPORTANT WIRING:
 *   HC-SR04 ECHO -> voltage divider / level shifter -> GPIO34 (3.3V max)
 *   SG90 servo -> regulated external 5V supply; share GND with ESP32
 *   3-pin active buzzer module: VCC=3V3, GND=GND, IN=GPIO23
 */

#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <ESP32Servo.h>

constexpr uint8_t TRIG_PIN = 5;
constexpr uint8_t ECHO_PIN = 34;
constexpr uint8_t SERVO_PIN = 18;
constexpr uint8_t BUZZER_PIN = 23;
constexpr uint8_t OLED_SDA = 21;
constexpr uint8_t OLED_SCL = 22;

constexpr float OBSTACLE_LIMIT_CM = 20.0f;
constexpr uint32_t ECHO_TIMEOUT_US = 30000UL;
constexpr int SCREEN_WIDTH = 128;
constexpr int SCREEN_HEIGHT = 64;

Adafruit_SSD1306 display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, -1);
Servo gateServo;
bool displayReady = false;

float readDistanceCm() {
  digitalWrite(TRIG_PIN, LOW);
  delayMicroseconds(3);
  digitalWrite(TRIG_PIN, HIGH);
  delayMicroseconds(10);
  digitalWrite(TRIG_PIN, LOW);

  const unsigned long duration = pulseIn(ECHO_PIN, HIGH, ECHO_TIMEOUT_US);
  if (duration == 0) {
    return -1.0f;  // no echo received before timeout
  }
  return (duration * 0.0343f) / 2.0f;
}

void showStatus(float distanceCm, bool obstacleDetected) {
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
    display.println(F("Check HC-SR04"));
  } else {
    display.print(F("Distance: "));
    display.print(distanceCm, 1);
    display.println(F(" cm"));
    display.println(obstacleDetected ? F("OBSTACLE DETECTED") : F("PATH CLEAR"));
  }

  display.print(F("Servo: "));
  display.print(obstacleDetected ? 90 : 0);
  display.println(F(" deg"));
  display.print(F("Buzzer: "));
  display.println(obstacleDetected ? F("ON") : F("OFF"));
  display.display();
}

void setup() {
  Serial.begin(115200);

  pinMode(TRIG_PIN, OUTPUT);
  pinMode(ECHO_PIN, INPUT);
  pinMode(BUZZER_PIN, OUTPUT);
  digitalWrite(TRIG_PIN, LOW);
  digitalWrite(BUZZER_PIN, LOW);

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

  gateServo.write(obstacleDetected ? 90 : 0);
  digitalWrite(BUZZER_PIN, obstacleDetected ? HIGH : LOW);

  if (distanceCm < 0.0f) {
    Serial.println(F("HC-SR04 timeout"));
  } else {
    Serial.print(F("Distance: "));
    Serial.print(distanceCm, 1);
    Serial.println(F(" cm"));
  }

  showStatus(distanceCm, obstacleDetected);
  delay(120);
}
