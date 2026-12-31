package com.personal.flacdriveplayer

data class DriveSource(
    val id: String,
    val title: String,
    val scriptUrl: String,
    val addedAt: Long = System.currentTimeMillis()
)

data class DriveFolder(
    val id: String,
    val name: String
)

data class DriveTrack(
    val id: String,
    val name: String
)

data class FoldersResponse(
    val status: String,
    val folders: List<DriveFolder>? = emptyList()
)

data class FilesResponse(
    val status: String,
    val token: String? = null,
    val tracks: List<DriveTrack>? = emptyList()
)
