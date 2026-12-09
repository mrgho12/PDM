package com.example.redesocialfrontend

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.redesocialfrontend.clipsnap.app.ui.ClipViewModel
import com.example.redesocialfrontend.clipsnap.app.ui.FeedScreen
import com.example.redesocialfrontend.clipsnap.app.ui.ProfileScreen
import com.example.redesocialfrontend.clipsnap.app.ui.PublishClipScreen
import com.example.redesocialfrontend.ui.theme.RedeSocialFrontendTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        //val testToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIyNTcyZGM1NC04ZGVlLTQxZGEtYWJhOC03YTJhMTEwMjMzZmQiLCJpYXQiOjE3OTYyMDY5OTMsImV4cCI6MTc5NjgxMTc5M30.J1t6MMmSufDppnScUPBCVfzdrUZzyqHS6QvLkAxA2Vk"
        val currentUserId = "eb57f8fa-e096-4c38-9fce-9c603253d4fe"
        val testToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJlYjU3ZjhmYS1lMDk2LTRjMzgtOWZjZS05YzYwMzI1M2Q0ZmUiLCJpYXQiOjE3OTY4MzE3MDUsImV4cCI6MTc5NzQzNjUwNX0.E5Lwjp2oSKZ2ThrQh5rk6e6em56w54eugX38YL5a0LI"

        setContent {
            RedeSocialFrontendTheme {
                val viewModel = remember { ClipViewModel() }
                var currentScreen by remember { mutableStateOf("feed") }
                var selectedProfileUserId by remember { mutableStateOf<String?>(null) }

                when {
                    currentScreen == "publish" -> {
                        PublishClipScreen(
                            viewModel = viewModel,
                            userToken = testToken,
                            onClipPublished = {
                                currentScreen = "feed"
                            },
                            onCancel = {
                                currentScreen = "feed"
                            }
                        )
                    }
                    selectedProfileUserId != null -> {
                        ProfileScreen(
                            userId = selectedProfileUserId!!,
                            viewModel = viewModel,
                            currentUserId = currentUserId,
                            userToken = testToken,
                            onBackToFeed = { selectedProfileUserId = null },
                            onOpenUserProfile = { userId -> selectedProfileUserId = userId }
                        )
                    }
                    else -> {
                        FeedScreen(
                            viewModel = viewModel,
                            currentUserId = currentUserId,
                            userToken = testToken,
                            onOpenUserProfile = { userId -> selectedProfileUserId = userId },
                            onOpenPublishScreen = { currentScreen = "publish" }
                        )
                    }
                }
            }
        }
    }
}