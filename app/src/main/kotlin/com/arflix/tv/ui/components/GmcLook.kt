package com.arflix.tv.ui.components

import android.content.Context
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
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
    // Perf (30 Nov): the glass is painted once into a picture per size and state, shared by every
    // element of that size (all Services tiles, every top-bar chip), and then only drawn. Painting
    // it live — path clips, four gradients, two strokes — every frame cost the Dune's GPU up to
    // 80 ms a frame on the Services row.
    val w = size.width
    val h = size.height
    if (w < 1f || h < 1f) return@drawWithCache onDrawBehind { }
    val outline = shape.createOutline(size, layoutDirection, this)
    val stroke = (if (focused) 1.5.dp else 1.dp).toPx()
    val dropPx = 4.dp.toPx()
    val pad = kotlin.math.ceil(if (drop) dropPx * 3f + 2f else stroke * 2f + 2f)
    val key = "glass:${w.toInt()}x${h.toInt()}:$focused:$primary:$drop:${gmcOutlineKey(outline)}"
    val picture = GmcPictureCache.get(key) {
        val bitmap = androidx.compose.ui.graphics.ImageBitmap((w + pad * 2).toInt(), (h + pad * 2).toInt())
        val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            this, layoutDirection, canvas, Size(w + pad * 2, h + pad * 2)
        ) {
            translate(left = pad, top = pad) {
                paintGmcGlass(outline, Size(w, h), focused, primary, drop, stroke, dropPx)
            }
        }
        bitmap
    }
    onDrawBehind {
        drawImage(picture, topLeft = Offset(-pad, -pad))
    }
}

/** The glass itself, at (0, 0) and [size]; drawn once into a cached picture. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.paintGmcGlass(
    outline: androidx.compose.ui.graphics.Outline,
    size: Size,
    focused: Boolean,
    primary: Boolean,
    drop: Boolean,
    stroke: Float,
    dropPx: Float,
) {
    val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
    val top: Float; val mid: Float; val bot: Float
    when {
        primary -> { top = 0.97f; mid = 0.88f; bot = 0.93f }
        focused -> { top = 0.42f; mid = 0.22f; bot = 0.28f }
        else -> { top = 0.16f; mid = 0.06f; bot = 0.10f }
    }
    val fill = Brush.verticalGradient(
        0f to Color.White.copy(alpha = top), 0.52f to Color.White.copy(alpha = mid), 1f to Color.White.copy(alpha = bot),
        startY = 0f, endY = size.height
    )
    val depth = Brush.verticalGradient(
        0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = if (primary) 0.10f else 0.14f),
        startY = 0f, endY = size.height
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
        1f to Color(0xFFFF8CDC).copy(alpha = fringeAlpha),
        startX = 0f, endX = size.width
    )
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
        drawRect(fill, size = size)
        drawRect(depth, size = size)
        drawRect(spec, size = size)
    }
    drawPath(path, rim, style = Stroke(width = stroke))
    drawPath(path, fringe, style = Stroke(width = stroke * 1.5f))
}

/** A stable key for an outline (rounded corners, rectangle or path), for [GmcPictureCache]. */
private fun gmcOutlineKey(outline: androidx.compose.ui.graphics.Outline): String = when (outline) {
    is androidx.compose.ui.graphics.Outline.Rectangle -> "rect"
    is androidx.compose.ui.graphics.Outline.Rounded -> outline.roundRect.let {
        "rr${it.topLeftCornerRadius.x.toInt()},${it.topRightCornerRadius.x.toInt()},${it.bottomLeftCornerRadius.x.toInt()},${it.bottomRightCornerRadius.x.toInt()}"
    }
    is androidx.compose.ui.graphics.Outline.Generic -> "path${outline.path.getBounds()}"
}

/**
 * Pictures painted once and drawn many times: glass per size and state, soft shadows per size.
 * Bounded (least recently used out), so many sizes cannot fill the memory.
 */
internal object GmcPictureCache {
    private const val MAX_ENTRIES = 48
    private val map = object : LinkedHashMap<String, androidx.compose.ui.graphics.ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, androidx.compose.ui.graphics.ImageBitmap>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: String, make: () -> androidx.compose.ui.graphics.ImageBitmap): androidx.compose.ui.graphics.ImageBitmap =
        map[key] ?: make().also { map[key] = it }
}

