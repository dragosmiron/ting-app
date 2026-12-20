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
