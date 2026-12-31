package io.pulpit.ink.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.pulpit.ink.R
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.model.SermonSegment
import io.pulpit.ink.data.repository.Writing
import io.pulpit.ink.data.text.Paragraphs
import io.pulpit.ink.data.text.SermonShareText
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.ink.InkMode
import io.pulpit.ink.ink.LocalInk
import io.pulpit.ink.ui.audio.SermonPlayer
import io.pulpit.ink.ui.look.Ask
import io.pulpit.ink.ui.look.Mark
import io.pulpit.ink.ui.look.Paint
import io.pulpit.ink.ui.look.Say
import io.pulpit.ink.ui.look.Sheet
import io.pulpit.ink.ui.look.Sign
import io.pulpit.ink.ui.look.Stroke
import io.pulpit.ink.ui.look.Type
import io.pulpit.ink.ui.look.Word
import io.pulpit.ink.ui.look.Write
import io.pulpit.ink.ui.look.press
import io.pulpit.ink.ui.look.sink
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SermonState(
    val job: SermonJob?, val segments: List<SermonSegment>, val ink: VoiceInk?, val writing: Writing?, val waiting: Boolean, val player: SermonPlayer.State, val hasModel: Boolean,
)

/** 설교 하나에 시킬 수 있는 일. */
interface SermonDeeds {
    fun back() {}
    fun toggle() {}
    fun playFrom(ms: Int) {}
    fun seek(ms: Int) {}
    fun edit(segmentId: Int, text: String) {}
    fun rename(title: String) {}
    fun delete() {}
    fun transcribe() {}
    fun stopTranscribing() {}
    fun tidy() {}
    fun rebuildOutline() {}
    fun models() {}
}

@Composable
fun SermonScreen(state: SermonState, deeds: SermonDeeds) {
    val job = state.job ?: return
    val busy = state.writing != null || state.waiting || job.status == "Transcribing" || job.status == "Recording"
    Crossfade(if (busy) 0 else if (state.segments.isEmpty()) 1 else 2, label = "sermon") { stage ->
        when (stage) {
            0 -> WritingPage(state, job, deeds)
            1 -> SilentPage(state, job, deeds)
            else -> ReadingPage(state, job, deeds)
        }
    }
}

/* ================= 말이 글이 되는 화면 ================= */

