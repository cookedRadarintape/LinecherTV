package com.example.linechertv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.format.DateFormat
import android.view.KeyEvent as AKeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin
import kotlin.random.Random

private const val MAX_APPS = 20

data class AppEntry(val label: String, val pkg: String)

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("linechertv", MODE_PRIVATE) }
    private var configured by mutableStateOf(false)
    private var slots by mutableStateOf(emptyList<String>())
    private var stars by mutableStateOf(false)
    private var reloadTick by mutableIntStateOf(0)
    private var homeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configured = prefs.getBoolean("configured", false)
        stars = prefs.getBoolean("stars", false)
        slots = prefs.getString("slots", "").orEmpty().split(",").filter { it.isNotBlank() }

        setContent {
            Root(
                pm = packageManager,
                selfPkg = packageName,
                configured = configured,
                slots = slots,
                stars = stars,
                reloadTick = reloadTick,
                homeTick = homeTick,
                onFinishSetup = { picked, starsOn -> finishSetup(picked, starsOn) },
                onSetSlot = { i, pkg -> updateSlots { it[i] = pkg } },
                onMove = { i, d -> updateSlots { l -> l[i] = l[i + d].also { l[i + d] = l[i] } } },
                onRedo = { redoSetup() },
                onLaunch = { launchApp(this, it) },
            )
        }
    }

    // Reload the installed-app list whenever we come back (picks up installs/uninstalls)
    override fun onResume() {
        super.onResume()
        reloadTick++
    }

    // Home pressed while we're already running: reset to the top
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homeTick++
    }

    private fun finishSetup(picked: List<String>, starsOn: Boolean) {
        slots = picked
        stars = starsOn
        configured = true
        prefs.edit()
            .putBoolean("configured", true)
            .putBoolean("stars", starsOn)
            .putString("slots", picked.joinToString(","))
            .apply()
    }

    private fun redoSetup() {
        configured = false
        prefs.edit().putBoolean("configured", false).apply()
    }

    private fun updateSlots(change: (MutableList<String>) -> Unit) {
        val next = slots.toMutableList().also(change)
        slots = next
        prefs.edit().putString("slots", next.joinToString(",")).apply() // saved immediately
    }

    private fun launchApp(ctx: Context, pkg: String) {
        val pm = ctx.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        runCatching { intent?.let { ctx.startActivity(it) } }
    }
}

fun loadApps(pm: PackageManager, selfPkg: String): List<AppEntry> {
    fun query(category: String) =
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)

    return (query(Intent.CATEGORY_LEANBACK_LAUNCHER) + query(Intent.CATEGORY_LAUNCHER))
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .distinctBy { it.pkg }
        .filter { it.pkg != selfPkg }
        .sortedBy { it.label.lowercase() }
}

// ───────────────────────── Root ─────────────────────────

@Composable
private fun Root(
    pm: PackageManager,
    selfPkg: String,
    configured: Boolean,
    slots: List<String>,
    stars: Boolean,
    reloadTick: Int,
    homeTick: Int,
    onFinishSetup: (List<String>, Boolean) -> Unit,
    onSetSlot: (Int, String) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRedo: () -> Unit,
    onLaunch: (String) -> Unit,
) {
    var apps by remember { mutableStateOf(emptyList<AppEntry>()) }
    LaunchedEffect(reloadTick) {
        apps = withContext(Dispatchers.Default) { loadApps(pm, selfPkg) } // off the main thread
    }

    // During setup the star toggle previews live, before it's saved
    var draftStars by remember(configured) { mutableStateOf(stars) }
    val showStars = if (configured) stars else draftStars

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (showStars) StarField()
        Column(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 40.dp)) {
            Header()
            Spacer(Modifier.height(24.dp))
            if (!configured) {
                Setup(
                    apps = apps,
                    stars = draftStars,
                    onStars = { draftStars = it },
                    onFinish = { picked -> onFinishSetup(picked, draftStars) },
                )
            } else {
                Home(slots, apps, homeTick, onLaunch, onSetSlot, onMove, onRedo)
            }
        }
    }
}

// ───────────────────────── Setup ─────────────────────────

@Composable
private fun Setup(
    apps: List<AppEntry>,
    stars: Boolean,
    onStars: (Boolean) -> Unit,
    onFinish: (List<String>) -> Unit,
) {
    var step by remember { mutableIntStateOf(0) } // 0 = how many, 1 = pick apps, 2 = stars
    var count by remember { mutableIntStateOf(5) }
    var picked by remember { mutableStateOf(emptyList<String>()) }

    // Back = one step backwards (never leaves the launcher)
    BackHandler {
        when (step) {
            2 -> { step = 1; picked = picked.dropLast(1) }
            1 -> if (picked.isNotEmpty()) picked = picked.dropLast(1) else step = 0
        }
    }

    when (step) {
        0 -> CountChooser(count, { count = it }) { step = 1 }

        1 -> {
            val available = apps.filter { it.pkg !in picked }
            // Fewer installed apps than requested: just move on with what we have
            LaunchedEffect(apps.isNotEmpty(), available.isEmpty()) {
                if (apps.isNotEmpty() && available.isEmpty()) step = 2
            }
            if (apps.isEmpty()) {
                BasicText("Loading apps...", style = mono(26, Color.Gray))
            } else {
                AppPicker(
                    title = "Pick app ${picked.size + 1} of $count",
                    items = available,
                    current = null,
                ) {
                    picked = picked + it.pkg
                    if (picked.size >= count) step = 2
                }
            }
        }

        else -> {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            Column {
                BasicText("Last thing (optional): a twinkling star background", style = mono(28, Color.White))
                Spacer(Modifier.height(20.dp))
                TextRow(
                    text = "Star background: " + if (stars) "ON" else "OFF",
                    modifier = Modifier.focusRequester(first),
                    onClick = { onStars(!stars) },
                )
                TextRow("Finish setup") { onFinish(picked) }
            }
        }
    }
}

