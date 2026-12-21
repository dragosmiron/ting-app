package work.miron.ting.fcm

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class AlertImageDecodeTest {
    @Test
    fun `decodeSampledBitmap downsamples oversized bitmap`() {
        val bitmap = Bitmap.createBitmap(2048, 2048, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        val decoded = decodeSampledBitmap(out.toByteArray(), 512)
        assertNotNull(decoded)
        assertTrue(decoded!!.width <= 512)
        assertTrue(decoded.height <= 512)
    }

    @Test
    fun `loadAlertBitmap rejects non-https url`() {
        assertNull(loadAlertBitmap("http://example.com/image.png"))
        assertNull(loadAlertBitmap("not-a-url"))
    }
}

@RunWith(RobolectricTestRunner::class)
class SharedPreferencesHeartbeatStoreTest {
    @Test
    fun `persists baseline, heartbeats, warnings, and forgets server`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_hb_${System.nanoTime()}", Context.MODE_PRIVATE)
        val store = SharedPreferencesHeartbeatStore(prefs)

        store.ensureBaseline(1_000L)
        store.ensureBaseline(2_000L)
        assertEquals(1_000L, store.baselineEpochMs())

        store.recordHeartbeat("alpha", 10_000L)
        store.recordHeartbeat("beta", 20_000L)
        store.recordWarning("alpha", 30_000L)
        assertEquals(mapOf("alpha" to 10_000L, "beta" to 20_000L), store.serverHeartbeats())
        assertEquals(mapOf("alpha" to 30_000L), store.serverWarnings())

        store.forgetServer("alpha")
        assertEquals(mapOf("beta" to 20_000L), store.serverHeartbeats())
        assertTrue(store.serverWarnings().isEmpty())
        assertEquals(1_000L, store.baselineEpochMs())

        store.forgetServer("beta")
        assertTrue(store.serverHeartbeats().isEmpty())
        assertEquals(0L, store.baselineEpochMs())
    }

    @Test
    fun `recovers from corrupt json by returning empty maps`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_hb_corrupt_${System.nanoTime()}", Context.MODE_PRIVATE)
        prefs
            .edit()
            .putString("server_heartbeats_json", "{not-json")
            .putString("server_warnings_json", "[bad")
            .commit()
        val store = SharedPreferencesHeartbeatStore(prefs)
        assertTrue(store.serverHeartbeats().isEmpty())
        assertTrue(store.serverWarnings().isEmpty())
    }

    @Test
    fun `concurrent updates for distinct server ids do not drop entries`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_hb_conc_${System.nanoTime()}", Context.MODE_PRIVATE)
        val store = SharedPreferencesHeartbeatStore(prefs)
        val count = 16
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(count)

        repeat(count) { idx ->
            pool.execute {
                try {
                    store.recordHeartbeat("server-$idx", 1_000L + idx)
                } finally {
                    latch.countDown()
                }
            }
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        pool.shutdown()

        val heartbeats = store.serverHeartbeats()
        assertEquals(count, heartbeats.size)
        repeat(count) { idx ->
            assertEquals(1_000L + idx, heartbeats["server-$idx"])
        }
    }
}
