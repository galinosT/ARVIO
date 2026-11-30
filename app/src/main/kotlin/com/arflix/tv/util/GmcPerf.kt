package com.arflix.tv.util

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/*
 * GMC Test: "Debug απόδοσης" — a per-box switch (Settings → Interface), off by default. While on,
 * the box measures every frame on screen and every move on Home, and sends the results to the
 * gmc-server (POST /v1/debug, event "perf"; read with GET /v1/debug?format=text).
 *
 * Per frame (Android FrameMetrics, API 24+): total time and where it went — input, animation,
 * measure/layout, draw (composition + recording), sync/upload, GPU command issue, buffer swap,
 * GPU work (API 31+) — and the wait before the frame started.
 * Per Home move (a window from the key press to the next move or 1 s later): frames, dropped /
 * late frames, the longest gap between frames, the slowest frame and its breakdown, main-thread
 * messages over 24 ms (what ran), pictures loaded (memory / disk / network, decode time), how
 * many times the Home layer, the rows and the cards were recomposed, and garbage collections.
 * With it, the box's display mode, memory and the active effects and experiment.
 *
 * "Πείραμα απόδοσης" turns single effects off (ambient background, shadows, glass, picture
 * fade, or all of them) so the same moves can be compared on the same box without a new build.
 *
 * Nothing is measured or sent while the switch is off; the counters cost one volatile read.
 */
object GmcPerf {
    private const val TAG = "GmcPerf"
    private const val PREFS = "gmc_local"
    private const val KEY_ON = "perf_debug"
    private const val KEY_EXPERIMENT = "perf_experiment"
    private const val WINDOW_MAX_NS = 1_000_000_000L
    private const val SETTLE_NS = 200_000_000L
    private const val LONG_MESSAGE_MS = 24
    private const val MAX_FRAMES = 4_000
    private const val REPORT_LINES = 20
    private const val REPORT_AFTER_MS = 60_000L
    private const val MAX_TRACE_CHARS = 19_000

    enum class Experiment(val label: String) {
        NONE("Κανένα"),
        NO_AMBIENT("Χωρίς φόντο"),
        NO_SHADOWS("Χωρίς σκιές"),
        NO_GLASS("Χωρίς γυαλί"),
        NO_FADE("Χωρίς fade εικόνων"),
        PLAIN("Όλα κλειστά"),
    }

    var experiment by mutableStateOf(Experiment.NONE)
        private set
    /** Last move's result, for the small overlay on Home. */
    var lastLine by mutableStateOf<String?>(null)
        private set
    var enabled by mutableStateOf(false)
        private set

    val noAmbient get() = experiment == Experiment.NO_AMBIENT || experiment == Experiment.PLAIN
    val noShadows get() = experiment == Experiment.NO_SHADOWS || experiment == Experiment.PLAIN
    val noGlass get() = experiment == Experiment.NO_GLASS || experiment == Experiment.PLAIN
    val noFade get() = experiment == Experiment.NO_FADE || experiment == Experiment.PLAIN

