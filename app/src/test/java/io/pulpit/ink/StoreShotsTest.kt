package io.pulpit.ink

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import io.pulpit.ink.data.api.TimedText
import io.pulpit.ink.data.repository.Writing
import io.pulpit.ink.ink.InkScene
import io.pulpit.ink.ink.LocalInk
import io.pulpit.ink.ink.LocalStillWater
import io.pulpit.ink.ui.audio.SermonPlayer
import io.pulpit.ink.ui.screens.RecordingScreen
import io.pulpit.ink.ui.screens.RecordingState
import io.pulpit.ink.ui.screens.SermonDeeds
import io.pulpit.ink.ui.screens.SermonScreen
import io.pulpit.ink.ui.screens.SermonState
import io.pulpit.ink.ui.screens.ShelfScreen
import io.pulpit.ink.ui.screens.ShelfState
import io.pulpit.ink.ui.viewmodel.SermonViewModel.Entry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 스토어 그림: `tools/store/shots.py`가 앱의 셰이더로 그린 물 위에 진짜 화면을 얹는다. 물 그림이 없으면 건너뛴다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ko-w360dp-h720dp-480dpi")
class StoreShotsTest {
    @get:Rule val rule = createComposeRule()

    private fun show(name: String, tap: String? = null, content: @Composable () -> Unit) {
        val water = File("build/store/$name.scene.png"); assumeTrue(water.exists())
        val image = BitmapFactory.decodeFile(water.path).asImageBitmap()
        rule.setContent {
            CompositionLocalProvider(LocalInk provides InkScene(), LocalStillWater provides true) {
                Box(Modifier.fillMaxSize()) { Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds); content() }
            }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        if (tap != null) { rule.onNodeWithText(tap).performClick(); rule.waitForIdle(); rule.mainClock.advanceTimeBy(600); rule.waitForIdle() }
        rule.onRoot().captureRoboImage("build/store/$name.png")
    }

    private fun sermon(playing: Boolean = false, writing: Writing? = null) = SermonState(
        if (writing != null) Samples.job.copy(status = "Transcribing") else Samples.job, if (writing == null) Samples.segments("a") else emptyList(), if (writing != null) Samples.whole else Samples.ink(78), writing, false,
        SermonPlayer.State("/data/a.m4a", playing, if (playing) 43_000 else 0, 78_000), true,
    )

    @Composable private fun Recording() = RecordingScreen(RecordingState(true, 1294.0, Samples.voice(71), null, "먼저 달려온 아버지", null), true, { _, _ -> }, {}, {}, {})
    @Composable private fun Writes() = SermonScreen(sermon(writing = Writing(Writing.Stage.WRITING, 46, 1167.0, Samples.segments("a").take(6).map { TimedText(it.startSec, it.endSec, it.text) })), object : SermonDeeds {})
    @Composable private fun Listen() = SermonScreen(sermon(playing = true), object : SermonDeeds {})
    @Composable private fun Shelf() {
        val strokes = Samples.shelf.associate { it.id to Samples.ink(90, it.id.hashCode()).shrink(260) }
        ShelfScreen(ShelfState(Samples.shelf.map { Entry(it) }, "", mapOf("b" to Writing(Writing.Stage.WRITING, 43)), setOf("b"), null, false), { strokes[it] }, {}, {}, {}, {}, {}, { _, _ -> }, {})
    }

    @Test fun recording() = show("1-recording") { Recording() }
    @Test fun writing() = show("2-writing") { Writes() }
    @Test fun listening() = show("3-listening") { Listen() }
    @Test fun shelf() = show("4-shelf") { Shelf() }
    @Test fun outline() = show("5-outline", tap = "개요") { SermonScreen(sermon(), object : SermonDeeds {}) }
    @Test fun ready() = show("6-ready") { RecordingScreen(RecordingState(false, 0.0, null, null, "", null), true, { _, _ -> }, {}, {}, {}) }

    @Test @Config(qualifiers = "ko-w800dp-h1280dp-xhdpi") fun tabletRecording() = show("tablet-1-recording") { Recording() }
    @Test @Config(qualifiers = "ko-w800dp-h1280dp-xhdpi") fun tabletListening() = show("tablet-2-listening") { Listen() }
    @Test @Config(qualifiers = "ko-w800dp-h1280dp-xhdpi") fun tabletShelf() = show("tablet-3-shelf") { Shelf() }
    @Test @Config(qualifiers = "ko-w800dp-h1280dp-xhdpi") fun tabletWriting() = show("tablet-4-writing") { Writes() }
}
