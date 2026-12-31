package io.pulpit.ink

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.pulpit.ink.data.db.AppDatabase
import io.pulpit.ink.data.repository.SermonRepository
import io.pulpit.ink.ink.InkScene
import io.pulpit.ink.ink.InkWater
import io.pulpit.ink.ink.LocalInk
import io.pulpit.ink.ui.look.Depths
import io.pulpit.ink.ui.screens.RecordingScreen
import io.pulpit.ink.ui.screens.RecordingState
import io.pulpit.ink.ui.screens.SermonDeeds
import io.pulpit.ink.ui.screens.SermonScreen
import io.pulpit.ink.ui.screens.SermonState
import io.pulpit.ink.ui.screens.SettingsDeeds
import io.pulpit.ink.ui.screens.SettingsScreen
import io.pulpit.ink.ui.screens.SettingsState
import io.pulpit.ink.ui.screens.ShelfScreen
import io.pulpit.ink.ui.screens.ShelfState
import io.pulpit.ink.ui.screens.WelcomeScreen
import io.pulpit.ink.ui.viewmodel.SermonViewModel
import io.pulpit.ink.ui.viewmodel.SermonViewModelFactory

class MainActivity : ComponentActivity() {
    /** 알림을 눌러 들어온 자리. 화면이 받아 가면 비운다. */
    private val asked = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val repository = SermonRepository(AppDatabase.getDatabase(applicationContext).sermonDao())
        val viewModel = ViewModelProvider(this, SermonViewModelFactory(applicationContext, repository))[SermonViewModel::class.java]
        if (savedInstanceState == null) asked.value = place(intent)
        setContent { PulpitInk(viewModel, asked.value) { asked.value = null } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); asked.value = place(intent) }

    private fun place(intent: Intent?): String? =
        if (intent?.getBooleanExtra(EXTRA_RECORDING, false) == true) "record" else intent?.getStringExtra(EXTRA_JOB)?.let { "sermon/$it" }

    companion object {
        const val EXTRA_JOB = "io.pulpit.ink.extra.JOB"
        const val EXTRA_RECORDING = "io.pulpit.ink.extra.RECORDING"
    }
}

/** 물 한 겹을 뒤에 깔고 그 위에서 화면만 바뀐다. */
@Composable
private fun PulpitInk(vm: SermonViewModel, asked: String?, onTaken: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val scene = remember { InkScene() }

    LaunchedEffect(Unit) { vm.said.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { vm.created.collect { nav.navigate("sermon/$it") { popUpTo("shelf"); launchSingleTop = true } } }
    LaunchedEffect(asked) {
        if (asked == null || !vm.welcomed.value) return@LaunchedEffect
        if (asked != "record" || vm.session.value != null) nav.navigate(asked) { popUpTo("shelf"); launchSingleTop = true }
        onTaken()
    }

    CompositionLocalProvider(LocalInk provides scene) {
        Depths {
            InkWater(scene, scene.veil)
            NavHost(
                nav, if (vm.welcomed.value) "shelf" else "welcome", Modifier.fillMaxSize(),
                enterTransition = { fadeIn(tween(420, 90)) }, exitTransition = { fadeOut(tween(220)) }, popEnterTransition = { fadeIn(tween(420, 90)) }, popExitTransition = { fadeOut(tween(220)) },
            ) {
                composable("welcome") { Welcome(vm) { nav.navigate("shelf") { popUpTo("welcome") { inclusive = true } } } }
                composable("shelf") { Shelf(vm, nav) }
                composable("record") { Record(vm, nav) }
                composable("sermon/{id}", listOf(navArgument("id") { type = NavType.StringType })) { Sermon(vm, nav, it.arguments?.getString("id").orEmpty()) }
                composable("settings") { Settings(vm, nav) }
            }
        }
    }
}

/** 두 번 눌러도 화면이 겹쳐 쌓이거나 바닥까지 내려가지 않게 한다. */
private fun NavHostController.back() { if (previousBackStackEntry != null) popBackStack() }

@Composable
private fun Welcome(vm: SermonViewModel, onDone: () -> Unit) {
    val installed by vm.installed.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    WelcomeScreen(installed.isNotEmpty(), downloads["base"], { vm.download("base") }, { vm.stopDownload("base") }) { vm.welcome(); onDone() }
}

@Composable
private fun Shelf(vm: SermonViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val items by vm.shelf.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val writing by vm.writing.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val seconds by vm.seconds.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()
    val denied = context.getString(R.string.said_mic_permission)
    // 알림을 거절해도 녹음은 된다. 마이크만 있으면 들어간다.
    val permits = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) nav.navigate("record") { launchSingleTop = true }
        else Toast.makeText(context, denied, Toast.LENGTH_LONG).show()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.import(uri) }
    ShelfScreen(
        ShelfState(items, query, writing, pending, if (recording) seconds else null, importing, session?.jobId), vm::strokeOf,
        onQuery = { vm.query.value = it },
        onOpen = { nav.navigate(if (it == vm.session.value?.jobId) "record" else "sermon/$it") { launchSingleTop = true } },
        onRecord = {
            val wanted = buildList { add(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }
                .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            if (Manifest.permission.RECORD_AUDIO !in wanted) nav.navigate("record") { launchSingleTop = true } else permits.launch(wanted.toTypedArray())
        },
        onImport = { picker.launch(arrayOf("audio/*")) },
        onSettings = { nav.navigate("settings") { launchSingleTop = true } },
        onRename = vm::rename, onDelete = vm::delete,
    )
}

