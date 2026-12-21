package work.miron.ting.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlertDaoTest {
    private lateinit var db: TingDatabase
    private lateinit var dao: AlertDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = db.alertDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `markUnread marks a read alert unread and updates unread count`() =
        runBlocking {
            val id = dao.insert(sampleAlert(title = "A1", isRead = true, receivedAt = 1_000L))
            assertEquals(0, dao.observeUnreadCount().first())

            dao.markUnread(id)

            assertFalse(dao.getById(id)!!.isRead)
            assertEquals(1, dao.observeUnreadCount().first())
        }

    @Test
    fun `markReadByIds and markUnreadByIds only update targeted alerts`() =
        runBlocking {
            val id1 = dao.insert(sampleAlert(title = "A1", isRead = false, receivedAt = 1_000L))
            val id2 = dao.insert(sampleAlert(title = "A2", isRead = false, receivedAt = 2_000L))
            val id3 = dao.insert(sampleAlert(title = "A3", isRead = false, receivedAt = 3_000L))

            dao.markReadByIds(listOf(id1, id3))

            assertTrue(dao.getById(id1)!!.isRead)
            assertFalse(dao.getById(id2)!!.isRead)
            assertTrue(dao.getById(id3)!!.isRead)
            assertEquals(1, dao.observeUnreadCount().first())

            dao.markUnreadByIds(listOf(id1))

            assertFalse(dao.getById(id1)!!.isRead)
            assertFalse(dao.getById(id2)!!.isRead)
            assertTrue(dao.getById(id3)!!.isRead)
            assertEquals(2, dao.observeUnreadCount().first())
        }

    @Test
    fun `archiveByIds and insertAll restore targeted alerts`() =
        runBlocking {
            val id1 = dao.insert(sampleAlert(title = "A1", isRead = false, receivedAt = 1_000L))
            val id2 = dao.insert(sampleAlert(title = "A2", isRead = true, receivedAt = 2_000L))
            val id3 = dao.insert(sampleAlert(title = "A3", isRead = false, receivedAt = 3_000L))
            val snapshot = listOf(dao.getById(id1)!!, dao.getById(id3)!!)

            dao.archiveByIds(listOf(id1, id3), 4_000L)

            assertTrue(dao.getById(id1)!!.archived)
            assertEquals("A2", dao.getById(id2)?.title)
            assertTrue(dao.getById(id3)!!.archived)

            dao.insertAll(snapshot)

            assertEquals("A1", dao.getById(id1)?.title)
            assertEquals("A3", dao.getById(id3)?.title)
            assertEquals(2, dao.observeUnreadCount().first())
        }

    @Test
    fun `archiveByIds archives read-unread alert and clears snooze`() =
        runBlocking {
            val id = dao.insert(sampleAlert(title = "A1", isRead = false, receivedAt = 1_000L))
            dao.setSnoozedUntil(id, 2_000L)

            val archivedCount = dao.archiveByIds(listOf(id), 3_000L)

            assertEquals(1, archivedCount)
            val archived = dao.getById(id)!!
            assertTrue(archived.archived)
            assertEquals(3_000L, archived.archivedAtEpochMs)
            assertTrue(archived.isRead)
            assertNull(archived.snoozedUntilEpochMs)
            assertEquals(0, dao.observeFilteredNewestFirst("", false, emptyList(), null).first().size)
            assertEquals(0, dao.observeUnreadCount().first())
            assertEquals(0, dao.archiveByIds(listOf(id), 4_000L))
        }

    @Test
    fun `restoreByIds brings archived alert back as unread`() =
        runBlocking {
            val id = dao.insert(sampleAlert(title = "A1", isRead = true, receivedAt = 1_000L))
            dao.archiveByIds(listOf(id), 2_000L)

            assertEquals(1, dao.restoreByIds(listOf(id)))

            val restored = dao.getById(id)!!
            assertFalse(restored.archived)
            assertNull(restored.archivedAtEpochMs)
            assertFalse(restored.isRead)
            assertEquals(1, dao.observeFilteredNewestFirst("", false, emptyList(), null).first().size)
        }

    @Test
    fun `deleteArchivedByIds and deleteAllArchived only remove archived rows`() =
        runBlocking {
            val activeId = dao.insert(sampleAlert(title = "Active", isRead = true, receivedAt = 1_000L))
            val archivedId = dao.insert(sampleAlert(title = "Archived", isRead = true, receivedAt = 2_000L))
            dao.archiveByIds(listOf(archivedId), 3_000L)

            assertEquals(0, dao.deleteArchivedByIds(listOf(activeId)))
            assertNotNull(dao.getById(activeId))
            assertEquals(1, dao.deleteArchivedByIds(listOf(archivedId)))
            assertNull(dao.getById(archivedId))

            val anotherArchivedId = dao.insert(sampleAlert(title = "Archived2", isRead = true, receivedAt = 4_000L))
            dao.archiveByIds(listOf(anotherArchivedId), 5_000L)
            assertEquals(1, dao.deleteAllArchived())
            assertNull(dao.getById(anotherArchivedId))
            assertNotNull(dao.getById(activeId))
        }

    @Test
    fun `getAllIncludingArchivedNewestFirst returns both active and archived alerts`() =
        runBlocking {
            val activeId = dao.insert(sampleAlert(title = "Active", isRead = false, receivedAt = 1_000L))
            val archivedId = dao.insert(sampleAlert(title = "Archived", isRead = true, receivedAt = 2_000L))
            dao.archiveByIds(listOf(archivedId), 3_000L)

            val all = dao.getAllIncludingArchivedNewestFirst()
            assertEquals(listOf(archivedId, activeId), all.map { it.id })
            assertEquals(listOf(true, false), all.map { it.archived })
        }

    @Test
    fun `observeById emits updates when alert changes`() =
        runBlocking {
            val id = dao.insert(sampleAlert(title = "Initial", isRead = false, receivedAt = 1_000L))
            assertEquals("Initial", dao.observeById(id).first()?.title)

            dao.update(dao.getById(id)!!.copy(title = "Updated", updateCount = 1))
            assertEquals("Updated", dao.observeById(id).first()?.title)
            assertEquals(1, dao.observeById(id).first()?.updateCount)
        }

    private fun sampleAlert(
        title: String,
        isRead: Boolean,
        receivedAt: Long,
    ) = AlertEntity(
        title = title,
        body = "Body for $title",
        priority = "normal",
        source = "gatus",
        url = "",
        receivedAtEpochMs = receivedAt,
        isRead = isRead,
    )
}