@Composable
private fun CountChooser(count: Int, onCount: (Int) -> Unit, onConfirm: () -> Unit) {
    val fr = remember { FocusRequester() }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }

    Column {
        BasicText("How many apps do you want on your home screen?", style = mono(30, Color.White))
        Spacer(Modifier.height(16.dp))
        BasicText("Up/Down or number keys to change, OK to confirm", style = mono(22, Color.Gray))
        Spacer(Modifier.height(32.dp))
        BasicText(
            text = "<  $count  >",
            style = mono(56, Color.Black),
            modifier = Modifier
                .focusRequester(fr)
                .onPreviewKeyEvent { ev ->
                    val code = ev.nativeKeyEvent.keyCode
                    val isOk = code == AKeyEvent.KEYCODE_DPAD_CENTER || code == AKeyEvent.KEYCODE_ENTER
                    when (ev.type) {
                        KeyEventType.KeyDown -> when {
                            code == AKeyEvent.KEYCODE_DPAD_UP || code == AKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                onCount((count + 1).coerceAtMost(MAX_APPS)); true
                            }
                            code == AKeyEvent.KEYCODE_DPAD_DOWN || code == AKeyEvent.KEYCODE_DPAD_LEFT -> {
                                onCount((count - 1).coerceAtLeast(1)); true
                            }
                            code in AKeyEvent.KEYCODE_1..AKeyEvent.KEYCODE_9 -> {
                                onCount(code - AKeyEvent.KEYCODE_0); true
                            }
                            isOk -> {
                                if (ev.nativeKeyEvent.repeatCount == 0) pressed = true
                                true
                            }
                            else -> false
                        }
                        KeyEventType.KeyUp -> if (isOk) {
                            if (pressed) onConfirm()
                            pressed = false
                            true
                        } else false
                        else -> false
                    }
                }
                .focusable()
                .background(Color.White)
                .padding(horizontal = 32.dp, vertical = 12.dp),
        )
    }
}

/** Scrollable list of apps; OK picks one. Focus stays at the same spot after each pick. */
@Composable
private fun AppPicker(
    title: String,
    items: List<AppEntry>,
    current: String?,
    onPick: (AppEntry) -> Unit,
) {
    val start = remember { items.indexOfFirst { it.pkg == current }.coerceAtLeast(0) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = start)
    var focusIdx by remember { mutableIntStateOf(start) }
    var want by remember { mutableStateOf(true) }

    BasicText(title, style = mono(28, Color.Gray), modifier = Modifier.padding(bottom = 12.dp))
    LazyColumn(state = listState) {
        itemsIndexed(items, key = { _, a -> a.pkg }) { i, app ->
            val fr = remember { FocusRequester() }
            val target = focusIdx.coerceAtMost(items.size - 1)
            LaunchedEffect(want) {
                if (want && i == target) {
                    runCatching { fr.requestFocus() }
                    want = false
                }
            }
            TextRow(
                text = app.label + if (app.pkg == current) "   (current)" else "",
                modifier = Modifier.focusRequester(fr),
                onClick = {
                    focusIdx = i
                    want = true
                    onPick(app)
                },
            )
        }
    }
}

// ───────────────────────── Home ─────────────────────────

private sealed interface Mode {
    object Browse : Mode
    class Menu(val i: Int) : Mode
    class Change(val i: Int) : Mode
}

