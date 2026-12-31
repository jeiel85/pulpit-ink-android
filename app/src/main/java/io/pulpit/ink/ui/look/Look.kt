package io.pulpit.ink.ui.look

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pulpit.ink.R
import kotlinx.coroutines.launch

/** 깊은 물 위의 상아빛 글과 세 안료. */
object Paint {
    val deep = Color(0xFF020308)
    val ivory = Color(0xFFEDE6D8)
    val soft = Color(0xFFB0A99C)
    val faint = Color(0xFF7D7972)
    val red = Color(0xFFEE6244)
    val gold = Color(0xFFE6B867)
    val lapis = Color(0xFF6E93F0)
}

private val PHRASE = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Strict, LineBreak.WordBreak.Phrase)

object Type {
    val serif = FontFamily(Font(R.font.serif_regular, FontWeight.Normal))
    /** 제목용. 자주 쓰는 한글만 담아 가볍다. 없는 글자는 기기 글꼴로 그린다. */
    val heavy = FontFamily(Font(R.font.serif_semibold, FontWeight.SemiBold))
    val digits = FontFamily(Font(R.font.serif_digits, FontWeight.ExtraLight))

    private fun of(size: Int, line: Int, color: Color = Paint.ivory, family: FontFamily = serif, weight: FontWeight = FontWeight.Normal) =
        TextStyle(color = color, fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, lineBreak = PHRASE)

    // 짧은 글은 어절에서 줄을 바꾼다. 긴 본문은 책처럼 글자에서 바꾸고 양쪽을 맞춘다.
    val display = of(30, 42, family = heavy, weight = FontWeight.SemiBold)
    val title = of(24, 34, family = heavy, weight = FontWeight.SemiBold)
    val row = of(19, 27, family = heavy, weight = FontWeight.SemiBold)
    val point = of(18, 33)
    val body = point.copy(lineBreak = LineBreak.Paragraph)
    val text = of(16, 26)
    val small = of(14, 21, Paint.soft)
    val tiny = of(12, 17, Paint.faint)
    val clock = of(54, 60, family = digits, weight = FontWeight.ExtraLight).copy(fontFeatureSettings = "tnum")
}

@Composable
fun Say(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.text, color: Color = Color.Unspecified, align: TextAlign = TextAlign.Unspecified, lines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.merge(color = color, textAlign = align), overflow = TextOverflow.Ellipsis, maxLines = lines)