/**
 * A soft drop shadow under a lifted card, painted once per size into a picture (a blurred rounded
 * rectangle, offset down) and then only drawn. Replaces the elevation shadow, which the GPU
 * rendered again on every frame of every move.
 */
fun Modifier.gmcSoftShadow(shape: androidx.compose.ui.graphics.Shape, elevation: androidx.compose.ui.unit.Dp): Modifier =
    this.drawWithCache {
        val w = size.width
        val h = size.height
        if (w < 1f || h < 1f) return@drawWithCache onDrawBehind { }
        val outline = shape.createOutline(size, layoutDirection, this)
        val blur = elevation.toPx() * 0.9f
        val offsetY = elevation.toPx() * 0.45f
        val pad = kotlin.math.ceil(blur * 2f + offsetY)
        val key = "shadow:${w.toInt()}x${h.toInt()}:${elevation.value.toInt()}:${gmcOutlineKey(outline)}"
        val picture = GmcPictureCache.get(key) {
            val bitmap = android.graphics.Bitmap.createBitmap((w + pad * 2).toInt(), (h + pad * 2).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(150, 0, 0, 0)
                maskFilter = android.graphics.BlurMaskFilter(blur.coerceAtLeast(1f), android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            canvas.translate(pad, pad + offsetY)
            when (outline) {
                is androidx.compose.ui.graphics.Outline.Rounded -> {
                    val r = outline.roundRect
                    canvas.drawRoundRect(0f, 0f, w, h, r.topLeftCornerRadius.x, r.topLeftCornerRadius.y, paint)
                }
                is androidx.compose.ui.graphics.Outline.Rectangle -> canvas.drawRect(0f, 0f, w, h, paint)
                is androidx.compose.ui.graphics.Outline.Generic -> canvas.drawPath(outline.path.asAndroidPath(), paint)
            }
            bitmap.asImageBitmap()
        }
        onDrawBehind { drawImage(picture, topLeft = Offset(-pad, -pad)) }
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
    // Perf (30 Nov): one full-screen layer at rest. The darkening is baked into the blurred
    // picture (GmcSoftBlur), there is no base fill under it and no overlay above it; a change
    // loads the next picture first (memory), then fades it in over the old one, which then goes.
    var shown by remember { mutableStateOf(requested) }
    var under by remember { mutableStateOf<String?>(null) }
    val fade = remember { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(requested) {
        if (shown != null && requested != shown) kotlinx.coroutines.delay(GmcLook.AmbientSettleMs)
        if (requested == shown) return@LaunchedEffect
        if (requested != null) {
            // Into the memory cache before it shows, so the fade starts from a loaded picture.
            runCatching { coil.Coil.imageLoader(context).execute(gmcAmbientRequest(context, requested)) }
        }
        com.arflix.tv.util.GmcPerf.event("ambient change")
        if (full && shown != null && requested != null) {
            under = shown
            shown = requested
            fade.snapTo(0f)
            fade.animateTo(1f, tween(GmcLook.AmbientFadeMs))
            under = null
        } else {
            shown = requested
            fade.snapTo(1f)
        }
    }
    if (com.arflix.tv.util.GmcPerf.noAmbient || shown == null) {
        // No picture (or the perf experiment): the dark base and its gradient.
        Box(modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0xFF1A1C22), 1f to Color(0xFF0E0F12)
        )))
        return
    }
    Box(modifier.fillMaxSize()) {
        under?.let { GmcAmbientLayer(it, Modifier.fillMaxSize()) }
        GmcAmbientLayer(
            shown!!,
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = fade.value
                    // Alpha straight on the picture: no off-screen buffer for the fade.
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                }
        )
    }
}

private fun gmcAmbientRequest(context: Context, url: String): ImageRequest =
    ImageRequest.Builder(context)
        .data(com.arflix.tv.util.TmdbImageSizing.forSlot(url, 300, 169, com.arflix.tv.util.TmdbImageSizing.Kind.BACKDROP))
        .size(GmcSoftBlur.WIDTH, GmcSoftBlur.HEIGHT)
        .allowHardware(false)
        .transformations(GmcSoftBlur)
        .build()

