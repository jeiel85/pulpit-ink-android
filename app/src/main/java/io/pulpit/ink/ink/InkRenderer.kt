package io.pulpit.ink.ink

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/** 그리는 품. 짧은 변의 칸 수로 적는다. 기기가 버거워하거나 뜨거우면 한 단계씩 내린다. */
enum class InkQuality(val grid: Int, val dye: Int, val press: Int, val screen: Int) {
    FINE(176, 540, 18, 720), GOOD(128, 432, 14, 600), LEAN(96, 320, 10, 480)
}

/**
 * 물에 떨어진 잉크. 물살(실어 나르기 → 압력으로 고르기)과 잉크(세 안료)를 따로 풀고, 물속 빛으로 그린다.
 * 그리는 스레드에서만 쓴다. 셰이더와 숫자는 `tools/ink/preview.py`로 PC에서 미리 볼 수 있다.
 */
class InkRenderer(private val assets: AssetManager, private val scene: InkScene) {
    private class Program(val id: Int) {
        private val at = HashMap<String, Int>()
        private fun loc(name: String) = at.getOrPut(name) { glGetUniformLocation(id, name) }
        fun set(name: String, v: Float) = glUniform1f(loc(name), v)
        fun set(name: String, v: Int) = glUniform1i(loc(name), v)
        fun set(name: String, a: Float, b: Float) = glUniform2f(loc(name), a, b)
        fun set3(name: String, v: FloatArray) = glUniform3fv(loc(name), v.size / 3, v, 0)
        fun set4(name: String, v: FloatArray) = glUniform4fv(loc(name), v.size / 4, v, 0)
    }

    private class Target(val tex: Int, val fbo: Int, val w: Int, val h: Int)
    private class Pair2(var now: Target, var next: Target) { fun swap() { val t = now; now = next; next = t } }

    private lateinit var flow: Program
    private lateinit var diverge: Program
    private lateinit var press: Program
    private lateinit var settle: Program
    private lateinit var dye: Program
    private lateinit var show: Program
    private var quad = 0
    private var noise = 0
    private var current: Pair2? = null
    private var pressure: Pair2? = null
    private var ink: Pair2? = null
    private var spread: Target? = null

    private var width = 0
    private var height = 0
    private var time = 0f
    private var shown = 0f
    private var veil = 0f
    private var dim = 1f
    private val feed = InkFeed(scene)

    var quality = InkQuality.FINE
        set(value) { if (field != value) { field = value; if (width > 0) build() } }

