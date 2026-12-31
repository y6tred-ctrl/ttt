package com.personal.flacdriveplayer

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.*

class PlayerController(context: Context) {
    var currentFolderName by mutableStateOf<String?>(null)
    var currentTrack by mutableStateOf<DriveTrack?>(null)
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var playerError by mutableStateOf<String?>(null)

    private var playlist: List<DriveTrack> = emptyList()
    private var playlistFolderName: String? = null
    private var trackFolderNames: Map<String, String> = emptyMap()
    private var currentIndex by mutableIntStateOf(-1)
    private var retryCount = 0
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var controller: MediaController? = null

    init {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        future.addListener({
            controller = future.get()
            setupListener()
        }, MoreExecutors.directExecutor())
    }

    private fun setupListener() {
        controller?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    retryCount = 0
                    playerError = null
                }
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val player = controller ?: return
                val idx = player.currentMediaItemIndex
                if (idx in playlist.indices) {
                    currentIndex = idx
                    currentTrack = playlist[idx]
                    currentFolderName = trackFolderNames[playlist[idx].id] ?: playlistFolderName
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = (state == Player.STATE_BUFFERING)
            }
            override fun onPlayerError(error: PlaybackException) {
                if (retryCount < 2) {
                    retryCount++
                    playerError = "Сбой сети, попытка $retryCount из 2..."
                    scope.launch {
                        delay(1500)
                        val player = controller ?: return@launch
                        if (currentIndex in playlist.indices) {
                            player.seekTo(currentIndex, 0L)
                            player.prepare()
                            player.play()
                        }
                    }
                } else {
                    playerError = "Ошибка (${error.errorCodeName}): трек остановлен"
                    isPlaying = false
                }
            }
        })
    }

    fun startPlaylist(
        folderName: String,
        tracks: List<DriveTrack>,
        startIndex: Int,
        token: String,
        trackTokens: Map<String, String> = emptyMap(),
        trackFolders: Map<String, String> = emptyMap()
    ) {
        if (startIndex !in tracks.indices) return
        playlistFolderName = folderName
        trackFolderNames = trackFolders
        currentFolderName = trackFolders[tracks[startIndex].id] ?: folderName
        playlist = tracks
        currentIndex = startIndex
        currentTrack = tracks[startIndex]
        PlaybackService.currentAuthToken = token
        PlaybackService.trackTokens.clear()
        PlaybackService.trackTokens.putAll(trackTokens)
        retryCount = 0
        playerError = null

        val baseUrl = "https://www.googleapis.com/drive/v3/files/"
        val mediaItems = tracks.map { track ->
            val streamUrl = "$baseUrl${track.id}?alt=media"
            val metadata = MediaMetadata.Builder()
                .setTitle(track.name)
                .setAlbumTitle(trackFolders[track.id] ?: folderName)
                .build()
            MediaItem.Builder()
                .setUri(Uri.parse(streamUrl))
                .setMediaMetadata(metadata)
                .build()
        }

        val player = controller ?: return
        player.setMediaItems(mediaItems, startIndex, 0L)
        player.prepare()
        player.play()
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun playNext() {
        val player = controller ?: return
        if (player.hasNextMediaItem()) {
            retryCount = 0
            player.seekToNextMediaItem()
        }
    }

    fun playPrevious() {
        val player = controller ?: return
        if (player.hasPreviousMediaItem()) {
            retryCount = 0
            player.seekToPreviousMediaItem()
        }
    }

    fun hasNext(): Boolean = controller?.hasNextMediaItem() ?: (currentIndex + 1 < playlist.size)
    fun hasPrevious(): Boolean = controller?.hasPreviousMediaItem() ?: (currentIndex - 1 >= 0)
}
