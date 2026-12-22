package work.miron.ting.config

internal class FakeTopicSubscriptionClient(
    var initialized: Boolean = false,
) : TopicSubscriptionClient {
    var deleteCalls = 0
    val subscribeCalls = mutableListOf<String>()
    val unsubscribeCalls = mutableListOf<String>()
    private val pendingSubscribes = mutableMapOf<String, Pair<() -> Unit, (Exception) -> Unit>>()

    override fun isFirebaseInitialized(): Boolean = initialized

    override fun initializeApp(config: FirebaseConfig) {
        initialized = true
    }

    override fun deleteApps() {
        deleteCalls++
        initialized = false
    }

    override fun subscribeToTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    ) {
        subscribeCalls.add(topic)
        pendingSubscribes[topic] = onSuccess to onFailure
    }

    override fun unsubscribeFromTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    ) {
        unsubscribeCalls.add(topic)
        onSuccess()
    }

    fun completeSubscribe(
        topic: String,
        success: Boolean,
    ) {
        val callbacks = pendingSubscribes.remove(topic) ?: return
        if (success) {
            callbacks.first()
        } else {
            callbacks.second(RuntimeException("network error"))
        }
    }
}
