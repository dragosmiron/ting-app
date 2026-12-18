package work.miron.ting.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TingPreferencesRepositoryTest {
    @Test
    fun `defaults to alerts topic and unredacted lock screen and persists updates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_ting_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val repo = SharedPreferencesTingPreferencesRepository(prefs)
        assertEquals(listOf("alerts"), repo.load().subscribedTopics)
        assertEquals("alerts", repo.load().topicName)
        assertFalse(repo.load().redactLockScreen)
        assertFalse(repo.load().insistentHighPriority)
        assertEquals(TingPreferences(listOf("alerts"), false, false), repo.preferences.value)

        repo.addTopic("homelab-prod")
        repo.addTopic("backups")
        repo.addTopic("homelab-prod") // duplicate ignored
        repo.setRedactLockScreen(true)
        repo.setInsistentHighPriority(true)

        val reloaded = SharedPreferencesTingPreferencesRepository(prefs)
        assertEquals(listOf("alerts", "homelab-prod", "backups"), reloaded.load().subscribedTopics)
        assertTrue(reloaded.load().redactLockScreen)
        assertTrue(reloaded.load().insistentHighPriority)

        reloaded.removeTopic("alerts")
        val afterRemove = SharedPreferencesTingPreferencesRepository(prefs)
        assertEquals(listOf("homelab-prod", "backups"), afterRemove.load().subscribedTopics)
    }

    @Test
    fun `migrates legacy single topic_name when subscribed_topics is absent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_ting_prefs_legacy", Context.MODE_PRIVATE)
        prefs
            .edit()
            .clear()
            .putString("topic_name", "legacy-topic")
            .commit()

        val repo = SharedPreferencesTingPreferencesRepository(prefs)
        assertEquals(listOf("legacy-topic"), repo.load().subscribedTopics)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects blank topic name on add`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_ting_prefs_invalid", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val repo = SharedPreferencesTingPreferencesRepository(prefs)
        repo.addTopic("   ")
    }

    @Test
    fun `validates FCM topic characters`() {
        assertTrue(isValidFcmTopic("alerts"))
        assertTrue(isValidFcmTopic("homelab_prod-01.v2~%"))
        assertFalse(isValidFcmTopic(""))
        assertFalse(isValidFcmTopic("bad topic"))
        assertFalse(isValidFcmTopic("bad/topic"))
    }
}
