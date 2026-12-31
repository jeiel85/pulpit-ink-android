package io.pulpit.ink.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.pulpit.ink.R
import io.pulpit.ink.data.api.WhisperModelConfig
import io.pulpit.ink.data.api.WhisperOptions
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
import io.pulpit.ink.ui.look.drop
import io.pulpit.ink.ui.look.press
import kotlin.math.PI
import kotlin.math.sin

class SettingsState(
    val installed: Set<String>, val downloads: Map<String, Int>, val model: String,
    val language: String, val preset: String, val live: Boolean, val haptics: Boolean, val version: String,
)

interface SettingsDeeds {
    fun back() {}
    fun download(key: String) {}
    fun stopDownload(key: String) {}
    fun choose(key: String) {}
    fun remove(key: String) {}
    fun language(key: String) {}
    fun preset(key: String) {}
    fun live(on: Boolean) {}
    fun haptics(on: Boolean) {}
}

@Composable
fun SettingsScreen(state: SettingsState, deeds: SettingsDeeds) {
    val scene = LocalInk.current
    LaunchedEffect(Unit) { scene.mode = InkMode.DRIP; scene.veil = 0.82f; scene.dim = 1f; scene.fps = 20; scene.penX = -1f }
    var removing by remember { mutableStateOf<String?>(null) }
    var licenses by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxOf(28.dp, (maxWidth - 640.dp) / 2)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 50.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) { Mark(Sign.BACK, stringResource(R.string.back), onClick = deeds::back) }
            Column(Modifier.padding(horizontal = side)) {
                Say(stringResource(R.string.settings), style = Type.display)
                Part(R.string.set_models, R.string.set_models_body)
                WhisperModelConfig.entries.forEach { config -> ModelRow(config, state, deeds) { removing = config.modelKey } }

                Part(R.string.set_language, R.string.set_language_body)
                Choices(WhisperOptions.languageSettings.zip(listOf(R.string.set_language_device, R.string.set_language_ko, R.string.set_language_en, R.string.set_language_auto)), state.language, deeds::language)

                Part(R.string.set_sound, R.string.set_sound_body)
                Choices(listOf("sermon" to R.string.set_sound_sermon, "noisy" to R.string.set_sound_noisy, "stt_basic" to R.string.set_sound_basic, "none" to R.string.set_sound_none), state.preset, deeds::preset)

                Spacer(Modifier.height(30.dp))
                Switch(R.string.set_live, R.string.set_live_body, state.live, deeds::live)
                Switch(R.string.set_haptics, R.string.set_haptics_body, state.haptics, deeds::haptics)

                Part(R.string.set_about, null)
                Say(stringResource(R.string.set_private), style = Type.text, color = Paint.soft)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Say(stringResource(R.string.set_version, state.version), style = Type.small)
                    Word(stringResource(R.string.set_licenses), color = Paint.soft) { licenses = true }
                }
            }
        }
    }
    removing?.let { key ->
        val config = WhisperModelConfig.fromKey(key)
        Ask(stringResource(R.string.model_remove_ask, stringResource(config.titleResId)), stringResource(R.string.model_remove_body, config.sizeDisplay), stringResource(R.string.delete), stringResource(R.string.keep), true, { removing = null }) { deeds.remove(key); removing = null }
    }
    if (licenses) Sheet({ licenses = false }) {
        val context = LocalContext.current
        val text = remember { listOf("NotoSerifKR-OFL.txt", "whisper-MIT.txt").joinToString("\n\n\n") { name -> context.assets.open("licenses/$name").use { it.readBytes().decodeToString() } } }
        Say(text, style = Type.tiny, color = Paint.soft)
    }
}

@Composable
private fun Part(title: Int, body: Int?) {
    Spacer(Modifier.height(38.dp))
    Say(stringResource(title), style = Type.text, color = Paint.gold)
    if (body != null) Say(stringResource(body), Modifier.padding(top = 3.dp), Type.small)
    Spacer(Modifier.height(8.dp))
}

/** 받는 동안에는 이름 아래로 붓줄이 그어진다. 다 그으면 다 받은 것이다. */
@Composable
private fun ModelRow(config: WhisperModelConfig, state: SettingsState, deeds: SettingsDeeds, onRemove: () -> Unit) {
    val key = config.modelKey
    val got = key in state.installed; val percent = state.downloads[key]; val on = got && state.model == key
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(on)
        Column(Modifier.weight(1f).press(enabled = true) { if (got) deeds.choose(key) else if (percent == null) deeds.download(key) }.semantics { selected = on; role = Role.RadioButton }.padding(start = 14.dp)) {
            Say(stringResource(config.titleResId), style = Type.text, color = if (got || percent != null) Paint.ivory else Paint.soft)
            Say(if (percent != null) stringResource(R.string.model_percent, percent) else "${stringResource(config.descResId)} · ${config.sizeDisplay.replace(" ", "\u00A0")}", style = Type.small)
            if (percent != null) Progress(percent / 100f, Modifier.fillMaxWidth().height(26.dp))
        }
        when {
            percent != null -> Word(stringResource(R.string.stop), color = Paint.soft) { deeds.stopDownload(key) }
            got -> Word(stringResource(R.string.delete), color = Paint.faint, onClick = onRemove)
            else -> Word(stringResource(R.string.model_get), strong = true) { deeds.download(key) }
        }
    }
}

