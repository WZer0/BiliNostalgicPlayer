package com.rin.bilicacheplayer.player

import com.rin.bilicacheplayer.model.BiliMediaGroup

object PlaybackSessionStore {
    @Volatile
    var currentGroup: BiliMediaGroup? = null

    @Volatile
    var initialEpisodeIndex: Int = 0

    fun setSession(group: BiliMediaGroup, episodeIndex: Int) {
        currentGroup = group
        initialEpisodeIndex = episodeIndex.coerceIn(0, (group.episodes.size - 1).coerceAtLeast(0))
    }
}