/** 누르면 살짝 가라앉는다. 물결 표시는 쓰지 않는다. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.press(label: String? = null, enabled: Boolean = true, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val sink by animateFloatAsState(if (down) 0.55f else 1f, tween(if (down) 60 else 260), label = "press")
    graphicsLayer { alpha = if (enabled) sink else 0.38f }
        .then(
            if (onLong == null) Modifier.clickable(touch, null, enabled, label, Role.Button, onClick)
            else Modifier.combinedClickable(touch, null, enabled, label, Role.Button, onLongClick = onLong, onClick = onClick)
        )
}

/** 글자 단추. [strong]이면 앞에 안료 한 점이 찍힌다. */
@Composable
fun Word(text: String, modifier: Modifier = Modifier, color: Color = Paint.ivory, strong: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Row(modifier.press(enabled = enabled, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (strong) { Canvas(Modifier.size(9.dp)) { drawPath(drop(size), Paint.red) }; Spacer(Modifier.size(9.dp)) }
        Say(text, style = Type.text, color = color, lines = 1)
    }
}

/** 붓으로 그은 듯한 작은 표시들. */
enum class Sign { BACK, MORE, SEARCH, SETTINGS, IMPORT, PLAY, PAUSE, CLOSE, CHECK }

@Composable
fun Mark(sign: Sign, label: String, modifier: Modifier = Modifier, color: Color = Paint.soft, size: Dp = 22.dp, onClick: () -> Unit) {
    Box(modifier.press(onClick = onClick).size(48.dp).semantics { contentDescription = label; role = Role.Button }, Alignment.Center) {
        Canvas(Modifier.size(size)) { sign(sign, color) }
    }
}

private fun DrawScope.sign(sign: Sign, color: Color) {
    val s = size.minDimension; val pen = Line(s * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun at(x: Float, y: Float) = Offset(s * x, s * y)
    fun line(vararg p: Float) = drawPath(Path().apply { moveTo(s * p[0], s * p[1]); for (i in 2 until p.size step 2) lineTo(s * p[i], s * p[i + 1]) }, color, style = pen)
    when (sign) {
        Sign.BACK -> line(0.62f, 0.16f, 0.30f, 0.50f, 0.62f, 0.84f)
        Sign.MORE -> listOf(0.2f, 0.5f, 0.8f).forEach { drawCircle(color, s * 0.062f, at(it, 0.5f)) }
        Sign.SEARCH -> { drawCircle(color, s * 0.29f, at(0.43f, 0.43f), style = pen); line(0.65f, 0.65f, 0.87f, 0.87f) }
        // 안료를 덜어 놓은 접시 셋.
        Sign.SETTINGS -> { listOf(0.24f to 0.66f, 0.5f to 0.30f, 0.76f to 0.58f).forEach { (x, y) ->
            drawLine(color, at(x, 0.10f), at(x, y - 0.12f), pen.width, StrokeCap.Round); drawLine(color, at(x, y + 0.12f), at(x, 0.90f), pen.width, StrokeCap.Round); drawCircle(color, s * 0.10f, at(x, y), style = pen) } }
        Sign.IMPORT -> { line(0.5f, 0.12f, 0.5f, 0.62f); line(0.30f, 0.44f, 0.5f, 0.64f, 0.70f, 0.44f); line(0.14f, 0.66f, 0.14f, 0.86f, 0.86f, 0.86f, 0.86f, 0.66f) }
        Sign.PLAY -> drawPath(Path().apply { moveTo(s * 0.27f, s * 0.14f); lineTo(s * 0.86f, s * 0.5f); lineTo(s * 0.27f, s * 0.86f); close() }, color)
        Sign.PAUSE -> { drawLine(color, at(0.34f, 0.18f), at(0.34f, 0.82f), s * 0.15f, StrokeCap.Round); drawLine(color, at(0.66f, 0.18f), at(0.66f, 0.82f), s * 0.15f, StrokeCap.Round) }
        Sign.CLOSE -> { line(0.2f, 0.2f, 0.8f, 0.8f); line(0.8f, 0.2f, 0.2f, 0.8f) }
        Sign.CHECK -> line(0.16f, 0.52f, 0.40f, 0.76f, 0.86f, 0.24f)
    }
}

/** 매달린 잉크 방울. */
fun drop(size: Size, at: Offset = Offset.Zero): Path = Path().apply {
    val w = size.width; val h = size.height; val r = w * 0.40f; val cy = at.y + h - r; val cx = at.x + w / 2
    moveTo(cx, at.y)
    cubicTo(cx + w * 0.05f, at.y + h * 0.24f, cx + r, cy - r * 0.95f, cx + r, cy)
    cubicTo(cx + r, cy + r * 0.56f, cx + r * 0.56f, cy + r, cx, cy + r)
    cubicTo(cx - r * 0.56f, cy + r, cx - r, cy + r * 0.56f, cx - r, cy)
    cubicTo(cx - r, cy - r * 0.95f, cx - w * 0.05f, at.y + h * 0.24f, cx, at.y)
    close()
}

/** 유리처럼 빛이 맺힌 방울을 그린다. */
fun DrawScope.glassDrop(color: Color, swell: Float = 1f) = scale(1f, swell, Offset(size.width / 2, 0f)) {
    val w = size.width; val h = size.height; val body = drop(size)
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.34f), Color.Transparent), Offset(w / 2, h * 0.62f), w * 1.05f), w * 1.05f, Offset(w / 2, h * 0.62f))
    drawPath(body, Brush.radialGradient(0f to color.dark(1.18f), 0.55f to color.dark(0.72f), 1f to color.dark(0.26f), center = Offset(w * 0.5f, h * 0.80f), radius = w * 0.72f))
    drawPath(body, Brush.verticalGradient(0f to color.copy(alpha = 0.55f), 0.40f to Color.Transparent))
    // 왼쪽 어깨를 따라 흐르는 빛과, 바닥에 되비친 빛.
    drawPath(Path().apply { moveTo(w * 0.42f, h * 0.30f); cubicTo(w * 0.28f, h * 0.44f, w * 0.18f, h * 0.56f, w * 0.20f, h * 0.70f); cubicTo(w * 0.24f, h * 0.58f, w * 0.33f, h * 0.46f, w * 0.42f, h * 0.30f); close() }, Color.White.copy(alpha = 0.50f))
    drawArc(Color(0xFFFFD9B8).copy(alpha = 0.40f), 28f, 74f, false, Offset(w * 0.18f, h - w * 0.72f), Size(w * 0.64f, w * 0.64f), style = Line(w * 0.022f, cap = StrokeCap.Round))
}

