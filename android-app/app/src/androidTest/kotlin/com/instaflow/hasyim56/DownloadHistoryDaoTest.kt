package com.instaflow.hasyim56

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.instaflow.hasyim56.core.database.DownloadHistoryDao
import com.instaflow.hasyim56.core.database.DownloadHistoryEntity
import com.instaflow.hasyim56.core.database.InstaFlowDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadHistoryDaoTest {

    private lateinit var db: InstaFlowDatabase
    private lateinit var dao: DownloadHistoryDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, InstaFlowDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.downloadHistoryDao()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun upsertAndUpdateProgressPersistsInRoom() = runBlocking {
        val entity = DownloadHistoryEntity(
            id = "job_100",
            postId = "Reel100",
            normalizedUrl = "https://www.instagram.com/reel/Reel100/",
            mediaType = "REEL",
            formatId = "hd_1080p",
            formatLabel = "1080p Full HD",
            container = "mp4",
            authorHandle = "@creator",
            caption = "Caption",
            status = "QUEUED",
            progress = 0,
            bytesDownloaded = 0L,
            totalBytes = 1000L,
            attempt = 1,
            localUri = null,
            fileName = "instaflow_Reel100.mp4",
            errorCode = null,
            errorMessage = null,
            createdAtEpochMs = 100L,
            updatedAtEpochMs = 100L
        )
        dao.upsert(entity)
        dao.markCompleted("job_100", "COMPLETED", "content://media/external/video/media/42", "instaflow_Reel100.mp4", 200L)

        val rows = dao.observeAll().first()
        assertEquals(1, rows.size)
        assertEquals("COMPLETED", rows[0].status)
        assertEquals(100, rows[0].progress)
    }
}
