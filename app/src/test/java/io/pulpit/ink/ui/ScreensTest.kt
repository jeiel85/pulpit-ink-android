package io.pulpit.ink.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.captureRoboImage
import io.pulpit.ink.Samples
import io.pulpit.ink.data.api.TimedText
import io.pulpit.ink.data.repository.Writing
import io.pulpit.ink.ink.InkScene
import io.pulpit.ink.ink.InkWater
import io.pulpit.ink.ink.LocalInk
import io.pulpit.ink.ink.LocalStillWater
import io.pulpit.ink.ui.audio.AudioRecordingService.Trouble
import io.pulpit.ink.ui.audio.SermonPlayer
import io.pulpit.ink.ui.look.Depths
import io.pulpit.ink.ui.screens.RecordingScreen
import io.pulpit.ink.ui.screens.RecordingState
import io.pulpit.ink.ui.screens.RenameSheet
import io.pulpit.ink.ui.screens.SermonDeeds
import io.pulpit.ink.ui.screens.SermonScreen
import io.pulpit.ink.ui.screens.SermonState
import io.pulpit.ink.ui.screens.SettingsDeeds
import io.pulpit.ink.ui.screens.SettingsScreen
import io.pulpit.ink.ui.screens.SettingsState
import io.pulpit.ink.ui.screens.ShelfScreen
import io.pulpit.ink.ui.screens.ShelfState
import io.pulpit.ink.ui.screens.WelcomeScreen
import io.pulpit.ink.ui.viewmodel.SermonViewModel.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 화면마다 한 장씩 찍고(`build/shots`), 되돌릴 수 없는 일이 스치는 손길로 일어나지 않는지 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ko-w390dp-h844dp-420dpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private fun show(name: String?, veil: Float = 0f, content: @Composable () -> Unit) {
        val scene = InkScene()
        rule.setContent {
            CompositionLocalProvider(LocalInk provides scene, LocalStillWater provides true) { Depths { InkWater(scene, veil); content() } }
        }
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(1500); rule.waitForIdle()
        if (name != null) rule.onRoot().captureRoboImage("build/shots/$name.png")
    }

    private val voice = Samples.voice(71)
    private fun recording(trouble: Trouble? = null, heard: String? = null) = RecordingState(true, 1294.0, voice, trouble, "먼저 달려온 아버지", heard)

    @Test
    fun recordingNeedsAHoldToFinish() {
        var finished = 0
        show("recording") { RecordingScreen(recording(), true, { _, _ -> }, { finished++ }, {}, {}) }
        val seal = rule.onNodeWithContentDescription("녹음 마치기")
        seal.performTouchInput { down(center); advanceEventTime(120); up() }
        rule.waitForIdle()
        assertEquals("스친 것만으로 끝나면 안 된다", 0, finished)
        seal.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, finished)
    }

    @Test
    fun discardingAsksFirst() {
        var gone = false
        show(null) { RecordingScreen(recording(), true, { _, _ -> }, {}, { gone = true }, {}) }
        rule.onNodeWithText("버리기").performClick()
        rule.onNodeWithText("이 녹음을 버릴까요?").assertIsDisplayed()
        assertFalse(gone)
        rule.onNodeWithText("계속 녹음하기").performClick()
        assertFalse(gone)
    }

    @Test
    fun microphoneTroubleIsTold() {
        show("recording-trouble") { RecordingScreen(recording(Trouble.SILENCED), true, { _, _ -> }, {}, {}, {}) }
        rule.onNode(hasText("마이크를 쓰고 있어서", substring = true)).assertIsDisplayed()
    }

    @Test
    fun startsWithTheTypedTitle() {
        var started: Pair<String, String>? = null
        show("recording-ready") { RecordingScreen(RecordingState(false, 0.0, null, null, "", null), true, { a, b -> started = a to b }, {}, {}, {}) }
        rule.onNode(hasSetTextAction() and hasContentDescription("설교 제목")).performTextInput("광야에 난 길")
        rule.onNodeWithContentDescription("녹음 시작").performClick()
        assertEquals("광야에 난 길" to "", started)
    }

    @Test
    fun shelf() {
        val strokes = Samples.shelf.associate { it.id to Samples.ink(90, it.id.hashCode()).shrink(260) }
        var opened = ""
        show("shelf", 0.5f) {
            ShelfScreen(ShelfState(Samples.shelf.map { Entry(it) }, "", mapOf("b" to Writing(Writing.Stage.WRITING, 43)), setOf("b"), null, false), { strokes[it] }, {}, { opened = it }, {}, {}, {}, { _, _ -> }, {})
        }
        rule.onNodeWithText("글로 옮기는 중 43%").assertIsDisplayed()
        rule.onNodeWithText("먼저 달려온 아버지").performClick()
        assertEquals("a", opened)
    }

    @Test
    fun runningRecordingCannotBeDeletedFromTheShelf() {
        val now = Samples.job.copy(id = "now", title = "지금 하는 설교", status = "Recording")
        var opened = ""
        show(null) { ShelfScreen(ShelfState(listOf(Entry(now)), "", emptyMap(), emptySet(), 12.0, false, "now"), { null }, {}, { opened = it }, {}, {}, {}, { _, _ -> }, { throw AssertionError("deleted") }) }
        rule.onNodeWithText("0:12", substring = true, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("지금 하는 설교").performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
        assertEquals("길게 눌러도 지우는 판 대신 녹음 화면으로 간다", "now", opened)
        rule.onNodeWithText("지우기").assertDoesNotExist()
    }

    @Test
    fun sheetTakesFocusAndKeepsItsButtonsOnScreen() {
        var saved = ""; var closed = false
        show("rename") { ShelfScreen(ShelfState(listOf(Entry(Samples.job)), "", emptyMap(), emptySet(), null, false), { null }, {}, {}, {}, {}, {}, { _, _ -> }, {}); RenameSheet(Samples.job.title, { closed = true }) { saved = it } }
        rule.onNode(hasSetTextAction()).assertIsFocused()
        rule.onNodeWithText("저장").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("2부")
        rule.onNodeWithText("저장").performClick()
        assertEquals("커서는 글 끝에서 시작한다", Samples.job.title + "2부", saved)
        assertTrue(closed)
    }

    @Test
    fun titleTypedWhileRecordingIsKeptAtOnce() {
        var kept = ""
        show(null) { RecordingScreen(RecordingState(true, 5.0, voice, null, "", null), true, { _, _ -> }, {}, {}, {}, { kept = it }) }
        rule.onNode(hasSetTextAction() and hasContentDescription("설교 제목")).performTextInput("광야에 난 길")
        assertEquals("광야에 난 길", kept)
    }

    @Test
    fun searchShowsWhereItWasFound() {
        val hit = Samples.segments("a")[7].text
        show("shelf-search", 0.5f) {
            ShelfScreen(ShelfState(listOf(Entry(Samples.job, hit)), "거리가", emptyMap(), emptySet(), null, false), { Samples.ink(60).shrink(260) }, {}, {}, {}, {}, {}, { _, _ -> }, {})
        }
        rule.onNode(hasText("거리가 먼데", substring = true)).assertIsDisplayed()
    }

    @Test
    fun emptyShelf() {
        show("shelf-empty", 0.5f) { ShelfScreen(ShelfState(emptyList(), "", emptyMap(), emptySet(), null, false), { null }, {}, {}, {}, {}, {}, { _, _ -> }, {}) }
        rule.onNodeWithText("아직 설교가 없어요").assertIsDisplayed()
    }

    private fun sermon(playing: Boolean = false, writing: Writing? = null, text: Boolean = true) = SermonState(
        if (writing != null) Samples.job.copy(status = "Transcribing") else Samples.job, if (text && writing == null) Samples.segments("a") else emptyList(), if (writing != null) Samples.whole else Samples.ink(78), writing, false,
        SermonPlayer.State("/data/a.m4a", playing, if (playing) 43_000 else 0, 78_000), true,
    )

    @Test
    fun readingAndChoosingASentence() {
        val asked = ArrayList<Int>()
        show("reading", 0.8f) { SermonScreen(sermon(), object : SermonDeeds { override fun playFrom(ms: Int) { asked += ms } }) }
        rule.onNode(hasText("작은아들은", substring = true)).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("여기부터 듣기").performClick()
        assertEquals(listOf(0), asked)
    }

    @Test fun listening() = show("listening", 0.62f) { SermonScreen(sermon(playing = true), object : SermonDeeds {}) }

    @Test
    fun outlineHidesMarkdown() {
        show(null, 0.8f) { SermonScreen(sermon(), object : SermonDeeds {}) }
        rule.onNodeWithText("개요").performClick()
        rule.waitForIdle(); rule.mainClock.advanceTimeBy(500)
        rule.onRoot().captureRoboImage("build/shots/outline.png")
        rule.onNodeWithText("설교 도입").assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("**", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun wordsRiseWhileTranscribing() {
        val lines = Samples.segments("a").take(6).map { TimedText(it.startSec, it.endSec, it.text) }
        show("writing") { SermonScreen(sermon(writing = Writing(Writing.Stage.WRITING, 46, 1167.0, lines)), object : SermonDeeds {}) }
        rule.onNodeWithText(lines.last().text).assertIsDisplayed()
        rule.onNodeWithText("46%").assertIsDisplayed()
    }

    @Test
    fun recordingWithoutTextOffersToTranscribe() {
        var asked = false
        show("silent", 0.35f) { SermonScreen(sermon(text = false).let { SermonState(it.job!!.copy(status = "Pending", errorMessage = "녹음이 도중에 끊겼어요. 끊기기 전까지는 모두 저장했어요."), emptyList(), it.ink, null, false, it.player, true) }, object : SermonDeeds { override fun transcribe() { asked = true } }) }
        rule.onNodeWithText("글로 옮기기").performClick()
        assertTrue(asked)
    }

    @Test
    fun settings() {
        show("settings", 0.7f) { SettingsScreen(SettingsState(setOf("base"), mapOf("small" to 38), "base", "device", "sermon", false, true, "2.0.0"), object : SettingsDeeds {}) }
        rule.onNodeWithText("기본 모델").assertIsDisplayed()
    }

    @Test fun welcome() = show("welcome") { WelcomeScreen(false, null, {}, {}, {}) }

    @Test @Config(qualifiers = "ko-w800dp-h1280dp-xhdpi") fun recordingOnTablet() = show("tablet-recording") { RecordingScreen(recording(heard = "아직도 거리가 먼데 아버지가 그를 보고 달려갑니다."), true, { _, _ -> }, {}, {}, {}) }
    @Test @Config(qualifiers = "ko-w800dp-h1280dp-xhdpi") fun readingOnTablet() = show("tablet-reading", 0.8f) { SermonScreen(sermon(), object : SermonDeeds {}) }
    @Test @Config(qualifiers = "ko-w844dp-h390dp-land-420dpi") fun recordingSideways() = show("sideways-recording") { RecordingScreen(recording(), true, { _, _ -> }, {}, {}, {}) }
    @Test @Config(qualifiers = "en-w360dp-h640dp-xhdpi", fontScale = 1.3f) fun recordingWithLargeTextInEnglish() = show("large-recording") { RecordingScreen(recording(Trouble.SILENCED), true, { _, _ -> }, {}, {}, {}) }
    @Test @Config(qualifiers = "en-w360dp-h640dp-xhdpi", fontScale = 1.3f) fun welcomeWithLargeTextInEnglish() = show("large-welcome") { WelcomeScreen(false, 38, {}, {}, {}) }
}