private fun Color.dark(k: Float) = Color((red * k).coerceAtMost(1f), (green * k).coerceAtMost(1f), (blue * k).coerceAtMost(1f), alpha)

/**
 * 길게 눌러야 일어나는 단추. 녹음은 되돌릴 수 없으므로 스치는 손길로 끝나지 않게 한다.
 * 화면 읽기 기능으로는 두 번 두드리면 바로 된다.
 */
@Composable
fun HoldSeal(label: String, modifier: Modifier = Modifier, size: Dp = 84.dp, haptics: Boolean = true, onDone: () -> Unit) {
    val fill = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val done by rememberUpdatedState(onDone)
    Canvas(
        modifier.size(size)
            .semantics { contentDescription = label; role = Role.Button; onClick { done(); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val run = scope.launch {
                        fill.animateTo(1f, tween(((1 - fill.value) * 750).toInt().coerceAtLeast(1), easing = LinearEasing))
                        if (haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        done()
                    }
                    waitForUpOrCancellation()
                    if (fill.value < 1f) { run.cancel(); scope.launch { fill.animateTo(0f, tween(260)) } }
                }
            }
    ) {
        val r = this.size.minDimension / 2; val f = fill.value
        drawCircle(Brush.radialGradient(listOf(Paint.red.copy(alpha = 0.30f + 0.3f * f), Color.Transparent), radius = r), r)
        drawCircle(Paint.ivory.copy(alpha = 0.16f), r * 0.74f, style = Line(r * 0.03f))
        drawArc(Paint.gold, -90f, 360f * f, false, Offset(r * 0.26f, r * 0.26f), Size(r * 1.48f, r * 1.48f), style = Line(r * 0.06f, cap = StrokeCap.Round))
        val dot = r * (0.44f + 0.10f * f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFF8462), Paint.red, Color(0xFF9E2A17)), Offset(r - dot * 0.3f, r - dot * 0.4f), dot * 1.5f), dot)
    }
}

/** 화면 위에 띄운 판들. */
class Sheets { internal val open = mutableStateListOf<SheetLayer>() }
internal class SheetLayer(val onClose: State<() -> Unit>, val content: State<@Composable () -> Unit>)

private val LocalSheets = staticCompositionLocalOf<Sheets> { error("Sheet needs Depths around the screens") }

/**
 * 판이 뜨는 자리. 화면 전체를 이것으로 감싼다.
 * 창을 따로 띄우면 기기에 따라 시스템 막대와 키보드 높이를 받지 못해 단추가 화면 밖으로 밀린다. 그래서 같은 창 위에 그린다.
 */
@Composable
fun Depths(content: @Composable () -> Unit) {
    val sheets = remember { Sheets() }
    CompositionLocalProvider(LocalSheets provides sheets) {
        Box(Modifier.fillMaxSize()) {
            // 판이 떠 있는 동안 화면 읽기 기능이 뒤의 화면으로 넘어가지 않게 한다.
            Box(if (sheets.open.isEmpty()) Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics {}) { content() }
            sheets.open.forEach { key(it) { Layer(it) } }
        }
    }
}