@Composable
private fun Dot(on: Boolean) = Canvas(Modifier.size(13.dp, 17.dp)) {
    if (on) drawPath(drop(size), Paint.red) else drawPath(drop(size), Paint.faint, style = Line(1.2.dp.toPx()))
}

/** 말소리 모양으로 만든 붓줄 하나. 진행을 보여 주는 데 쓴다. */
private val sample by lazy {
    val n = 160; val bytes = ByteArray(n * 3)
    for (i in 0 until n) {
        val t = i / n.toFloat()
        val loud = (0.42f + 0.40f * sin(t * 37f) * sin(t * 11f + 1f) + 0.2f * sin(t * 71f)).coerceIn(0f, 1f) * sin(PI.toFloat() * t).coerceAtLeast(0.25f)
        VoiceInk.put(bytes, i, loud, 0.42f + 0.16f * sin(t * 9f) + 0.06f * sin(t * 31f), 0.4f + 0.3f * sin(t * 5f))
    }
    VoiceInk(bytes)
}

@Composable
fun Progress(part: Float, modifier: Modifier = Modifier) = Canvas(modifier) {
    val stroke = Stroke(sample, 0, sample.size, Rect(Offset(0f, size.height * 0.2f), Size(size.width, size.height * 0.6f)), size.height * 0.42f)
    stroke.draw(this, part, 1f, 0.16f)
    tip(Offset(size.width * part, size.height / 2), 0.9f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(all: List<Pair<String, Int>>, now: String, onChoose: (String) -> Unit) {
    FlowRow(Modifier.offset(x = (-2).dp), Arrangement.spacedBy(22.dp)) {
        all.forEach { (key, name) ->
            Row(Modifier.press { onChoose(key) }.semantics { selected = key == now; role = Role.RadioButton }.heightIn(min = 48.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                Dot(key == now)
                Say(stringResource(name), style = Type.text, color = if (key == now) Paint.ivory else Paint.soft)
            }
        }
    }
}

@Composable
private fun Switch(title: Int, body: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { Say(stringResource(title), style = Type.text); Say(stringResource(body), style = Type.small) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Dot(on); Say(stringResource(if (on) R.string.on else R.string.off), Modifier.widthIn(min = 30.dp), Type.text, if (on) Paint.ivory else Paint.faint)
        }
    }
}

/** 처음 열었을 때. 모델 하나를 받으면 그다음부터는 인터넷이 없어도 된다. */
@Composable
fun WelcomeScreen(ready: Boolean, percent: Int?, onDownload: () -> Unit, onStop: () -> Unit, onDone: () -> Unit) {
    val scene = LocalInk.current
    LaunchedEffect(Unit) { scene.mode = InkMode.DRIP; scene.veil = 0f; scene.dim = 1f; scene.fps = 30; scene.penX = -1f }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().padding(start = 30.dp, end = 30.dp, bottom = 14.dp)) {
            Say(stringResource(R.string.welcome_title), style = Type.display)
            Spacer(Modifier.height(12.dp))
            Say(stringResource(R.string.welcome_body), style = Type.text, color = Paint.soft)
            Spacer(Modifier.height(24.dp))
            Box(Modifier.fillMaxWidth().height(58.dp), Alignment.CenterStart) {
                if (percent != null) Column { Progress(percent / 100f, Modifier.fillMaxWidth().height(30.dp)); Say(stringResource(R.string.model_percent, percent), style = Type.small) }
                else Say(stringResource(if (ready) R.string.welcome_ready else R.string.welcome_model), style = Type.small, align = TextAlign.Start)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().offset(x = (-10).dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                when {
                    ready -> Word(stringResource(R.string.welcome_start), strong = true, onClick = onDone)
                    percent != null -> { Word(stringResource(R.string.welcome_look), onClick = onDone); Word(stringResource(R.string.stop), color = Paint.soft, onClick = onStop) }
                    else -> { Word(stringResource(R.string.welcome_get), strong = true, onClick = onDownload); Word(stringResource(R.string.welcome_later), color = Paint.soft, onClick = onDone) }
                }
            }
        }
    }
}
