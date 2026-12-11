@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.redesocialfrontend.clipsnap.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.redesocialfrontend.clipsnap.app.data.AuthResponse

@Composable
fun LoginScreen(
    viewModel: ClipViewModel,
    onAuthenticated: (AuthResponse) -> Unit,
    onContinueAsVisitor: () -> Unit
) {
    val isAuthenticating by viewModel.isAuthenticating.collectAsState()
    val authError by viewModel.authError.collectAsState()

    var isRegister by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var gamertag by remember { mutableStateOf("") }

    // Validação local igual à do User Service, para dar feedback imediato
    val localError = when {
        isRegister && gamertag.isNotEmpty() && !Regex("^[A-Za-z0-9_-]{3,30}$").matches(gamertag) ->
            "O gamertag tem de ter 3 a 30 letras, números, _ ou -."
        isRegister && password.isNotEmpty() && password.length < 8 ->
            "A palavra-passe tem de ter pelo menos 8 caracteres."
        else -> null
    }
    val canSubmit = email.isNotBlank() && password.isNotBlank() &&
        (!isRegister || gamertag.isNotBlank()) && localError == null && !isAuthenticating

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = Color.Gray
    )

    Scaffold(containerColor = Color(0xFF121212)) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(paddingValues)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("🎮 ClipSnap", style = MaterialTheme.typography.displaySmall, color = Color.White)
            Text(
                text = if (isRegister) "Cria a tua conta" else "Entra na tua conta",
                style = MaterialTheme.typography.titleMedium,
                color = Color.LightGray
            )

            if (isRegister) {
                OutlinedTextField(
                    value = gamertag,
                    onValueChange = { gamertag = it.trim(); viewModel.clearAuthError() },
                    label = { Text("Gamertag", color = Color.Gray) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors
                )
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it.trim(); viewModel.clearAuthError() },
                label = { Text("Email", color = Color.Gray) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; viewModel.clearAuthError() },
                label = { Text("Palavra-passe", color = Color.Gray) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )

            (localError ?: authError)?.let {
                Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = {
                    viewModel.authenticate(isRegister, email, password, gamertag, onAuthenticated)
                },
                enabled = canSubmit,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isAuthenticating) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Text(if (isRegister) "Criar conta" else "Entrar")
                }
            }

            TextButton(onClick = { isRegister = !isRegister; viewModel.clearAuthError() }) {
                Text(
                    if (isRegister) "Já tens conta? Entrar" else "Não tens conta? Regista-te",
                    color = MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider(color = Color.DarkGray)

            OutlinedButton(onClick = onContinueAsVisitor, modifier = Modifier.fillMaxWidth()) {
                Text("Continuar como visitante", color = Color.White)
            }
        }
    }
}
