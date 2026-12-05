package com.rin.bilicacheplayer.model

enum class StreamType {
    DASH,
    SEGMENTED
}

data class BiliQualityStream(
    val qualityDirName: String,
    val qualityLabel: String,
    val totalBytes: Long,
    val streamType: StreamType,
    val videoPath: String? = null,
    val audioPath: String? = null,
    val segmentPaths: List<String> = emptyList(),
    val segmentDurationsMs: List<Long> = emptyList(),
    val isDrmProtected: Boolean = false,
    val codecHint: String = ""
)

data class BiliEpisode(
    val episodeDirName: String,
    val title: String,
    val episodeLabel: String,
    val sortKey: Double,
    val totalTimeMillis: Long,
    val timeUpdateStamp: Long,
    val isCompleted: Boolean,
    val localCoverPath: String? = null,
    val remoteCoverUrl: String? = null,
    val danmakuPath: String? = null,
    val danmakuCount: Int = 0,
    val qualities: List<BiliQualityStream> = emptyList(),
    val hasPlayableMedia: Boolean = false
)

data class BiliMediaGroup(
    val groupId: String,
    val title: String,
    val isBangumi: Boolean,
    val ownerName: String = "",
    val localCoverPath: String? = null,
    val remoteCoverUrl: String? = null,
    val totalBytes: Long = 0L,
    val latestUpdateStamp: Long = 0L,
    val episodes: List<BiliEpisode> = emptyList(),
    val hasPlayableEpisode: Boolean = false,
    val avid: Long = 0L,
    val bvid: String = "",
    val createTimeStamp: Long = 0L,
    val typeTag: String = ""
)