/** 붓끝이 붓줄을 따라 나아가고, 지나간 자리의 소리가 위에서 글로 떠오른다. */
@Composable
private fun WritingPage(state: SermonState, job: SermonJob, deeds: SermonDeeds) {
    val scene = LocalInk.current
    val writing = state.writing
    val all = writing?.lines.orEmpty()
    // 엔진은 30초치를 한꺼번에 넘긴다. 화면에서는 한 문장씩 차례로 떠오르게 한다.
    var seen by remember { mutableDoubleStateOf(all.lastOrNull()?.startSec ?: -1.0) }
    val lines = all.filter { it.startSec <= seen }
    LaunchedEffect(Unit) { scene.mode = InkMode.WRITE; scene.veil = 0.12f; scene.dim = 1f; scene.fps = 24 }
    LaunchedEffect(all.lastOrNull()?.startSec) {
        while (true) { val next = all.firstOrNull { it.startSec > seen } ?: break; seen = next.startSec; scene.drop(); delay(750) }
    }
    DisposableEffect(Unit) { onDispose { scene.penX = -1f } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val lineAt = 0.70f
        val side = maxOf(28.dp, (maxWidth - 760.dp) / 2)
        val ink = remember(state.ink, writing?.ink, job.durationSec) { (writing?.ink ?: state.ink)?.let { it to it.shrink((420 * (if (job.durationSec > 0) it.seconds / job.durationSec else 1.0).coerceIn(0.03, 1.0)).toInt()) } }
        val part = ((writing?.percent ?: 0) / 100f).coerceIn(0f, 1f)
        val shown by animateFloatAsState(part, tween(900), label = "part")
        Canvas(Modifier.fillMaxSize()) {
            val x0 = side.toPx(); val wide = size.width - x0 * 2; val y = size.height * lineAt
            // 소리를 읽는 중이면 읽은 데까지만 붓줄이 있다.
            val reach = if (ink == null || job.durationSec <= 0) 1f else (ink.first.seconds / job.durationSec).toFloat().coerceIn(0.02f, 1f)
            val box = Rect(x0, y - 30.dp.toPx(), x0 + wide * reach, y + 30.dp.toPx())
            val stroke = ink?.let { Stroke(it.second, 0, it.second.size, box, 14.dp.toPx(), 1.2f) }
            drawLine(Paint.ivory.copy(alpha = 0.10f), Offset(x0, y), Offset(x0 + wide, y), 1.dp.toPx(), StrokeCap.Round)
            stroke?.draw(this, (shown / reach).coerceAtMost(1f), 0.20f, 0.92f)
            val at = Offset(x0 + wide * shown, y)
            tip(at)
            scene.penX = at.x / size.width; scene.penY = lineAt
        }
        Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Mark(Sign.BACK, stringResource(R.string.back), onClick = deeds::back)
                Say(job.title, Modifier.weight(1f).padding(end = 48.dp), Type.row, align = TextAlign.Center, lines = 1)
            }
        }
        // 방금 적힌 글은 붓끝 바로 위에서 또렷해지고, 앞 글은 위로 올라가며 옅어진다.
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(maxHeight * (lineAt - 0.055f)).sink(118.dp, 1.dp).padding(horizontal = side)) {
            // 자리가 모자라면 새 글이 아니라 맨 앞 글이 위로 밀려난다.
            Column(Modifier.fillMaxSize().wrapContentHeight(Alignment.Bottom, unbounded = true)) {
                val last = lines.takeLast(6)
                last.forEachIndexed { i, line -> key(line.startSec, line.text) { Rising(line.text, last.size - 1 - i) } }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = side).padding(bottom = 18.dp).fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Say(
                        stringResource(when {
                            job.status == "Recording" -> R.string.recording_saving
                            writing == null -> R.string.writing_queued
                            writing.stage == Writing.Stage.OPENING -> R.string.writing_opening
                            writing.stage == Writing.Stage.SORTING -> R.string.writing_sorting
                            else -> R.string.writing_writing
                        }), style = Type.text
                    )
                    Say(if (writing?.stage == Writing.Stage.WRITING && writing.percent > 0) "${clock(writing.second)} / ${clock(job.durationSec)}" else stringResource(R.string.writing_leave), style = Type.small)
                }
                Say(stringResource(R.string.percent, writing?.percent ?: 0), Modifier.padding(start = 12.dp), Type.clock.copy(fontSize = Type.title.fontSize * 1.5f))
            }
            Spacer(Modifier.height(4.dp))
            if (state.writing != null || state.waiting) Word(stringResource(R.string.stop), Modifier.offset(x = (-10).dp), Paint.soft, onClick = deeds::stopTranscribing)
        }
    }
}

@Composable
private fun Rising(text: String, age: Int) {
    val here = remember { Animatable(0f) }
    LaunchedEffect(Unit) { here.animateTo(1f, tween(900)) }
    val fade by animateFloatAsState(when (age) { 0 -> 1f; 1 -> 0.72f; 2 -> 0.48f; 3 -> 0.30f; 4 -> 0.16f; else -> 0.07f }, tween(700), label = "age")
    // 번진 먹이 모여 글자가 된다.
    val spread = with(LocalDensity.current) { 14.dp.toPx() }
    Say(text, Modifier.fillMaxWidth().padding(bottom = 12.dp).graphicsLayer {
        val left = (1 - here.value) * spread
        alpha = here.value * fade; translationY = left
        if (left > 0.5f && Build.VERSION.SDK_INT >= 31) renderEffect = BlurEffect(left, left, TileMode.Decal)
    }, Type.point)
}

/* ================= 아직 글이 없는 설교 ================= */

