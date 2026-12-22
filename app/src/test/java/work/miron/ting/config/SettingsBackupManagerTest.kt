package work.miron.ting.config

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import work.miron.ting.data.MutedSourceEntity

class SettingsBackupManagerTest {
    private val sampleBackup =
        SettingsBackup(
            preferences =
                TingPreferences(
                    subscribedTopics = listOf("alerts", "homelab-prod"),
                    redactLockScreen = true,
                    insistentUrgent = true,
                    urgentBypassesDnd = false,
                ),
            retention =
                RetentionPreferences(
                    enabled = true,
                    maxAgeDays = 30,
                    maxCount = 500,
                ),
            quietHours =
                QuietHoursConfig(
                    enabled = true,
                    startMinuteOfDay = 23 * 60 + 15,
                    endMinuteOfDay = 6 * 60 + 45,
                    allowUrgentBypass = false,
                ),
            mutedSources =
                listOf(
                    MutedSourceEntity(source = "cron", mutedUntilEpochMs = null),
                    MutedSourceEntity(source = "gatus", mutedUntilEpochMs = 1_800_000_000_000L),
                ),
            firebaseConfig =
                FirebaseConfig(
                    projectId = "proj-secret",
                    applicationId = "1:123:android:abc",
                    apiKey = "AIzaSecretKey",
                    gcmSenderId = "123",
                ),
        )

    @Test
    fun `toJson excludes firebaseConfig by default and round-trips all other settings`() {
        val json = SettingsBackupManager.toJson(sampleBackup, includeFirebaseConfig = false)
        val root = JSONObject(json)

        assertFalse(root.has("firebaseConfig"))
        assertFalse(json.contains("AIzaSecretKey"))

        val parsed = SettingsBackupManager.parse(json).getOrThrow()
        assertEquals(sampleBackup.preferences, parsed.preferences)
        assertEquals(sampleBackup.retention, parsed.retention)
        assertEquals(sampleBackup.quietHours, parsed.quietHours)
        assertEquals(sampleBackup.mutedSources, parsed.mutedSources)
        assertNull(parsed.firebaseConfig)
    }

    @Test
    fun `toJson includes firebaseConfig when explicitly chosen and round-trips it`() {
        val json = SettingsBackupManager.toJson(sampleBackup, includeFirebaseConfig = true)
        val root = JSONObject(json)

        assertTrue(root.has("firebaseConfig"))

        val parsed = SettingsBackupManager.parse(json).getOrThrow()
        assertEquals(sampleBackup.firebaseConfig, parsed.firebaseConfig)
        assertEquals(sampleBackup.preferences, parsed.preferences)
        assertEquals(sampleBackup.retention, parsed.retention)
        assertEquals(sampleBackup.quietHours, parsed.quietHours)
        assertEquals(sampleBackup.mutedSources, parsed.mutedSources)
    }

    @Test
    fun `parse rejects empty or malformed JSON with clear error`() {
        val emptyResult = SettingsBackupManager.parse("   ")
        assertTrue(emptyResult.isFailure)
        assertNotNull(emptyResult.exceptionOrNull()?.message)

        val badJsonResult = SettingsBackupManager.parse("{not json")
        assertTrue(badJsonResult.isFailure)
        assertTrue(badJsonResult.exceptionOrNull()?.message?.contains("Invalid JSON") == true)
    }

    @Test
    fun `parse rejects missing or unsupported version`() {
        val missingVersion = SettingsBackupManager.parse("""{"topicName":"alerts"}""")
        assertTrue(missingVersion.isFailure)
        assertTrue(missingVersion.exceptionOrNull()?.message?.contains("version", ignoreCase = true) == true)

        val futureVersion = SettingsBackupManager.parse("""{"version":99}""")
        assertTrue(futureVersion.isFailure)
        assertTrue(futureVersion.exceptionOrNull()?.message?.contains("version", ignoreCase = true) == true)
    }

