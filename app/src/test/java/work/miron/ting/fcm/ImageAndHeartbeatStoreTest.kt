package work.miron.ting.fcm

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            .putString("schema_mismatches_json", "{not-json")
            .putString("schema_warning_cooldowns_json", "[bad")
            .commit()
        val store = SharedPreferencesHeartbeatStore(prefs)
        assertTrue(store.serverHeartbeats().isEmpty())
        assertTrue(store.serverWarnings().isEmpty())
        assertTrue(store.schemaMismatches().isEmpty())
        assertTrue(store.schemaWarningCooldowns().isEmpty())
    }

    @Test
    fun `persists schema mismatches and cooldowns, retains cooldown on compatible clear, and forgets server`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_hb_schema_${System.nanoTime()}", Context.MODE_PRIVATE)
        val store = SharedPreferencesHeartbeatStore(prefs)
        val t0 = 10_000L

        assertTrue(store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2", t0))
        assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_APP), store.schemaMismatches())
        assertEquals(mapOf("neo2" to SchemaWarningCooldown("2", t0)), store.schemaWarningCooldowns())

        val reloaded = SharedPreferencesHeartbeatStore(prefs)
        assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_APP), reloaded.schemaMismatches())
        assertEquals(mapOf("neo2" to SchemaWarningCooldown("2", t0)), reloaded.schemaWarningCooldowns())

        assertFalse(store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2", t0 + 60_000L))
        assertEquals(1, store.schemaWarningCooldowns().size)
        assertTrue(store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "3", t0 + 60_000L))
        assertEquals(
            SchemaWarningCooldown("3", t0 + 60_000L),
            store.schemaWarningCooldowns()["neo2"],
        )

        store.recordHeartbeat("neo2", t0)
        store.recordWarning("neo2", t0)
        store.clearSchemaMismatch("neo2")
        assertTrue(store.schemaMismatches().isEmpty())
        assertEquals(
            mapOf("neo2" to SchemaWarningCooldown("3", t0 + 60_000L)),
            store.schemaWarningCooldowns(),
        )
        assertEquals(mapOf("neo2" to t0), store.serverHeartbeats())
        assertEquals(mapOf("neo2" to t0), store.serverWarnings())

        store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_SERVER, "missing", t0)
        store.forgetServer("neo2")
        assertTrue(store.schemaMismatches().isEmpty())
        assertTrue(store.schemaWarningCooldowns().isEmpty())
        assertTrue(store.serverHeartbeats().isEmpty())
        assertTrue(store.serverWarnings().isEmpty())
    }

    @Test
    fun `listeners fire on mutations and can be removed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_hb_listener_${System.nanoTime()}", Context.MODE_PRIVATE)
        val store = SharedPreferencesHeartbeatStore(prefs)
        var count = 0
        val listener: () -> Unit = { count++ }
        store.addListener(listener)

        store.recordHeartbeat("a", 10_000L)
        store.recordWarning("a", 20_000L)
        store.recordSchemaMismatch("a", SchemaMismatch.UPDATE_SERVER, "missing", 30_000L)
        store.clearSchemaMismatch("a")
        assertEquals(4, count)
        // Clearing an absent mismatch or an already-cleared server does not notify.
        store.clearSchemaMismatch("a")
        store.clearSchemaMismatch("unknown")
        assertEquals(4, count)
        store.forgetServer("a")
        assertEquals(5, count)

        store.removeListener(listener)
        store.recordHeartbeat("a", 40_000L)
        assertEquals(5, count)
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