@Composable
private fun SilentPage(state: SermonState, job: SermonJob, deeds: SermonDeeds) {
    val scene = LocalInk.current
    LaunchedEffect(state.player.playing, state.ink) { scene.track = state.ink; scene.mode = if (state.player.playing) InkMode.TRACK else InkMode.DRIP; scene.veil = 0.35f; scene.dim = 1f; scene.fps = 24; scene.penX = -1f }
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        TopMarks(deeds::back) { menu = true }
        Column(Modifier.align(Alignment.Center).padding(horizontal = 30.dp).widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Say(job.title, style = Type.display, align = TextAlign.Center, lines = 4)
            Spacer(Modifier.height(10.dp))
            Say("${day(job.createdAt)} · ${clock(job.durationSec)}", style = Type.small)
            Spacer(Modifier.height(26.dp))
            val note = job.errorMessage
            Say(note ?: stringResource(R.string.silent_body), style = Type.text, color = if (note != null) Paint.red else Paint.soft, align = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            if (state.hasModel) Word(stringResource(R.string.silent_start), strong = true, onClick = deeds::transcribe)
            else {
                if (note == null) Say(stringResource(R.string.silent_no_model), style = Type.small, align = TextAlign.Center)
                Word(stringResource(R.string.silent_get_model), strong = true, onClick = deeds::models)
            }
        }
        if (job.durationSec > 0) PlayerBar(state, job, deeds, Modifier.align(Alignment.BottomCenter))
    }
    if (menu) SermonMenu(state, job, deeds) { menu = false }
}

/* ================= 읽기 ================= */

private const val BODY = 0
private const val OUTLINE = 1

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingPage(state: SermonState, job: SermonJob, deeds: SermonDeeds) {
    val scene = LocalInk.current
    val player = state.player
    val position by rememberUpdatedState(player.positionMs / 1000.0)
    LaunchedEffect(player.playing, state.ink) {
        scene.track = state.ink; scene.trackSec = { position }
        scene.mode = if (player.playing) InkMode.TRACK else InkMode.DRIP
        scene.dim = 1f; scene.fps = if (player.playing) 24 else 15; scene.penX = -1f
    }
    var tab by rememberSaveable(job.id) { mutableStateOf(BODY) }
    // 개요에는 잔글씨가 많아 들을 때도 물을 깊이 가라앉힌다.
    LaunchedEffect(player.playing, tab) { scene.veil = if (player.playing && tab == BODY) 0.80f else 0.90f }
    var chosen by remember { mutableStateOf<SermonSegment?>(null) }
    var editing by remember { mutableStateOf<SermonSegment?>(null) }
    var menu by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val paragraphs = remember(state.segments) { Paragraphs.of(state.segments) }
    val refs = remember(job.bibleRefs) { job.bibleRefs.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() } }
    // 듣지 않을 때는 지금 문장을 짚지 않는다.
    val now by remember(state.segments) { derivedStateOf { state.segments.lastOrNull { it.startSec <= position + 0.05 }?.id } }
    val spoken = if (player.playing || player.positionMs > 0) now else null
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    FollowVoice(list, paragraphs, spoken, player.playing && tab == BODY)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxOf(28.dp, (maxWidth - 680.dp) / 2)
        LazyColumn(Modifier.fillMaxSize().sink(insets.calculateTopPadding() + 74.dp, insets.calculateBottomPadding() + if (chosen != null) 230.dp else 168.dp), list, contentPadding = PaddingValues(start = side, end = side, top = insets.calculateTopPadding() + 64.dp, bottom = insets.calculateBottomPadding() + 170.dp)) {
            item("head") {
                Column {
                    Say(job.title, style = Type.display)
                    Spacer(Modifier.height(10.dp))
                    Say("${day(job.createdAt)} · ${clock(job.durationSec)}", style = Type.small)
                    if (refs.isNotEmpty()) FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(18.dp)) {
                        refs.forEach { ref -> Say(ref, Modifier.press {
                            tab = BODY
                            val at = paragraphs.indexOfFirst { p -> p.any { ref in it.text } }
                            if (at >= 0) scope.launch { list.animateScrollToItem(at + HEAD_ITEMS) }
                        }.heightIn(min = 40.dp).padding(vertical = 8.dp), Type.text, Paint.red) }
                    }
                    Row(Modifier.offset(x = (-10).dp).padding(top = 22.dp, bottom = 6.dp)) {
                        Tab(stringResource(R.string.tab_body), tab == BODY) { tab = BODY }
                        Tab(stringResource(R.string.tab_outline), tab == OUTLINE) { tab = OUTLINE }
                    }
                }
            }
            item("summary") {
                val summary = job.summary?.trim().orEmpty()
                if (tab == OUTLINE && summary.isNotEmpty()) Column(Modifier.padding(bottom = 26.dp)) {
                    Say(stringResource(R.string.summary), style = Type.small, color = Paint.gold)
                    Spacer(Modifier.height(6.dp))
                    Say(summary, style = Type.point)
                }
            }
            if (tab == BODY) itemsIndexed(paragraphs, { _, p -> p.first().id }) { i, p ->
                Paragraph(p, refs, spoken, chosen?.id, first = i == 0) { chosen = if (chosen?.id == it.id) null else it }
            } else item("outline") { Outline(job.outline, job.title, refs) }
        }
        TopMarks(deeds::back) { menu = true }
        Column(Modifier.align(Alignment.BottomCenter)) {
            val picked = chosen
            AnimatedVisibility(picked != null, Modifier.fillMaxWidth(), fadeIn(), fadeOut()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = side - 10.dp).padding(top = 34.dp), Arrangement.spacedBy(8.dp)) {
                    Word(stringResource(R.string.listen_here), strong = true) { picked?.let { deeds.playFrom((it.startSec * 1000).toInt()) }; chosen = null }
                    Word(stringResource(R.string.fix)) { editing = picked; chosen = null }
                }
            }
            PlayerBar(state, job, deeds, Modifier)
        }
    }

    editing?.let { s -> EditSheet(s, { editing = null }) { deeds.edit(s.id, it); editing = null } }
    if (menu) SermonMenu(state, job, deeds) { menu = false }
}

