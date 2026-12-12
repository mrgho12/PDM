package com.example.redesocialfrontend.clipsnap.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    viewModel: ClipViewModel,
    userToken: String?,
    onBack: () -> Unit,
    onOpenClip: (String) -> Unit = {}
) {
    val lists by viewModel.favoriteLists.collectAsState()
    val clips by viewModel.favoriteClips.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    var newListName by remember { mutableStateOf("") }
    var expandedListId by remember { mutableStateOf<Int?>(null) }
    var listToDelete by remember { mutableStateOf<Int?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(userToken) {
        viewModel.loadFavoriteLists(userToken, withClips = true)
    }
    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = { Text("Os meus favoritos", color = Color.White) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("←", color = Color.White, style = MaterialTheme.typography.titleLarge) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1E1E1E))
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newListName,
                        onValueChange = { if (it.length <= 60) newListName = it },
                        placeholder = { Text("Nome da nova lista", color = Color.Gray) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = newListName.isNotBlank(),
                        onClick = {
                            viewModel.createFavoriteList(newListName, userToken)
                            newListName = ""
                        }
                    ) { Text("Criar") }
                }
            }

            if (lists.isEmpty()) {
                item {
                    Text(
                        "Ainda não tens listas. Cria uma aqui ou toca em 🔖 num clip.",
                        color = Color.Gray
                    )
                }
            }

            items(lists, key = { it.id }) { list ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E))) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expandedListId = if (expandedListId == list.id) null else list.id }
                        ) {
                            Text(
                                "📁 ${list.name} (${list.clipIds.size})",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { listToDelete = list.id }) {
                                Text("🗑", color = Color(0xFFFF6B6B))
                            }
                        }
                        if (expandedListId == list.id) {
                            if (list.clipIds.isEmpty()) {
                                Text("Lista vazia.", color = Color.Gray)
                            }
                            list.clipIds.forEach { clipId ->
                                val clip = clips[clipId]
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenClip(clipId.toString()) }
                                        .padding(vertical = 4.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(clip?.title ?: "Clip #$clipId", color = Color.White, style = MaterialTheme.typography.titleSmall)
                                        clip?.let {
                                            Text(
                                                "${it.category} · 👁 ${it.views} · ❤️ ${it.likesCount}  (Ver clip ↗)",
                                                color = MaterialTheme.colorScheme.primary,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    TextButton(onClick = {
                                        viewModel.toggleClipInList(list.id, clipId.toString(), userToken)
                                    }) { Text("Remover", color = Color(0xFFFF6B6B)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    listToDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { listToDelete = null },
            title = { Text("Apagar lista?") },
            text = { Text("A lista \"${lists.find { it.id == id }?.name}\" vai ser apagada.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteFavoriteList(id, userToken)
                    listToDelete = null
                }) { Text("Apagar") }
            },
            dismissButton = { TextButton(onClick = { listToDelete = null }) { Text("Cancelar") } }
        )
    }
}

// Diálogo para guardar um clip numa ou mais listas (ou criar uma nova)
@Composable
fun SaveToListDialog(
    clipId: String,
    viewModel: ClipViewModel,
    userToken: String?,
    onDismiss: () -> Unit
) {
    val lists by viewModel.favoriteLists.collectAsState()
    var newListName by remember { mutableStateOf("") }
    val id = clipId.toIntOrNull()

    LaunchedEffect(Unit) { viewModel.loadFavoriteLists(userToken) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Guardar em lista") },
        text = {
            Column {
                lists.forEach { list ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleClipInList(list.id, clipId, userToken) }
                    ) {
                        Checkbox(
                            checked = id != null && id in list.clipIds,
                            onCheckedChange = { viewModel.toggleClipInList(list.id, clipId, userToken) }
                        )
                        Text(list.name)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newListName,
                        onValueChange = { if (it.length <= 60) newListName = it },
                        placeholder = { Text("Nova lista") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = newListName.isNotBlank(),
                        onClick = {
                            viewModel.createFavoriteList(newListName, userToken, clipId)
                            newListName = ""
                        }
                    ) { Text("Criar") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}
