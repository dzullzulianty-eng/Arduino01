package id.noval.robotlab

import android.content.SharedPreferences
import org.json.JSONObject
import java.util.Locale

/**
 * Read-only live view of the virtual ESP32 GPIO state and the 3D circuit
 * connectivity flags. It deliberately separates a pin's logic level from
 * whether a load is actually wired to that pin.
 */
internal object NovalLiveMonitor {
    fun render(preferences: SharedPreferences): String {
        val state = runCatching {
            JSONObject(preferences.getString("sketch_live_state", "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        val gpio = state.optJSONObject("gpio") ?: JSONObject()
        val pwm = state.optJSONObject("pwm") ?: JSONObject()
        val modes = state.optJSONObject("pinModes") ?: JSONObject()
        val servo = state.optJSONObject("servoByPin") ?: JSONObject()
        val tones = state.optJSONObject("toneHz") ?: JSONObject()

        fun mode(pin: Int): String = when (modes.optString(pin.toString(), "UNSET")) {
            "OUTPUT" -> "OUT"
            "INPUT" -> "IN"
            "INPUT_PULLUP" -> "PULL-UP"
            "INPUT_PULLDOWN" -> "PULL-DOWN"
            else -> "--"
        }

        fun pin(pin: Int): String {
            val key = pin.toString()
            val pinMode = mode(pin)
            if (pwm.has(key)) return "$pinMode PWM ${pwm.optInt(key, 0)}/255"
            if (gpio.has(key)) return "$pinMode ${if (gpio.optInt(key, 0) == 0) "LOW" else "HIGH"}"
            return "$pinMode FLOAT"
        }

        fun net(label: String, key: String): String =
            "$label ${if (preferences.getBoolean(key, false)) "OK" else "OPEN"}"

        val running = state.optBoolean("running", preferences.getBoolean("sketch_running", false))
        val buttonConnected = preferences.getBoolean("device_button_connected", false)
        val buttonPressed = preferences.getBoolean("hardware_button_pressed", false)
        val buttonState = when {
            !buttonConnected -> "OPEN"
            buttonPressed -> "LOW"
            else -> "HIGH"
        }
        val sensorConnected = preferences.getBoolean("device_sensor_connected", false)
        val echoState = when {
            !sensorConnected -> "OPEN"
            state.optBoolean("ultrasonicTriggerReady", false) -> "READY"
            else -> "IDLE"
        }
        val adc = preferences.getInt("analog_input_32", 0).coerceIn(0, 4095)
        val servoAngle = preferences.getInt(
            "device_servo_angle_deg", servo.optInt("18", state.optInt("servo", 0))
        ).coerceIn(0, 180)
        val servoTarget = preferences.getInt(
            "device_servo_target_angle_deg", servo.optInt("18", state.optInt("servo", 0))
        ).coerceIn(0, 180)
        val servoPulseMicros = preferences.getInt("device_servo_command_pulse_us", 500)
        val servoFrameMicros = preferences.getInt("device_servo_frame_period_us", 20_000)
        val servoMotionStatus = preferences.getString("device_servo_motion_status", "OPEN") ?: "OPEN"
        val buzzerHz = preferences.getInt("device_buzzer_signal_frequency_hz", tones.optInt("23", 0))
        val buzzerPeriodMicros = preferences.getInt("device_buzzer_signal_period_us", 0)
        val buzzerDutyPercent = preferences.getInt("device_buzzer_signal_duty_percent", 0)
        val buzzerStatus = preferences.getString("device_buzzer_signal_status", "OPEN") ?: "OPEN"
        val powerFault = preferences.getBoolean("device_power_fault", false)
        val powerFaultMessage = preferences.getString("device_power_fault_message", "") ?: ""
        val dividerVoltage = preferences.getFloat("device_echo_divider_voltage_v", 0f).toDouble()
        val dividerCurrent = preferences.getFloat("device_echo_divider_current_ma", 0f).toDouble()
        val r1Power = preferences.getFloat("device_echo_r1_power_mw", 0f).toDouble()
        val r2Power = preferences.getFloat("device_echo_r2_power_mw", 0f).toDouble()
        val dcNodes = preferences.getInt("device_dc_network_node_count", 0)
        val dcResistors = preferences.getInt("device_dc_network_resistor_count", 0)
        val dcFloating = preferences.getInt("device_dc_network_floating_count", 0)
        val dcBranchSummary = preferences.getString("device_dc_network_branch_summary", "") ?: ""
        val dcFault = preferences.getString("device_dc_network_fault", "") ?: ""
        val dividerStatus = preferences.getString("device_echo_divider_status", "OPEN") ?: "OPEN"
        val echoInputFault = preferences.getBoolean("device_echo_input_fault", false)
        val echoInputFaultMessage = preferences.getString("device_echo_input_fault_message", "") ?: ""
        val echoInputVoltage = preferences.getFloat("device_echo_input_voltage_v", 0f)
        val directLedStatus = preferences.getString("device_led_direct_model_status", "OPEN") ?: "OPEN"
        val directLedCurrent = preferences.getFloat("device_led_direct_average_current_ma", 0f)
        val directLedPeak = preferences.getFloat("device_led_direct_peak_current_ma", 0f)
        val directLedVoltage = preferences.getFloat("device_led_direct_forward_voltage_v", 0f)
        val directResistorPower = preferences.getFloat("device_led_direct_resistor_power_mw", 0f)
        val directLedOvercurrent = preferences.getBoolean("device_led_direct_overcurrent", false)
        val npnStatus = preferences.getString("device_led_npn_model_status", "OPEN") ?: "OPEN"
        val npnBaseCurrent = preferences.getFloat("device_led_npn_base_average_current_ma", 0f)
        val npnCollectorCurrent = preferences.getFloat("device_led_npn_collector_average_current_ma", 0f)
        val npnVce = preferences.getFloat("device_led_npn_vce_v", 0f)
        val npnBasePower = preferences.getFloat("device_led_npn_base_resistor_power_mw", 0f)
        val npnLedOvercurrent = preferences.getBoolean("device_led_npn_overcurrent", false)
        val rcStatus = preferences.getString("device_transient_c1_status", "OPEN") ?: "OPEN"
        val rcVoltage = preferences.getFloat("device_transient_c1_voltage_v", 0f)
        val rcTerminalVoltage = preferences.getFloat(
            "device_transient_c1_terminal_voltage_v", rcVoltage
        )
        val rcCurrent = preferences.getFloat("device_transient_c1_current_ma", 0f)
        val rcLeakage = preferences.getFloat("device_transient_c1_leakage_ma", 0f)
        val rcSeriesCurrent = preferences.getFloat("device_transient_c1_branch_current_ma", 0f)
        val rcEsrDrop = preferences.getFloat("device_transient_c1_esr_drop_v", 0f)
        val rcEsrPower = preferences.getFloat("device_transient_c1_esr_power_mw", 0f)
        val rcEnergy = preferences.getFloat("device_transient_c1_energy_mj", 0f)
        val rcStepMicros = preferences.getInt("device_transient_step_us", 0)
        val gpioMaxCurrent = preferences.getFloat("device_gpio_output_max_current_ma", 0f)
        val gpioOutputStatus = preferences.getString("device_gpio_output_status", "IDLE") ?: "IDLE"
        val gpioFaultPin = preferences.getInt("device_gpio_output_fault_pin", -1)

        val line1 = (if (running) "RUN" else "STOP") +
            " | GPIO25 LED ${pin(25)} | GPIO27 NPN ${pin(27)}"
        val line2 = "GPIO26 TRIG ${pin(26)} | GPIO34 ECHO $echoState | GPIO33 BTN $buttonState"
        val buzzerLabel = when (buzzerStatus) {
            "TONE_SIGNAL" -> "SIG ${buzzerHz}Hz/P${buzzerPeriodMicros}us ${buzzerDutyPercent}%"
            "OUT_OF_RANGE" -> "${buzzerHz}Hz OUT OF RANGE"
            "DIGITAL" -> "DIGITAL ON"
            "OFF" -> "OFF"
            "POWER_FAULT" -> "POWER FAULT"
            else -> buzzerStatus
        }
        val line3 = "GPIO18 SERVO ${servoAngle}->${servoTarget}° P${servoPulseMicros}/${servoFrameMicros}us $servoMotionStatus" +
            " | GPIO23 BUZZ $buzzerLabel | ADC32 $adc/4095\n" +
            "NET " + listOf(
                net("OLED", "device_oled_connected"),
                net("SONAR", "device_sensor_connected"),
                net("SERVO", "device_servo_connected"),
                net("BUZZ", "device_buzzer_connected"),
                net("BTN", "device_button_connected"),
                "LED " + if (preferences.getBoolean("device_led_direct_connected", false) ||
                    preferences.getBoolean("device_led_npn_connected", false)) "OK" else "OPEN"
            ).joinToString(" • ")
        val gpioOutputLabel = when (gpioOutputStatus) {
            "OVERCURRENT" -> "GPIO$gpioFaultPin OVERCURRENT ${"%.1f".format(Locale.US, gpioMaxCurrent)}/20mA"
            "OK" -> "GPIO Imax ${"%.1f".format(Locale.US, gpioMaxCurrent)}/20mA"
            else -> "GPIO OUT IDLE"
        }
        val networkLine = "DC NETWORK: $dcNodes node • $dcResistors resistor • $dcFloating floating • $gpioOutputLabel"
        val dividerLine = when {
            powerFault -> "POWER FAULT: " + powerFaultMessage.take(84)
            dcFault.isNotBlank() -> "DC FAULT: " + dcFault.take(84)
            echoInputFault -> "ECHO INPUT OVER 3.3V: " + String.format(Locale.US, "%.2fV", echoInputVoltage) + " • " + echoInputFaultMessage.take(60)
            dividerStatus == "SOLVED" -> "ECHO HIGH: V34 ${"%.2f".format(Locale.US, dividerVoltage)}V • " +
                "I ${"%.2f".format(Locale.US, dividerCurrent)}mA • " +
                "P R1/R2 ${"%.1f".format(Locale.US, r1Power)}/${"%.1f".format(Locale.US, r2Power)}mW"
            sensorConnected -> "ECHO divider: $dividerStatus"
            else -> "DIVIDER: sensor atau jaringan R1/R2 belum terhubung"
        }
        val branchLine = if (dcBranchSummary.isBlank()) "BRANCH: belum ada resistor terpasang" else
            "BRANCH: " + dcBranchSummary.take(88)
        val directLedLine = when {
            directLedStatus == "OPEN" -> "LED GPIO25: OPEN"
            directLedStatus == "POWER_FAULT" -> "LED GPIO25: DIBLOKIR POWER FAULT"
            directLedStatus == "NO_DRIVE" -> "LED GPIO25: tidak konduksi"
            else -> "LED GPIO25: Iavg ${"%.2f".format(Locale.US, directLedCurrent)}mA • Ipk " +
                "${"%.2f".format(Locale.US, directLedPeak)}mA • Vf ${"%.2f".format(Locale.US, directLedVoltage)}V • " +
                "P R3 ${"%.2f".format(Locale.US, directResistorPower)}mW" +
                if (directLedOvercurrent) " • OVERCURRENT" else ""
        }
        val npnLine = when {
            npnStatus == "OPEN" -> "NPN GPIO27: OPEN"
            npnStatus == "POWER_FAULT" -> "NPN GPIO27: DIBLOKIR POWER FAULT"
            npnStatus == "OFF" -> "NPN: OFF • basis tidak cukup bias"
            else -> "NPN: $npnStatus • Ib(avg) ${"%.2f".format(Locale.US, npnBaseCurrent)}mA • " +
                "Ic(avg) ${"%.2f".format(Locale.US, npnCollectorCurrent)}mA • " +
                "Vce ${"%.2f".format(Locale.US, npnVce)}V • P R4 ${"%.2f".format(Locale.US, npnBasePower)}mW" +
                if (npnLedOvercurrent) " • LED OVERCURRENT" else ""
        }
        val rcLine = when (rcStatus) {
            "OPEN" -> "RC C1: OPEN • pasang C1 100µF pada breadboard"
            "FLOATING" -> "RC C1: FLOATING • node belum punya referensi"
            "REVERSED" -> "RC C1: REVERSED • polaritas + / - salah"
            "OVER_VOLTAGE" -> "RC C1: OVER VOLTAGE • batas model 6.3V"
            "POWER_FAULT" -> "RC C1: DIBLOKIR POWER FAULT"
            "INVALID", "INVALID_DT" -> "RC C1: INPUT / LANGKAH WAKTU INVALID"
            "BYPASSED" -> "RC C1: BYPASSED • kedua kaki satu node • Vcore ${"%.3f".format(Locale.US, rcVoltage)}V"
            "GPIO_OVERCURRENT" -> "RC C1: GPIO OVERCURRENT • Vt ${"%.3f".format(Locale.US, rcTerminalVoltage)}V • Iout ${"%.2f".format(Locale.US, rcSeriesCurrent)}mA"
            "CHARGING" -> "RC C1: CHARGE • Vt ${"%.3f".format(Locale.US, rcTerminalVoltage)}V / Vcore ${"%.3f".format(Locale.US, rcVoltage)}V • Ic +${"%.2f".format(Locale.US, rcCurrent)}mA • Ileak ${"%.3f".format(Locale.US, rcLeakage)}mA • ESR Δ${"%.3f".format(Locale.US, rcEsrDrop)}V P${"%.3f".format(Locale.US, rcEsrPower)}mW • Iout ${"%.2f".format(Locale.US, rcSeriesCurrent)}mA • dt ${rcStepMicros}us"
            "DISCHARGING" -> "RC C1: DISCHARGE • Vt ${"%.3f".format(Locale.US, rcTerminalVoltage)}V / Vcore ${"%.3f".format(Locale.US, rcVoltage)}V • Ic ${"%.2f".format(Locale.US, rcCurrent)}mA • Ileak ${"%.3f".format(Locale.US, rcLeakage)}mA • ESR Δ${"%.3f".format(Locale.US, rcEsrDrop)}V P${"%.3f".format(Locale.US, rcEsrPower)}mW • Iout ${"%.2f".format(Locale.US, rcSeriesCurrent)}mA • dt ${rcStepMicros}us"
            else -> "RC C1: HOLD • Vt ${"%.3f".format(Locale.US, rcTerminalVoltage)}V / Vcore ${"%.3f".format(Locale.US, rcVoltage)}V • Ileak ${"%.3f".format(Locale.US, rcLeakage)}mA • ESR P${"%.3f".format(Locale.US, rcEsrPower)}mW • E ${"%.3f".format(Locale.US, rcEnergy)}mJ • dt ${rcStepMicros}us"
        }
        return "$line1\n$line2\n$line3\n$networkLine\n$dividerLine\n$branchLine\n$directLedLine\n$npnLine\n$rcLine"
    }
}