private const val HEAD_ITEMS = 2

/** 듣는 동안 지금 읽는 문단이 화면에 있도록 따라간다. 사용자가 손으로 넘기면 한동안 그대로 둔다. */
@Composable
private fun FollowVoice(list: LazyListState, paragraphs: List<List<SermonSegment>>, spoken: Int?, on: Boolean) {
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var free by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dragged) { if (dragged) free = Long.MAX_VALUE else if (free == Long.MAX_VALUE) free = System.currentTimeMillis() + 6000 }
    val at = remember(spoken, paragraphs) { if (spoken == null) -1 else paragraphs.indexOfFirst { p -> p.any { it.id == spoken } } }
    LaunchedEffect(at, on) {
        if (!on || at < 0) return@LaunchedEffect
        val wait = free - System.currentTimeMillis()
        if (free == Long.MAX_VALUE) return@LaunchedEffect
        if (wait > 0) delay(wait)
        list.animateScrollToItem(at + HEAD_ITEMS, -(list.layoutInfo.viewportSize.height * 0.28f).toInt())
    }
}

@Composable
private fun Tab(text: String, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.press(onClick = onClick).semantics { selected = on; role = Role.Tab }.padding(horizontal = 10.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Say(text, style = Type.text, color = if (on) Paint.ivory else Paint.faint)
        Canvas(Modifier.padding(top = 5.dp).size(26.dp, 4.dp)) {
            if (on) drawPath(Path().apply { moveTo(0f, size.height * 0.6f); quadraticTo(size.width * 0.4f, -size.height * 0.3f, size.width, size.height * 0.4f); quadraticTo(size.width * 0.5f, size.height * 1.3f, 0f, size.height * 0.6f); close() }, Paint.red)
        }
    }
}