/** 아래에서 올라오는 판. 판이라기보다 물이 한 겹 더 깊어지는 것이다. */
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    val sheets = LocalSheets.current
    val close = rememberUpdatedState(onClose)
    val body = rememberUpdatedState(content)
    DisposableEffect(sheets) {
        val layer = SheetLayer(close, body)
        sheets.open += layer
        onDispose { sheets.open -= layer }
    }
}

@Composable
private fun Layer(layer: SheetLayer) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, tween(240)) }
    BackHandler { layer.onClose.value() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = rise.value }.background(Paint.deep.copy(alpha = 0.62f)).clickable(remember { MutableInteractionSource() }, null) { layer.onClose.value() },
        Alignment.BottomCenter
    ) {
        Box(
            Modifier.fillMaxWidth().statusBarsPadding().graphicsLayer { translationY = (1 - rise.value) * 28.dp.toPx() }
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.16f to Paint.deep.copy(alpha = 0.94f), 1f to Paint.deep)),
            Alignment.TopCenter
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(start = 26.dp, end = 26.dp, top = 84.dp, bottom = 18.dp)
            ) { layer.content.value() }
        }
    }
}

/** 넘기는 글은 위아래 끝에서 물에 잠기듯 사라진다. 뒤의 잉크는 가리지 않는다. */
fun Modifier.sink(top: Dp, bottom: Dp): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val t = top.toPx(); val b = bottom.toPx()
    drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.58f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = t), Offset.Zero, Size(size.width, t), blendMode = BlendMode.DstIn)
    drawRect(Brush.verticalGradient(0f to Color.Black, 0.42f to Color.Transparent, 1f to Color.Transparent, startY = size.height - b, endY = size.height), Offset(0f, size.height - b), Size(size.width, b), blendMode = BlendMode.DstIn)
}

/** 되돌릴 수 없는 일을 하기 전에 묻는다. */
@Composable
fun Ask(title: String, body: String?, yes: String, no: String, danger: Boolean = false, onNo: () -> Unit, onYes: () -> Unit) = Sheet(onNo) {
    Say(title, style = Type.title)
    if (body != null) { Spacer(Modifier.height(10.dp)); Say(body, style = Type.text, color = Paint.soft) }
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.End) {
        Word(no, color = Paint.soft, onClick = onNo)
        Spacer(Modifier.size(12.dp))
        Word(yes, color = if (danger) Paint.red else Paint.ivory, strong = danger, onClick = onYes)
    }
}

/** 물 위에 바로 쓰는 칸. 테두리 대신 빈 글이 자리를 알려 준다. */
@Composable
fun Write(value: String, hint: String, modifier: Modifier = Modifier, style: TextStyle = Type.text, align: TextAlign = TextAlign.Start, single: Boolean = true, action: ImeAction = ImeAction.Done, onAction: () -> Unit = {}, onChange: (String) -> Unit) {
    // 이미 있는 글을 고칠 때 커서가 글 끝에서 시작하게 한다.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val shown = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        shown, { field = it; if (it.text != value) onChange(it.text) }, modifier.semantics { contentDescription = hint }, textStyle = style.copy(textAlign = align), singleLine = single, cursorBrush = SolidColor(Paint.gold),
        keyboardOptions = KeyboardOptions(imeAction = if (single) action else ImeAction.Default),
        keyboardActions = KeyboardActions(onAny = { onAction() }),
        decorationBox = { field ->
            Box(contentAlignment = if (align == TextAlign.Center) Alignment.Center else Alignment.CenterStart) {
                if (value.isEmpty()) Say(hint, style = style, color = Paint.soft.copy(alpha = 0.78f), align = align, lines = if (single) 1 else 3)
                field()
            }
        }
    )
}
