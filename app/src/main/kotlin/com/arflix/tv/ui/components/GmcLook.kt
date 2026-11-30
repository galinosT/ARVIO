package com.arflix.tv.ui.components

import android.content.Context
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.arflix.tv.ui.screens.player.audiosync.SpotConnections

/*
 * GMC personal build: the "Odin / Fusion" look (Nov 2026) — glass top bar, an ambient background
 * taken from the title in view, a hero that runs under the top bar and fades into it, rounder
 * cards that lift when focused (no frame), streaming services as Projectivy Icon Pack logos.
 *
 * Two levels, chosen per box (Settings → Interface → "Εφέ εμφάνισης"):
 * - Full: crossfading ambient background, deep shadows and a glow on the focused card.
 * - Lite (boxes with under ~2.5 GB, e.g. Mi Box S, Nokia 8000): the same look with no shadows
 *   and no crossfade. The ambient background is the same on every box: blurred once when the
 *   art loads ([GmcSoftBlur]), never per frame.
 */
object GmcLook {
    private const val PREFS = "gmc_local"
    private const val KEY = "ui_effects"

    enum class Effects(val label: String) { AUTO("Αυτόματα"), FULL("Πλήρη"), LITE("Ελαφριά") }

    var mode by mutableStateOf(Effects.AUTO)
        private set
    private var loaded = false
    private var lowMemory: Boolean? = null

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val stored = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        mode = Effects.values().firstOrNull { it.name == stored } ?: Effects.AUTO
    }

    fun cycle(context: Context) {
        load(context)
        mode = Effects.values()[(mode.ordinal + 1) % Effects.values().size]
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
    }

    fun isFull(context: Context): Boolean {
        load(context)
        return when (mode) {
            Effects.FULL -> true
            Effects.LITE -> false
            Effects.AUTO -> !(lowMemory ?: SpotConnections.isLowMemoryTv(context).also { lowMemory = it })
        }
    }

    /** What Auto resolves to on this box, for the settings row. */
    fun summary(context: Context): String {
        load(context)
        if (mode != Effects.AUTO) return mode.label
        return "Αυτόματα (" + (if (isFull(context)) Effects.FULL.label else Effects.LITE.label) + ")"
    }

    /** Home rows keep their card sizes and lift the focused card (the mockup), not the Netflix morph. */
    const val LiftRows = true
    const val FocusScale = 1.15f
    /** Every focused card app-wide (ArvioFocusableSurface): lift and shadow, no frame. */
    const val GlassFocus = true
    const val FocusScaleSmall = 1.12f
    val CardShadow = 20.dp
    /** Netflix Home billboard: next top title every 11 s while focus is on it or the top bar. */
    const val BillboardRotateMs = 11_000L

    /**
     * Streaming-service tiles show the Projectivy Icon Pack logo (16:9, transparent) on a dark
     * glass tile, with no title. Keyed by the ARVIO collection id slug.
     */
    const val ServiceAspect = 16f / 9f
    val ServiceTileWidth = 236.dp
    val ServiceTileColor = Color(0xFF1B1D22)

    /**
     * Service/channel tiles are tinted glass over the ambient background (not a solid grey); on
     * focus the glass brightens like a top-bar chip (no shadow under the glass, it would show through).
     */
    fun serviceTileTint(focused: Boolean): Color =
        Color(0xFF15100C).copy(alpha = if (focused) 0.30f else 0.40f)

    /**
     * Pictures that arrive from the network fade in over this time on TV instead of popping in
     * (Coil only fades a load that did not come from the memory cache, so a picture already in
     * memory still shows at once).
     */
    val ImageFadeMs: Int get() = if (com.arflix.tv.util.GmcPerf.noFade) 0 else 180

    /** The ambient background follows the focused title only after focus rests this long. */
    const val AmbientSettleMs = 200L

    /** Crossfade of the ambient background (cheap now: the art is pre-blurred). */
    const val AmbientFadeMs = 350

    /** Extra room above and below a Home rail so the lifted card's shadow is not cut off. */
    val RailShadowRoom = 26.dp

    /** TV network tiles GMC never shows (Home "Channels" row). */
    fun isHiddenNetwork(item: com.arflix.tv.data.model.MediaItem): Boolean =
        item.status?.startsWith("collection:") == true &&
            item.title.trim().lowercase().replace(Regex("[^a-z0-9]"), "") == "channel4"

    fun serviceIcon(item: com.arflix.tv.data.model.MediaItem): Int? {
        val status = item.status ?: return null
        if (!status.startsWith("collection:")) return null
        networkIcon(item.title)?.let { return it }
        val slug = status.removePrefix("collection:collection_service_")
            .takeIf { status.startsWith("collection:collection_service_") }
            ?: return null
        return when (slug) {
            "netflix" -> com.arflix.tv.R.drawable.gmc_svc_netflix
            "disneyplus" -> com.arflix.tv.R.drawable.gmc_svc_disneyplus
            "apple_tvplus" -> com.arflix.tv.R.drawable.gmc_svc_apple_tvplus
            "prime_video" -> com.arflix.tv.R.drawable.gmc_svc_prime_video
            "hbo_max" -> com.arflix.tv.R.drawable.gmc_svc_hbo_max
            "hulu" -> com.arflix.tv.R.drawable.gmc_svc_hulu
            "paramountplus" -> com.arflix.tv.R.drawable.gmc_svc_paramountplus
            "peacock" -> com.arflix.tv.R.drawable.gmc_svc_peacock
            "starz" -> com.arflix.tv.R.drawable.gmc_svc_starz
            "shudder" -> com.arflix.tv.R.drawable.gmc_svc_shudder
            "mgmplus" -> com.arflix.tv.R.drawable.gmc_svc_mgmplus
            "discoveryplus" -> com.arflix.tv.R.drawable.gmc_svc_discoveryplus
            "crunchyroll" -> com.arflix.tv.R.drawable.gmc_svc_crunchyroll
            else -> null
        }
    }

    /** TV network collection tiles (the Home "Channels" row), matched by their title. */
    private fun networkIcon(title: String): Int? =
        when (title.trim().lowercase().replace(Regex("[^a-z0-9]"), "")) {
            "amc" -> com.arflix.tv.R.drawable.gmc_net_amc
            "fx" -> com.arflix.tv.R.drawable.gmc_net_fx
            "showtime" -> com.arflix.tv.R.drawable.gmc_net_showtime
            "bbc" -> com.arflix.tv.R.drawable.gmc_net_bbc
            "skyatlantic" -> com.arflix.tv.R.drawable.gmc_net_sky_atlantic
            else -> null
        }

    val CardRadius = 20.dp
    val BillboardRadius = 26.dp
    val GlassFill = Color.White.copy(alpha = 0.10f)
    val GlassStroke = Color.White.copy(alpha = 0.16f)
}

