package id.noval.robotlab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovalTutorialBoardsTest {
    @Test
    fun obstacleTutorialUsesNormalArduinoCppAndRealLibraries() {
        val source = NovalTutorialBoards.OBSTACLE_ROBOT_SKETCH
        assertTrue(source.contains("#include <Wire.h>"))
        assertTrue(source.contains("#include <ESP32Servo.h>"))
        assertTrue(source.contains("#include <Adafruit_SSD1306.h>"))
        assertTrue(source.contains("Adafruit_SSD1306 display"))
        assertTrue(source.contains("Servo gateServo"))
        assertTrue(source.contains("gateServo.attach(SERVO_PIN"))
        assertTrue(source.contains("display.display()"))
        assertTrue(source.contains("pulseIn(ECHO_PIN"))
        assertTrue(source.contains("void setup()"))
        assertTrue(source.contains("void loop()"))
        assertFalse(source.contains("servoWrite("))
        assertFalse(source.contains("oledPrint("))
    }
}
