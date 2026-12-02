package com.example.redesocialfrontend.clipsnap.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.redesocialfrontend.clipsnap.app.data.Clip

@Suppress("unused")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: ClipViewModel,
    currentUserId: String,
    userToken: String? = null
) {
    val clips by viewModel.clips.collectAsState()
    val likeStates by viewModel.likeStates.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(userToken) {
        viewModel.loadClips(userToken = userToken)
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
        topBar = {
            TopAppBar(
                title = { Text("ClipSnap Feed") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if ((errorMessage != null) && clips.isEmpty()) {
                Text(
                    text = errorMessage ?: "Erro desconhecido",
                    color = Color.Red,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                )
            } else if (clips.isEmpty()) {
                Text(
                    text = "Nenhum clip encontrado. Publica o primeiro clip!",
                    modifier = Modifier.align(Alignment.Center).padding(16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(clips) { clip ->
                        val likeState = likeStates[clip.id] ?: ClipLikeState()
                        ClipCard(
                            clip = clip,
                            isLiked = likeState.isLiked,
                            likesCount = likeState.count,
                            onLikeClick = {
                                viewModel.toggleLike(clip.id, userToken)
                            },
                            onViewRecorded = {
                                viewModel.recordView(clip.id, currentUserId)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ClipCard(
    clip: Clip,
    isLiked: Boolean,
    likesCount: Int,
    onLikeClick: () -> Unit,
    onViewRecorded: () -> Unit
) {
    LaunchedEffect(clip.id) {
        onViewRecorded()
    }

    Card(
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = clip.title, style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Categoria: ${clip.category}", style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
            if (!clip.description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = clip.description, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val durationText = clip.durationSeconds?.let { "${it}s" } ?: "N/A"
                Text(text = "Duração: $durationText", style = MaterialTheme.typography.bodySmall)

                if (isLiked) {
                    Button(
                        onClick = onLikeClick,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("❤️ $likesCount")
                    }
                } else {
                    OutlinedButton(onClick = onLikeClick) {
                        Text("🤍 $likesCount")
                    }
                }
            }
        }
    }
}

