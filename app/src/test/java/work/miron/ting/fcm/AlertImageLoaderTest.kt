package work.miron.ting.fcm

import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlertImageLoaderTest {
    @Test
    fun `loadAlertBitmap rejects non-HTTPS schemes without crashing`() {
        assertNull(loadAlertBitmap("http://example.com/image.png"))
        assertNull(loadAlertBitmap("http://192.168.1.50/snap.jpg"))
        assertNull(loadAlertBitmap("file:///etc/passwd"))
        assertNull(loadAlertBitmap("ftp://example.com/image.png"))
        assertNull(loadAlertBitmap("not a url"))
        assertNull(loadAlertBitmap(""))
    }
}
