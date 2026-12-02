package com.example.redesocialfrontend

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import com.example.redesocialfrontend.clipsnap.app.ui.ClipViewModel
import com.example.redesocialfrontend.clipsnap.app.ui.FeedScreen
import com.example.redesocialfrontend.ui.theme.RedeSocialFrontendTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val testToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIyNTcyZGM1NC04ZGVlLTQxZGEtYWJhOC03YTJhMTEwMjMzZmQiLCJpYXQiOjE3OTYyMDY5OTMsImV4cCI6MTc5NjgxMTc5M30.J1t6MMmSufDppnScUPBCVfzdrUZzyqHS6QvLkAxA2Vk"
        setContent {
            RedeSocialFrontendTheme {
                val viewModel = remember { ClipViewModel() }
                FeedScreen(
                    viewModel = viewModel,
                    currentUserId = "2572dc54-8dee-41da-aba8-7a2a110233fd",
                    userToken = testToken
                )
            }
        }
    }
}