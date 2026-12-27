package com.arflix.tv.ui.screens.player

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.arflix.tv.BuildConfig
import com.arflix.tv.ui.screens.player.subtitles.GmcPlayLog
import com.arflix.tv.ui.screens.player.subtitles.GmcSubtitleMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/*
 * GMC Test: where the time goes between choosing a source and the first picture, with the new
 * (ARVIO #1253) and the old way of starting on the same box. Every playback takes the next
 * [Mode] by itself; the result shows on screen and goes to the gmc-server (POST /v1/debug,
 * event "start"), also when the player was left before a picture came. No links or host names
 * are sent. The normal GMC always runs [Mode.NEW], without measuring.
 */
internal object GmcStart {
    /** What each part of #1253 does here: [slots] subtitles join later, [pins] redirects kept, [share] searches joined and subtitles asked early. */
    enum class Mode(val label: String, val slots: Boolean, val pins: Boolean, val share: Boolean) {
        OLD("Α παλιός τρόπος", false, false, false),
        NEW("Β νέος τρόπος", true, true, true),
        NO_SLOTS("Γ νέος, υπότιτλοι όπως πριν", false, true, true),
        NO_PINS("Δ νέος, links όπως πριν", true, false, true),
    }

    private const val TAG = "GmcStart"
    private const val PREFS = "gmc_local"
    private const val KEY_NEXT = "start_mode_next"

    val active: Boolean = BuildConfig.APPLICATION_ID.endsWith(".cloudtest")

    @Volatile var mode: Mode = Mode.NEW
        private set

    private var token = 0L
    private var startedAt = 0L
    private var closed = true
    private val marks = ArrayList<Pair<String, Long>>()

    /** A playback was asked for. The returned token closes it in [finish]. */
    fun begin(context: Context): Long {
        if (!active) return 0L
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val next = prefs.getInt(KEY_NEXT, 0).mod(Mode.entries.size)
            prefs.edit().putInt(KEY_NEXT, (next + 1) % Mode.entries.size).apply()
            mode = Mode.entries[next]
            startedAt = SystemClock.elapsedRealtime()
            closed = false
            marks.clear()
            return ++token
        }
    }

    fun mark(name: String) {
        if (!active) return
        synchronized(this) {
            if (!closed && marks.size < 60) marks += name to (SystemClock.elapsedRealtime() - startedAt)
        }
    }

    /** Ends the measurement once and sends it. Returns the line to show, or null when already closed. */
    fun finish(context: Context, forToken: Long, result: String, title: String, detail: String): String? {
        if (!active) return null
        val total: Long
        val steps: String
        val usedMode: Mode
        synchronized(this) {
            if (closed || forToken != token) return null
            closed = true
            total = SystemClock.elapsedRealtime() - startedAt
            steps = marks.joinToString(" > ") { (name, at) -> "$name=$at" }
            usedMode = mode
        }
        val line = "%s · %.1f″".format(Locale.US, usedMode.label, total / 1000.0)
        send(
            context.applicationContext, title, "start",
            "mode=${usedMode.name} result=$result totalMs=$total | $steps | $detail"
        )
        return line
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    }

    /** One event for the server's debug log; GMC Test only. */
    fun send(context: Context, title: String, event: String, detail: String) {
        if (!active) return
        Log.i(TAG, "$event $detail")
        scope.launch {
            runCatching {
                val config = GmcSubtitleMemory.config(context) ?: return@launch
                val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
                val body = JSONObject()
                    .put("device", GmcPlayLog.deviceLabel(context))
                    .put("title", title.ifBlank { "?" })
                    .put("event", event)
                    .put("detail", "GMC $version | $detail".take(2000))
                    .put("trace", "")
                val request = Request.Builder()
                    .url(config.baseUrl.trimEnd('/') + "/v1/debug")
                    .header("Authorization", "Bearer ${config.token}")
                    .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(request).execute().use { if (!it.isSuccessful) error("HTTP ${it.code}") }
            }.onFailure { Log.w(TAG, "send failed: ${it.message}") }
        }
    }
}
