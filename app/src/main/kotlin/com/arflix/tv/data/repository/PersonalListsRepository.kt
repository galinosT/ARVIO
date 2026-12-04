package com.arflix.tv.data.repository

import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.repository.sync.MdbListConnection
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The user's own lists on the connected tracking services, for "Add to list".
 *
 * Trakt, MDBList, WeTrakr and (GMC) Simkl can all be connected; their lists are shown together, tagged with
 * the service they live on. Only lists that can take items are offered (MDBList's
 * dynamic, filter-based lists cannot).
 */
@Singleton
class PersonalListsRepository @Inject constructor(
    private val traktRepository: TraktRepository,
    private val mdbListRepository: MdbListRepository,
    // GMC: the user's own Simkl lists (PRO/VIP), through the device's Simkl V2 connection.
    private val simklListsRepository: com.arflix.tv.data.repository.simkl.SimklListsRepository,
    // WeTrakr lists (free: 5 lists of up to 250 titles), through the device's WeTrakr connection.
    private val weTrakrLists: com.arflix.tv.data.repository.wetrakr.WeTrakrLists,
    private val mediaRepository: MediaRepository,
) {
    enum class Provider(val label: String) { TRAKT("Trakt"), MDBLIST("MDBList"), SIMKL("Simkl"), WETRAKR("WeTrakr") }

    data class UserList(val provider: Provider, val id: String, val title: String) {
        val key: String get() = "${provider.name}:$id"
    }

    /** A list and whether the title is already in it. */
    data class Choice(val list: UserList, val contains: Boolean)

    /** Whether any service with personal lists is connected for the active profile. */
    suspend fun hasProvider(): Boolean =
        traktRepository.isAuthenticated.first() || mdbListRepository.isConnected() ||
            simklListsRepository.isConnected() || weTrakrLists.isConnected()

    /** Every list with the title's membership, loaded in parallel. */
    suspend fun choicesFor(mediaType: MediaType, tmdbId: Int): List<Choice> = coroutineScope {
        val trakt = async {
            if (!traktRepository.isAuthenticated.first()) return@async emptyList()
            traktRepository.getPersonalLists().map { list ->
                async {
                    val contains = traktRepository.getPersonalListItems(list.id)
                        .any { it.mediaType == mediaType && it.id == tmdbId }
                    Choice(UserList(Provider.TRAKT, list.id, list.title), contains)
                }
            }.awaitAll()
        }
        val mdb = async {
            if (!mdbListRepository.isConnected()) return@async emptyList()
            mdbListRepository.getUserLists().map { list ->
                async {
                    val contains = "${mediaType.name}:$tmdbId" in mdbListRepository.listItemKeys(list.id)
                    Choice(
                        UserList(Provider.MDBLIST, list.id.toString(), list.name ?: list.slug ?: "MDBList"),
                        contains
                    )
                }
            }.awaitAll()
        }
        val simkl = async {
            if (!simklListsRepository.isConnected()) return@async emptyList()
            val imdb = mediaRepository.getCachedImdbId(mediaType, tmdbId)
            val isMovie = mediaType == MediaType.MOVIE
            // A free Simkl account cannot have custom lists: no lists, not an error.
            val simklLists = runCatching { simklListsRepository.ownEditableLists() }.getOrDefault(emptyList())
                .filter { list -> simklListFits(list.mediaType, isMovie) && gmcSimklListShown(list.name, isMovie) }
            // Simkl lets two lists share a name (one for movies, one for shows); tell them apart.
            val repeatedNames = simklLists.groupingBy { it.name.trim().lowercase() }.eachCount()
                .filterValues { it > 1 }.keys
            simklLists
                .map { list ->
                    async {
                        val contains = runCatching {
                            simklListsRepository.listContains(list.id, tmdbId, imdb, isMovie)
                        }.getOrDefault(false)
                        val name = if (list.name.trim().lowercase() in repeatedNames) {
                            "${list.name} · ${simklListTypeLabel(list.mediaType)}"
                        } else list.name
                        Choice(UserList(Provider.SIMKL, list.id.toString(), name), contains)
                    }
                }.awaitAll()
        }
        val weTrakr = async {
            if (!weTrakrLists.isConnected()) return@async emptyList()
            val lists = runCatching { weTrakrLists.ownLists() }.getOrDefault(emptyList()).filterNot { it.locked }
            if (lists.isEmpty()) return@async emptyList()
            val holding = runCatching { weTrakrLists.listsHolding(mediaType, tmdbId) }.getOrDefault(emptySet())
            lists.map { list -> Choice(UserList(Provider.WETRAKR, list.id.toString(), list.name), list.id in holding) }
        }
        trakt.await() + mdb.await() + simkl.await() + weTrakr.await()
    }

    /**
     * GMC: Simkl's own "Recommendations for …" lists never show in Add to list, and a list
     * named for one kind ("TV Shows Collection", "Movies Collection") only shows for that kind.
     */
    private fun gmcSimklListShown(name: String, isMovie: Boolean): Boolean {
        val n = name.lowercase()
        if ("recommendation" in n) return false
        val forMovies = "movie" in n || "film" in n || "ταινί" in n
        val forShows = "tv show" in n || "tv-show" in n || "series" in n || "shows" in n || "σειρ" in n
        return when {
            forMovies && !forShows -> isMovie
            forShows && !forMovies -> !isMovie
            else -> true
        }
    }

    private fun simklListTypeLabel(listType: String): String {
        val type = listType.lowercase()
        return when {
            type.startsWith("movie") -> "Ταινίες"
            type.startsWith("anime") -> "Anime"
            type.startsWith("show") || type.startsWith("tv") -> "Σειρές"
            else -> "Μικτή"
        }
    }

    /** A Simkl list typed for movies takes no shows and the other way round; mixed lists take both. */
    private fun simklListFits(listType: String, isMovie: Boolean): Boolean {
        val type = listType.lowercase()
        return when {
            type.startsWith("movie") -> isMovie
            type.startsWith("show") || type.startsWith("tv") || type.startsWith("anime") -> !isMovie
            else -> true
        }
    }

    /** The user's WeTrakr lists for the Library, and the titles of one of them. */
    suspend fun weTrakrLibraryLists(): List<com.arflix.tv.data.repository.wetrakr.WeTrakrLists.UserList> =
        if (!weTrakrLists.isConnected()) emptyList() else weTrakrLists.ownLists().filterNot { it.locked }

    suspend fun weTrakrListItems(listId: Long) = weTrakrLists.listItems(listId)

    /** An MDBList list for the Library; [path] is "user/slug", as in its mdblist.com URL. */
    data class MdbListLibraryList(val id: Long, val title: String, val path: String?)

    /** The active profile's MDBList connection, for screens that list its lists. */
    val mdbListConnection: Flow<MdbListConnection> get() = mdbListRepository.connection

    /**
     * Every MDBList list of the user, filter-based ones too, for the Library's "My lists".
     * Throws when MDBList cannot be read, so a failure is not shown as having no lists.
     */
    suspend fun mdbListLibraryLists(): List<MdbListLibraryList> =
        if (!mdbListRepository.isConnected()) emptyList()
        else mdbListRepository.libraryUserLists(includeDynamic = true).map { list ->
            MdbListLibraryList(
                id = list.id,
                title = list.name ?: list.slug ?: "MDBList",
                path = list.userName?.let { user -> list.slug?.let { "$user/$it" } }
            )
        }

    /** The titles of one MDBList list; throws when it cannot be read. */
    suspend fun mdbListItems(listId: Long) = mdbListRepository.libraryListItems(listId)

    private val _changes = MutableSharedFlow<UserList>(extraBufferCapacity = 8)

    /** Lists the app just edited, so screens showing them can reload at once. */
    val changes: SharedFlow<UserList> = _changes.asSharedFlow()

    /** Adds the title to [list] or removes it; true when the service accepted it. */
    suspend fun setMembership(list: UserList, mediaType: MediaType, tmdbId: Int, add: Boolean): Boolean {
        val ok = when (list.provider) {
            Provider.TRAKT -> traktRepository.modifyPersonalList(list.id, mediaType, tmdbId, add)
            Provider.MDBLIST -> list.id.toLongOrNull()
                ?.let { mdbListRepository.modifyList(it, mediaType, tmdbId, add) }
                ?: false
            Provider.SIMKL -> list.id.toLongOrNull()?.let { id ->
                runCatching {
                    simklListsRepository.modifyMembership(
                        id, tmdbId, mediaRepository.getCachedImdbId(mediaType, tmdbId), mediaType == MediaType.MOVIE, add
                    )
                }.getOrDefault(false)
            } ?: false
            Provider.WETRAKR -> list.id.toLongOrNull()?.let { id ->
                runCatching { weTrakrLists.setMembership(id, mediaType, tmdbId, add) }.getOrDefault(false)
            } ?: false
        }
        if (ok) {
            // The edited list must not be answered from a cached copy on its next load.
            bumpListFreshness()
            _changes.tryEmit(list)
        }
        return ok
    }
}