/** 한 문단. 여백에 시각을 두고, 첫 문단은 채식 필사본처럼 주홍 첫 글자로 연다. */
@Composable
private fun Paragraph(parts: List<SermonSegment>, refs: List<String>, spoken: Int?, chosen: Int?, first: Boolean, onChoose: (SermonSegment) -> Unit) {
    val listen = stringResource(R.string.choose_sentence)
    val text = remember(parts, refs, spoken, chosen) {
        buildAnnotatedString {
            parts.forEachIndexed { i, s ->
                if (i > 0) append(" ")
                pushStringAnnotation(TAG, i.toString())
                val style = if (s.id == chosen) SpanStyle(background = Paint.gold.copy(alpha = 0.20f)) else if (s.id == spoken) SpanStyle(color = Paint.gold) else SpanStyle()
                withStyle(style) { rubric(s.text.trim(), refs) }
                pop()
            }
        }
    }
    fun pick(at: Int, shown: AnnotatedString) { shown.getStringAnnotations(TAG, at, at).firstOrNull()?.let { onChoose(parts[it.item.toInt()]) } }
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp).semantics(true) { onClick(listen) { onChoose(parts.first()); true } }) {
        Say(clock(parts.first().startSec), Modifier.padding(bottom = 3.dp).clearAndSetSemantics {}, Type.tiny)
        if (first && text.length > 60) Opening(text, ::pick) else Tappable(text) { pick(it, text) }
    }
}

private const val TAG = "s"

private fun AnnotatedString.Builder.rubric(text: String, refs: List<String>) {
    var at = 0
    while (at < text.length) {
        val next = refs.mapNotNull { r -> text.indexOf(r, at).takeIf { it >= 0 }?.let { it to r } }.minWithOrNull(compareBy({ it.first }, { -it.second.length })) ?: break
        append(text.substring(at, next.first))
        withStyle(SpanStyle(color = Paint.red)) { append(next.second) }
        at = next.first + next.second.length
    }
    append(text.substring(at))
}

@Composable
private fun Tappable(text: AnnotatedString, modifier: Modifier = Modifier, onTap: (Int) -> Unit) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tap by rememberUpdatedState(onTap)
    BasicText(text, modifier.pointerInput(Unit) { detectTapGestures { at -> layout?.let { tap(it.getOffsetForPosition(at)) } } }, if (text.any { it in '가'..'힣' }) Type.body.copy(textAlign = TextAlign.Justify) else Type.body, onTextLayout = { layout = it })
}

/** 두 줄 높이의 첫 글자를 세우고 나머지 글을 그 옆과 아래로 흘린다. */
@Composable
private fun Opening(text: AnnotatedString, pick: (Int, AnnotatedString) -> Unit) = BoxWithConstraints {
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val wide = constraints.maxWidth
    val big = Type.display.copy(fontSize = Type.body.fontSize * 3.1f, lineHeight = Type.body.lineHeight * 2, color = Paint.red)
    val cut = remember(text.text, wide) {
        val first = measure.measure(text.text.take(1), big)
        val cap = first.size.width + with(density) { 12.dp.roundToPx() }
        val rest = text.text.substring(1)
        val beside = measure.measure(rest, Type.body, constraints = Constraints(maxWidth = (wide - cap).coerceAtLeast(1)))
        val end = if (beside.lineCount <= 2) rest.length else beside.getLineEnd(1)
        // 첫 글자는 둘째 줄과 같은 줄에 선다.
        Triple(cap, 1 + end, beside.getLineBaseline(minOf(1, beside.lineCount - 1)) - first.getLineBaseline(0))
    }
    val (cap, end, drop) = cut
    Column {
        Row(Modifier.fillMaxWidth()) {
            Say(text.text.take(1), Modifier.size(with(density) { cap.toDp() }, with(density) { (Type.body.lineHeight * 2).toDp() }).graphicsLayer { translationY = drop }.clearAndSetSemantics {}, big)
            val beside = text.subSequence(1, end)
            Tappable(beside, Modifier.weight(1f)) { pick(it, beside) }
        }
        if (end < text.length) {
            val from = (end until text.length).firstOrNull { !text.text[it].isWhitespace() } ?: end
            val below = text.subSequence(from, text.length)
            Tappable(below) { pick(it, below) }
        }
    }
}

