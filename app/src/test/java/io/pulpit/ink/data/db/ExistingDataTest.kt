package io.pulpit.ink.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.pulpit.ink.data.api.WhisperOptions
import io.pulpit.ink.data.repository.SermonRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 1.8.5까지 쓰던 사람의 설교와 설정이 그대로 열리는지 본다. 표는 1.8.5가 만들던 문장 그대로 만든다. */
@RunWith(RobolectricTestRunner::class)
class ExistingDataTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun sermonsWrittenBy185Open() = runBlocking {
        val file = context.getDatabasePath("pulpit_ink.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `sermon_jobs` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `audioPath` TEXT NOT NULL, `durationSec` REAL NOT NULL, `status` TEXT NOT NULL, `errorMessage` TEXT, `createdAt` INTEGER NOT NULL, `outline` TEXT, `summary` TEXT, `keywords` TEXT, `bibleRefs` TEXT, `properNouns` TEXT, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS `sermon_segments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `jobId` TEXT NOT NULL, `startSec` REAL NOT NULL, `endSec` REAL NOT NULL, `text` TEXT NOT NULL, `speaker` TEXT, FOREIGN KEY(`jobId`) REFERENCES `sermon_jobs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sermon_segments_jobId` ON `sermon_segments` (`jobId`)")
            db.execSQL("INSERT INTO sermon_jobs VALUES('old','참된 안식','/data/user/0/io.pulpit.ink/files/recordings/Sermon_Rec_1.m4a',1820.0,'Done',NULL,1790000000000,'# 참된 안식','요약','안식','마태복음 11:28','')")
            db.execSQL("INSERT INTO sermon_segments(jobId,startSec,endSec,text,speaker) VALUES('old',0.0,4.0,'수고하고 무거운 짐 진 자들아','설교자'),('old',4.0,9.0,'100% 고친 문장','설교자')")
            db.version = 1
        }
        // 앱과 같은 이름·같은 설정으로 연다.
        val database = Room.databaseBuilder(context, AppDatabase::class.java, "pulpit_ink.db").allowMainThreadQueries().build()
        val dao = database.sermonDao()
        val job = dao.getJobById("old")!!
        assertEquals("참된 안식", job.title); assertEquals("마태복음 11:28", job.bibleRefs); assertEquals(1820.0, job.durationSec, 0.0)
        assertEquals(listOf("수고하고 무거운 짐 진 자들아", "100% 고친 문장"), dao.getSegmentsByJobId("old").map { it.text })
        // 본문 찾기는 %를 글자 그대로 찾는다.
        val repository = SermonRepository(dao)
        assertEquals("100% 고친 문장", repository.jobsMentioning("100%")["old"])
        assertEquals(emptyMap<String, String>(), repository.jobsMentioning("짐%문장"))
        database.close()
    }

    @Test
    fun settingsKeepTheirNames() {
        val prefs = context.getSharedPreferences("whisper_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("transcription_language", "en").commit()
        assertEquals("whisper_prefs", WhisperOptions.PREFS)
        assertEquals("en", WhisperOptions.languageSetting(context))
    }
}