    @Test
    fun `parse rejects invalid topic name, out-of-range quiet hours, invalid retention, and blank muted source`() {
        val badTopic = SettingsBackupManager.parse("""{"version":1,"topicName":"bad topic/name"}""")
        assertTrue(badTopic.isFailure)
        assertTrue(badTopic.exceptionOrNull()?.message?.contains("topic", ignoreCase = true) == true)

        val badSubscribedTopics =
            SettingsBackupManager.parse(
                """{"version":1,"subscribedTopics":["alerts","bad topic"]}""",
            )
        assertTrue(badSubscribedTopics.isFailure)
        assertTrue(badSubscribedTopics.exceptionOrNull()?.message?.contains("topic", ignoreCase = true) == true)

        val badQuietHours =
            SettingsBackupManager.parse(
                """{"version":1,"quietHours":{"enabled":true,""" +
                    """"startMinuteOfDay":1500,"endMinuteOfDay":420,""" +
                    """"allowUrgentBypass":true}}""",
            )
        assertTrue(badQuietHours.isFailure)
        assertTrue(badQuietHours.exceptionOrNull()?.message?.contains("Quiet Hours", ignoreCase = true) == true)

        val badRetention =
            SettingsBackupManager.parse(
                """{"version":1,"retention":{"enabled":true,"maxAgeDays":0}}""",
            )
        assertTrue(badRetention.isFailure)
        assertTrue(badRetention.exceptionOrNull()?.message?.contains("retention", ignoreCase = true) == true)

        val legacyArchiveRetention =
            SettingsBackupManager
                .parse("""{"version":1,"retention":{"enabled":true,"archiveMaxAgeDays":0}}""")
                .getOrThrow()
        assertEquals(true, legacyArchiveRetention.retention.enabled)

        val badMuted =
            SettingsBackupManager.parse(
                """{"version":1,"mutedSources":[{"source":"   "}]}""",
            )
        assertTrue(badMuted.isFailure)
        assertTrue(badMuted.exceptionOrNull()?.message?.contains("muted", ignoreCase = true) == true)
    }

    @Test
    fun `parse rejects incomplete firebaseConfig`() {
        val incompleteConfig =
            SettingsBackupManager.parse(
                """{"version":1,"firebaseConfig":{"projectId":"p1","applicationId":"",""" +
                    """"apiKey":"k","gcmSenderId":"1"}}""",
            )
        assertTrue(incompleteConfig.isFailure)
        assertTrue(incompleteConfig.exceptionOrNull()?.message?.contains("Firebase Config", ignoreCase = true) == true)
    }

    @Test
    fun `parse defaults insistentUrgent to false when absent in older backups`() {
        val legacyBackup =
            SettingsBackupManager
                .parse(
                    """{"version":1,"topicName":"alerts","redactLockScreen":true}""",
                ).getOrThrow()
        assertEquals("alerts", legacyBackup.preferences.topicName)
        assertTrue(legacyBackup.preferences.redactLockScreen)
        assertFalse(legacyBackup.preferences.insistentUrgent)
    }

    @Test
    fun `toJson and parse round-trip empty subscribedTopics list`() {
        val emptyTopicsBackup =
            sampleBackup.copy(
                preferences = sampleBackup.preferences.copy(subscribedTopics = emptyList()),
            )
        val json = SettingsBackupManager.toJson(emptyTopicsBackup)
        val parsed = SettingsBackupManager.parse(json).getOrThrow()
        assertEquals(emptyList<String>(), parsed.preferences.subscribedTopics)
    }

    @Test
    fun `parse defaults urgentBypassesDnd to true when absent in older backups`() {
        val legacyBackup =
            SettingsBackupManager
                .parse(
                    """{"version":1,"topicName":"alerts","redactLockScreen":true}""",
                ).getOrThrow()
        assertEquals("alerts", legacyBackup.preferences.topicName)
        assertTrue(legacyBackup.preferences.redactLockScreen)
        assertTrue(legacyBackup.preferences.urgentBypassesDnd)
    }

    @Test
    fun `parse rejects float values for quiet hours start and end`() {
        val floatStart =
            SettingsBackupManager.parse(
                """{"version":1,"quietHours":{"enabled":true,"startMinuteOfDay":22.9,"endMinuteOfDay":420}}""",
            )
        assertTrue(floatStart.isFailure)

        val floatEnd =
            SettingsBackupManager.parse(
                """{"version":1,"quietHours":{"enabled":true,"startMinuteOfDay":1320,"endMinuteOfDay":7.5}}""",
            )
        assertTrue(floatEnd.isFailure)
    }

    @Test
    fun `settings backup rejects overflowing integers for quiet hours and retention`() {
        val overflowRetention =
            """{"version":1,"retention":{"enabled":true,"maxAgeDays":4294967297}}"""
        assertTrue(SettingsBackupManager.parse(overflowRetention).isFailure)

        val negativeOverflowRetention =
            """{"version":1,"retention":{"enabled":true,"maxCount":-4294967297}}"""
        assertTrue(SettingsBackupManager.parse(negativeOverflowRetention).isFailure)

        val overflowQuietStart =
            """{"version":1,"quietHours":{"enabled":true,"startMinuteOfDay":4294967296,"endMinuteOfDay":420}}"""
        assertTrue(SettingsBackupManager.parse(overflowQuietStart).isFailure)

        val overflowQuietEnd =
            """{"version":1,"quietHours":{"enabled":true,"startMinuteOfDay":60,"endMinuteOfDay":-4294967296}}"""
        assertTrue(SettingsBackupManager.parse(overflowQuietEnd).isFailure)

        val legacyArchiveIgnored =
            """{"version":1,"retention":{"enabled":true,"archiveMaxAgeDays":0}}"""
        assertTrue(
            SettingsBackupManager
                .parse(legacyArchiveIgnored)
                .getOrThrow()
                .retention.enabled,
        )
    }
}
