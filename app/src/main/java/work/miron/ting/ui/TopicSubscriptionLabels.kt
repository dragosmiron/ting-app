package work.miron.ting.ui

import work.miron.ting.config.TopicSubscriptionState

internal fun TopicSubscriptionState.statusLabel(): String =
    when (this) {
        TopicSubscriptionState.SUBSCRIBED -> "Subscribed"
        TopicSubscriptionState.PENDING -> "Pending"
        TopicSubscriptionState.FAILED -> "Failed"
    }
