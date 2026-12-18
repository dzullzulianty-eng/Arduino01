package id.noval.robotlab

/** Default logic levels applied when an ESP32 GPIO changes mode. */
internal object NovalGpioLogic {
    fun initialLevel(mode: String): Int? = when (mode.uppercase()) {
        "OUTPUT" -> 0
        "INPUT_PULLUP" -> 1
        "INPUT_PULLDOWN" -> 0
        "INPUT" -> null
        else -> null
    }
}
