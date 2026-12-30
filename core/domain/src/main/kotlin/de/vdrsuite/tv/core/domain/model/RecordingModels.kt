package de.vdrsuite.tv.core.domain.model

data class RecordingItem(
    val recordingId: String,
    val backendId: String,
    val title: String,
    val subtitle: String = "",
    val recordedAt: String,
    val durationSeconds: Int,
    val durationKnown: Boolean,
    val edited: Boolean = false,
    val description: String = "",
    val sizeMb: Int = 0,
    val preferredArtworkId: String? = null,
)

data class RecordingFolderNode(
    val folderId: String,
    val name: String,
    val recordingCount: Int,
)

sealed interface RecordingBrowseEntry {
    data class Folder(val folder: RecordingFolderNode) : RecordingBrowseEntry
    data class Recording(val recording: RecordingItem) : RecordingBrowseEntry
}

data class RecordingFolderBreadcrumb(
    val folderId: String,
    val name: String,
)

data class RecordingFolderBrowseResult(
    val items: List<RecordingBrowseEntry>,
    val folderId: String,
    val parentFolderId: String,
    val breadcrumbs: List<RecordingFolderBreadcrumb>,
    val folderCount: Int,
    val recordingCount: Int,
    val offset: Int,
    val hasMore: Boolean,
    val isPartial: Boolean,
)

data class RecordingFlatPageResult(
    val items: List<RecordingItem>,
    val hasMore: Boolean,
    val nextCursor: String?,
    val isPartial: Boolean,
)

enum class RecordingBrowseMode {
    FOLDERS,
    ALL,
    NEW,
    MOVIES,
}

data class ContinueWatchingItem(
    val recordingId: String,
    val title: String,
    val subtitle: String,
    val positionSeconds: Int,
    val durationSeconds: Int?,
    val resumeSupport: String,
)

data class ContinueWatchingResult(
    val backendId: String,
    val historyScope: String,
    val items: List<ContinueWatchingItem>,
)

data class RecentlyWatchedItem(
    val recordingId: String,
    val title: String,
    val subtitle: String,
    val positionSeconds: Int?,
    val completed: Boolean,
    val lastActivityAt: String,
)

data class RecentlyWatchedResult(
    val backendId: String,
    val historyScope: String,
    val items: List<RecentlyWatchedItem>,
)

data class RecordingArtworkUrls(
    val posterUrl: String? = null,
    val fanartUrl: String? = null,
)
