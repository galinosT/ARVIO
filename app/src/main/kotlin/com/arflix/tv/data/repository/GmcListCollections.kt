package com.arflix.tv.data.repository

import android.content.Context
import com.arflix.tv.data.model.CatalogConfig
import com.arflix.tv.data.model.CatalogKind
import com.arflix.tv.data.model.CatalogSourceType
import com.arflix.tv.data.model.CollectionGroupKind
import com.arflix.tv.data.model.CollectionSourceConfig
import com.arflix.tv.data.model.CollectionSourceKind
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.util.CatalogUrlParser
import java.util.concurrent.ConcurrentHashMap

/**
 * GMC: the user's own Simkl lists ("Movies Collection", "TV Shows Collection") on Home as
 * collection tiles in one rail, instead of one row each.
 *
 * Nothing is saved: on every Home load the list catalogs are swapped for a rail (at the place
 * of the first list in Settings > Catalogs, so moving that list moves the rail) and one tile
 * per list. A tile's art is one of the list's own titles; its page is one grid of all the
 * list's titles, A to Z, loaded a screen at a time as it scrolls.
 */
internal object GmcListCollections {
    const val RAIL_KEY = "gmc_my_collections"
    const val RAIL_ID = "collection_rail_$RAIL_KEY"
    const val TILE_PREFIX = "gmc_listcol_"
    const val RAIL_TITLE = "My Collections"
    private const val PACK_ID = CustomCollections.PACK_ID_PREFIX + "gmc_lists"
    private const val PREFS = "gmc_list_collections"
    private val COLLECTION_NAME = Regex("collection|συλλογ", RegexOption.IGNORE_CASE)
    private val SERIES_NAME = Regex("tv|series|show|σειρ", RegexOption.IGNORE_CASE)

    /**
     * A Simkl list of the user's named as a collection ("Movies Collection", "TV Shows
     * Collection", or "Συλλογή"). Every other list (e.g. "Recommended shows") stays a row.
     */
    fun isConvertible(c: CatalogConfig): Boolean {
        if (c.kind != CatalogKind.STANDARD || c.sourceType != CatalogSourceType.SIMKL) return false
        if (!COLLECTION_NAME.containsMatchIn(c.title)) return false
        val ref = c.sourceRef.orEmpty()
        if (ref.startsWith(GMC_WETRAKR_LIST_PREFIX, ignoreCase = true)) return false
        return ref.startsWith("simkl_list:", ignoreCase = true) ||
            c.sourceUrl?.let { CatalogUrlParser.parseSimkl(it) } != null
    }

    fun isListCollection(c: CatalogConfig): Boolean =
        c.kind == CatalogKind.COLLECTION &&
            c.collectionSources.singleOrNull()?.kind == CollectionSourceKind.GMC_PERSONAL_LIST

    /** The list's own catalog, to load its titles. */
    fun listCatalog(source: CollectionSourceConfig): CatalogConfig? {
        val id = source.listCatalogId ?: return null
        return CatalogConfig(
            id = id,
            title = source.title.orEmpty(),
            sourceType = CatalogSourceType.SIMKL,
            sourceUrl = source.listSourceUrl,
            sourceRef = source.listSourceRef
        )
    }

    private fun tile(list: CatalogConfig, cover: String?): CatalogConfig = CatalogConfig(
        id = TILE_PREFIX + list.id,
        title = list.title,
        sourceType = CatalogSourceType.PREINSTALLED,
        isPreinstalled = false,
        kind = CatalogKind.COLLECTION,
        collectionGroup = CollectionGroupKind.NETWORK,
        collectionRailKey = RAIL_KEY,
        packId = PACK_ID,
        packName = RAIL_TITLE,
        collectionCoverImageUrl = cover,
        collectionHeroImageUrl = cover,
        collectionSources = listOf(
            CollectionSourceConfig(
                kind = CollectionSourceKind.GMC_PERSONAL_LIST,
                // One kind of title per list, so its grid has one tab: "TV Shows Collection" → series.
                mediaType = if (SERIES_NAME.containsMatchIn(list.title)) "series" else "movie",
                title = list.title,
                listCatalogId = list.id,
                listSourceRef = list.sourceRef,
                listSourceUrl = list.sourceUrl
            )
        )
    )