    @Volatile private var active = false
    private var loaded = false
    private lateinit var appContext: Context

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(KEY_ON, false)
        experiment = Experiment.values().firstOrNull { it.name == prefs.getString(KEY_EXPERIMENT, null) } ?: Experiment.NONE
    }

    fun setEnabled(context: Context, on: Boolean) {
        load(context)
        enabled = on
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        if (!on) lastLine = null
    }

    fun cycleExperiment(context: Context) {
        load(context)
        experiment = Experiment.values()[(experiment.ordinal + 1) % Experiment.values().size]
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_EXPERIMENT, experiment.name).apply()
        if (active) event("experiment → ${experiment.label}")
    }

    // ---- Recomposition counters (called from composable bodies) ---------------------------

    val layerCompositions = AtomicInteger()
    val rowCompositions = AtomicInteger()
    val cardCompositions = AtomicInteger()

    fun countLayer() { if (active) layerCompositions.incrementAndGet() }
    fun countRow() { if (active) rowCompositions.incrementAndGet() }
    fun countCard() { if (active) cardCompositions.incrementAndGet() }

    /**
     * Why a composable recomposed: which of its inputs changed since its last composition.
     * "name" = the value changed; "name~" = a new but equal instance (an unstable input);
     * "state" = no input changed, so its own state did; "new" = first composition.
     */
    class Why(private val names: Array<String>) {
        private var prev: Array<out Any?>? = null
        fun diff(vararg cur: Any?): String {
            val p = prev
            prev = cur
            if (p == null) return "new"
            val changed = names.indices.mapNotNull { i ->
                val a = p[i]; val b = cur[i]
                when {
                    a === b -> null
                    a == b -> if (a is Number || a is Boolean || a is String || a is Enum<*> ||
                        a!!.javaClass.name.startsWith("androidx.compose.ui.unit.")) null else names[i] + "~"
                    else -> names[i]
                }
            }
            return if (changed.isEmpty()) "state" else changed.joinToString("+")
        }
    }

    val isActive: Boolean get() = active

    /** A recomposition of [who] (a Home row or the rows layer) and why ([Why.diff]). */
    fun recomposed(who: String, why: String) {
        if (!active) return
        if (who != "layer") rowCompositions.incrementAndGet()
        val now = System.nanoTime()
        perfHandler?.post {
            whys.addLast(Event(now, "$who:$why"))
            while (whys.size > 400) whys.removeFirst()
        }
    }

    // ---- Collected data (touched only on the perf thread, except where noted) --------------

    private class Frame(
        val vsyncNs: Long, val totalMs: Float, val delayMs: Float, val inputMs: Float, val animMs: Float,
        val layoutMs: Float, val drawMs: Float, val syncMs: Float, val cmdMs: Float, val swapMs: Float,
        val gpuMs: Float, val deadlineMs: Float, val firstFrame: Boolean,
    )

    private class Message(val endNs: Long, val ms: Long, val what: String, val samples: List<String>)
    private class Image(val endNs: Long, val source: String, val totalMs: Long, val decodeMs: Long, val what: String)
    private class Event(val ns: Long, val what: String)

    private class Counters(val layer: Int, val rows: Int, val cards: Int, val gcCount: Long, val gcMs: Long, val blockingGc: Long)

    private class Move(
        val startNs: Long, val kind: String, val label: String, val counters: Counters,
        val experiment: Experiment, val effectsFull: Boolean,
    ) {
        var endNs = startNs + WINDOW_MAX_NS
        var endCounters: Counters? = null
        var done = false
    }

    private val frames = ArrayDeque<Frame>()
    private val messages = ArrayDeque<Message>()
    private val images = ArrayDeque<Image>()
    private val events = ArrayDeque<Event>()
    private val whys = ArrayDeque<Event>()
    private val moves = ArrayList<Move>()
    private val pending = ArrayList<String>()
    private val stats = LinkedHashMap<String, IntArray>() // kind -> [moves, janky moves, dropped, stall>50ms]
    private var droppedReports = 0
    private var firstPendingAt = 0L
    private var refreshHz = 60f

    private var thread: HandlerThread? = null
    private var perfHandler: Handler? = null
    private var window: Window? = null
    private var frameListener: Window.OnFrameMetricsAvailableListener? = null
    private var lastKeyNs = 0L
    private var lastKeyName = ""

    // ---- Lifecycle ---------------------------------------------------------------------------

    fun attach(activity: Activity) {
        load(activity)
        if (!enabled || active) return
        val t = HandlerThread("gmc-perf").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        perfHandler = handler
        refreshHz = runCatching {
            @Suppress("DEPRECATION") activity.windowManager.defaultDisplay.refreshRate
        }.getOrDefault(60f).takeIf { it > 1f } ?: 60f
        if (Build.VERSION.SDK_INT >= 24) {
            val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
                val frame = readFrame(metrics)
                if (dropped > 0) droppedReports += dropped
                frames.addLast(frame)
                while (frames.size > MAX_FRAMES) frames.removeFirst()
            }
            runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, handler) }
                .onSuccess { window = activity.window; frameListener = listener }
        }
        installMainLooperWatch()
        active = true
        handler.post { sendDeviceReport(activity) }
        Log.i(TAG, "attached")
    }

    fun detach() {
        if (!active) return
        active = false
        val w = window
        val l = frameListener
        if (Build.VERSION.SDK_INT >= 24 && w != null && l != null) runCatching { w.removeOnFrameMetricsAvailableListener(l) }
        window = null
        frameListener = null
        Looper.getMainLooper().setMessageLogging(null)
        val handler = perfHandler
        val t = thread
        handler?.post {
            moves.filter { !it.done }.forEach { finish(it) }
            flush(force = true)
            t?.quitSafely()
        }
        perfHandler = null
        thread = null
    }

    // ---- Inputs from the app -------------------------------------------------------------------

    /** Every key on Home (called from the Netflix Home key handler). */
    fun noteKey(name: String) {
        if (!active) return
        lastKeyNs = System.nanoTime()
        lastKeyName = name
    }

    /** A move on Home: focus went from one place to another. Starts a measuring window. */
    fun move(kind: String, label: String) {
        if (!active) return
        val now = System.nanoTime()
        val start = if (now - lastKeyNs in 0..300_000_000L) lastKeyNs else now
        val counters = counters()
        val exp = experiment
        val full = runCatching { com.arflix.tv.ui.components.GmcLook.isFull(appContext) }.getOrDefault(true)
        val key = if (start == lastKeyNs) lastKeyName else ""
        perfHandler?.post {
            val move = Move(start, kind, "$key $label".trim(), counters, exp, full)
            moves.lastOrNull { !it.done }?.let { previous ->
                if (previous.endNs > start) previous.endNs = start
                previous.endCounters = counters
                scheduleFinish(previous)
            }
            moves += move
            scheduleFinish(move)
        }
    }

    /** Something that happened on Home besides a move (ambient change, hero rotation, …). */
    fun event(what: String) {
        if (!active) return
        val now = System.nanoTime()
        perfHandler?.post {
            events.addLast(Event(now, what))
            while (events.size > 400) events.removeFirst()
        }
    }

    /** A finished picture load (from the image loader's event listener, any thread). */
    fun image(source: String, totalMs: Long, decodeMs: Long, what: String) {
        if (!active) return
        val now = System.nanoTime()
        perfHandler?.post {
            images.addLast(Image(now, source, totalMs, decodeMs, what))
            while (images.size > 600) images.removeFirst()
        }
    }

    /** Coil event listener factory: measures loads only while the switch is on. */
    val imageListenerFactory = coil.EventListener.Factory { request ->
        if (!active) coil.EventListener.NONE else ImageListener(request.data.toString())
    }

    private class ImageListener(private val what: String) : coil.EventListener {
        private val started = SystemClock.elapsedRealtime()
        private var decodeStart = 0L
        private var decodeMs = 0L
        override fun decodeStart(request: coil.request.ImageRequest, decoder: coil.decode.Decoder, options: coil.request.Options) {
            decodeStart = SystemClock.elapsedRealtime()
        }
        override fun decodeEnd(request: coil.request.ImageRequest, decoder: coil.decode.Decoder, options: coil.request.Options, result: coil.decode.DecodeResult?) {
            if (decodeStart > 0) decodeMs = SystemClock.elapsedRealtime() - decodeStart
        }
        override fun onSuccess(request: coil.request.ImageRequest, result: coil.request.SuccessResult) {
            val source = when (result.dataSource) {
                coil.decode.DataSource.MEMORY_CACHE -> "mem"
                coil.decode.DataSource.MEMORY -> "mem"
                coil.decode.DataSource.DISK -> "disk"
                coil.decode.DataSource.NETWORK -> "net"
            }
            image(source, SystemClock.elapsedRealtime() - started, decodeMs, shortUrl(what))
        }
    }

    // ---- Measuring -------------------------------------------------------------------------------

    @androidx.annotation.RequiresApi(24)
    private fun readFrame(m: FrameMetrics): Frame {
        fun ms(id: Int): Float = runCatching { m.getMetric(id) / 1_000_000f }.getOrDefault(0f)
        val vsync = if (Build.VERSION.SDK_INT >= 26) m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) else System.nanoTime()
        val gpu = if (Build.VERSION.SDK_INT >= 31) ms(FrameMetrics.GPU_DURATION) else 0f
        val deadline = if (Build.VERSION.SDK_INT >= 31) ms(FrameMetrics.DEADLINE) else 0f
        return Frame(
            vsyncNs = vsync,
            totalMs = ms(FrameMetrics.TOTAL_DURATION),
            delayMs = ms(FrameMetrics.UNKNOWN_DELAY_DURATION),
            inputMs = ms(FrameMetrics.INPUT_HANDLING_DURATION),
            animMs = ms(FrameMetrics.ANIMATION_DURATION),
            layoutMs = ms(FrameMetrics.LAYOUT_MEASURE_DURATION),
            drawMs = ms(FrameMetrics.DRAW_DURATION),
            syncMs = ms(FrameMetrics.SYNC_DURATION),
            cmdMs = ms(FrameMetrics.COMMAND_ISSUE_DURATION),
            swapMs = ms(FrameMetrics.SWAP_BUFFERS_DURATION),
            gpuMs = gpu,
            deadlineMs = deadline,
            firstFrame = m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L,
        )
    }

    /** Main-thread messages over [LONG_MESSAGE_MS]: what ran on the UI thread besides frames. */
    @Volatile private var msgStartNs = 0L
    @Volatile private var msgSamples: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
    private val hotPhases = LinkedHashMap<String, Int>()
    private val hotApp = LinkedHashMap<String, Int>()
    private val hotTop = LinkedHashMap<String, Int>()

    private fun installMainLooperWatch() {
        var what = ""
        Looper.getMainLooper().setMessageLogging { line ->
            if (line.startsWith(">>>>> Dispatching")) {
                msgSamples = java.util.Collections.synchronizedList(ArrayList())
                msgStartNs = System.nanoTime()
                what = line
            } else if (line.startsWith("<<<<< Finished") && msgStartNs != 0L) {
                val end = System.nanoTime()
                val ms = (end - msgStartNs) / 1_000_000
                msgStartNs = 0L
                if (ms >= LONG_MESSAGE_MS) {
                    val label = describeMessage(what)
                    val samples = synchronized(msgSamples) { msgSamples.toList() }
                    perfHandler?.post {
                        messages.addLast(Message(end, ms, label, samples))
                        while (messages.size > 400) messages.removeFirst()
                    }
                }
            }
        }
        perfHandler?.postDelayed(sampler, SAMPLE_EVERY_MS)
    }

    private const val SAMPLE_AFTER_NS = 30_000_000L
    private const val SAMPLE_EVERY_MS = 10L
    private const val MAX_SAMPLES = 12

    /**
     * Every 10 ms on the perf thread: when the main thread has been in one message for over 30 ms,
     * a sample of what it is running (phase, the app frame, the top frame).
     */
    private val sampler = object : Runnable {
        override fun run() {
            if (!active) return
            val start = msgStartNs
            if (start != 0L && System.nanoTime() - start > SAMPLE_AFTER_NS) {
                val list = msgSamples
                if (list.size < MAX_SAMPLES) {
                    val stack = runCatching { Looper.getMainLooper().thread.stackTrace }.getOrNull()
                    if (stack != null && msgStartNs == start) {
                        val sig = stackSignature(stack)
                        list.add(sig)
                    }
                }
            }
            perfHandler?.postDelayed(this, SAMPLE_EVERY_MS)
        }
    }

    /** "phase | app File.method:line | top Class.method" for one main-thread stack. */
    internal fun stackSignature(stack: Array<StackTraceElement>): String {
        val names = stack.map { it.className + "." + it.methodName }
        // From the outside in: the first place that says what kind of work this is.
        val phase = when {
            names.any { it.contains("Prefetch", ignoreCase = true) } -> "prefetch"
            names.any { it.contains("Recomposer") || it.contains("ComposerImpl") || it.contains("recompose", true) } -> "compose"
            names.any { it.contains("MeasureAndLayoutDelegate") || it.contains("LayoutNode.remeasure") || it.contains("onMeasure") || it.contains(".measure") } -> "layout"
            names.any { it.contains("dispatchDraw") || it.contains("RenderNode") || it.contains(".draw") || it.contains("Draw") } -> "draw"
            names.any { it.contains("coil.") } -> "image"
            names.any { it.contains("kotlinx.coroutines") } -> "coroutine"
            else -> "other"
        }
        val app = stack.firstOrNull { it.className.startsWith("com.arflix") }?.let {
            "${it.fileName ?: it.className.substringAfterLast('.')}:${it.lineNumber} ${it.methodName}"
        } ?: "-"
        val top = stack.firstOrNull()?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "-"
        return "$phase | $app | $top"
    }

    /** ">>>>> Dispatching to Handler (android.view.Choreographer$FrameHandler) {…} xyz: 0" → short. */
    internal fun describeMessage(line: String): String {
        val handler = Regex("\\(([^)]+)\\)").find(line)?.groupValues?.get(1)?.substringAfterLast('.') ?: "?"
        val callback = line.substringAfter("} ", "").substringBeforeLast(':').trim()
        val cb = callback.substringAfterLast('.').take(60)
        return if (cb.isBlank() || cb == "null") handler else "$handler/$cb"
    }

    private fun counters(): Counters {
        fun stat(name: String): Long = runCatching { android.os.Debug.getRuntimeStat(name)?.toLong() ?: 0L }.getOrDefault(0L)
        return Counters(
            layerCompositions.get(), rowCompositions.get(), cardCompositions.get(),
            if (Build.VERSION.SDK_INT >= 23) stat("art.gc.gc-count") else 0L,
            if (Build.VERSION.SDK_INT >= 23) stat("art.gc.gc-time") else 0L,
            if (Build.VERSION.SDK_INT >= 23) stat("art.gc.blocking-gc-count") else 0L,
        )
    }

    private fun scheduleFinish(move: Move) {
        val handler = perfHandler ?: return
        handler.removeCallbacksAndMessages(move)
        val delayMs = ((move.endNs + SETTLE_NS - System.nanoTime()) / 1_000_000).coerceAtLeast(0)
        handler.postAtTime({ finish(move) }, move, SystemClock.uptimeMillis() + delayMs)
    }

    private fun finish(move: Move) {
        if (move.done) return
        move.done = true
        val end = move.endCounters ?: counters()
        val period = 1000f / refreshHz
        val inWindow = frames.filter { it.vsyncNs in move.startNs until move.endNs }
        val budget = period * 1.0f
        // A frame is late when it took longer than its deadline (API 31) or than one refresh.
        val late = inWindow.filter { f -> f.totalMs > (if (f.deadlineMs > 0f) f.deadlineMs else budget) }
        // Gaps: consecutive frames more than 1.5 refreshes apart = refreshes with no new frame.
        var maxGapMs = 0f
        var missed = 0
        inWindow.zipWithNext { a, b ->
            val gap = (b.vsyncNs - a.vsyncNs) / 1_000_000f
            if (gap > maxGapMs) maxGapMs = gap
            if (gap > period * 1.5f) missed += (gap / period).toInt() - 1
        }
        val startGapMs = inWindow.firstOrNull()?.let { (it.vsyncNs - move.startNs) / 1_000_000f } ?: -1f
        val worst = inWindow.maxByOrNull { it.totalMs }
        val msgs = messages.filter { it.endNs in move.startNs..move.endNs }.sortedByDescending { it.ms }
        val imgs = images.filter { it.endNs in move.startNs..move.endNs }
        val evs = events.filter { it.ns in move.startNs..move.endNs }
        val why = whys.filter { it.ns in move.startNs..move.endNs }
        val f1 = { v: Float -> String.format(Locale.US, "%.0f", v) }

        val line = buildString {
            append(clock(move.startNs)).append(' ').append(move.kind).append(' ').append(move.label)
            if (move.experiment != Experiment.NONE) append(" [exp ").append(move.experiment.label).append(']')
            if (!move.effectsFull) append(" [lite]")
            append(" | ").append(inWindow.size).append("f")
            append(", late ").append(late.size)
            append(", missed ").append(missed)
            append(", gap max ").append(f1(maxGapMs)).append("ms")
            if (startGapMs >= 0) append(", 1st frame +").append(f1(startGapMs)).append("ms")
            worst?.let { w ->
                append(" | worst ").append(f1(w.totalMs)).append("ms (")
                append("wait ").append(f1(w.delayMs)).append(" in ").append(f1(w.inputMs))
                append(" anim ").append(f1(w.animMs)).append(" layout ").append(f1(w.layoutMs))
                append(" draw ").append(f1(w.drawMs)).append(" sync ").append(f1(w.syncMs))
                append(" gpu-cmd ").append(f1(w.cmdMs)).append(" swap ").append(f1(w.swapMs))
                if (w.gpuMs > 0f) append(" gpu ").append(f1(w.gpuMs))
                append(')')
            }
            if (late.size >= 2) {
                append(" | late avg: layout ").append(f1(late.map { it.layoutMs }.average().toFloat()))
                append(" draw ").append(f1(late.map { it.drawMs }.average().toFloat()))
                append(" sync ").append(f1(late.map { it.syncMs }.average().toFloat()))
                append(" gpu-cmd ").append(f1(late.map { it.cmdMs }.average().toFloat()))
                if (late.any { it.gpuMs > 0f }) append(" gpu ").append(f1(late.map { it.gpuMs }.average().toFloat()))
            }
            append(" | recompose layer ").append(end.layer - move.counters.layer)
            append(" rows ").append(end.rows - move.counters.rows)
            append(" cards ").append(end.cards - move.counters.cards)
            if (end.gcCount > move.counters.gcCount) {
                append(" | gc ").append(end.gcCount - move.counters.gcCount)
                append(" (").append(end.gcMs - move.counters.gcMs).append("ms")
                if (end.blockingGc > move.counters.blockingGc) append(", blocking ").append(end.blockingGc - move.counters.blockingGc)
                append(')')
            }
            if (msgs.isNotEmpty()) {
                append(" | main ").append(msgs.take(3).joinToString(", ") { "${it.ms}ms ${it.what}" })
                val samples = msgs.flatMap { it.samples }
                if (samples.isNotEmpty()) {
                    append(" | samples ").append(samples.size).append(": ")
                    append(samples.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3)
                        .joinToString(" ; ") { "${it.value}× ${it.key}" })
                }
                samples.forEach { sig ->
                    val parts = sig.split(" | ")
                    hotPhases.merge(parts.getOrElse(0) { "?" }, 1, Int::plus)
                    hotApp.merge(parts.getOrElse(1) { "-" }, 1, Int::plus)
                    hotTop.merge(parts.getOrElse(2) { "-" }, 1, Int::plus)
                }
            }
            if (imgs.isNotEmpty()) {
                val bySource = imgs.groupingBy { it.source }.eachCount()
                append(" | img ").append(bySource.entries.joinToString(" ") { "${it.value} ${it.key}" })
                val slowDecode = imgs.maxByOrNull { it.decodeMs }
                if (slowDecode != null && slowDecode.decodeMs > 0) append(", decode max ").append(slowDecode.decodeMs).append("ms")
            }
            if (evs.isNotEmpty()) append(" | ").append(evs.joinToString(", ") { it.what })
            if (why.isNotEmpty()) append(" | why ").append(why.joinToString(", ") { it.what })
        }
        pending += line
        if (pending.size == 1) firstPendingAt = SystemClock.elapsedRealtime()
        val s = stats.getOrPut(move.kind + (if (move.experiment != Experiment.NONE) " [${move.experiment.label}]" else "")) { IntArray(4) }
        s[0]++
        if (late.isNotEmpty() || missed > 0) s[1]++
        s[2] += missed
        if (maxGapMs > 50f) s[3]++
        lastLine = "${move.kind}: ${inWindow.size} καρέ · ${late.size} αργά · ${missed} χαμένα · max κενό ${f1(maxGapMs)}ms"
        flush(force = false)
    }

    private fun flush(force: Boolean) {
        if (pending.isEmpty()) return
        val due = force || pending.size >= REPORT_LINES ||
            SystemClock.elapsedRealtime() - firstPendingAt >= REPORT_AFTER_MS
        if (!due) return
        val lines = pending.toList()
        pending.clear()
        val summary = buildString {
            append("refresh ").append(String.format(Locale.US, "%.0f", refreshHz)).append("Hz")
            if (droppedReports > 0) append(" · frame reports dropped ").append(droppedReports)
            fun top(map: Map<String, Int>, n: Int) = map.entries.sortedByDescending { it.value }.take(n)
                .joinToString("; ") { "${it.value}× ${it.key}" }
            if (hotPhases.isNotEmpty()) {
                append("\nmain-thread samples by phase: ").append(top(hotPhases, 6))
                append("\nby app code: ").append(top(hotApp, 8))
                append("\nby top frame: ").append(top(hotTop, 6))
            }
            stats.forEach { (kind, s) ->
                append("\n").append(kind).append(": ").append(s[0]).append(" moves, ")
                append(s[1]).append(" with late/missed frames, ").append(s[2]).append(" missed frames, ")
                append(s[3]).append(" with a gap > 50ms")
            }
        }
        var trace = lines.joinToString("\n")
        if (trace.length > MAX_TRACE_CHARS) trace = trace.takeLast(MAX_TRACE_CHARS)
        send("perf", summary, trace)
    }

    private fun sendDeviceReport(activity: Activity) {
        val am = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val display = runCatching {
            @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
        }.getOrNull()
        val mode = if (Build.VERSION.SDK_INT >= 23) display?.mode else null
        val metrics = activity.resources.displayMetrics
        val imageCache = runCatching { coil.Coil.imageLoader(activity).memoryCache }.getOrNull()
        val detail = buildString {
            append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · Android ").append(Build.VERSION.RELEASE)
            append(" (API ").append(Build.VERSION.SDK_INT).append(")")
            append("\ndisplay ")
            mode?.let { append(it.physicalWidth).append('x').append(it.physicalHeight).append(" @ ").append(String.format(Locale.US, "%.2f", it.refreshRate)).append("Hz") }
            append(" · app window ").append(metrics.widthPixels).append('x').append(metrics.heightPixels)
            append(" · ").append(metrics.densityDpi).append("dpi")
            if (Build.VERSION.SDK_INT >= 23) {
                append("\nmodes: ").append(display?.supportedModes?.joinToString(" ") {
                    "${it.physicalWidth}x${it.physicalHeight}@${String.format(Locale.US, "%.0f", it.refreshRate)}"
                } ?: "?")
            }
            append("\nRAM ").append(mem.totalMem / (1024 * 1024)).append("MB, free ").append(mem.availMem / (1024 * 1024))
            append("MB, low-RAM ").append(am.isLowRamDevice).append(", heap class ").append(am.memoryClass)
            append("MB/large ").append(am.largeMemoryClass).append("MB, cores ").append(Runtime.getRuntime().availableProcessors())
            append(", ABI ").append(Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
            imageCache?.let { append("\nimage memory cache ").append(it.size / 1024 / 1024).append("/").append(it.maxSize / 1024 / 1024).append("MB") }
            append("\neffects ").append(com.arflix.tv.ui.components.GmcLook.summary(activity))
            append(" · experiment ").append(experiment.label)
            append(" · snappy ").append(runCatching { com.arflix.tv.ui.screens.home.GmcHomeMotion.isEnabled(activity) }.getOrDefault(false))
            append(" · hw accel ").append(activity.window.decorView.isHardwareAccelerated)
        }
        send("perf-device", detail, "")
    }

    // ---- Sending ---------------------------------------------------------------------------------

    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    }

    private fun send(event: String, detail: String, trace: String) {
        val context = appContext
        val config = com.arflix.tv.ui.screens.player.subtitles.GmcSubtitleMemory.config(context) ?: run {
            Log.w(TAG, "no gmc-server configured; $event not sent")
            return
        }
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        val body = JSONObject().apply {
            put("device", com.arflix.tv.ui.screens.player.subtitles.GmcPlayLog.deviceLabel(context))
            put("title", "Home perf · GMC $version")
            put("event", event)
            put("detail", detail.take(2000))
            put("trace", trace)
        }
        // On the perf thread; a slow server only delays the next report.
        runCatching {
            val request = Request.Builder()
                .url(config.baseUrl.trimEnd('/') + "/v1/debug")
                .header("Authorization", "Bearer ${config.token}")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { if (!it.isSuccessful) error("HTTP ${it.code}") }
        }.onFailure { Log.w(TAG, "send failed: ${it.message}") }
    }

    // ---- Helpers -------------------------------------------------------------------------------------

    private val bootWallOffsetMs: Long get() = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    private fun clock(ns: Long): String {
        // System.nanoTime and elapsedRealtime share the monotonic clock closely enough for a label.
        val wall = bootWallOffsetMs + (SystemClock.elapsedRealtime() - (System.nanoTime() - ns) / 1_000_000)
        return java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(java.util.Date(wall))
    }

    private fun shortUrl(url: String): String = url.substringAfterLast('/').take(40)
}
