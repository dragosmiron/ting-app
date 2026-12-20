package work.miron.ting.data

enum class AlertPriority(
    val wireValue: String,
) {
    INFO("info"),
    LOW("low"),
    NORMAL("normal"),
    HIGH("high"),
    URGENT("urgent"),
    ;

    /** True when this priority is shown in the Android notification shade. */
    val postsToShade: Boolean
        get() = this != INFO

    companion object {
        fun fromWire(value: String?): AlertPriority =
            when (value?.trim()?.lowercase()) {
                "info" -> INFO
                "low" -> LOW
                "high" -> HIGH
                "urgent" -> URGENT
                else -> NORMAL
            }
    }
}
