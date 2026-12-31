package io.pulpit.ink.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.pulpit.ink.R
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.data.voice.VoiceInkMaker
import io.pulpit.ink.ink.InkMode
import io.pulpit.ink.ink.LocalInk
import io.pulpit.ink.ui.audio.AudioRecordingService.Trouble
import io.pulpit.ink.ui.look.Ask
import io.pulpit.ink.ui.look.HoldSeal
import io.pulpit.ink.ui.look.Mark
import io.pulpit.ink.ui.look.Paint
import io.pulpit.ink.ui.look.Say
import io.pulpit.ink.ui.look.Sign
import io.pulpit.ink.ui.look.Stroke
import io.pulpit.ink.ui.look.Type
import io.pulpit.ink.ui.look.Word
import io.pulpit.ink.ui.look.Write
import io.pulpit.ink.ui.look.glassDrop
import io.pulpit.ink.ui.look.press
import kotlinx.coroutines.delay

/** 붓줄 한 줄에 담는 칸(20초). */
private const val LINE = 400
private const val SETTLE = 16

/** 녹음하는 동안 화면이 알아야 하는 것. [voice]가 null이면 아직 시작 전이다. */
class RecordingState(val on: Boolean, val seconds: Double, val voice: VoiceInkMaker?, val trouble: Trouble?, val title: String, val heard: String?)

/**
 * 목소리가 물에 떨어져 잉크로 번지고, 붓끝이 그 잉크를 모아 한 줄씩 받아 쓴다.
 * 한 시간 넘게 켜 두므로 20초쯤 만지지 않으면 글자와 화면이 함께 어두워지고, 건드리면 돌아온다.
 */
@Composable
fun RecordingScreen(state: RecordingState, haptics: Boolean, onStart: (title: String, topic: String) -> Unit, onFinish: (title: String) -> Unit, onDiscard: () -> Unit, onBack: () -> Unit, onTitle: (String) -> Unit = {}) {
    var title by rememberSaveable(state.on) { mutableStateOf(state.title) }
    var topic by rememberSaveable { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var touched by remember { mutableLongStateOf(0L) }
    var resting by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scene = LocalInk.current

    LaunchedEffect(state.on, touched) { resting = false; if (state.on) { delay(20_000); resting = true } }
    if (state.on) KeepScreen(dark = resting)
    LaunchedEffect(state.on, state.voice, state.trouble, resting) {
        scene.maker = state.voice
        scene.mode = if (state.on) InkMode.VOICE else InkMode.DRIP
        scene.veil = if (state.trouble != null) 0.6f else if (state.on) 0f else 0.3f; scene.dim = if (resting) 0.62f else 1f; scene.fps = if (resting) 15 else if (state.on) 28 else 30
    }
    DisposableEffect(Unit) { onDispose { scene.penX = -1f; scene.dim = 1f; scene.maker = null } }
    // 녹음 중에 뒤로 가도 녹음은 이어진다. 서재 아래의 방울로 다시 들어온다.
    BackHandler { focus.clearFocus(); onBack() }

    val calm by animateFloatAsState(if (resting) 0.34f else 1f, tween(if (resting) 2400 else 240), label = "calm")

    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitPointerEvent(PointerEventPass.Initial); touched++ } }) {
        val low = maxHeight < 480.dp; val narrow = maxWidth < 400.dp
        val lineAt = if (low) 0.60f else 0.68f
        // 지난 줄은 시계 위에 남은 자리만큼만 남긴다.
        val room = ((maxHeight * (1 - lineAt) - 142.dp) / 39.dp).toInt().coerceIn(0, 4)
        if (state.on) Lines(state, lineAt, room, resting, Modifier.fillMaxSize())

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).alpha(calm), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Mark(Sign.BACK, stringResource(R.string.back), onClick = onBack)
                Spacer(Modifier.weight(1f))
                if (state.on) Word(stringResource(R.string.recording_discard), color = Paint.soft) { asking = true }
            }
            if (state.on) {
                Write(title, stringResource(R.string.recording_title_hint), Modifier.padding(horizontal = 40.dp).widthIn(max = 520.dp).fillMaxWidth(), Type.row, TextAlign.Center, onAction = { focus.clearFocus() }) { title = it; onTitle(it) }
                AnimatedVisibility(state.trouble != null, enter = fadeIn(), exit = fadeOut()) {
                    Say(stringResource(if (state.trouble == Trouble.MIC_LOST) R.string.recording_mic_lost else R.string.recording_mic_taken), Modifier.padding(horizontal = 34.dp, vertical = 12.dp).widthIn(max = 420.dp), Type.text, Paint.ivory, TextAlign.Center)
                }
            } else {
                Spacer(Modifier.weight(if (low) 0.1f else 0.72f))
                Write(title, stringResource(R.string.recording_title_hint), Modifier.padding(horizontal = 34.dp).widthIn(max = 560.dp).fillMaxWidth(), Type.display, TextAlign.Center, action = ImeAction.Next) { title = it }
                Spacer(Modifier.height(10.dp))
                Write(topic, stringResource(R.string.recording_topic_hint), Modifier.padding(horizontal = 44.dp).widthIn(max = 480.dp).fillMaxWidth(), Type.text.copy(color = Paint.soft), TextAlign.Center, onAction = { focus.clearFocus() }) { topic = it }
            }
            Spacer(Modifier.weight(1f))
        }

        if (state.on && state.heard != null) {
            Say(state.heard, Modifier.align(Alignment.TopCenter).offset(y = maxHeight * (lineAt - 0.19f)).padding(horizontal = 34.dp).widthIn(max = 520.dp).alpha(calm * 0.86f), Type.text, align = TextAlign.Center, lines = 2)
        }

        if (state.on) {
            Row(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 28.dp, end = 18.dp, bottom = if (low) 4.dp else 18.dp).widthIn(max = 720.dp).fillMaxWidth().alpha(calm), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val spoken = spokenTime(state.seconds)
                Say(clock(state.seconds), Modifier.clearAndSetSemantics { contentDescription = spoken }, Type.clock)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Say(stringResource(R.string.recording_hold), style = Type.small, align = TextAlign.End, modifier = Modifier.padding(start = 10.dp).widthIn(max = if (narrow) 76.dp else 110.dp))
                    HoldSeal(stringResource(R.string.recording_finish), haptics = haptics) { onFinish(title) }
                }
            }
        } else {
            val swell by rememberInfiniteTransition(label = "drop").animateFloat(0.96f, 1.05f, infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Reverse), label = "swell")
            Column(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = if (low) 4.dp else 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val label = stringResource(R.string.recording_start)
                Canvas(Modifier.press { focus.clearFocus(); onStart(title, topic) }.semantics { contentDescription = label }.padding(14.dp).size(if (low) 48.dp else 74.dp, if (low) 66.dp else 102.dp)) { glassDrop(Paint.red, swell) }
                Say(label, Modifier.clearAndSetSemantics {}, Type.small)
            }
        }
    }

    if (asking) Ask(
        stringResource(R.string.recording_discard_ask), stringResource(R.string.recording_discard_body, clock(state.seconds)),
        yes = stringResource(R.string.recording_discard), no = stringResource(R.string.recording_keep), danger = true, onNo = { asking = false },
    ) { asking = false; onDiscard() }
}

