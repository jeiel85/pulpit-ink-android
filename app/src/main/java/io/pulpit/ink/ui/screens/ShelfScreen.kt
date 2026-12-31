package io.pulpit.ink.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.pulpit.ink.R
import io.pulpit.ink.data.model.SermonJob
import io.pulpit.ink.data.repository.Writing
import io.pulpit.ink.data.voice.VoiceInk
import io.pulpit.ink.ink.InkMode
import io.pulpit.ink.ink.LocalInk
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
import io.pulpit.ink.ui.look.glassDrop
import io.pulpit.ink.ui.look.press
import io.pulpit.ink.ui.look.sink
import io.pulpit.ink.ui.viewmodel.SermonViewModel.Entry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ShelfState(
    /** null이면 아직 읽는 중. */
    val items: List<Entry>?,
    val query: String,
    val writing: Map<String, Writing>,
    val pending: Set<String>,
    /** 지금 녹음 중이면 그 길이. */
    val recordingSec: Double?,
    val importing: Boolean,
    /** 지금 녹음하고 있는 설교. 서재에서는 지우거나 이름을 바꿀 수 없고, 누르면 녹음 화면으로 간다. */
    val recordingId: String? = null,
)

/** 설교마다 목소리로 그은 한 줄이 꽂혀 있는 서재. */
@Composable
fun ShelfScreen(
    state: ShelfState, strokeOf: suspend (String) -> VoiceInk?, onQuery: (String) -> Unit, onOpen: (String) -> Unit, onRecord: () -> Unit, onImport: () -> Unit, onSettings: () -> Unit,
    onRename: (String, String) -> Unit, onDelete: (String) -> Unit,
) {
    val scene = LocalInk.current
    LaunchedEffect(Unit) { scene.mode = InkMode.DRIP; scene.veil = 0.6f; scene.dim = 1f; scene.fps = 24; scene.penX = -1f }
    var searching by rememberSaveable { mutableStateOf(state.query.isNotEmpty()) }
    var held by remember { mutableStateOf<SermonJob?>(null) }
    val focus = LocalFocusManager.current
    val asked = remember { FocusRequester() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val items = state.items

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxOf(26.dp, (maxWidth - 720.dp) / 2)
        LazyColumn(Modifier.fillMaxSize().sink(insets.calculateTopPadding() + 14.dp, insets.calculateBottomPadding() + 200.dp), contentPadding = PaddingValues(top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + 168.dp)) {
            item("top") {
                Column(Modifier.padding(start = side, end = side - 12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Say(stringResource(R.string.app_name), Modifier.weight(1f), Type.title)
                        Mark(Sign.SEARCH, stringResource(R.string.shelf_search)) { searching = !searching; if (!searching) onQuery("") }
                        Mark(Sign.IMPORT, stringResource(R.string.shelf_import), onClick = onImport)
                        Mark(Sign.SETTINGS, stringResource(R.string.settings), onClick = onSettings)
                    }
                    AnimatedVisibility(searching, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Write(state.query, stringResource(R.string.shelf_search_hint), Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(asked), Type.body, onAction = { focus.clearFocus() }, onChange = onQuery)
                            if (state.query.isNotEmpty()) Mark(Sign.CLOSE, stringResource(R.string.clear), size = 16.dp) { onQuery("") }
                        }
                        LaunchedEffect(Unit) { if (state.query.isEmpty()) try { asked.requestFocus() } catch (_: IllegalStateException) {} }
                    }
                    if (state.importing) Say(stringResource(R.string.shelf_importing), Modifier.padding(vertical = 10.dp), Type.small, Paint.gold)
                }
            }
            if (items != null && items.isEmpty()) item("empty") {
                Column(Modifier.fillMaxWidth().padding(horizontal = side).padding(top = 150.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val none = state.query.isBlank()
                    Say(stringResource(if (none) R.string.shelf_empty else R.string.shelf_not_found), style = Type.title, align = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Say(stringResource(if (none) R.string.shelf_empty_body else R.string.shelf_not_found_body), Modifier.widthIn(max = 380.dp), Type.text, Paint.soft, TextAlign.Center)
                }
            }
            var month = ""
            items.orEmpty().forEach { entry ->
                val at = month(entry.job.createdAt)
                if (at != month) { month = at; item("m$at") { Month(entry.job.createdAt, Modifier.padding(horizontal = side)) } }
                item(entry.job.id) {
                    Row(Modifier.animateItem()) {
                        SermonRow(entry, if (entry.job.id == state.recordingId) state.recordingSec ?: 0.0 else entry.job.durationSec, state.query.trim(), state.writing[entry.job.id], entry.job.id in state.pending, strokeOf, Modifier.press(onLong = { if (entry.job.id == state.recordingId) onOpen(entry.job.id) else held = entry.job }) { focus.clearFocus(); onOpen(entry.job.id) }.padding(horizontal = side))
                    }
                }
            }
        }
        RecordDrop(state.recordingSec, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp), onRecord)
    }

    held?.let { job -> SermonActions(job.title, onClose = { held = null }, onRename = { onRename(job.id, it) }, onDelete = { onDelete(job.id) }) }
}

@Composable
private fun RecordDrop(sec: Double?, modifier: Modifier, onRecord: () -> Unit) {
    val label = stringResource(if (sec == null) R.string.shelf_record else R.string.shelf_recording_now)
    Column(modifier.press(onClick = onRecord).semantics { contentDescription = label }.padding(horizontal = 26.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(48.dp, 66.dp)) { glassDrop(if (sec == null) Paint.red else Paint.gold) }
        Spacer(Modifier.height(6.dp))
        Say(if (sec == null) label else "$label  ${clock(sec)}", Modifier.clearAndSetSemantics {}, Type.small, if (sec == null) Paint.soft else Paint.gold)
    }
}

