@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.media3.common.util.UnstableApi::class
)

package com.example.redesocialfrontend.clipsnap.app.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.redesocialfrontend.clipsnap.app.data.Clip

@Suppress("unused")
@Composable
fun FeedScreen(
    viewModel: ClipViewModel,
    currentUserId: String,
    userToken: String? = null,
    targetClipId: String? = null,
    onTargetClipConsumed: () -> Unit = {},
    onOpenUserProfile: (String) -> Unit = {},
    onOpenPublishScreen: () -> Unit = {},
    onOpenFavorites: () -> Unit = {},
    onOpenMessages: () -> Unit = {}
) {
    var clipToSave by remember { mutableStateOf<String?>(null) }
    var clipToShare by remember { mutableStateOf<String?>(null) }
    clipToShare?.let { id ->
        ShareClipDialog(clipId = id, viewModel = viewModel, currentUserId = currentUserId, userToken = userToken, onDismiss = { clipToShare = null })
    }
    val unreadCount by viewModel.unreadCount.collectAsState()
    val infoMessage by viewModel.infoMessage.collectAsState()
    LaunchedEffect(userToken) { viewModel.loadUnreadCount(userToken) }
    clipToSave?.let { id ->
        SaveToListDialog(clipId = id, viewModel = viewModel, userToken = userToken, onDismiss = { clipToSave = null })
    }
    val clips by viewModel.clips.collectAsState()
    val userNames by viewModel.userNames.collectAsState()
    val likeStates by viewModel.likeStates.collectAsState()
    val ratingStates by viewModel.ratingStates.collectAsState()
    val commentsState by viewModel.commentsState.collectAsState()
    val loadingComments by viewModel.loadingComments.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeSearchFilter by remember { mutableStateOf("") }

    LaunchedEffect(targetClipId, clips) {
        val id = targetClipId
        if (!id.isNullOrBlank()) {
            val found = clips.find { it.id == id }
            if (found != null) {
                activeSearchFilter = found.title
            } else {
                activeSearchFilter = id
            }
            onTargetClipConsumed()
        }
    }

    val listState = rememberLazyListState()
    var showFilterBar by remember { mutableStateOf(true) }

    LaunchedEffect(listState) {
        var previousIndex = listState.firstVisibleItemIndex
        var previousScrollOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (currentIndex, currentOffset) ->
                if (currentIndex > previousIndex || (currentIndex == previousIndex && currentOffset > previousScrollOffset + 15)) {
                    showFilterBar = false
                } else if (currentIndex < previousIndex || (currentIndex == previousIndex && currentOffset < previousScrollOffset - 15)) {
                    showFilterBar = true
                }
                previousIndex = currentIndex
                previousScrollOffset = currentOffset
            }
    }

    val filteredClips = remember(clips, activeSearchFilter, userNames) {
        val query = activeSearchFilter.trim().lowercase()
        if (query.isBlank()) {
            clips
        } else {
            clips.filter { clip ->
                val titleMatch = clip.title.lowercase().contains(query)
                val descMatch = clip.description?.lowercase()?.contains(query) == true
                val catMatch = clip.category.lowercase().contains(query)
                val authorMatch = userNames[clip.userId]?.lowercase()?.contains(query) == true
                titleMatch || descMatch || catMatch || authorMatch
            }
        }
    }

    val feedMode by viewModel.feedMode.collectAsState()
    val isLoggedIn = !userToken.isNullOrBlank() && currentUserId.isNotBlank()
    val activeMode = feedMode?.takeIf { isLoggedIn || it != "for_you" } ?: if (isLoggedIn) "for_you" else "popular"

    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val categories by viewModel.categories.collectAsState()

    LaunchedEffect(Unit) { viewModel.loadCategories() }
    LaunchedEffect(userToken, activeMode, selectedCategory) {
        viewModel.loadFeed(userToken, currentUserId)
    }

    LaunchedEffect(infoMessage) {
        infoMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearInfo()
        }
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let { msg ->
            if (clips.isNotEmpty()) {
                snackbarHostState.showSnackbar(msg)
                viewModel.clearError()
            }
        }
    }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
          Column {
            TopAppBar(
                title = { Text("Feed", color = Color.White) },
                actions = {
                    TextButton(onClick = onOpenPublishScreen) {
                        Text("➕ Publicar", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    }
                    if (currentUserId.isNotBlank()) {
                        TextButton(onClick = onOpenMessages) {
                            BadgedBox(badge = { if (unreadCount > 0) Badge { Text("$unreadCount") } }) {
                                Text("✉️", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        TextButton(onClick = onOpenFavorites) {
                            Text("🔖", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    TextButton(onClick = { onOpenUserProfile(currentUserId) }) {
                        Text(
                            if (currentUserId.isBlank()) "🔑 Entrar" else "👤 Perfil",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1E1E1E),
                ),
            )
            AnimatedVisibility(
                visible = showFilterBar,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    val modes = buildList {
                        if (isLoggedIn) add("for_you" to "✨ Para ti")
                        add("popular" to "🔥 Populares")
                        add("recent" to "🕒 Recentes")
                        add("rating" to "⭐ Rating")
                        add("views" to "👁 Mais vistos")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1E1E1E))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        modes.forEach { (mode, label) ->
                            FilterChip(
                                selected = activeMode == mode,
                                onClick = { viewModel.setFeedMode(mode) },
                                label = { Text(label) }
                            )
                        }
                    }
                    if (categories.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1E1E1E))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { viewModel.setCategory(null) },
                                label = { Text("Todas") }
                            )
                            categories.forEach { category ->
                                FilterChip(
                                    selected = selectedCategory == category,
                                    onClick = { viewModel.setCategory(if (selectedCategory == category) null else category) },
                                    label = { Text("#$category") }
                                )
                            }
                        }
                    }
                }
            }
          }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        BackHandler(enabled = activeSearchFilter.isNotBlank()) {
            activeSearchFilter = ""
            searchQuery = ""
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(paddingValues)
        ) {
            val foundUsers by viewModel.userSearchResults.collectAsState()
            LaunchedEffect(activeSearchFilter) { viewModel.searchUsers(activeSearchFilter) }
            if (activeSearchFilter.isNotBlank() && foundUsers.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Utilizadores:", color = Color.LightGray, style = MaterialTheme.typography.labelLarge)
                    foundUsers.forEach { user ->
                        AssistChip(
                            onClick = { onOpenUserProfile(user.id) },
                            label = { Text("👤 @${user.gamertag}") }
                        )
                    }
                }
            }
            if (activeSearchFilter.isNotBlank()) {
                Surface(
                    color = Color(0xFF252525),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "🔎 Filtro ativo: \"$activeSearchFilter\"",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                activeSearchFilter = ""
                                searchQuery = ""
                            }
                        ) {
                            Text("✕ Mostrar todos", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            } else if ((errorMessage != null) && clips.isEmpty()) {
                Text(
                    text = errorMessage ?: "Erro desconhecido",
                    color = Color(0xFFFF6B6B),
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                )
            } else if (filteredClips.isEmpty()) {
                Text(
                    text = if (activeSearchFilter.isNotBlank()) "Nenhum clip encontrado para \"$activeSearchFilter\"." else "Nenhum clip encontrado.",
                    color = Color.LightGray,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                )
            } else {
                val activeClipId by remember(filteredClips) {
                    derivedStateOf {
                        val layoutInfo = listState.layoutInfo
                        val visibleItems = layoutInfo.visibleItemsInfo
                        if (visibleItems.isEmpty()) null
                        else {
                            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                            visibleItems
                                .filter { item -> item.key is String }
                                .minByOrNull { item ->
                                    val itemCenter = item.offset + item.size / 2
                                    kotlin.math.abs(itemCenter - viewportCenter)
                                }?.key as? String
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 16.dp, start = 16.dp, end = 16.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(filteredClips, key = { clip -> clip.id }) { clip ->
                        val likeState = likeStates[clip.id] ?: ClipLikeState()
                        val clipComments = commentsState[clip.id] ?: emptyList()
                        val isCommentsLoading = clip.id in loadingComments
                        val publisherName = userNames[clip.userId] ?: "utilizador"

                        ClipCard(
                            clip = clip,
                            publisherName = publisherName,
                            userNames = userNames,
                            isLiked = likeState.isLiked,
                            likesCount = likeState.count,
                            ratingState = ratingStates[clip.id] ?: ClipRatingState(),
                            onRate = { stars -> viewModel.rateClip(clip.id, stars, userToken) },
                            onSaveClick = if (userToken.isNullOrBlank()) null else ({ clipToSave = clip.id }),
                            onShareClick = if (userToken.isNullOrBlank()) null else ({ clipToShare = clip.id }),
                            isPlayingSound = (clip.id == activeClipId),
                            commentsList = clipComments,
                            isCommentsLoading = isCommentsLoading,
                            onLikeClick = {
                                viewModel.toggleLike(clip.id, userToken)
                            },
                            onViewRecorded = {
                                viewModel.recordView(clip.id, currentUserId)
                            },
                            onToggleComments = { expanded ->
                                if (expanded) {
                                    viewModel.loadComments(clip.id)
                                }
                            },
                            onAddComment = { text ->
                                viewModel.addComment(clip.id, text, userToken)
                            },
                            onOpenUserProfile = onOpenUserProfile
                        )
                    }
                }
            }

            // Fixed Floating Search Button (Bottom-Right)
            if (!isSearchOpen) {
                ExtendedFloatingActionButton(
                    onClick = { isSearchOpen = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                ) {
                    Text("Search 🔍", style = MaterialTheme.typography.labelLarge)
                }
            }

            // Search Bar Overlay (Bottom-Center)
            if (isSearchOpen) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF282828)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Pesquisar user ou clip...", color = Color.Gray) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    activeSearchFilter = searchQuery.trim()
                                    isSearchOpen = false
                                }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = Color.Gray
                            )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                activeSearchFilter = searchQuery.trim()
                                isSearchOpen = false
                            }
                        ) {
                            Text("🔍", style = MaterialTheme.typography.titleLarge)
                        }
                        IconButton(
                            onClick = {
                                searchQuery = ""
                                activeSearchFilter = ""
                                isSearchOpen = false
                            }
                        ) {
                            Text("✕", style = MaterialTheme.typography.titleLarge, color = Color(0xFFFF6B6B))
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
fun ClipCard(
    clip: Clip,
    publisherName: String,
    userNames: Map<String, String>,
    isLiked: Boolean,
    likesCount: Int,
    ratingState: ClipRatingState = ClipRatingState(),
    onRate: (Int) -> Unit = {},
    onSaveClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null,
    isPlayingSound: Boolean = false,
    commentsList: List<com.example.redesocialfrontend.clipsnap.app.data.Comment>,
    isCommentsLoading: Boolean,
    onLikeClick: () -> Unit,
    onViewRecorded: () -> Unit,
    onToggleComments: (Boolean) -> Unit,
    onAddComment: (String) -> Unit,
    onOpenUserProfile: (String) -> Unit = {}
) {
    var isCommentsExpanded by remember { mutableStateOf(false) }
    var newCommentText by remember { mutableStateOf("") }

    LaunchedEffect(clip.id) {
        onViewRecorded()
    }

    Card(
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF282828)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row: Clip Title on Left, Publisher Username Button on Top Right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = clip.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onOpenUserProfile(clip.userId) }
                ) {
                    Text(
                        text = "@$publisherName",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Categoria: ${clip.category}",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFAAAAAA)
            )
            if (clip.latitude != null && clip.longitude != null) {
                Text(
                    text = "📍 %.4f, %.4f".format(clip.latitude, clip.longitude),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF888888)
                )
            }

            if (!clip.description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = clip.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFDDDDDD)
                )
            }

            if (clip.videoUrl.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                VideoPlayer(
                    videoUrl = clip.videoUrl,
                    isPlayingSound = isPlayingSound,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onDeleteClick != null) {
                        var showDeleteConfirm by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B6B)),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text("🗑️", color = Color(0xFFFF6B6B))
                        }
                        if (showDeleteConfirm) {
                            AlertDialog(
                                onDismissRequest = { showDeleteConfirm = false },
                                title = { Text("Apagar clip") },
                                text = { Text("Tens a certeza que queres eliminar este clip?") },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            showDeleteConfirm = false
                                            onDeleteClick()
                                        }
                                    ) {
                                        Text("Apagar", color = Color(0xFFFF6B6B))
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showDeleteConfirm = false }) {
                                        Text("Cancelar")
                                    }
                                }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            isCommentsExpanded = !isCommentsExpanded
                            onToggleComments(isCommentsExpanded)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("💬 ${commentsList.size}", color = Color.White)
                    }

                    if (onSaveClick != null) {
                        OutlinedButton(
                            onClick = onSaveClick,
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text("🔖", color = Color.White)
                        }
                    }
                    if (onShareClick != null) {
                        OutlinedButton(
                            onClick = onShareClick,
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text("📤", color = Color.White)
                        }
                    }

                    if (isLiked) {
                        Button(
                            onClick = onLikeClick,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("❤️ $likesCount", color = Color.White)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onLikeClick,
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("🤍 $likesCount", color = Color.White)
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                (1..5).forEach { star ->
                    TextButton(
                        onClick = { onRate(star) },
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(36.dp)
                    ) {
                        val filled = (ratingState.myStars ?: 0) >= star
                        Text(if (filled) "★" else "☆", color = Color(0xFFFFC107), style = MaterialTheme.typography.titleLarge)
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (ratingState.count > 0) "%.1f (%d)".format(ratingState.average, ratingState.count) else "Sem avaliações",
                    color = Color.LightGray,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            if (isCommentsExpanded) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = Color(0xFF444444)
                )
                Text(
                    text = "Comentários",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (isCommentsLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(8.dp),
                        color = Color.White
                    )
                } else if (commentsList.isEmpty()) {
                    Text(
                        text = "Sem comentários ainda. Seja o primeiro a comentar!",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFAAAAAA),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        commentsList.forEach { comment ->
                            val authorName = comment.gamertag
                                ?: comment.userId?.let { userNames[it] }
                                ?: "utilizador"

                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = Color(0xFF383838)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "$authorName: ${comment.content}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newCommentText,
                        onValueChange = { newCommentText = it },
                        placeholder = { Text("Escreve um comentário...", color = Color.Gray) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Color.Gray
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (newCommentText.isNotBlank()) {
                                onAddComment(newCommentText.trim())
                                newCommentText = ""
                            }
                        },
                        enabled = newCommentText.isNotBlank()
                    ) {
                        Text("Enviar")
                    }
                }
            }
        }
    }
}

