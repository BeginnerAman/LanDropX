package com.landropx.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResumeJournalTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `persists, reloads, updates, and removes resume offsets atomically`() {
        val file = tempFolder.newFile("journal.bin").apply { delete() }
        val key1 = ResumeKey("movie.mp4", 2_000_000L, PayloadCategory.VIDEO)
        val key2 = ResumeKey("app.apk", 500_000L, PayloadCategory.APK)

        val journal = ResumeJournal(file)
        journal.upsert(ResumeEntry(key1, isMediaStoreUri = false, targetLocation = "/tmp/.movie.mp4.1.part", receivedBytes = 650_000L))
        journal.upsert(ResumeEntry(key2, isMediaStoreUri = true, targetLocation = "content://media/external/downloads/12", receivedBytes = 128_000L))

        val reloaded = ResumeJournal(file)
        assertEquals(650_000L, reloaded.getEntry(key1)?.receivedBytes)
        assertEquals("content://media/external/downloads/12", reloaded.getEntry(key2)?.targetLocation)

        reloaded.remove(key1)
        assertNull(ResumeJournal(file).getEntry(key1))
        assertEquals(128_000L, ResumeJournal(file).getEntry(key2)?.receivedBytes)
    }
}
