package work.miron.ting.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicsManagerTest {
    @Test
    fun `add trims validates persists subscribes and updates state`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = emptyList()))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.add("  proxmox  ")

        assertEquals(listOf("proxmox"), prefs.load().subscribedTopics)
        assertEquals(listOf("proxmox"), manager.state.value.subscribedTopics)
        assertEquals(listOf("proxmox"), client.subscribeCalls)
        assertEquals(TopicSubscriptionState.PENDING, manager.state.value.topicStates["proxmox"])
        assertEquals(TopicSubscriptionState.PENDING, manager.state.value.overallState)
        assertTrue(
            manager.state.value.failedTopics
                .isEmpty(),
        )

        client.completeSubscribe("proxmox", success = true)

        assertEquals(TopicSubscriptionState.SUBSCRIBED, manager.state.value.topicStates["proxmox"])
        assertEquals(TopicSubscriptionState.SUBSCRIBED, manager.state.value.overallState)
        assertTrue(
            manager.state.value.failedTopics
                .isEmpty(),
        )
    }

    @Test
    fun `add rejects invalid topic without persisting or subscribing`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts")))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        val result = runCatching { manager.add("bad/topic") }

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf("alerts"), prefs.load().subscribedTopics)
        assertEquals(listOf("alerts"), manager.state.value.subscribedTopics)
        assertTrue(client.subscribeCalls.isEmpty())
    }

    @Test
    fun `duplicate add is a no-op`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts")))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.add("  alerts  ")

        assertEquals(listOf("alerts"), prefs.load().subscribedTopics)
        assertEquals(listOf("alerts"), manager.state.value.subscribedTopics)
        assertTrue(client.subscribeCalls.isEmpty())
    }

    @Test
    fun `partial failure surfaces in failedTopics and remove clears failure`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = emptyList()))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.add("alerts")
        manager.add("proxmox")
        client.completeSubscribe("alerts", success = true)
        client.completeSubscribe("proxmox", success = false)

        assertEquals(listOf("proxmox"), manager.state.value.failedTopics)
        assertEquals(TopicSubscriptionState.FAILED, manager.state.value.overallState)
        assertEquals(TopicSubscriptionState.SUBSCRIBED, manager.state.value.topicStates["alerts"])
        assertEquals(TopicSubscriptionState.FAILED, manager.state.value.topicStates["proxmox"])

        manager.remove("proxmox")

        assertEquals(listOf("alerts"), prefs.load().subscribedTopics)
        assertEquals(listOf("alerts"), manager.state.value.subscribedTopics)
        assertEquals(listOf("proxmox"), client.unsubscribeCalls)
        assertTrue(
            manager.state.value.failedTopics
                .isEmpty(),
        )
        assertEquals(TopicSubscriptionState.SUBSCRIBED, manager.state.value.overallState)
    }

    @Test
    fun `in-flight subscribe callback for removed topic does not resurrect it`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = emptyList()))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.add("alerts")
        client.completeSubscribe("alerts", success = true)
        manager.add("ephemeral")
        manager.remove("ephemeral")

        client.completeSubscribe("ephemeral", success = false)

        assertEquals(listOf("alerts"), manager.state.value.subscribedTopics)
        assertEquals(
            mapOf("alerts" to TopicSubscriptionState.SUBSCRIBED),
            manager.state.value.topicStates,
        )
        assertTrue(
            manager.state.value.failedTopics
                .isEmpty(),
        )
        assertEquals(TopicSubscriptionState.SUBSCRIBED, manager.state.value.overallState)
    }

    @Test
    fun `replaceAll validates atomically before persisting or syncing`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts")))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        val result = runCatching { manager.replaceAll(listOf("proxmox", "bad topic")) }

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf("alerts"), prefs.load().subscribedTopics)
        assertEquals(listOf("alerts"), manager.state.value.subscribedTopics)
        assertTrue(client.subscribeCalls.isEmpty())
        assertTrue(client.unsubscribeCalls.isEmpty())
    }

    @Test
    fun `replaceAll deduplicates syncs diff preserves subscribed and does not touch heartbeat`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = emptyList()))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.add("alerts")
        manager.add("old-topic")
        client.completeSubscribe("alerts", success = true)
        client.completeSubscribe("old-topic", success = false)
        assertEquals(listOf("old-topic"), manager.state.value.failedTopics)
        client.subscribeCalls.clear()
        client.unsubscribeCalls.clear()

        manager.replaceAll(listOf("  alerts ", "backups", "backups", "proxmox"))

        assertEquals(listOf("alerts", "backups", "proxmox"), prefs.load().subscribedTopics)
        assertEquals(listOf("alerts", "backups", "proxmox"), manager.state.value.subscribedTopics)
        assertEquals(listOf("old-topic"), client.unsubscribeCalls)
        assertEquals(listOf("backups", "proxmox"), client.subscribeCalls)
        assertTrue("ting_heartbeat" !in client.unsubscribeCalls)
        assertTrue(
            manager.state.value.failedTopics
                .isEmpty(),
        )

        client.completeSubscribe("backups", success = true)
        client.completeSubscribe("proxmox", success = false)

        assertEquals(listOf("proxmox"), manager.state.value.failedTopics)
        assertEquals(TopicSubscriptionState.FAILED, manager.state.value.overallState)
    }

    @Test
    fun `mutations persist and update state without calling client when firebase is not initialized`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts")))
        val client = FakeTopicSubscriptionClient(initialized = false)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.add("proxmox")
        manager.remove("alerts")
        manager.replaceAll(listOf("backups", "media"))

        assertEquals(listOf("backups", "media"), prefs.load().subscribedTopics)
        assertEquals(listOf("backups", "media"), manager.state.value.subscribedTopics)
        assertEquals(TopicSubscriptionState.PENDING, manager.state.value.overallState)
        assertTrue(client.subscribeCalls.isEmpty())
        assertTrue(client.unsubscribeCalls.isEmpty())
    }

    @Test
    fun `overallState is PENDING when topics exist with empty topicStates`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts")))
        val client = FakeTopicSubscriptionClient(initialized = false)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        assertEquals(TopicSubscriptionState.PENDING, manager.state.value.overallState)
    }

    @Test
    fun `resubscribeAll resets state on project swap and ignores stale callbacks`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts", "proxmox")))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        manager.resubscribeAll(reset = true)
        assertEquals(listOf("alerts", "proxmox"), client.subscribeCalls)
        assertEquals(TopicSubscriptionState.PENDING, manager.state.value.overallState)

        // Simulate Firebase project swap before first batch finishes
        client.subscribeCalls.clear()
        manager.resubscribeAll(reset = true)
        assertEquals(listOf("alerts", "proxmox"), client.subscribeCalls)
        assertEquals(TopicSubscriptionState.PENDING, manager.state.value.overallState)

        // Retry only re-subscribes non-subscribed topics when reset = false
        client.completeSubscribe("alerts", success = true)
        client.completeSubscribe("proxmox", success = false)
        assertEquals(listOf("proxmox"), manager.state.value.failedTopics)
        client.subscribeCalls.clear()

        manager.resubscribeAll(reset = false)
        assertEquals(listOf("proxmox"), client.subscribeCalls)
    }

    @Test
    fun `statusLabel lives on TopicSubscriptionState`() {
        assertEquals("Subscribed", TopicSubscriptionState.SUBSCRIBED.statusLabel())
        assertEquals("Pending", TopicSubscriptionState.PENDING.statusLabel())
        assertEquals("Failed", TopicSubscriptionState.FAILED.statusLabel())
    }

    @Test
    fun `validates FCM topic characters`() {
        assertTrue(isValidFcmTopic("alerts"))
        assertTrue(isValidFcmTopic("homelab_prod-01.v2~%"))
        assertFalse(isValidFcmTopic(""))
        assertFalse(isValidFcmTopic("   "))
        assertFalse(isValidFcmTopic("bad topic"))
        assertFalse(isValidFcmTopic("bad/topic"))
    }

    @Test
    fun `add rejects blank topic without persisting or subscribing`() {
        val prefs = InMemoryTingPreferencesRepository(TingPreferences(subscribedTopics = listOf("alerts")))
        val client = FakeTopicSubscriptionClient(initialized = true)
        val manager = DefaultTopicsManager(preferencesRepository = prefs, client = client)

        val result = runCatching { manager.add("   ") }

        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf("alerts"), prefs.load().subscribedTopics)
        assertEquals(listOf("alerts"), manager.state.value.subscribedTopics)
        assertTrue(client.subscribeCalls.isEmpty())
    }

    private class FakeTopicSubscriptionClient(
        var initialized: Boolean = false,
    ) : TopicSubscriptionClient {
        val subscribeCalls = mutableListOf<String>()
        val unsubscribeCalls = mutableListOf<String>()
        private val pendingSubscribes = mutableMapOf<String, Pair<() -> Unit, (Exception) -> Unit>>()

        override fun isFirebaseInitialized(): Boolean = initialized

        override fun initializeApp(config: FirebaseConfig) {
            initialized = true
        }

        override fun deleteApps() {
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
}