@Composable
private fun Record(vm: SermonViewModel, nav: NavHostController) {
    val on by vm.recording.collectAsStateWithLifecycle()
    val seconds by vm.seconds.collectAsStateWithLifecycle()
    val voice by vm.voice.collectAsStateWithLifecycle()
    val trouble by vm.trouble.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val heard by vm.heard.collectAsStateWithLifecycle(null)
    val haptics by vm.haptics.collectAsStateWithLifecycle()
    RecordingScreen(
        RecordingState(on, seconds, voice, trouble, session?.title.orEmpty(), heard), haptics,
        onStart = vm::startRecording, onTitle = vm::nameRecording, onFinish = vm::finishRecording, onDiscard = { vm.discardRecording(); nav.back() }, onBack = { nav.back() },
    )
}

@Composable
private fun Sermon(vm: SermonViewModel, nav: NavHostController, id: String) {
    LaunchedEffect(id) { vm.open(id) }
    val job by vm.sermon.collectAsStateWithLifecycle()
    val segments by vm.segments.collectAsStateWithLifecycle()
    val ink by vm.ink.collectAsStateWithLifecycle()
    val writing by vm.writing.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    val player by vm.player.state.collectAsStateWithLifecycle()
    val installed by vm.installed.collectAsStateWithLifecycle()
    val now = job?.takeIf { it.id == id }
    // 옮기는 동안에는 전사가 붓줄을 함께 긋는다. 끝났거나 멈춰 있을 때만 따로 읽는다.
    LaunchedEffect(now?.status, writing[id] == null) { if (now != null && (writing[id] == null || now.status == "Transcribing")) vm.drawInk(now) }
    val deeds = remember(id) {
        object : SermonDeeds {
            private val path get() = vm.sermon.value?.audioPath.orEmpty()
            override fun back() { vm.player.close(); nav.back() }
            override fun toggle() = vm.player.toggle(path)
            override fun playFrom(ms: Int) = vm.player.play(path, ms)
            override fun seek(ms: Int) = vm.player.seek(path, ms)
            override fun edit(segmentId: Int, text: String) = vm.edit(segmentId, text)
            override fun rename(title: String) = vm.rename(id, title)
            override fun delete() { nav.back(); vm.delete(id) }
            override fun transcribe() = vm.transcribe(id)
            override fun stopTranscribing() = vm.stopTranscribing(id)
            override fun tidy() = vm.tidy(id)
            override fun rebuildOutline() = vm.rebuildOutline(id)
            override fun models() = nav.navigate("settings") { launchSingleTop = true }
        }
    }
    androidx.activity.compose.BackHandler { deeds.back() }
    SermonScreen(SermonState(now, segments, ink, writing[id], id in pending, player, installed.isNotEmpty()), deeds)
}

@Composable
private fun Settings(vm: SermonViewModel, nav: NavHostController) {
    val installed by vm.installed.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val language by vm.language.collectAsStateWithLifecycle()
    val preset by vm.preset.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val haptics by vm.haptics.collectAsStateWithLifecycle()
    val deeds = remember {
        object : SettingsDeeds {
            override fun back() = nav.back()
            override fun download(key: String) = vm.download(key)
            override fun stopDownload(key: String) = vm.stopDownload(key)
            override fun choose(key: String) = vm.chooseModel(key)
            override fun remove(key: String) = vm.deleteModel(key)
            override fun language(key: String) = vm.setLanguage(key)
            override fun preset(key: String) = vm.setPreset(key)
            override fun live(on: Boolean) = vm.setLive(on)
            override fun haptics(on: Boolean) = vm.setHaptics(on)
        }
    }
    SettingsScreen(SettingsState(installed, downloads, model, language, preset, live, haptics, BuildConfig.VERSION_NAME), deeds)
}
