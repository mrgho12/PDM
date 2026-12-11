@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.redesocialfrontend.clipsnap.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.redesocialfrontend.clipsnap.app.data.User

@Composable
fun ProfileScreen(
    userId: String,
    viewModel: ClipViewModel,
    currentUserId: String,
    userToken: String? = null,
    onBackToFeed: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
    onLogout: () -> Unit = {}
) {
    val isOwnProfile = currentUserId.isNotBlank() && currentUserId == userId
    val dashboard by viewModel.dashboard.collectAsState()
    val userProfiles by viewModel.userProfiles.collectAsState()
    val isLoadingProfile by viewModel.isLoadingProfile.collectAsState()
    val followStates by viewModel.followStates.collectAsState()
    val ratingHistogram by viewModel.ratingHistogram.collectAsState()
    LaunchedEffect(userId, userToken) {
        viewModel.loadFollowState(userId, userToken)
    }
    val userNames by viewModel.userNames.collectAsState()
    val likeStates by viewModel.likeStates.collectAsState()
    val commentsState by viewModel.commentsState.collectAsState()
    val loadingComments by viewModel.loadingComments.collectAsState()

    val userProfile: User? = userProfiles[userId]

    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeSearchFilter by remember { mutableStateOf("") }

    val userClips = userProfile?.clips ?: emptyList()
    val filteredClips = remember(userClips, activeSearchFilter) {
        val query = activeSearchFilter.trim().lowercase()
        if (query.isBlank()) {
            userClips
        } else {
            userClips.filter { clip ->
                val titleMatch = clip.title.lowercase().contains(query)
                val descMatch = clip.description?.lowercase()?.contains(query) == true
                val catMatch = clip.category.lowercase().contains(query)
                titleMatch || descMatch || catMatch
            }
        }
    }

    LaunchedEffect(userId, userToken) {
        viewModel.loadUserProfile(userId, userToken)
        if (isOwnProfile) viewModel.loadDashboard(userId, userToken)
    }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (userProfile != null) "@${userProfile.gamertag}" else "Perfil",
                        color = Color.White
                    )
                },
                navigationIcon = {
                    TextButton(onClick = onBackToFeed) {
                        Text("← Feed", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                    }
                },
                actions = {
                    if (isOwnProfile) {
                        TextButton(onClick = onLogout) {
                            Text("Sair", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1E1E1E)
                )
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(paddingValues)
        ) {
            if (isLoadingProfile && userProfile == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            } else if (userProfile == null) {
                Text(
                    text = "Perfil não encontrado.",
                    color = Color.LightGray,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 16.dp, start = 16.dp, end = 16.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF282828)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "👤",
                                    style = MaterialTheme.typography.displayMedium
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "@${userProfile.gamertag}",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (!userProfile.bio.isNullOrBlank()) userProfile.bio else "Sem bio definida.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFCCCCCC)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "${userProfile.clips?.size ?: 0} clips · ${userProfile.followersCount} seguidores · ${userProfile.followingCount} a seguir",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF888888)
                                )
                                if (!isOwnProfile && !userToken.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val isFollowing = followStates[userId] == true
                                    if (isFollowing) {
                                        OutlinedButton(onClick = { viewModel.toggleFollow(userId, userToken) }) {
                                            Text("✓ A seguir", color = Color.White)
                                        }
                                    } else {
                                        Button(onClick = { viewModel.toggleFollow(userId, userToken) }) {
                                            Text("➕ Seguir")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val stats = dashboard
                    if (isOwnProfile && stats != null && stats.userId == userId) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF282828)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text("📊 Dashboard", style = MaterialTheme.typography.titleMedium, color = Color.White)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceAround
                                    ) {
                                        StatTile("Clips", stats.totalClips)
                                        StatTile("Visualizações", stats.totalViews)
                                        StatTile("Likes", stats.totalLikes)
                                    }
                                    stats.mostViewedClip?.let { top ->
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = "Mais visto: ${top.title} (${top.views} visualizações)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFFCCCCCC)
                                        )
                                    }

                                    val myClips = userProfile.clips.orEmpty()
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceAround
                                    ) {
                                        StatTile("Comentários", myClips.sumOf { it.commentsCount })
                                        StatTile("Ratings", ratingHistogram?.count ?: 0)
                                        StatTile("Seguidores", userProfile.followersCount)
                                    }

                                    ratingHistogram?.let { summary ->
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            "Histograma de ratings (média %.1f ★)".format(summary.average),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White
                                        )
                                        val maxCount = summary.histogram.values.maxOrNull()?.coerceAtLeast(1) ?: 1
                                        (5 downTo 1).forEach { stars ->
                                            val count = summary.histogram[stars.toString()] ?: 0
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(vertical = 2.dp)
                                            ) {
                                                Text("$stars★", color = Color(0xFFFFC107), modifier = Modifier.width(32.dp))
                                                LinearProgressIndicator(
                                                    progress = { count.toFloat() / maxCount },
                                                    modifier = Modifier.weight(1f).height(10.dp),
                                                    color = Color(0xFFFFC107),
                                                    trackColor = Color(0xFF3A3A3A)
                                                )
                                                Text("$count", color = Color.LightGray, modifier = Modifier.width(36.dp).padding(start = 8.dp))
                                            }
                                        }
                                    }

                                    if (myClips.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text("Histórico de publicações", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                        myClips.sortedByDescending { it.createdAt }.forEach { clip ->
                                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                                Text(
                                                    "${clip.createdAt.take(10)}  ${clip.title}",
                                                    color = Color(0xFFCCCCCC),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    "👁${clip.views} ❤️${clip.likesCount} 💬${clip.commentsCount} ⭐${"%.1f".format(clip.ratingAvg ?: 0.0)}",
                                                    color = Color(0xFF999999),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Clips Publicados",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                    }

                    if (filteredClips.isEmpty()) {
                        item {
                            Text(
                                text = if (activeSearchFilter.isNotBlank()) "Nenhum clip encontrado para \"$activeSearchFilter\"." else "Este utilizador ainda não publicou clips.",
                                color = Color.Gray,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                    } else {
                        items(filteredClips) { clip ->
                            val likeState = likeStates[clip.id] ?: ClipLikeState()
                            val clipComments = commentsState[clip.id] ?: emptyList()
                            val isCommentsLoading = clip.id in loadingComments
                            val publisherName = userNames[clip.userId] ?: userProfile.gamertag

                            ClipCard(
                                clip = clip,
                                publisherName = publisherName,
                                userNames = userNames,
                                isLiked = likeState.isLiked,
                                likesCount = likeState.count,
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
                            placeholder = { Text("Pesquisar clip...", color = Color.Gray) },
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
@Composable
private fun StatTile(label: String, value: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFF888888))
    }
}
