package com.example.redesocialfrontend.clipsnap.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.redesocialfrontend.clipsnap.app.data.Clip

// Lista de conversas; ao escolher uma abre o chat com esse utilizador
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    viewModel: ClipViewModel,
    currentUserId: String,
    userToken: String?,
    onBack: () -> Unit,
    onOpenClip: (String) -> Unit = {}
) {
    var openChatWith by remember { mutableStateOf<String?>(null) }
    val chatUser = openChatWith
    BackHandler(enabled = chatUser != null) {
        openChatWith = null
        viewModel.loadConversations(userToken)
    }
    if (chatUser != null) {
        ChatScreen(viewModel, chatUser, currentUserId, userToken, onBack = {
            openChatWith = null
            viewModel.loadConversations(userToken)
        }, onOpenClip = onOpenClip)
        return
    }

    val conversations by viewModel.conversations.collectAsState()
    val userNames by viewModel.userNames.collectAsState()
    var showNewChat by remember { mutableStateOf(false) }

    LaunchedEffect(userToken) { viewModel.loadConversations(userToken) }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = { Text("Mensagens", color = Color.White) },
                navigationIcon = { TextButton(onClick = onBack) { Text("←", color = Color.White, style = MaterialTheme.typography.titleLarge) } },
                actions = { TextButton(onClick = { showNewChat = true }) { Text("✏️ Nova") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1E1E1E))
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (conversations.isEmpty()) {
                item { Text("Ainda não tens conversas.", color = Color.Gray) }
            }
            items(conversations, key = { it.userId }) { conversation ->
                val last = conversation.lastMessage
                val preview = last.content ?: "🎬 Clip partilhado"
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                    modifier = Modifier.fillMaxWidth().clickable { openChatWith = conversation.userId }
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("@${userNames[conversation.userId] ?: "utilizador"}", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            Text(
                                (if (last.senderId == currentUserId) "Tu: " else "") + preview,
                                color = Color.Gray,
                                maxLines = 1,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (conversation.unread > 0) {
                            Badge { Text("${conversation.unread}") }
                        }
                    }
                }
            }
        }
    }

    if (showNewChat) {
        UserPickerDialog(
            title = "Nova mensagem",
            viewModel = viewModel,
            currentUserId = currentUserId,
            onPick = { userId ->
                showNewChat = false
                openChatWith = userId
            },
            onDismiss = { showNewChat = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ClipViewModel,
    otherUserId: String,
    currentUserId: String,
    userToken: String?,
    onBack: () -> Unit,
    onOpenClip: (String) -> Unit = {}
) {
    val messages by viewModel.chatMessages.collectAsState()
    val userNames by viewModel.userNames.collectAsState()
    val clips by viewModel.favoriteClips.collectAsState()
    var text by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(otherUserId) { viewModel.loadChat(otherUserId, userToken) }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = { Text("@${userNames[otherUserId] ?: "utilizador"}", color = Color.White) },
                navigationIcon = { TextButton(onClick = onBack) { Text("←", color = Color.White, style = MaterialTheme.typography.titleLarge) } },
                actions = { TextButton(onClick = { viewModel.loadChat(otherUserId, userToken) }) { Text("⟳") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1E1E1E))
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF1E1E1E)).padding(8.dp).navigationBarsPadding().imePadding(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 1000) text = it },
                    placeholder = { Text("Mensagem…", color = Color.Gray) },
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        viewModel.sendMessage(otherUserId, text, userToken)
                        text = ""
                    }
                ) { Text("Enviar") }
            }
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                val mine = message.senderId == currentUserId
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier
                            .widthIn(max = 280.dp)
                            .background(if (mine) MaterialTheme.colorScheme.primary else Color(0xFF2C2C2C), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        message.clipId?.let { clipId -> SharedClipPreview(clips[clipId], clipId, onClick = { onOpenClip(clipId.toString()) }) }
                        message.content?.let { Text(it, color = Color.White) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedClipPreview(clip: Clip?, clipId: Int, onClick: () -> Unit = {}) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(bottom = 6.dp)
    ) {
        Text("🎬 ${clip?.title ?: "Clip #$clipId"}", color = Color.White, style = MaterialTheme.typography.titleSmall)
        clip?.let {
            Text("#${it.category} · 👁 ${it.views} · ❤️ ${it.likesCount}  (Ver clip ↗)", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// Escolher um utilizador: por defeito os que segues, ou pesquisa por gamertag
@Composable
fun UserPickerDialog(
    title: String,
    viewModel: ClipViewModel,
    currentUserId: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val users by viewModel.shareTargets.collectAsState()
    var query by remember { mutableStateOf("") }

    LaunchedEffect(query) { viewModel.loadShareTargets(currentUserId, query) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Pesquisar gamertag") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (users.isEmpty()) {
                    Text(if (query.isBlank()) "Ainda não segues ninguém. Pesquisa um utilizador." else "Nenhum utilizador encontrado.")
                }
                Column(Modifier.heightIn(max = 300.dp)) {
                    users.take(20).forEach { user ->
                        Text(
                            "@${user.gamertag}",
                            modifier = Modifier.fillMaxWidth().clickable { onPick(user.id) }.padding(vertical = 10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } }
    )
}

// Partilhar um clip: escolhe o destinatário e (opcional) uma mensagem
@Composable
fun ShareClipDialog(
    clipId: String,
    viewModel: ClipViewModel,
    currentUserId: String,
    userToken: String?,
    onDismiss: () -> Unit
) {
    UserPickerDialog(
        title = "Partilhar clip com…",
        viewModel = viewModel,
        currentUserId = currentUserId,
        onPick = { userId ->
            viewModel.sendMessage(userId, "", userToken, clipId = clipId)
            onDismiss()
        },
        onDismiss = onDismiss
    )
}