/**
 * GMC "painted" liquid glass for buttons (the mockup's soft style A): a translucent white fill
 * that is brighter at the top, a specular glow at the top-left, a darker inner bottom edge, a
 * light rim fading down the sides and a faint cyan/pink fringe at the left/right edges. Only
 * gradients and strokes — nothing reads the backdrop — so it costs next to nothing and looks
 * the same on every box and over video. [primary] is the solid white call to action
 * (Play); [focused] brightens the glass and its rim (a single outline, no outer halo).
 */
fun Modifier.gmcGlass(
    shape: androidx.compose.ui.graphics.Shape,
    focused: Boolean,
    primary: Boolean = false,
): Modifier = if (com.arflix.tv.util.GmcPerf.noGlass) {
    // Perf experiment: a flat fill instead of the painted glass (no path clips, no gradients).
    this.background(Color.White.copy(alpha = if (primary) 0.95f else if (focused) 0.30f else 0.08f), shape)
} else if (com.arflix.tv.util.GmcPerf.noShadows) {
    this.gmcGlassPainted(shape, focused, primary, drop = false)
} else {
    this.gmcGlassPainted(shape, focused, primary, drop = true)
}

private fun Modifier.gmcGlassPainted(
    shape: androidx.compose.ui.graphics.Shape,
    focused: Boolean,
    primary: Boolean,
    drop: Boolean,
): Modifier = this.drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
    val top: Float; val mid: Float; val bot: Float
    when {
        primary -> { top = 0.97f; mid = 0.88f; bot = 0.93f }
        focused -> { top = 0.42f; mid = 0.22f; bot = 0.28f }
        else -> { top = 0.16f; mid = 0.06f; bot = 0.10f }
    }
    val fill = Brush.verticalGradient(
        0f to Color.White.copy(alpha = top), 0.52f to Color.White.copy(alpha = mid), 1f to Color.White.copy(alpha = bot)
    )
    val depth = Brush.verticalGradient(
        0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = if (primary) 0.10f else 0.14f)
    )
    val spec = Brush.radialGradient(
        listOf(Color.White.copy(alpha = if (focused) 0.6f else if (primary) 0.5f else 0.28f), Color.Transparent),
        center = Offset(size.width * 0.3f, 0f),
        radius = maxOf(size.height * 1.2f, 1f)
    )
    val rimAlpha = if (focused) 1f else 0.45f
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = minOf(1f, rimAlpha + 0.15f)),
        0.45f to Color.White.copy(alpha = 0.05f),
        1f to Color.White.copy(alpha = rimAlpha * 0.6f),
        start = Offset.Zero,
        end = Offset(size.width * 0.35f, size.height)
    )
    val fringeAlpha = if (focused) 0.25f else 0.10f
    val fringe = Brush.horizontalGradient(
        0f to Color(0xFF82E1FF).copy(alpha = fringeAlpha),
        0.18f to Color.Transparent,
        0.82f to Color.Transparent,
        1f to Color(0xFFFF8CDC).copy(alpha = fringeAlpha)
    )
    val stroke = (if (focused) 1.5.dp else 1.dp).toPx()
    val dropPx = 4.dp.toPx()
    onDrawBehind {
        // Shadow only outside the shape: the glass is see-through. No outer halo on focus — the
        // brighter glass and its single rim carry the focus (one outline, not two).
        if (drop) clipPath(path, clipOp = androidx.compose.ui.graphics.ClipOp.Difference) {
            translate(top = dropPx) {
                drawPath(path, Color.Black.copy(alpha = 0.16f))
                drawPath(path, Color.Black.copy(alpha = 0.08f), style = Stroke(width = dropPx * 2f))
                drawPath(path, Color.Black.copy(alpha = 0.04f), style = Stroke(width = dropPx * 4f))
            }
        }
        clipPath(path) {
            drawRect(fill)
            drawRect(depth)
            drawRect(spec)
        }
        drawPath(path, rim, style = Stroke(width = stroke))
        drawPath(path, fringe, style = Stroke(width = stroke * 1.5f))
    }
}

