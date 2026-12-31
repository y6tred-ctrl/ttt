package com.personal.flacdriveplayer

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PauseCircleFilled
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun PlayerBar(controller: PlayerController) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 4.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = controller.currentFolderName ?: "",
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = controller.currentTrack?.name ?: "",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (controller.playerError != null) {
                Text(
                    text = controller.playerError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { controller.playPrevious() }, enabled = controller.hasPrevious()) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Предыдущий", modifier = Modifier.size(32.dp))
                }
                Spacer(modifier = Modifier.width(16.dp))
                if (controller.isBuffering) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                } else {
                    IconButton(onClick = { controller.togglePlayPause() }) {
                        Icon(
                            if (controller.isPlaying) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled,
                            contentDescription = "Пауза/Пуск",
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(16.dp))
                IconButton(onClick = { controller.playNext() }, enabled = controller.hasNext()) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Следующий", modifier = Modifier.size(32.dp))
                }
            }
        }
    }
}