@Composable
private fun GmcAmbientLayer(url: String, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(url) { gmcAmbientRequest(context, url) }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
        modifier = modifier
    )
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

    override val cacheKey: String = "gmc-soft-blur-$WIDTH-$RADIUS-$PASSES-dark"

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
        darken(pixels, w, h)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        return bitmap
    }

    /**
     * The dark wash that used to be a full-screen overlay, baked in: #0E0F12 over the picture at
     * 22 % at the top, 32 % in the middle, 62 % at the bottom (the rows stay readable).
     */
    private fun darken(pixels: IntArray, w: Int, h: Int) {
        val baseR = 0x0E; val baseG = 0x0F; val baseB = 0x12
        for (y in 0 until h) {
            val t = if (h > 1) y / (h - 1f) else 0f
            val a = if (t < 0.5f) 0.22f + (0.32f - 0.22f) * (t / 0.5f) else 0.32f + (0.62f - 0.32f) * ((t - 0.5f) / 0.5f)
            val keep = 1f - a
            for (x in 0 until w) {
                val i = y * w + x
                val p = pixels[i]
                val r = (((p shr 16) and 0xFF) * keep + baseR * a).toInt()
                val g = (((p shr 8) and 0xFF) * keep + baseG * a).toInt()
                val b = ((p and 0xFF) * keep + baseB * a).toInt()
                pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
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

/** [gmcSoftShadow] as a plain modifier value, for callers outside this package's imports. */
fun gmcSoftShadowOf(shape: androidx.compose.ui.graphics.Shape, elevation: androidx.compose.ui.unit.Dp): Modifier =
    Modifier.gmcSoftShadow(shape, elevation)

/** Projectivy logos, decoded once each (they were decoded on the main thread per tile). */
private object GmcLogoCache {
    private val map = object : LinkedHashMap<Int, androidx.compose.ui.graphics.ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, androidx.compose.ui.graphics.ImageBitmap>?): Boolean = size > 40
    }
    @Synchronized
    fun get(context: Context, resId: Int): androidx.compose.ui.graphics.ImageBitmap =
        map[resId] ?: androidx.compose.ui.graphics.ImageBitmap.Companion.imageResource(context.resources, resId).also { map[resId] = it }
}

@Composable
fun GmcLook.serviceIconPainter(resId: Int): androidx.compose.ui.graphics.painter.Painter {
    val context = LocalContext.current
    return remember(resId) {
        androidx.compose.ui.graphics.painter.BitmapPainter(GmcLogoCache.get(context, resId))
    }
}


/*
 * GMC phase 2 (Dec 2026): menus, side panels and dialogs in the same painted glass.
 * Only a tint, a sheen and a rim — nothing reads the backdrop — so it costs next to nothing
 * on every box, the Mi Box S included.
 */
object GmcPanel {
    val Tint = Color(0xFF16100C).copy(alpha = 0.76f)
    val Sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.04f)))
    val Rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.09f)))
    /** The focused row: no fill change, a bright rim that fades down (the Add to list look). */
    val FocusRim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.28f)))
    val Shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
    val Pill = androidx.compose.foundation.shape.RoundedCornerShape(percent = 50)
    val RowShape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    /** Dims what is behind a modal panel, lighter than ARVIO's black scrim. */
    val Scrim = Color.Black.copy(alpha = 0.62f)
}

/** The glass panel behind a menu, a side panel or a dialog. */
fun Modifier.gmcPanel(shape: androidx.compose.ui.graphics.Shape = GmcPanel.Shape): Modifier =
    this.clip(shape)
        .background(GmcPanel.Tint, shape)
        .background(GmcPanel.Sheen, shape)
        .border(1.dp, GmcPanel.Rim, shape)

/**
 * A row inside a menu or panel: when [focused] a see-through pill with a bright rim; when only
 * [current] (the item in use) a faint fill. Text stays white in every state.
 */
fun Modifier.gmcRow(
    focused: Boolean,
    current: Boolean = false,
    shape: androidx.compose.ui.graphics.Shape = GmcPanel.Pill,
): Modifier = when {
    focused -> this.clip(shape)
        .background(Color.White.copy(alpha = 0.08f), shape)
        .border(1.25.dp, GmcPanel.FocusRim, shape)
    current -> this.clip(shape).background(Color.White.copy(alpha = 0.07f), shape)
    else -> this
}
