package io.pulpit.ink.ink

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.pulpit.ink.R
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * 모든 화면 뒤에 깔리는 물과 잉크. 보일 때만 그린다.
 * 한 시간 넘게 켜 두는 화면이라 정한 빠르기를 넘기지 않고, 기기가 느리거나 뜨거우면 품과 빠르기를 줄인다.
 */
@SuppressLint("ViewConstructor")
class InkSurface(context: Context, private val scene: InkScene, private val onFail: () -> Unit) : GLSurfaceView(context), GLSurfaceView.Renderer, Choreographer.FrameCallback {
    private val prefs = context.getSharedPreferences("ink_scene", Context.MODE_PRIVATE)
    private val power = context.getSystemService(PowerManager::class.java)
    private val renderer = InkRenderer(context.assets, scene)
    private var last = 0L
    private var tick = 0L
    private var looked = 0L
    private var hot = false
    private var running = false
    private var made = false
    private var broken = false
    private var slow = 0f
    private var counted = 0
    private var fitted = 0

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 0, 0, 0)
        preserveEGLContextOnPause = true
        renderer.quality = InkQuality.entries[prefs.getInt("quality", 0).coerceIn(0, InkQuality.entries.lastIndex)]
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onResume() { super.onResume(); last = 0; running = true; beat() }
    override fun onPause() { running = false; Choreographer.getInstance().removeFrameCallback(this); super.onPause() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitted = 0; fit()
    }

    /** 잉크는 부드러워서 화면보다 작게 그려 키워도 결이 산다. 그만큼 덜 뜨겁다. */
    private fun fit() {
        if (width == 0 || height == 0 || fitted == renderer.quality.screen) return
        fitted = renderer.quality.screen
        val scale = minOf(1f, fitted.toFloat() / minOf(width, height))
        holder.setFixedSize((width * scale).toInt().coerceAtLeast(2), (height * scale).toInt().coerceAtLeast(2))
    }

    private fun beat() {
        if (!running || !made) return
        Choreographer.getInstance().removeFrameCallback(this); Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(nanos: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        if (nanos - looked > 5_000_000_000L) {
            looked = nanos
            hot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_MODERATE
        }
        val fps = if (hot) 10 else scene.fps
        if (nanos - tick >= 1_000_000_000L / fps - 2_500_000L) { tick = nanos; requestRender() }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try { renderer.start(); post { made = true; beat() } } catch (e: IllegalStateException) { fail(e) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (!broken) try { renderer.resize(width, height); last = 0 } catch (e: IllegalStateException) { fail(e) }
    }

    override fun onDrawFrame(gl: GL10?) {
        if (broken) return
        val at = SystemClock.elapsedRealtimeNanos()
        val dt = if (last == 0L) 0.033f else (at - last) / 1e9f
        last = at
        renderer.draw(dt.coerceAtMost(0.2f))
        watch(dt)
    }

    /** 바라는 빠르기를 채우지 못하는 때가 이어지면 품을 한 단계 줄이고, 다음에도 그대로 쓴다. */
    private fun watch(dt: Float) {
        if (dt > 0.3f || hot || scene.fps < 24) { slow = 0f; counted = 0; return }
        slow += dt; counted++
        if (counted < 90) return
        val mean = slow / counted; slow = 0f; counted = 0
        if (mean > 1.45f / scene.fps && renderer.quality != InkQuality.LEAN) {
            val next = InkQuality.entries[renderer.quality.ordinal + 1]
            Log.i("Ink", "한 장에 ${(mean * 1000).toInt()}ms라 ${next}로 줄임")
            prefs.edit().putInt("quality", next.ordinal).apply()
            renderer.quality = next
            post { fit() }
        }
    }

    private fun fail(e: Exception) {
        broken = true
        Log.e("Ink", "이 기기에서 잉크를 그리지 못함", e)
        post(onFail)
    }
}

/** 화면들이 뒤에 깔린 잉크에 말을 거는 통로. */
val LocalInk = staticCompositionLocalOf { InkScene() }

/** true면 움직이는 물 대신 멈춘 그림을 깐다. 그림을 찍는 시험과, 셰이더를 쓰지 못하는 기기에서 쓴다. */
val LocalStillWater = staticCompositionLocalOf { false }

@Composable
fun InkWater(scene: InkScene, veil: Float, modifier: Modifier = Modifier) {
    var still by remember { mutableStateOf(false) }
    if (still || LocalStillWater.current) {
        Box(modifier.fillMaxSize().background(Color(0xFF020308))) {
            Image(painterResource(R.drawable.ink_still), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0xFF020308).copy(alpha = veil * 0.84f)))
        }
        return
    }
    val context = LocalContext.current
    val surface = remember { InkSurface(context, scene) { still = true } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> when (e) { Lifecycle.Event.ON_RESUME -> surface.onResume(); Lifecycle.Event.ON_PAUSE -> surface.onPause(); else -> {} } }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); surface.onPause() }
    }
    AndroidView({ surface }, modifier.fillMaxSize())
}
