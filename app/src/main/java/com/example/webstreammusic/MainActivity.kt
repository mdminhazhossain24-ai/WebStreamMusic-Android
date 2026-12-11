package com.example.webstreammusic

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class WebTrack(
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val artworkUrl: String? = null,
    val isRadio: Boolean = false
)

class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaControllerState by mutableStateOf<MediaController?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MaterialYouTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    WebStreamApp(mediaController = mediaControllerState)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener({
            mediaControllerState = try {
                controllerFuture?.get()
            } catch (e: Exception) {
                null
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        super.onStop()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaControllerState = null
    }
}

@Composable
fun MaterialYouTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebStreamApp(mediaController: MediaController?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedNav by remember { mutableIntStateOf(0) } // 0=Radio, 1=Music, 2=URL, 3=Saved
    var radioQuery by remember { mutableStateOf("") }
    var musicQuery by remember { mutableStateOf("") }
    var directUrl by remember { mutableStateOf("") }
    var directTitle by remember { mutableStateOf("") }

    var radioTracks by remember { mutableStateOf<List<WebTrack>>(emptyList()) }
    var musicTracks by remember { mutableStateOf<List<WebTrack>>(emptyList()) }
    var favorites by remember { mutableStateOf(loadFavorites(context)) }

    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }

    var currentTrack by remember { mutableStateOf<WebTrack?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var showFullPlayer by remember { mutableStateOf(false) }

    // Auto-load Bangladesh radio on first open
    LaunchedEffect(Unit) {
        if (radioTracks.isEmpty()) {
            isLoading = true
            statusText = "Loading Bangladesh radio..."
            radioTracks = fetchBangladeshRadio()
            statusText = if (radioTracks.isEmpty()) "Search stations worldwide" else "${radioTracks.size} Bangladesh stations"
            isLoading = false
        }
    }

    // Auto-load trending music when opening Music tab first time
    LaunchedEffect(selectedNav) {
        if (selectedNav == 1 && musicTracks.isEmpty()) {
            isLoading = true
            statusText = "Loading trending music..."
            musicTracks = fetchTrendingAudius()
            statusText = if (musicTracks.isEmpty()) "Search songs or artists" else "${musicTracks.size} trending tracks"
            isLoading = false
        }
    }

    DisposableEffect(mediaController) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val title = mediaMetadata.title?.toString()
                if (!title.isNullOrBlank()) {
                    currentTrack = WebTrack(
                        title = title,
                        subtitle = mediaMetadata.artist?.toString() ?: "Streaming",
                        streamUrl = mediaController?.currentMediaItem?.localConfiguration?.uri?.toString() ?: "",
                        artworkUrl = mediaMetadata.artworkUri?.toString(),
                        isRadio = currentTrack?.isRadio ?: false
                    )
                }
            }
        }
        mediaController?.addListener(listener)
        if (mediaController != null) {
            isPlaying = mediaController.isPlaying
            val meta = mediaController.mediaMetadata
            if (!meta.title.isNullOrBlank()) {
                currentTrack = WebTrack(
                    title = meta.title.toString(),
                    subtitle = meta.artist?.toString() ?: "Streaming",
                    streamUrl = mediaController.currentMediaItem?.localConfiguration?.uri?.toString() ?: "",
                    artworkUrl = meta.artworkUri?.toString()
                )
            }
        }
        onDispose { mediaController?.removeListener(listener) }
    }

    fun playTrack(track: WebTrack) {
        val controller = mediaController ?: return
        val metaBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.subtitle)
        if (!track.artworkUrl.isNullOrBlank()) {
            metaBuilder.setArtworkUri(Uri.parse(track.artworkUrl))
        }
        val item = MediaItem.Builder()
            .setUri(track.streamUrl)
            .setMediaMetadata(metaBuilder.build())
            .build()
        controller.setMediaItem(item)
        controller.prepare()
        controller.play()
        currentTrack = track
    }

    fun toggleFavorite(track: WebTrack) {
        val exists = favorites.any { it.streamUrl == track.streamUrl }
        favorites = if (exists) {
            favorites.filterNot { it.streamUrl == track.streamUrl }
        } else {
            listOf(track) + favorites
        }
        saveFavorites(context, favorites)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = when (selectedNav) {
                                0 -> "Web Radio"
                                1 -> "Discover Music"
                                2 -> "Direct Web URL"
                                else -> "Saved Library"
                            },
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "WebStream Music",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            Column {
                // Floating Material You Mini-Player
                currentTrack?.let { active ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clickable { showFullPlayer = true },
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        tonalElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkBox(
                                artworkUrl = active.artworkUrl,
                                fallbackIcon = if (active.isRadio) Icons.Rounded.Radio else Icons.Rounded.MusicNote,
                                size = 48.dp,
                                cornerRadius = 14.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = active.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = active.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledIconButton(
                                onClick = {
                                    mediaController?.let { if (it.isPlaying) it.pause() else it.play() }
                                },
                                shape = CircleShape
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play or Pause"
                                )
                            }
                        }
                    }
                }

                NavigationBar {
                    NavigationBarItem(
                        selected = selectedNav == 0,
                        onClick = { selectedNav = 0 },
                        icon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                        label = { Text("Radio") }
                    )
                    NavigationBarItem(
                        selected = selectedNav == 1,
                        onClick = { selectedNav = 1 },
                        icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                        label = { Text("Music") }
                    )
                    NavigationBarItem(
                        selected = selectedNav == 2,
                        onClick = { selectedNav = 2 },
                        icon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                        label = { Text("Web URL") }
                    )
                    NavigationBarItem(
                        selected = selectedNav == 3,
                        onClick = { selectedNav = 3 },
                        icon = { Icon(Icons.Rounded.Favorite, contentDescription = null) },
                        label = { Text("Saved") }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp)
        ) {
            when (selectedNav) {
                0 -> {
                    SearchPillBar(
                        query = radioQuery,
                        onQueryChange = { radioQuery = it },
                        placeholder = "Search stations (Dhaka, BBC, Jazz...)",
                        onSearch = {
                            if (radioQuery.isNotBlank()) {
                                scope.launch {
                                    isLoading = true
                                    statusText = "Searching stations..."
                                    radioTracks = searchRadioStations(radioQuery)
                                    statusText = "${radioTracks.size} stations found"
                                    isLoading = false
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    scope.launch {
                                        isLoading = true
                                        radioTracks = fetchBangladeshRadio()
                                        statusText = "${radioTracks.size} Bangladesh stations"
                                        isLoading = false
                                    }
                                },
                                label = { Text("🇧🇩 Bangladesh") }
                            )
                        }
                        items(listOf("Top Hits" to "hits", "Lo-Fi" to "lofi", "News" to "news", "Jazz" to "jazz")) { (label, tag) ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    scope.launch {
                                        isLoading = true
                                        radioTracks = searchRadioStations(tag)
                                        statusText = "${radioTracks.size} $label stations"
                                        isLoading = false
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                    StatusStrip(isLoading = isLoading, text = statusText)
                    TrackList(
                        tracks = radioTracks,
                        currentUrl = currentTrack?.streamUrl,
                        favorites = favorites,
                        onPlay = { playTrack(it) },
                        onToggleFav = { toggleFavorite(it) }
                    )
                }

                1 -> {
                    SearchPillBar(
                        query = musicQuery,
                        onQueryChange = { musicQuery = it },
                        placeholder = "Search songs, remixes, artists...",
                        onSearch = {
                            if (musicQuery.isNotBlank()) {
                                scope.launch {
                                    isLoading = true
                                    statusText = "Searching Audius..."
                                    musicTracks = searchAudiusTracks(musicQuery)
                                    statusText = "${musicTracks.size} tracks found"
                                    isLoading = false
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    scope.launch {
                                        isLoading = true
                                        musicTracks = fetchTrendingAudius()
                                        statusText = "${musicTracks.size} trending tracks"
                                        isLoading = false
                                    }
                                },
                                label = { Text("🔥 Trending") }
                            )
                        }
                        items(listOf("Electronic", "Hip-Hop", "Chill", "Acoustic")) { genre ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    scope.launch {
                                        isLoading = true
                                        musicTracks = searchAudiusTracks(genre)
                                        statusText = "${musicTracks.size} $genre tracks"
                                        isLoading = false
                                    }
                                },
                                label = { Text(genre) }
                            )
                        }
                    }
                    StatusStrip(isLoading = isLoading, text = statusText)
                    TrackList(
                        tracks = musicTracks,
                        currentUrl = currentTrack?.streamUrl,
                        favorites = favorites,
                        onPlay = { playTrack(it) },
                        onToggleFav = { toggleFavorite(it) }
                    )
                }

                2 -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    ElevatedCard(
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = "Stream Any Web Audio Link",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Supports .mp3, .aac, .ogg, .flac, and .m3u8 live streams",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedTextField(
                                value = directTitle,
                                onValueChange = { directTitle = it },
                                label = { Text("Custom Title (optional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = directUrl,
                                onValueChange = { directUrl = it },
                                label = { Text("Audio / Stream URL") },
                                placeholder = { Text("https://example.com/stream.mp3") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    if (directUrl.isNotBlank()) {
                                        playTrack(
                                            WebTrack(
                                                title = directTitle.ifBlank { "Web Audio Stream" },
                                                subtitle = directUrl.trim(),
                                                streamUrl = directUrl.trim()
                                            )
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Play Stream", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                3 -> {
                    if (favorites.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.FavoriteBorder,
                                    contentDescription = null,
                                    modifier = Modifier.size(56.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text("No saved songs or stations yet", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Tap the heart icon on any track to save it",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        TrackList(
                            tracks = favorites,
                            currentUrl = currentTrack?.streamUrl,
                            favorites = favorites,
                            onPlay = { playTrack(it) },
                            onToggleFav = { toggleFavorite(it) }
                        )
                    }
                }
            }
        }
    }

    // Full-Screen Material You Now Playing Sheet
    if (showFullPlayer && currentTrack != null) {
        val active = currentTrack!!
        val isFav = favorites.any { it.streamUrl == active.streamUrl }

        ModalBottomSheet(
            onDismissRequest = { showFullPlayer = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ArtworkBox(
                    artworkUrl = active.artworkUrl,
                    fallbackIcon = if (active.isRadio) Icons.Rounded.Radio else Icons.Rounded.MusicNote,
                    size = 250.dp,
                    cornerRadius = 28.dp
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = active.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = active.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(28.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { toggleFavorite(active) },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favorite",
                            tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FilledIconButton(
                        onClick = {
                            mediaController?.let { if (it.isPlaying) it.pause() else it.play() }
                        },
                        modifier = Modifier.size(76.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or Pause",
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = {
                            mediaController?.stop()
                            currentTrack = null
                            showFullPlayer = false
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                    }
                }
            }
        }
    }
}

@Composable
fun SearchPillBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                    }
                }
            },
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        FilledIconButton(
            onClick = onSearch,
            modifier = Modifier.size(52.dp),
            shape = CircleShape
        ) {
            Icon(Icons.Rounded.Search, contentDescription = "Search")
        }
    }
}

@Composable
fun StatusStrip(isLoading: Boolean, text: String) {
    Spacer(modifier = Modifier.height(8.dp))
    if (isLoading) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
        )
    } else if (text.isNotBlank()) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
fun TrackList(
    tracks: List<WebTrack>,
    currentUrl: String?,
    favorites: List<WebTrack>,
    onPlay: (WebTrack) -> Unit,
    onToggleFav: (WebTrack) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(tracks) { track ->
            val isCurrent = track.streamUrl == currentUrl
            val isFav = favorites.any { it.streamUrl == track.streamUrl }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = if (isCurrent) 4.dp else 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { onPlay(track) }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkBox(
                        artworkUrl = track.artworkUrl,
                        fallbackIcon = if (track.isRadio) Icons.Rounded.Radio else Icons.Rounded.MusicNote,
                        size = 56.dp,
                        cornerRadius = 14.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = track.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isCurrent) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Playing",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    IconButton(onClick = { onToggleFav(track) }) {
                        Icon(
                            imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Save",
                            tint = if (isFav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ArtworkBox(
    artworkUrl: String?,
    fallbackIcon: ImageVector,
    size: Dp,
    cornerRadius: Dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = fallbackIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(size * 0.45f)
        )
        if (!artworkUrl.isNullOrBlank()) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

fun saveFavorites(context: Context, list: List<WebTrack>) {
    val array = JSONArray()
    list.forEach { t ->
        array.put(JSONObject().apply {
            put("title", t.title)
            put("subtitle", t.subtitle)
            put("streamUrl", t.streamUrl)
            put("artworkUrl", t.artworkUrl ?: "")
            put("isRadio", t.isRadio)
        })
    }
    context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("favorites", array.toString())
        .apply()
}

fun loadFavorites(context: Context): List<WebTrack> {
    val raw = context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE)
        .getString("favorites", null) ?: return emptyList()
    return try {
        val array = JSONArray(raw)
        List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            WebTrack(
                title = obj.optString("title", "Saved Track"),
                subtitle = obj.optString("subtitle", ""),
                streamUrl = obj.optString("streamUrl", ""),
                artworkUrl = obj.optString("artworkUrl").ifBlank { null },
                isRadio = obj.optBoolean("isRadio", false)
            )
        }.filter { it.streamUrl.isNotBlank() }
    } catch (e: Exception) {
        emptyList()
    }
}

suspend fun httpGet(urlString: String): String = withContext(Dispatchers.IO) {
    val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10000
        readTimeout = 10000
        setRequestProperty("User-Agent", "WebStreamMusic/1.0")
    }
    conn.inputStream.bufferedReader().use { it.readText() }
}

suspend fun searchRadioStations(query: String): List<WebTrack> = try {
    val encoded = URLEncoder.encode(query.trim(), "UTF-8")
    val json = httpGet(
        "https://de1.api.radio-browser.info/json/stations/search?name=$encoded&limit=35&hidebroken=true&order=clickcount&reverse=true"
    )
    parseRadioJson(json)
} catch (e: Exception) {
    emptyList()
}

suspend fun fetchBangladeshRadio(): List<WebTrack> = try {
    val json = httpGet(
        "https://de1.api.radio-browser.info/json/stations/bycountrycodeexact/BD?limit=35&hidebroken=true&order=clickcount&reverse=true"
    )
    parseRadioJson(json)
} catch (e: Exception) {
    emptyList()
}

fun parseRadioJson(json: String): List<WebTrack> {
    val array = JSONArray(json)
    val list = mutableListOf<WebTrack>()
    for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        val url = obj.optString("url_resolved").ifBlank { obj.optString("url") }
        val name = obj.optString("name", "Radio Station").trim()
        val country = obj.optString("country", "Web Radio")
        val codec = obj.optString("codec", "")
        val favicon = obj.optString("favicon").ifBlank { null }
        if (url.isNotBlank()) {
            list.add(
                WebTrack(
                    title = name,
                    subtitle = if (codec.isNotBlank()) "$country • $codec" else country,
                    streamUrl = url,
                    artworkUrl = favicon,
                    isRadio = true
                )
            )
        }
    }
    return list
}

suspend fun searchAudiusTracks(query: String): List<WebTrack> = try {
    val encoded = URLEncoder.encode(query.trim(), "UTF-8")
    parseAudiusJson(httpGet("https://api.audius.co/v1/tracks/search?query=$encoded&app_name=WebStreamA06"))
} catch (e: Exception) {
    emptyList()
}

suspend fun fetchTrendingAudius(): List<WebTrack> = try {
    parseAudiusJson(httpGet("https://api.audius.co/v1/tracks/trending?limit=30&app_name=WebStreamA06"))
} catch (e: Exception) {
    emptyList()
}

fun parseAudiusJson(raw: String): List<WebTrack> {
    val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
    val list = mutableListOf<WebTrack>()
    for (i in 0 until data.length()) {
        val obj = data.getJSONObject(i)
        val id = obj.optString("id")
        val title = obj.optString("title", "Unknown Track")
        val artist = obj.optJSONObject("user")?.optString("name", "Audius Artist") ?: "Audius"
        val artObj = obj.optJSONObject("artwork")
        val artUrl = artObj?.optString("480x480")?.ifBlank { artObj.optString("150x150") }
        val streamable = obj.optBoolean("is_streamable", true)
        if (id.isNotBlank() && streamable) {
            list.add(
                WebTrack(
                    title = title,
                    subtitle = artist,
                    streamUrl = "https://api.audius.co/v1/tracks/$id/stream?app_name=WebStreamA06",
                    artworkUrl = artUrl,
                    isRadio = false
                )
            )
        }
    }
    return list
}
