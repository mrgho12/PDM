package com.clipsnap.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipsnap.app.data.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class ClipViewModel : ViewModel() {
    // Note: Use 10.0.2.2 for Android Emulator connecting to host machine localhost ports
    private val userRetrofit = Retrofit.Builder().baseUrl("http://10.0.2.2:3001/").addConverterFactory(GsonConverterFactory.create()).build()
    private val clipRetrofit = Retrofit.Builder().baseUrl("http://10.0.2.2:3002/").addConverterFactory(GsonConverterFactory.create()).build()
    private val interactionRetrofit = Retrofit.Builder().baseUrl("http://10.0.2.2:3003/").addConverterFactory(GsonConverterFactory.create()).build()
    private val statsRetrofit = Retrofit.Builder().baseUrl("http://10.0.2.2:3004/").addConverterFactory(GsonConverterFactory.create()).build()

    private val userApi = userRetrofit.create(UserApiService::class.java)
    private val clipApi = clipRetrofit.create(ClipApiService::class.java)
    private val interactionApi = interactionRetrofit.create(InteractionApiService::class.java)
    private val statsApi = statsRetrofit.create(StatsApiService::class.java)

    private val _clips = MutableStateFlow<List<Clip>>(emptyList())
    val clips: StateFlow<List<Clip>> = _clips.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        loadClips()
    }

    fun loadClips(category: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val response = clipApi.getClips(category)
                if (response.isSuccessful) {
                    _clips.value = response.body() ?: emptyList()
                } else {
                    _errorMessage.value = "Erro ao carregar clips: ${response.code()}"
                }
            } catch (e: Exception) {
                _errorMessage.value = "Exceção: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun likeClip(clipId: String, userId: String) {
        viewModelScope.launch {
            try {
                interactionApi.likeClip(clipId, mapOf("userId" to userId))
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao dar like: ${e.localizedMessage}"
            }
        }
    }

    fun recordView(clipId: String, userId: String?) {
        viewModelScope.launch {
            try {
                statsApi.recordView(clipId, mapOf("viewerId" to userId))
            } catch (_: Exception) {}
        }
    }
}
