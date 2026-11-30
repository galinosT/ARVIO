package com.arflix.tv.util

/**
 * ARVIO features GMC does not carry (decided 30 Nov 2026). They are gone from the top bar,
 * Settings, Home and the background; their code stays in the tree for now so the build and
 * the remaining ARVIO code are untouched, and can be deleted later piece by piece.
 */
object GmcFeatures {
    /** Live TV, IPTV (M3U / Xtream), guide, multiview, recordings, catch-up. */
    const val LIVE_TV = false
    /** Sports pages, scores, teams, score alerts (they run on IPTV channels). */
    const val SPORTS = false
    /** Music tab, player, lyrics, charts, radio. */
    const val MUSIC = false
    /** News tab. */
    const val NEWS = false
    /** Casting to DLNA / UPnP renderers. */
    const val DLNA_CAST = false
    /** Two embedded subtitle tracks shown together. */
    const val BILINGUAL_SUBTITLES = false
}
