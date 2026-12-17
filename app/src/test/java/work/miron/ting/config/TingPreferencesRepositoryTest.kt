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
        assertEquals("alerts", repo.load().topicName)
        assertFalse(repo.load().redactLockScreen)
        assertFalse(repo.load().insistentHighPriority)
        assertEquals(TingPreferences("alerts", false, false), repo.preferences.value)

        repo.setTopicName("homelab-prod")
        repo.setRedactLockScreen(true)
        repo.setInsistentHighPriority(true)

        val reloaded = SharedPreferencesTingPreferencesRepository(prefs)
        assertEquals("homelab-prod", reloaded.load().topicName)
        assertTrue(reloaded.load().redactLockScreen)
        assertTrue(reloaded.load().insistentHighPriority)
        assertEquals(TingPreferences("homelab-prod", true, true), repo.preferences.value)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects blank topic name`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_ting_prefs_invalid", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val repo = SharedPreferencesTingPreferencesRepository(prefs)
        repo.setTopicName("   ")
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
