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
    onOpenUserProfile: (String) -> Unit = {}
) {
    val userProfiles by viewModel.userProfiles.collectAsState()
    val isLoadingProfile by viewModel.isLoadingProfile.collectAsState()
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
                                    text = "${userProfile.clips?.size ?: 0} clips publicados",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF888888)
                                )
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