/** 개요는 마크다운으로 저장돼 있다. 기호는 걷어 내고 짜임만 보여 준다. */
@Composable
private fun Outline(markdown: String?, title: String, refs: List<String>) {
    if (markdown.isNullOrBlank()) { Say(stringResource(R.string.outline_empty), Modifier.padding(top = 10.dp), Type.text, Paint.soft); return }
    Column {
        markdown.lines().forEach { raw ->
            val line = raw.trim()
            val plain = line.trimStart('#', '>', '-', ' ').replace(Regex("\\*+"), "").replace(Regex("(?<=[가-힣]) \\([A-Za-z& ]+\\)"), "").trim()
            when {
                plain.isEmpty() || line.startsWith("# ") && plain == title -> {}
                line.startsWith("#") -> { Spacer(Modifier.height(18.dp)); Say(plain.replace(Regex("^\\d+\\.\\s*"), ""), style = Type.small, color = Paint.gold); Spacer(Modifier.height(4.dp)) }
                // 성경 구절은 위 머리글에 이미 있다.
                line.startsWith(">") -> {}
                raw.startsWith("  ") -> Say(plain.substringAfter(": "), Modifier.padding(start = 24.dp, bottom = 12.dp), Type.text, Paint.soft)
                line.startsWith("-") -> Row(Modifier.padding(vertical = 5.dp)) {
                    Canvas(Modifier.padding(top = 12.dp).size(7.dp)) { drawCircle(Paint.red) }
                    BasicText(buildAnnotatedString { rubric(plain.substringAfter(": "), refs) }, Modifier.padding(start = 16.dp), Type.point)
                }
                else -> Say(plain, Modifier.padding(vertical = 4.dp), Type.point)
            }
        }
    }
}

@Composable
private fun EditSheet(segment: SermonSegment, onClose: () -> Unit, onSave: (String) -> Unit) = Sheet(onClose) {
    var text by remember { mutableStateOf(segment.text) }
    val asked = remember { FocusRequester() }
    LaunchedEffect(Unit) { asked.requestFocus() }
    Say(clock(segment.startSec), style = Type.tiny)
    Spacer(Modifier.height(6.dp))
    Write(text, stringResource(R.string.fix), Modifier.fillMaxWidth().focusRequester(asked), Type.body, single = false) { text = it }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.End) {
        Word(stringResource(R.string.cancel), color = Paint.soft, onClick = onClose)
        Word(stringResource(R.string.save), strong = true, enabled = text.isNotBlank()) { onSave(text) }
    }
}

@Composable
private fun TopMarks(onBack: () -> Unit, onMenu: () -> Unit) = Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
    Mark(Sign.BACK, stringResource(R.string.back), onClick = onBack)
    Mark(Sign.MORE, stringResource(R.string.more), onClick = onMenu)
}

/* ================= 듣기 ================= */

/** 설교 전체의 붓줄을 짚어 가며 듣는다. */
@Composable
private fun PlayerBar(state: SermonState, job: SermonJob, deeds: SermonDeeds, modifier: Modifier) {
    val player = state.player
    val total = (if (player.durationMs > 0) player.durationMs else (job.durationSec * 1000).toInt()).coerceAtLeast(1)
    var held by remember { mutableStateOf<Float?>(null) }
    val part = held ?: (player.positionMs.toFloat() / total).coerceIn(0f, 1f)
    val ink = remember(state.ink) { state.ink?.shrink(260) }
    val label = stringResource(R.string.player_position)
    Row(modifier.navigationBarsPadding().widthIn(max = 760.dp).fillMaxWidth().padding(start = 14.dp, end = 26.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Mark(if (player.playing) Sign.PAUSE else Sign.PLAY, stringResource(if (player.playing) R.string.pause else R.string.play), color = Paint.gold, size = 24.dp, onClick = deeds::toggle)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            val last = remember { object { var key: Any? = null; var stroke: Stroke? = null } }
            Canvas(
                Modifier.fillMaxWidth().height(48.dp)
                    .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f); setProgress { deeds.seek((it * total).toInt()); true } }
                    .pointerInput(total) {
                        awaitEachGesture {
                            val down = awaitFirstDown(); held = (down.position.x / size.width).coerceIn(0f, 1f)
                            horizontalDrag(down.id) { held = (it.position.x / size.width).coerceIn(0f, 1f); it.consume() }
                            held?.let { deeds.seek((it * total).toInt()) }; held = null
                        }
                    }
            ) {
                // 붓줄의 모양은 크기나 소리가 바뀔 때만 다시 긋는다.
                val key = ink to size
                if (last.key != key) {
                    last.key = key
                    last.stroke = ink?.takeIf { it.size > 0 }?.let { Stroke(it, 0, it.size, Rect(0f, size.height * 0.16f, size.width, size.height * 0.84f), 11.dp.toPx(), 1.1f) }
                }
                val stroke = last.stroke
                if (stroke == null) drawLine(Paint.ivory.copy(alpha = 0.22f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(), StrokeCap.Round)
                else stroke.draw(this, part, 1f, 0.36f)
                tip(Offset(size.width * part, size.height / 2), 0.8f)
            }
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, Arrangement.SpaceBetween) { Say(clock(part * total / 1000.0), style = Type.tiny); Say(clock(total / 1000.0), style = Type.tiny) }
        }
    }
}