@Composable
fun VideoPlayer(
    videoUrl: String,
    isPlayingSound: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }

    var isFullScreen by remember { mutableStateOf(false) }
    var isUiVisible by remember { mutableStateOf(false) }

    val formattedUrl = remember(videoUrl) {
        when {
            videoUrl.startsWith("http://") || videoUrl.startsWith("https://") -> {
                videoUrl.replace("localhost", "127.0.0.1")
            }
            videoUrl.startsWith("/") -> {
                "http://127.0.0.1:3002$videoUrl"
            }
            else -> {
                "http://127.0.0.1:3002/$videoUrl"
            }
        }
    }

    val exoPlayer = remember(context, formattedUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(formattedUrl)))
            repeatMode = ExoPlayer.REPEAT_MODE_ONE
            //prepare()
        }
    }

    LaunchedEffect(isPlayingSound) {
        if (isPlayingSound) {
            exoPlayer.volume = 1f
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.volume = 0f
            exoPlayer.playWhenReady = false
        }
    }

    LaunchedEffect(isFullScreen) {
        isUiVisible = false
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.playWhenReady = false
            } else if (event == Lifecycle.Event.ON_RESUME) {
                if (isPlayingSound) {
                    exoPlayer.playWhenReady = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    Box(modifier = modifier) {
        key(isFullScreen) {
            if (!isFullScreen) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            controllerAutoShow = false
                            controllerShowTimeoutMs = 3000
                            hideController()
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setControllerVisibilityListener(
                                PlayerView.ControllerVisibilityListener { visibility ->
                                    isUiVisible = visibility == android.view.View.VISIBLE
                                }
                            )
                        }
                    },
                    update = { playerView ->
                        if (playerView.player != exoPlayer) {
                            playerView.player = exoPlayer
                        }
                        playerView.controllerAutoShow = false
                        playerView.setControllerVisibilityListener(
                            PlayerView.ControllerVisibilityListener { visibility ->
                                isUiVisible = visibility == android.view.View.VISIBLE
                            }
                        )
                        if (isUiVisible && !playerView.isControllerFullyVisible) {
                            playerView.showController()
                        } else if (!isUiVisible && playerView.isControllerFullyVisible) {
                            playerView.hideController()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (isUiVisible) {
            IconButton(
                onClick = { isFullScreen = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(36.dp)
                    .background(Color(0x88000000), shape = androidx.compose.foundation.shape.CircleShape)
            ) {
                Text("⛶", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    if (isFullScreen) {
        Dialog(
            onDismissRequest = { isFullScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            DisposableEffect(Unit) {
                val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                onDispose {
                    activity?.requestedOrientation = originalOrientation
                }
            }

            BackHandler { isFullScreen = false }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = true
                            controllerAutoShow = false
                            controllerShowTimeoutMs = 3000
                            hideController()
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setControllerVisibilityListener(
                                PlayerView.ControllerVisibilityListener { visibility ->
                                    isUiVisible = visibility == android.view.View.VISIBLE
                                }
                            )
                        }
                    },
                    update = { playerView ->
                        if (playerView.player != exoPlayer) {
                            playerView.player = exoPlayer
                        }
                        playerView.controllerAutoShow = false
                        playerView.setControllerVisibilityListener(
                            PlayerView.ControllerVisibilityListener { visibility ->
                                isUiVisible = visibility == android.view.View.VISIBLE
                            }
                        )
                        if (isUiVisible && !playerView.isControllerFullyVisible) {
                            playerView.showController()
                        } else if (!isUiVisible && playerView.isControllerFullyVisible) {
                            playerView.hideController()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (isUiVisible) {
                    IconButton(
                        onClick = { isFullScreen = false },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(16.dp)
                            .size(44.dp)
                            .background(Color(0xAA000000), shape = androidx.compose.foundation.shape.CircleShape)
                    ) {
                        Text("↙", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): android.app.Activity? {
    var ctx = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

