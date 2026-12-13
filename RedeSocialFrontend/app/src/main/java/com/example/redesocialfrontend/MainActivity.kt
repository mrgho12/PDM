package com.example.redesocialfrontend

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import com.example.redesocialfrontend.clipsnap.app.data.NotificationChecker
import kotlinx.coroutines.delay
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.redesocialfrontend.clipsnap.app.data.Session
import com.example.redesocialfrontend.clipsnap.app.data.SessionManager
import com.example.redesocialfrontend.clipsnap.app.ui.ClipViewModel
import com.example.redesocialfrontend.clipsnap.app.ui.FavoritesScreen
import com.example.redesocialfrontend.clipsnap.app.ui.FeedScreen
import com.example.redesocialfrontend.clipsnap.app.ui.MessagesScreen
import com.example.redesocialfrontend.clipsnap.app.ui.LoginScreen
import com.example.redesocialfrontend.clipsnap.app.ui.ProfileScreen
import com.example.redesocialfrontend.clipsnap.app.ui.PublishClipScreen
import com.example.redesocialfrontend.ui.theme.RedeSocialFrontendTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sessionManager = SessionManager(applicationContext)

        // notificacoes pede permissao e agenda a verificacao em segundo plano
        NotificationChecker.schedule(applicationContext)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            RedeSocialFrontendTheme {
                // viewModel() guarda o ViewModel ligado a Activity assim o estado nao se perde se ela for recriada
                val viewModel: ClipViewModel = viewModel()
                // null quer dizer visitante sem conta
                var session by remember { mutableStateOf(sessionManager.load()) }
                var currentScreen by remember { mutableStateOf(if (session == null) "login" else "feed") }
                var selectedProfileUserId by remember { mutableStateOf<String?>(null) }
                var targetClipId by remember { mutableStateOf<String?>(null) }

                val currentUserId = session?.userId.orEmpty()
                val userToken = session?.token

                // com a app aberta ve se ha novidades de 30 em 30 segundos
                LaunchedEffect(session) {
                    while (session != null) {
                        NotificationChecker.check(applicationContext)
                        viewModel.loadUnreadCount(session?.token)
                        delay(30_000)
                    }
                }

                fun requireLogin(action: () -> Unit) {
                    if (session == null) currentScreen = "login" else action()
                }

                BackHandler(enabled = currentScreen != "feed" || selectedProfileUserId != null) {
                    if (currentScreen != "feed") currentScreen = "feed" else selectedProfileUserId = null
                }

                when {
                    currentScreen == "login" -> {
                        LoginScreen(
                            viewModel = viewModel,
                            onAuthenticated = { auth ->
                                val newSession = Session(auth.user.id, auth.user.gamertag, auth.token)
                                NotificationChecker.reset(applicationContext)
                                sessionManager.save(newSession)
                                session = newSession
                                currentScreen = "feed"
                            },
                            onContinueAsVisitor = { currentScreen = "feed" }
                        )
                    }
                    currentScreen == "publish" && session != null -> {
                        PublishClipScreen(
                            viewModel = viewModel,
                            userToken = userToken,
                            onClipPublished = { currentScreen = "feed" },
                            onCancel = { currentScreen = "feed" }
                        )
                    }
                    currentScreen == "favorites" && session != null -> {
                        FavoritesScreen(
                            viewModel = viewModel,
                            userToken = userToken,
                            onBack = { currentScreen = "feed" },
                            onOpenClip = { clipId ->
                                targetClipId = clipId
                                currentScreen = "feed"
                                selectedProfileUserId = null
                            }
                        )
                    }
                    currentScreen == "messages" && session != null -> {
                        MessagesScreen(
                            viewModel = viewModel,
                            currentUserId = currentUserId,
                            userToken = userToken,
                            onBack = {
                                currentScreen = "feed"
                                viewModel.loadUnreadCount(userToken)
                            },
                            onOpenClip = { clipId ->
                                targetClipId = clipId
                                currentScreen = "feed"
                                selectedProfileUserId = null
                            }
                        )
                    }
                    selectedProfileUserId != null -> {
                        ProfileScreen(
                            userId = selectedProfileUserId!!,
                            viewModel = viewModel,
                            currentUserId = currentUserId,
                            userToken = userToken,
                            onBackToFeed = { selectedProfileUserId = null },
                            onOpenUserProfile = { userId -> selectedProfileUserId = userId },
                            onOpenPublishScreen = { requireLogin { currentScreen = "publish" } },
                            onLogout = {
                                sessionManager.clear()
                                NotificationChecker.reset(applicationContext)
                                session = null
                                selectedProfileUserId = null
                                currentScreen = "login"
                            }
                        )
                    }
                    else -> {
                        FeedScreen(
                            viewModel = viewModel,
                            currentUserId = currentUserId,
                            userToken = userToken,
                            targetClipId = targetClipId,
                            onTargetClipConsumed = { targetClipId = null },
                            onOpenUserProfile = { userId ->
                                if (userId.isBlank()) currentScreen = "login" else selectedProfileUserId = userId
                            },
                            onOpenPublishScreen = { requireLogin { currentScreen = "publish" } },
                            onOpenFavorites = { requireLogin { currentScreen = "favorites" } },
                            onOpenMessages = { requireLogin { currentScreen = "messages" } }
                        )
                    }
                }
            }
        }
    }
}
