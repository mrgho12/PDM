@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.redesocialfrontend.clipsnap.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun PublishClipScreen(
    viewModel: ClipViewModel,
    userToken: String?,
    onClipPublished: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val isPublishing by viewModel.isPublishing.collectAsState()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var titleText by remember { mutableStateOf("") }
    var categoryText by remember { mutableStateOf("") }
    var descriptionText by remember { mutableStateOf("") }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
        }
    }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = { Text("Publicar Clip", color = Color.White) },
                navigationIcon = {
                    TextButton(onClick = onCancel) {
                        Text("← Feed", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF1E1E1E)
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Video Picker Section
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF282828)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (selectedUri != null) "✓ Vídeo Selecionado" else "Escolhe o vídeo a publicar",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (selectedUri != null) {
                        Text(
                            text = selectedUri.toString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    Button(
                        onClick = { videoPickerLauncher.launch("video/*") }
                    ) {
                        Text(if (selectedUri == null) "Escolher Ficheiro / Galeria 📁" else "Alterar Vídeo 📁")
                    }
                }
            }

            // Form Fields
            OutlinedTextField(
                value = titleText,
                onValueChange = { titleText = it },
                label = { Text("Título", color = Color.Gray) },
                placeholder = { Text("Ex: O meu melhor golo", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Gray
                )
            )

            OutlinedTextField(
                value = categoryText,
                onValueChange = { categoryText = it },
                label = { Text("Categoria", color = Color.Gray) },
                placeholder = { Text("Ex: gaming, music, sports...", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Gray
                )
            )

            OutlinedTextField(
                value = descriptionText,
                onValueChange = { descriptionText = it },
                label = { Text("Descrição", color = Color.Gray) },
                placeholder = { Text("Escreve uma breve descrição...", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 5,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Gray
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Action Buttons Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    enabled = !isPublishing
                ) {
                    Text("Cancel", color = Color.White)
                }

                Button(
                    onClick = {
                        val uri = selectedUri
                        if (uri != null && titleText.isNotBlank() && categoryText.isNotBlank()) {
                            viewModel.publishClip(
                                context = context,
                                videoUri = uri,
                                title = titleText.trim(),
                                category = categoryText.trim(),
                                description = descriptionText.trim(),
                                userToken = userToken,
                                onSuccess = onClipPublished
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = selectedUri != null && titleText.isNotBlank() && categoryText.isNotBlank() && !isPublishing
                ) {
                    if (isPublishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Publish")
                    }
                }
            }
        }
    }
}