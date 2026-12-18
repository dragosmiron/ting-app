package work.miron.ting.config

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FirebaseConfigRepositoryTest {
    @Test
    fun `saves loads and clears FirebaseConfig`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SharedPreferencesFirebaseConfigRepository(context)
        repo.clear()

        assertNull(repo.load())

        val config =
            FirebaseConfig(
                projectId = "homelab-proj",
                applicationId = "1:111:android:222",
                apiKey = "test-api-key",
                gcmSenderId = "111",
            )
        repo.save(config)
        assertEquals(config, repo.load())

        repo.clear()
        assertNull(repo.load())
    }
}