/** Text and icons on [gmcGlass]: dark on the white call to action, white on glass. */
fun gmcGlassContent(primary: Boolean): Color = if (primary) Color(0xFF111111) else Color.White

/** Full effects on this box (recomposes when the setting changes). */
@Composable
fun rememberGmcFullEffects(): Boolean {
    val context = LocalContext.current
    val mode = GmcLook.mode
    return remember(mode) { GmcLook.isFull(context) }
}

/**
 * The whole-screen ambient background: the art of the title in view, blurred, darkened so the
 * rows stay readable.
 *
 * Smooth motion (29 Nov): the blur is done once, on a 160×90 copy of the art when it loads
 * ([GmcSoftBlur], a few box-blur passes on the CPU, well under a millisecond), instead of a
 * full-screen RenderEffect blur on every frame — that one dropped frames on the Dune while the
 * rows moved. The blurred copy stretches to the screen with no visible pixels, on every box.
 * The background also follows the focused title only after focus has rested a moment, so its
 * crossfade never runs during a move.
 */
@Composable
fun GmcAmbientBackdrop(imageUrl: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val full = rememberGmcFullEffects()
    val requested = imageUrl?.takeIf { it.isNotBlank() }
    var shown by remember { mutableStateOf(requested) }
    androidx.compose.runtime.LaunchedEffect(requested) {
        if (shown != null && requested != shown) kotlinx.coroutines.delay(GmcLook.AmbientSettleMs)
        if (shown != requested) com.arflix.tv.util.GmcPerf.event("ambient change")
        shown = requested
    }
    if (com.arflix.tv.util.GmcPerf.noAmbient) {
        // Perf experiment: no picture behind the rows, only the dark base and its gradient.
        Box(modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0xFF1A1C22), 1f to Color(0xFF0E0F12)
        )))
        return
    }
    Box(modifier.fillMaxSize().background(Color(0xFF0E0F12))) {
        val layer: @Composable (String?) -> Unit = { target ->
            if (target != null) {
                val request = remember(target) {
                    ImageRequest.Builder(context)
                        .data(com.arflix.tv.util.TmdbImageSizing.forSlot(target, 300, 169, com.arflix.tv.util.TmdbImageSizing.Kind.BACKDROP))
                        .size(GmcSoftBlur.WIDTH, GmcSoftBlur.HEIGHT)
                        .allowHardware(false)
                        .transformations(GmcSoftBlur)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (full) {
            Crossfade(targetState = shown, animationSpec = tween(GmcLook.AmbientFadeMs), label = "gmcAmbient") { layer(it) }
        } else {
            layer(shown)
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF0E0F12).copy(alpha = 0.22f),
                        0.5f to Color(0xFF0E0F12).copy(alpha = 0.32f),
                        1f to Color(0xFF0E0F12).copy(alpha = 0.62f)
                    )
                )
        )
    }
}

/**
 * A soft blur for the ambient background, done once per picture: the art is scaled to 160×90 and
 * box-blurred three times each way (close to a Gaussian). Stretched to the screen, a picture this
 * blurred shows no pixel steps.
 */
object GmcSoftBlur : coil.transform.Transformation {
    const val WIDTH = 160
    const val HEIGHT = 90
    private const val RADIUS = 7
    private const val PASSES = 3

    override val cacheKey: String = "gmc-soft-blur-$WIDTH-$RADIUS-$PASSES"

    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createScaledBitmap(input, WIDTH, HEIGHT, true)
            .copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val scratch = IntArray(w * h)
        repeat(PASSES) {
            boxBlur(pixels, scratch, w, h, horizontal = true)
            boxBlur(scratch, pixels, w, h, horizontal = false)
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        return bitmap
    }

    /** One box-blur pass along rows or columns, edges clamped, with a running sum. */
    private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val window = RADIUS * 2 + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val c = i.coerceIn(0, length - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var r = 0; var g = 0; var b = 0
            for (i in -RADIUS..RADIUS) {
                val p = src[at(i)]
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (i in 0 until length) {
                dst[at(i)] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val out = src[at(i - RADIUS)]
                val inn = src[at(i + RADIUS + 1)]
                r += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }
}
