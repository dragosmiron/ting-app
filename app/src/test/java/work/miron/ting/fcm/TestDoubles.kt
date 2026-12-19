package work.miron.ting.fcm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.data.AlertEntity

internal class InMemoryQuietHoursRepository(
    initial: QuietHoursConfig = QuietHoursConfig(),
) : QuietHoursRepository {
    private val state = MutableStateFlow(initial)
    override val config: StateFlow<QuietHoursConfig> = state

    override fun load(): QuietHoursConfig = state.value

    override fun save(config: QuietHoursConfig) {
        state.value = config
    }
}

internal class FakeNotificationPresenter : NotificationPresenter {
    val presented = mutableListOf<AlertEntity>()
    val cancelled = mutableListOf<Long>()

    override fun ensureChannels() = Unit

    override fun present(alert: AlertEntity) {
        presented.add(alert)
    }

    override fun cancel(alertId: Long) {
        cancelled.add(alertId)
    }

    override fun cancelAll() = Unit
}