    private fun rail(): CatalogConfig = CatalogConfig(
        id = RAIL_ID,
        title = RAIL_TITLE,
        sourceType = CatalogSourceType.PREINSTALLED,
        isPreinstalled = false,
        kind = CatalogKind.COLLECTION_RAIL,
        collectionGroup = CollectionGroupKind.NETWORK,
        collectionRailKey = RAIL_KEY,
        packId = PACK_ID,
        packName = RAIL_TITLE
    )

    /** Home's catalogs with the lists swapped for one rail (at the first list's place) and its tiles. */
    fun forHome(context: Context, catalogs: List<CatalogConfig>): List<CatalogConfig> {
        val lists = catalogs.filter(::isConvertible)
        if (lists.isEmpty()) return catalogs
        val out = ArrayList<CatalogConfig>(catalogs.size + 1)
        var placed = false
        for (c in catalogs) {
            if (!isConvertible(c)) { out += c; continue }
            if (placed) continue
            placed = true
            out += rail()
            lists.forEach { out += tile(it, cover(context, it.id)) }
        }
        return out
    }

    /** The tile's catalog for a collection page opened by id ([TILE_PREFIX] + the list's id). */
    fun catalogFor(id: String, catalogs: List<CatalogConfig>): CatalogConfig? {
        if (!id.startsWith(TILE_PREFIX)) return null
        val listId = id.removePrefix(TILE_PREFIX)
        return catalogs.firstOrNull { it.id == listId && isConvertible(it) }?.let { tile(it, covers[it.id]) }
    }

    // ── Tile art: one of the list's titles, kept between launches, picked again once per launch ──

    private val covers = ConcurrentHashMap<String, String>()
    private val refreshed = ConcurrentHashMap.newKeySet<String>()

    fun cover(context: Context, listId: String): String? = covers[listId] ?: runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cover:$listId", null)
    }.getOrNull()?.also { covers[listId] = it }

    fun needsCover(context: Context, catalogs: List<CatalogConfig>): Boolean =
        catalogs.any { isConvertible(it) && cover(context, it.id) == null }

    /**
     * Picks a new art for each list once per launch. [load] returns some of the list's titles.
     * True when any tile's art changed.
     */
    suspend fun refreshCovers(
        context: Context,
        catalogs: List<CatalogConfig>,
        load: suspend (CatalogConfig) -> List<MediaItem>
    ): Boolean {
        var changed = false
        for (list in catalogs.filter(::isConvertible)) {
            // Once per launch, and only once it worked: a cancelled or empty load tries again next time.
            if (list.id in refreshed) continue
            val items = runCatching { load(list) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrNull().orEmpty()
            val art = items.mapNotNull { it.backdrop?.takeIf(String::isNotBlank) }
            if (art.isEmpty()) continue
            refreshed.add(list.id)
            val pick = art.random()
            if (covers[list.id] != pick) {
                covers[list.id] = pick
                runCatching {
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("cover:${list.id}", pick).apply()
                }
                changed = true
            }
        }
        return changed
    }

    // ── The page: all the list's titles, A to Z ──

    private val ARTICLE = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)
    private val collator = java.text.Collator.getInstance(java.util.Locale.ENGLISH).apply {
        strength = java.text.Collator.PRIMARY
    }

    /** The quick-access letter a title files under: "A".."Z", or "#" for digits and anything else. */
    fun letterOf(title: String): String {
        val plain = java.text.Normalizer.normalize(sortTitle(title), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        val c = plain.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: return "#"
        return if (c in 'A'..'Z') c.toString() else "#"
    }

    /** "The Wire" files under W, as libraries do. */
    fun sortTitle(title: String): String = title.trim().replace(ARTICLE, "")

    /** [items] (title, value) in A–Z order of their titles, leading articles ignored. */
    fun <T> alphabetical(items: List<Pair<String, T>>): List<T> {
        val keyed = synchronized(collator) { items.map { collator.getCollationKey(sortTitle(it.first)) to it.second } }
        return keyed.sortedWith { a, b -> a.first.compareTo(b.first) }.map { it.second }
    }
}