    /** 문맥이 새로 생길 때마다 부른다. 그릴 수 없는 기기에서는 예외를 낸다. */
    fun start() {
        current = null; pressure = null; ink = null; spread = null; width = 0; shown = 0f
        val extensions = glGetString(GL_EXTENSIONS).orEmpty()
        val major = IntArray(1).also { glGetIntegerv(GL_MAJOR_VERSION, it, 0) }[0]
        val minor = IntArray(1).also { glGetIntegerv(GL_MINOR_VERSION, it, 0) }[0]
        check(major > 3 || major == 3 && minor >= 2 || "EXT_color_buffer_half_float" in extensions || "EXT_color_buffer_float" in extensions) { "반정밀도 그림판을 쓸 수 없음" }
        val top = read("quad.vert")
        flow = program(top, "flow.frag"); diverge = program(top, "diverge.frag"); press = program(top, "press.frag")
        settle = program(top, "settle.frag"); dye = program(top, "ink.frag"); show = program(top, "show.frag")
        val ids = IntArray(1)
        glGenBuffers(1, ids, 0); quad = ids[0]
        val corners = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f)).apply { position(0) }
        glBindBuffer(GL_ARRAY_BUFFER, quad); glBufferData(GL_ARRAY_BUFFER, 24, corners, GL_STATIC_DRAW)
        glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST)
        val grain = assets.open("ink/noise.png").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888; inPremultiplied = false }) } ?: error("잡음 그림이 없음")
        noise = IntArray(1).also { glGenTextures(1, it, 0) }[0]
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, noise)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, grain, 0); glGenerateMipmap(GL_TEXTURE_2D)
        shape(GL_LINEAR_MIPMAP_LINEAR, GL_REPEAT)
        grain.recycle()
    }

    fun resize(w: Int, h: Int) {
        if (w == width && h == height && ink != null) return
        width = w; height = h
        build()
    }

    private fun build() {
        listOfNotNull(current?.now, current?.next, pressure?.now, pressure?.next, ink?.now, ink?.next, spread).forEach {
            glDeleteTextures(1, intArrayOf(it.tex), 0); glDeleteFramebuffers(1, intArrayOf(it.fbo), 0)
        }
        val short = minOf(width, height).coerceAtLeast(1).toFloat()
        fun make(cells: Int, mip: Boolean) = target((width / short * cells).roundToInt(), (height / short * cells).roundToInt(), mip)
        current = Pair2(make(quality.grid, false), make(quality.grid, false))
        pressure = Pair2(make(quality.grid, false), make(quality.grid, false))
        spread = make(quality.grid, false)
        ink = Pair2(make(quality.dye, true), make(quality.dye, true))
        // 빈 물로 시작하지 않게 앞서 1초 반쯤을 미리 흘려 둔다.
        repeat(45) { step(1 / 30f) }
    }

    fun draw(dt: Float) {
        step(dt.coerceIn(0.001f, 0.05f))
        shown = minOf(1f, shown + dt * 1.4f)
        veil += (scene.veil - veil) * (1 - exp(-dt * 4f))
        dim += (scene.dim - dim) * (1 - exp(-dt * 2.5f))
        val now = ink!!.now
        bindQuad()
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, now.tex); glGenerateMipmap(GL_TEXTURE_2D)
        glUseProgram(show.id)
        show.set("uCell", 1f / now.w, 1f / now.h); show.set("uAspect", width.toFloat() / height); show.set("uTime", time)
        show.set("uVeil", veil); show.set("uDim", dim); show.set("uShow", shown * shown * (3 - 2 * shown)); show.set("uVoice", feed.voice); show.set("uCrop", InkFeed.CROP)
        show.set4("uPen", feed.pen)
        bind(show, "uInk" to now.tex, "uNoise" to noise)
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, width, height); glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    private fun step(dt: Float) {
        val current = current ?: return; val pressure = pressure ?: return; val ink = ink ?: return; val spread = spread ?: return
        val aspect = width.toFloat() / height
        time = (time + dt) % 3600f
        feed.step(dt, aspect)
        bindQuad()
        val cx = 1f / spread.w; val cy = 1f / spread.h

        glUseProgram(flow.id)
        flow.set("uCell", cx, cy); flow.set("uAspect", aspect); flow.set("uDt", dt); flow.set("uTime", time)
        flow.set("uCurl", 0.6f); flow.set("uFall", 0.15f); flow.set("uDrag", 0.986f.pow(dt * 30)); flow.set4("uDrop", feed.drop); flow.set4("uPen", feed.pen)
        bind(flow, "uFlow" to current.now.tex, "uInk" to ink.now.tex)
        into(current.next); current.swap()

        glUseProgram(diverge.id); diverge.set("uCell", cx, cy)
        bind(diverge, "uFlow" to current.now.tex); into(spread)

        glUseProgram(press.id); press.set("uCell", cx, cy)
        repeat(quality.press) { k ->
            press.set("uKeep", if (k == 0) 0.8f else 1f)
            bind(press, "uPress" to pressure.now.tex, "uDiv" to spread.tex); into(pressure.next); pressure.swap()
        }

        glUseProgram(settle.id); settle.set("uCell", cx, cy)
        bind(settle, "uFlow" to current.now.tex, "uPress" to pressure.now.tex); into(current.next); current.swap()

        glUseProgram(dye.id)
        dye.set("uCell", 1f / ink.now.w, 1f / ink.now.h); dye.set("uGrid", cx, cy); dye.set("uAspect", aspect); dye.set("uDt", dt)
        dye.set("uFade", 0.03f); dye.set("uFloor", feed.floor); dye.set4("uDrop", feed.drop); dye.set3("uTint", feed.tint); dye.set4("uPen", feed.pen)
        bind(dye, "uInk" to ink.now.tex, "uFlow" to current.now.tex); into(ink.next); ink.swap()
    }

    private fun bindQuad() { glBindBuffer(GL_ARRAY_BUFFER, quad); glEnableVertexAttribArray(0); glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, 0) }

    private fun into(to: Target) { glBindFramebuffer(GL_FRAMEBUFFER, to.fbo); glViewport(0, 0, to.w, to.h); glDrawArrays(GL_TRIANGLES, 0, 3) }

    private fun bind(p: Program, vararg list: Pair<String, Int>) = list.forEachIndexed { i, (name, tex) ->
        glActiveTexture(GL_TEXTURE0 + i); glBindTexture(GL_TEXTURE_2D, tex); p.set(name, i)
    }

    private fun shape(min: Int, wrap: Int) {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, min); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap)
    }

    private fun target(w: Int, h: Int, mip: Boolean): Target {
        val tex = IntArray(1).also { glGenTextures(1, it, 0) }[0]
        val fbo = IntArray(1).also { glGenFramebuffers(1, it, 0) }[0]
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex)
        glTexStorage2D(GL_TEXTURE_2D, if (mip) 8 else 1, GL_RGBA16F, w, h)
        shape(if (mip) GL_LINEAR_MIPMAP_LINEAR else GL_LINEAR, GL_CLAMP_TO_EDGE)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "그릴 판을 만들지 못함" }
        glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT)
        return Target(tex, fbo, w, h)
    }

    private fun read(name: String) = HEAD + assets.open("ink/$name").use { it.readBytes().decodeToString() }

    private fun program(top: String, name: String): Program {
        fun compile(type: Int, text: String): Int {
            val id = glCreateShader(type); glShaderSource(id, text); glCompileShader(id)
            val ok = IntArray(1).also { glGetShaderiv(id, GL_COMPILE_STATUS, it, 0) }[0]
            check(ok != 0) { "$name: ${glGetShaderInfoLog(id)}" }
            return id
        }
        val v = compile(GL_VERTEX_SHADER, top); val f = compile(GL_FRAGMENT_SHADER, read(name))
        val id = glCreateProgram(); glAttachShader(id, v); glAttachShader(id, f); glLinkProgram(id)
        val ok = IntArray(1).also { glGetProgramiv(id, GL_LINK_STATUS, it, 0) }[0]
        check(ok != 0) { "$name: ${glGetProgramInfoLog(id)}" }
        glDeleteShader(v); glDeleteShader(f)
        return Program(id)
    }

    private companion object { const val HEAD = "#version 300 es\nprecision highp float;precision highp int;precision highp sampler2D;\n" }
}
