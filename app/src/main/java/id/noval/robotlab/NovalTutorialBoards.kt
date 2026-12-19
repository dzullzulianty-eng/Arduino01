package id.noval.robotlab

/**
 * Ready-to-code virtual sketch for the pre-wired obstacle-avoidance tutorial.
 *
 * These helper calls (servoWrite and oledPrint) target NOVAL's documented
 * virtual hardware API. The physical ESP32 example remains in examples/.
 */
internal object NovalTutorialBoards {
    val OBSTACLE_ROBOT_SKETCH = """
        long duration = 0;
        long distanceCm = 0;

        void setup() {
          Serial.begin(115200);
          pinMode(26, OUTPUT);
          pinMode(34, INPUT);
          pinMode(23, OUTPUT);
        }

        void loop() {
          digitalWrite(26, LOW);
          delayMicroseconds(3);
          digitalWrite(26, HIGH);
          delayMicroseconds(10);
          digitalWrite(26, LOW);

          duration = pulseIn(34, HIGH, 30000);

          if (duration == 0) {
            Serial.println("Sensor timeout");
            oledPrint("SENSOR TIMEOUT", "Periksa HC-SR04");
            servoWrite(18, 0);
            noTone(23);
          } else {
            distanceCm = duration / 58;
            Serial.print("Jarak: ");
            Serial.println(distanceCm);

            if (distanceCm < 20) {
              servoWrite(18, 90);
              tone(23, 2200);
              oledPrint("HALANGAN!", "Jarak dekat");
            } else {
              servoWrite(18, 0);
              noTone(23);
              oledPrint("JALUR AMAN", "Tidak ada halangan");
            }
          }
          delay(150);
        }
    """.trimIndent()
}