@Composable
private fun Month(time: Long, modifier: Modifier) {
    val pattern = stringResource(R.string.pattern_month)
    Say(SimpleDateFormat(pattern, locale()).format(Date(time)), modifier.padding(top = 34.dp, bottom = 4.dp), Type.small, Paint.gold)
}

@Composable
private fun SermonRow(entry: Entry, seconds: Double, query: String, writing: Writing?, waiting: Boolean, strokeOf: suspend (String) -> VoiceInk?, modifier: Modifier) {
    val job = entry.job
    // 글로 옮기는 동안 붓줄이 새로 생기므로 상태가 바뀌면 다시 읽는다.
    val ink by produceState<VoiceInk?>(null, job.id, job.status) { value = strokeOf(job.id) }
    Column(modifier.fillMaxWidth().padding(vertical = 13.dp)) {
        Say(job.title, style = Type.row, lines = 2)
        val drawn = ink
        Box(Modifier.fillMaxWidth().height(46.dp).drawWithCache {
            val box = Rect(0f, size.height * 0.14f, size.width, size.height * 0.86f)
            val stroke = drawn?.takeIf { it.size > 0 }?.let { Stroke(it, 0, it.size, box, 11.dp.toPx(), 1.2f) }
            onDrawBehind {
                if (stroke == null) drawLine(Paint.ivory.copy(alpha = 0.16f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx(), StrokeCap.Round)
                else if (writing != null) stroke.draw(this, writing.percent / 100f, 0.95f, 0.30f)
                else stroke.draw(this, 0.88f)
            }
        })
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Say("${day(job.createdAt)} · ${clock(seconds)}", style = Type.small)
            val note = when {
                writing != null || waiting || job.status == "Transcribing" -> stringResource(R.string.shelf_writing, writing?.percent ?: 0) to Paint.gold
                job.status == "Recording" -> stringResource(R.string.shelf_recording_now) to Paint.gold
                job.status == "Failed" -> stringResource(R.string.shelf_failed) to Paint.red
                job.status == "Pending" -> stringResource(R.string.shelf_waiting) to Paint.soft
                else -> job.bibleRefs?.split(",")?.firstOrNull()?.trim().orEmpty() to Paint.red
            }
            if (note.first.isNotEmpty()) Say(note.first, Modifier.weight(1f), Type.small, note.second, TextAlign.End, 1)
        }
        if (entry.hit != null) Found(entry.hit, query)
    }
}

/** 찾는 말이 나온 대목. 찾은 말만 금빛이다. */
@Composable
private fun Found(text: String, query: String) {
    val at = text.indexOf(query, ignoreCase = true)
    val from = (at - 24).coerceAtLeast(0)
    val shown = buildAnnotatedString {
        if (from > 0) append("…")
        if (at < 0) append(text) else { append(text.substring(from, at)); withStyle(SpanStyle(Paint.gold)) { append(text.substring(at, at + query.length)) }; append(text.substring(at + query.length)) }
    }
    androidx.compose.foundation.text.BasicText(shown, Modifier.padding(top = 8.dp), Type.text.copy(color = Paint.soft), overflow = TextOverflow.Ellipsis, maxLines = 2)
}

/** 설교 하나에 할 수 있는 일: 제목 고치기, 지우기. */
@Composable
fun SermonActions(title: String, onClose: () -> Unit, onRename: (String) -> Unit, onDelete: () -> Unit) {
    var step by remember { mutableStateOf("menu") }
    when (step) {
        "menu" -> Sheet(onClose) {
            Say(title, style = Type.row, lines = 2)
            Spacer(Modifier.height(10.dp))
            Word(stringResource(R.string.rename), Modifier.fillMaxWidth()) { step = "rename" }
            Word(stringResource(R.string.delete), Modifier.fillMaxWidth(), Paint.red) { step = "delete" }
        }
        "rename" -> RenameSheet(title, onClose, onRename)
        else -> Ask(stringResource(R.string.delete_ask), stringResource(R.string.delete_body, title), stringResource(R.string.delete), stringResource(R.string.keep), true, onClose) { onClose(); onDelete() }
    }
}

@Composable
fun RenameSheet(title: String, onClose: () -> Unit, onRename: (String) -> Unit) = Sheet(onClose) {
    var text by remember { mutableStateOf(title) }
    val asked = remember { FocusRequester() }
    fun save() { if (text.isNotBlank()) onRename(text.trim()); onClose() }
    LaunchedEffect(Unit) { asked.requestFocus() }
    Write(text, stringResource(R.string.recording_title_hint), Modifier.fillMaxWidth().focusRequester(asked), Type.title, onAction = ::save) { text = it }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.End) {
        Word(stringResource(R.string.cancel), color = Paint.soft, onClick = onClose)
        Word(stringResource(R.string.save), enabled = text.isNotBlank(), strong = true, onClick = ::save)
    }
}

@Composable
internal fun locale(): Locale = LocalConfiguration.current.locales[0]

private fun month(time: Long) = Calendar.getInstance().run { timeInMillis = time; "${get(Calendar.YEAR)}-${get(Calendar.MONTH)}" }

@Composable
internal fun day(time: Long): String = SimpleDateFormat(stringResource(R.string.pattern_day), locale()).format(Date(time))
