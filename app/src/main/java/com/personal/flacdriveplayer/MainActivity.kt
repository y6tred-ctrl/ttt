package com.personal.flacdriveplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MainAppScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen() {
    val context = LocalContext.current
    val storage = remember { StorageManager(context) }
    val playerController = remember { PlayerController(context) }
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var sources by remember { mutableStateOf(storage.getSources()) }
    var activeSourceId by remember { mutableStateOf(storage.getActiveSourceId() ?: sources.firstOrNull()?.id) }
    val activeSource = sources.find { it.id == activeSourceId }

    var folders by remember { mutableStateOf<List<DriveFolder>>(emptyList()) }
    var selectedFolder by remember { mutableStateOf<DriveFolder?>(null) }
    var tracks by remember { mutableStateOf<List<DriveTrack>>(emptyList()) }
    var folderToken by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var checkedFolderIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun loadFolders(source: DriveSource) {
        scope.launch {
            isLoading = true
            errorMessage = null
            selectedFolder = null
            checkedFolderIds = emptySet()
            try {
                folders = DriveApiClient.getFolders(source.scriptUrl)
            } catch (e: Exception) {
                errorMessage = "Ошибка: ${e.message}"
            } finally {
                isLoading = false
            }
        }
    }

    fun loadTracks(source: DriveSource, folder: DriveFolder) {
        scope.launch {
            isLoading = true
            errorMessage = null
            try {
                val res = DriveApiClient.getFiles(source.scriptUrl, folder.id)
                tracks = res.tracks ?: emptyList()
                folderToken = res.token ?: ""
                selectedFolder = folder
            } catch (e: Exception) {
                errorMessage = "Ошибка: ${e.message}"
            } finally {
                isLoading = false
            }
        }
    }

    fun playSelectedFolders(source: DriveSource) {
        val selected = folders.filter { it.id in checkedFolderIds }
        if (selected.isEmpty()) return
        scope.launch {
            isLoading = true
            errorMessage = null
            try {
                val allTracks = mutableListOf<DriveTrack>()
                val tokens = mutableMapOf<String, String>()
                val folderNames = mutableMapOf<String, String>()
                var firstToken = ""
                for (folder in selected) {
                    val res = DriveApiClient.getFiles(source.scriptUrl, folder.id)
                    val token = res.token ?: ""
                    if (firstToken.isEmpty()) firstToken = token
                    (res.tracks ?: emptyList()).forEach { track ->
                        tokens[track.id] = token
                        folderNames[track.id] = folder.name
                        allTracks.add(track)
                    }
                }
                if (allTracks.isEmpty()) {
                    errorMessage = "В выбранных папках нет треков"
                } else {
                    playerController.startPlaylist(
                        folderName = "Выбрано папок: ${selected.size}",
                        tracks = allTracks,
                        startIndex = 0,
                        token = firstToken,
                        trackTokens = tokens,
                        trackFolders = folderNames
                    )
                }
            } catch (e: Exception) {
                errorMessage = "Ошибка: ${e.message}"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(activeSource?.id) {
        if (activeSource != null) loadFolders(activeSource) else selectedTab = 1
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            selectedTab == 1 -> "Мои Диски и Доступ"
                            selectedFolder != null -> selectedFolder!!.name
                            activeSource != null -> activeSource.title
                            else -> "FLAC Drive Player"
                        }
                    )
                },
                navigationIcon = {
                    if (selectedTab == 0 && selectedFolder != null) {
                        IconButton(onClick = { selectedFolder = null }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                        }
                    }
                },
                actions = {
                    if (selectedTab == 0 && activeSource != null) {
                        IconButton(onClick = {
                            if (selectedFolder != null) loadTracks(activeSource, selectedFolder!!)
                            else loadFolders(activeSource)
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Column {
                if (selectedTab == 0 && selectedFolder == null && checkedFolderIds.isNotEmpty() && activeSource != null && !isLoading) {
                    Button(
                        onClick = { playSelectedFolders(activeSource) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Играть выбранное (${checkedFolderIds.size})")
                    }
                }
                if (playerController.currentTrack != null) {
                    PlayerBar(playerController)
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) },
                        label = { Text("Музыка") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.CloudQueue, contentDescription = null) },
                        label = { Text("Диски / Токены") }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (selectedTab == 1) {
                SourcesScreen(
                    sources = sources,
                    activeSourceId = activeSourceId,
                    onAddSource = { title, url ->
                        val newSource = DriveSource(UUID.randomUUID().toString(), title, url)
                        val updated = sources + newSource
                        sources = updated
                        storage.saveSources(updated)
                        if (activeSourceId == null) {
                            activeSourceId = newSource.id
                            storage.setActiveSourceId(newSource.id)
                        }
                    },
                    onSelectSource = { id ->
                        activeSourceId = id
                        storage.setActiveSourceId(id)
                        selectedTab = 0
                    },
                    onDeleteSource = { id ->
                        val updated = sources.filterNot { it.id == id }
                        sources = updated
                        storage.saveSources(updated)
                        if (activeSourceId == id) {
                            activeSourceId = updated.firstOrNull()?.id
                            storage.setActiveSourceId(activeSourceId)
                        }
                    }
                )
            } else {
                when {
                    activeSource == null -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Нет подключенных Google Дисков")
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = { selectedTab = 1 }) { Text("Добавить диск") }
                        }
                    }
                    isLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    errorMessage != null -> {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(errorMessage!!, color = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = {
                                if (selectedFolder != null) loadTracks(activeSource, selectedFolder!!)
                                else loadFolders(activeSource)
                            }) { Text("Повторить") }
                        }
                    }
                    selectedFolder == null -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (folders.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (checkedFolderIds.isEmpty()) "Отметьте папки для общего плейлиста"
                                        else "Выбрано папок: ${checkedFolderIds.size}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = {
                                        checkedFolderIds = if (checkedFolderIds.size == folders.size) emptySet()
                                        else folders.map { it.id }.toSet()
                                    }) {
                                        Text(if (checkedFolderIds.size == folders.size) "Снять все" else "Выбрать все")
                                    }
                                }
                                HorizontalDivider()
                            }
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                itemsIndexed(folders) { _, folder ->
                                    ListItem(
                                        headlineContent = { Text(folder.name) },
                                        leadingContent = { Icon(Icons.Default.Folder, contentDescription = null) },
                                        trailingContent = {
                                            Checkbox(
                                                checked = folder.id in checkedFolderIds,
                                                onCheckedChange = { checked ->
                                                    checkedFolderIds = if (checked) checkedFolderIds + folder.id
                                                    else checkedFolderIds - folder.id
                                                }
                                            )
                                        },
                                        modifier = Modifier.clickable { loadTracks(activeSource, folder) }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(tracks) { index, track ->
                                val isCurrent = playerController.currentTrack?.id == track.id
                                ListItem(
                                    headlineContent = {
                                        Text(
                                            track.name,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    leadingContent = {
                                        Icon(
                                            if (isCurrent) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    modifier = Modifier.clickable {
                                        playerController.startPlaylist(
                                            folderName = selectedFolder!!.name,
                                            tracks = tracks,
                                            startIndex = index,
                                            token = folderToken
                                        )
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