@Composable
private fun Home(
    slots: List<String>,
    apps: List<AppEntry>,
    homeTick: Int,
    onLaunch: (String) -> Unit,
    onSetSlot: (Int, String) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRedo: () -> Unit,
) {
    var mode by remember { mutableStateOf<Mode>(Mode.Browse) }
    var focusIdx by remember { mutableIntStateOf(0) }
    var wantFocus by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }

    fun backToList(index: Int) {
        focusIdx = index
        mode = Mode.Browse
        wantFocus = true
    }

    // Home is the root: Back never exits, it only closes the menu/picker
    BackHandler { if (mode !is Mode.Browse) backToList(focusIdx) }

    // Home button pressed: back to the top
    LaunchedEffect(homeTick) {
        if (homeTick > 0) {
            focusIdx = 0
            mode = Mode.Browse
            listState.scrollToItem(0)
            wantFocus = true
        }
    }

    when (val m = mode) {
        is Mode.Menu -> {
            val label = byPkg[slots.getOrNull(m.i)]?.label ?: "Empty slot"
            SlotMenu(
                title = label,
                canUp = m.i > 0,
                canDown = m.i < slots.size - 1,
                onChange = { mode = Mode.Change(m.i) },
                onUp = { onMove(m.i, -1); backToList(m.i - 1) },
                onDown = { onMove(m.i, 1); backToList(m.i + 1) },
                onRedo = onRedo,
                onCancel = { backToList(m.i) },
            )
        }

        is Mode.Change -> {
            val others = slots.filterIndexed { idx, _ -> idx != m.i }.toSet()
            AppPicker(
                title = "Choose the app for slot ${m.i + 1}",
                items = apps.filter { it.pkg !in others },
                current = slots.getOrNull(m.i),
            ) {
                onSetSlot(m.i, it.pkg)
                backToList(m.i)
            }
        }

        Mode.Browse -> LazyColumn(state = listState) {
            itemsIndexed(slots) { i, pkg ->
                val app = byPkg[pkg]
                val fr = remember { FocusRequester() }
                LaunchedEffect(wantFocus) {
                    if (wantFocus && i == focusIdx) {
                        runCatching { fr.requestFocus() }
                        wantFocus = false // consume, so scrolling later never steals focus
                    }
                }
                TextRow(
                    text = app?.label ?: "[ empty - press OK to choose an app ]",
                    modifier = Modifier.focusRequester(fr),
                    dim = app == null,
                    onLongPress = { focusIdx = i; mode = Mode.Menu(i) },
                    onClick = {
                        focusIdx = i
                        if (app != null) onLaunch(pkg) else mode = Mode.Change(i)
                    },
                )
            }
        }
    }
}

@Composable
private fun SlotMenu(
    title: String,
    canUp: Boolean,
    canDown: Boolean,
    onChange: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRedo: () -> Unit,
    onCancel: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column {
        BasicText(title, style = mono(28, Color.Gray), modifier = Modifier.padding(bottom = 12.dp))
        TextRow("Change app", Modifier.focusRequester(first), onClick = onChange)
        if (canUp) TextRow("Move up", onClick = onUp)
        if (canDown) TextRow("Move down", onClick = onDown)
        TextRow("Redo setup (number of apps, stars)", onClick = onRedo)
        TextRow("Cancel", onClick = onCancel)
    }
}

// ───────────────────────── Bits ─────────────────────────

@Composable
private fun Header() {
    val ctx = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L + 50L) // wake right after the minute changes
        }
    }
    val fmt = remember {
        val pattern = if (DateFormat.is24HourFormat(ctx)) "EEE d MMM   HH:mm" else "EEE d MMM   h:mm a"
        SimpleDateFormat(pattern, Locale.getDefault())
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        BasicText("linecherTV", style = mono(30, Color.White))
        BasicText(fmt.format(Date(now)), style = mono(30, Color.Gray))
    }
}

private class Star(val x: Float, val y: Float, val r: Float, val phase: Double, val speed: Double)

/** Cheap twinkling starfield: ~70 dots redrawn at ~20 fps, no images. */
@Composable
private fun StarField() {
    val stars = remember {
        val rnd = Random(7)
        List(70) {
            Star(
                x = rnd.nextFloat(), y = rnd.nextFloat(),
                r = 0.8f + rnd.nextFloat() * 1.8f,
                phase = rnd.nextDouble() * 6.28,
                speed = 0.6 + rnd.nextDouble() * 1.6,
            )
        }
    }
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(50)
            ms += 50
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t = ms / 1000.0 // read inside draw scope: redraws only, no recomposition
        for (s in stars) {
            val a = 0.2f + 0.8f * (0.5f + 0.5f * sin(t * s.speed + s.phase).toFloat())
            drawCircle(
                color = Color.White.copy(alpha = a),
                radius = s.r.dp.toPx(),
                center = Offset(s.x * size.width, s.y * size.height),
            )
        }
    }
}

private fun mono(size: Int, color: Color) =
    TextStyle(fontFamily = FontFamily.Monospace, fontSize = size.sp, color = color)

/**
 * One focusable line of text.
 * OK short-press = onClick, OK hold = onLongPress (if given).
 */
@Composable
private fun TextRow(
    text: String,
    modifier: Modifier = Modifier,
    dim: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var longDone by remember { mutableStateOf(false) }

    BasicText(
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = mono(26, if (focused) Color.Black else if (dim) Color.Gray else Color.White),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                val code = ev.nativeKeyEvent.keyCode
                if (code != AKeyEvent.KEYCODE_DPAD_CENTER && code != AKeyEvent.KEYCODE_ENTER) {
                    return@onPreviewKeyEvent false
                }
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        val repeat = ev.nativeKeyEvent.repeatCount
                        if (repeat == 0) pressed = true // only count presses that started on this row
                        if (onLongPress != null && repeat == 1 && pressed && !longDone) {
                            longDone = true
                            onLongPress()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        if (pressed && !longDone) onClick()
                        pressed = false
                        longDone = false
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .background(if (focused) Color.White else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}