/* ================= 할 수 있는 일 ================= */

@Composable
private fun SermonMenu(state: SermonState, job: SermonJob, deeds: SermonDeeds, onClose: () -> Unit) {
    var step by remember { mutableStateOf("menu") }
    val context = LocalContext.current
    val hasText = state.segments.isNotEmpty()
    val whole = { state.segments.joinToString("\n\n") { it.text } }
    val heads = Triple(stringResource(R.string.summary), stringResource(R.string.tab_outline), stringResource(R.string.tab_body))
    val chooser = stringResource(R.string.share); val copied = stringResource(R.string.said_copied)
    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(job.title, text))
        // 안드로이드 13부터는 시스템이 복사했다고 보여 준다.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
        onClose()
    }
    when (step) {
        "menu" -> Sheet(onClose) {
            Say(job.title, style = Type.row, lines = 2)
            Spacer(Modifier.height(10.dp))
            val wide = Modifier.fillMaxWidth()
            if (hasText) {
                Word(stringResource(R.string.share), wide) {
                    val text = SermonShareText.build(job.title, job.summary, job.outline, state.segments.map { it.text }, heads.first, heads.second, heads.third)
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, job.title).putExtra(Intent.EXTRA_TEXT, text), chooser)); onClose()
                }
                Word(stringResource(R.string.copy_body), wide) { copy(Paragraphs.of(state.segments).joinToString("\n\n") { p -> p.joinToString(" ") { it.text } }) }
                if (!job.outline.isNullOrBlank()) Word(stringResource(R.string.copy_outline), wide) { copy(job.outline) }
                Spacer(Modifier.height(10.dp))
                Deed(R.string.tidy, R.string.tidy_body) { onClose(); deeds.tidy() }
                Deed(R.string.outline_again, R.string.outline_again_body) { onClose(); deeds.rebuildOutline() }
            }
            Deed(R.string.write_again, R.string.write_again_body) { if (hasText) step = "again" else { onClose(); if (state.hasModel) deeds.transcribe() else deeds.models() } }
            Spacer(Modifier.height(10.dp))
            Word(stringResource(R.string.rename), wide) { step = "rename" }
            Word(stringResource(R.string.delete), wide, Paint.red) { step = "delete" }
        }
        "again" -> Ask(stringResource(R.string.write_again_ask), stringResource(R.string.write_again_warn), stringResource(R.string.write_again), stringResource(R.string.cancel), true, onClose) { onClose(); if (state.hasModel) deeds.transcribe() else deeds.models() }
        "rename" -> RenameSheet(job.title, onClose, deeds::rename)
        else -> Ask(stringResource(R.string.delete_ask), stringResource(R.string.delete_body, job.title), stringResource(R.string.delete), stringResource(R.string.keep), true, onClose) { onClose(); deeds.delete() }
    }
}

@Composable
private fun Deed(name: Int, body: Int, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().press(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp)) {
    Say(stringResource(name), style = Type.text)
    Say(stringResource(body), style = Type.small)
}