/** 지금 쓰는 줄과, 다 쓰고 물속으로 가라앉는 줄들. */
@Composable
private fun Lines(state: RecordingState, lineAt: Float, keep: Int, resting: Boolean, modifier: Modifier) {
    val scene = LocalInk.current
    var beat by remember { mutableIntStateOf(0) }
    val voice = state.voice
    LaunchedEffect(voice, resting) { while (voice != null) { delay(if (resting) 100 else 45); beat++ } }
    BoxWithConstraints(modifier) {
        val done = remember(voice, maxWidth, maxHeight) { HashMap<Int, Stroke>() }
        Canvas(Modifier.fillMaxSize()) {
            beat
            val side = maxOf(size.width * 0.07f, (size.width - 900.dp.toPx()) / 2)
            val base = size.height * lineAt
            val tall = 58.dp.toPx(); val gap = 39.dp.toPx(); val thick = 13.dp.toPx()
            val box = Rect(side, -tall / 2, size.width - side, tall / 2)
            val ink = voice?.snapshot() ?: VoiceInk(ByteArray(0))
            val row = ink.size / LINE; val into = ink.size % LINE
            // 새 줄로 넘어가면 앞줄들이 0.8초에 걸쳐 한 칸씩 가라앉는다.
            val moved = if (row == 0) 1f else (into / SETTLE.toFloat()).coerceAtMost(1f).let { it * it * (3 - 2 * it) }
            for (k in 1..minOf(keep, row)) {
                val at = row - k
                val line = done.getOrPut(at) { Stroke(ink, at * LINE, LINE, box, thick) }
                val deep = k - 1 + moved
                translate(top = base + gap * deep) { line.draw(this, FADES[minOf(k - 1, FADES.lastIndex)].let { a -> a + (FADES[minOf(k, FADES.lastIndex)] - a) * moved }) }
            }
            done.keys.removeAll { it < row - keep - 1 }
            val now = Stroke(ink, row * LINE, LINE, box, thick)
            translate(top = base) { now.draw(this); tip(now.tip) }
            scene.penX = now.tip.x / size.width; scene.penY = (base + now.tip.y) / size.height
        }
    }
}

private val FADES = floatArrayOf(1f, 0.44f, 0.27f, 0.15f, 0.07f)

/** 붓끝에 맺힌 금빛. */
internal fun DrawScope.tip(at: Offset, strength: Float = 1f) {
    val r = 26.dp.toPx()
    drawCircle(Brush.radialGradient(listOf(Paint.gold.copy(alpha = 0.40f * strength), Color.Transparent), at, r), r, at)
    drawCircle(Color(0xFFFFE9BF).copy(alpha = strength), 2.6.dp.toPx(), at)
}

/** 화면을 켜 두고, 아무도 만지지 않는 동안에는 예배당에서 눈부시지 않게 밝기를 낮춘다. */
@Composable
private fun KeepScreen(dark: Boolean) {
    val window = (LocalContext.current as? android.app.Activity)?.window ?: return
    DisposableEffect(window) {
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    DisposableEffect(window, dark) {
        fun light(value: Float) { window.attributes = window.attributes.apply { screenBrightness = value } }
        if (dark) {
            val now = android.provider.Settings.System.getInt(window.context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 255) / 255f
            if (now > DARK) light(DARK)
        }
        onDispose { light(android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
}

private const val DARK = 0.09f

fun clock(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60)
}

@Composable
fun spokenTime(seconds: Double): String {
    val s = seconds.toInt().coerceAtLeast(0)
    return if (s >= 3600) stringResource(R.string.time_hours, s / 3600, s / 60 % 60) else if (s >= 60) stringResource(R.string.time_minutes, s / 60) else stringResource(R.string.time_seconds, s)
}
