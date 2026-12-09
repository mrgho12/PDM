package com.example.redesocialfrontend.clipsnap.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.redesocialfrontend.clipsnap.app.data.AuthResponse
import com.example.redesocialfrontend.clipsnap.app.data.Clip
import com.example.redesocialfrontend.clipsnap.app.data.ClipApiService
import com.example.redesocialfrontend.clipsnap.app.data.Comment
import com.example.redesocialfrontend.clipsnap.app.data.InteractionApiService
import com.example.redesocialfrontend.clipsnap.app.data.StatsApiService
import com.example.redesocialfrontend.clipsnap.app.data.User
import com.example.redesocialfrontend.clipsnap.app.data.UserApiService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

class HostFallbackInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        return try {
            chain.proceed(request)
        } catch (e: Exception) {
            val url = request.url
            val fallbackHost = if (url.host == "10.0.2.2") "127.0.0.1" else if (url.host == "127.0.0.1") "10.0.2.2" else null
            if (fallbackHost != null) {
                val newUrl = url.newBuilder().host(fallbackHost).build()
                chain.proceed(request.newBuilder().url(newUrl).build())
            } else {
                throw e
            }
        }
    }
}

data class ClipLikeState(
    val isLiked: Boolean = false,
    val count: Int = 0
)

class ClipViewModel : ViewModel() {
    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(HostFallbackInterceptor())
        .retryOnConnectionFailure(true)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private val userRetrofit = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:3001/")
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    private val clipRetrofit = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:3002/")
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    private val interactionRetrofit = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:3003/")
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    private val statsRetrofit = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:3004/")
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    private val userApi = userRetrofit.create(UserApiService::class.java)
    private val clipApi = clipRetrofit.create(ClipApiService::class.java)
    private val interactionApi = interactionRetrofit.create(InteractionApiService::class.java)
    private val statsApi = statsRetrofit.create(StatsApiService::class.java)

    private val _clips = MutableStateFlow<List<Clip>>(emptyList())
    val clips: StateFlow<List<Clip>> = _clips.asStateFlow()

    private val _userNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val userNames: StateFlow<Map<String, String>> = _userNames.asStateFlow()

    private val _userProfiles = MutableStateFlow<Map<String, User>>(emptyMap())
    val userProfiles: StateFlow<Map<String, User>> = _userProfiles.asStateFlow()

    private val _isLoadingProfile = MutableStateFlow(false)
    val isLoadingProfile: StateFlow<Boolean> = _isLoadingProfile.asStateFlow()

    private val _likeStates = MutableStateFlow<Map<String, ClipLikeState>>(emptyMap())
    val likeStates: StateFlow<Map<String, ClipLikeState>> = _likeStates.asStateFlow()

    private val _commentsState = MutableStateFlow<Map<String, List<Comment>>>(emptyMap())
    val commentsState: StateFlow<Map<String, List<Comment>>> = _commentsState.asStateFlow()

    private val _loadingComments = MutableStateFlow<Set<String>>(emptySet())
    val loadingComments: StateFlow<Set<String>> = _loadingComments.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isPublishing = MutableStateFlow(false)
    val isPublishing: StateFlow<Boolean> = _isPublishing.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun clearError() {
        _errorMessage.value = null
    }

    init {
        loadClips()
    }

    fun fetchUserName(userId: String) {
        if (userId.isBlank() || _userNames.value.containsKey(userId)) return
        viewModelScope.launch {
            try {
                val response = userApi.getUserProfile(userId)
                if (response.isSuccessful) {
                    val profile = response.body()
                    if (profile != null && profile.gamertag.isNotBlank()) {
                        _userNames.value = _userNames.value + (userId to profile.gamertag)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun loadUserProfile(userId: String, userToken: String? = null) {
        viewModelScope.launch {
            _isLoadingProfile.value = true
            try {
                val response = userApi.getUserProfile(userId)
                if (response.isSuccessful) {
                    val user = response.body()
                    if (user != null) {
                        _userProfiles.value = _userProfiles.value + (userId to user)
                        _userNames.value = _userNames.value + (userId to user.gamertag)
                        user.clips?.forEach { clip ->
                            loadLikeDetails(clip.id, userToken)
                            loadComments(clip.id)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                _isLoadingProfile.value = false
            }
        }
    }

    fun loadClips(category: String? = null, userToken: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val response = clipApi.getClips(category)
                if (response.isSuccessful) {
                    val fetchedClips = response.body() ?: emptyList()
                    _clips.value = fetchedClips
                    fetchedClips.forEach { clip ->
                        fetchUserName(clip.userId)
                        loadLikeDetails(clip.id, userToken)
                        loadComments(clip.id)
                    }
                } else {
                    _errorMessage.value = "Erro ao carregar clips: ${response.code()}"
                }
            } catch (e: Exception) {
                _errorMessage.value = "Exceção ao carregar clips: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun loadComments(clipId: String) {
        viewModelScope.launch {
            _loadingComments.value = _loadingComments.value + clipId
            try {
                val response = clipApi.getComments(clipId)
                if (response.isSuccessful) {
                    val comments = response.body()?.comments ?: emptyList()
                    _commentsState.value = _commentsState.value + (clipId to comments)
                    comments.forEach { comment ->
                        comment.userId?.let { fetchUserName(it) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                _loadingComments.value = _loadingComments.value - clipId
            }
        }
    }

    fun addComment(clipId: String, content: String, userToken: String?) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Utilizador não autenticado (token em falta)."
            return
        }

        val authHeader = if (userToken.startsWith("Bearer ", ignoreCase = true)) userToken else "Bearer $userToken"

        viewModelScope.launch {
            try {
                val response = clipApi.addComment(clipId, authHeader, mapOf("content" to content))
                if (response.isSuccessful) {
                    loadComments(clipId)
                } else {
                    _errorMessage.value = "Erro ao enviar comentário: ${response.code()}"
                }
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao enviar comentário: ${e.localizedMessage}"
            }
        }
    }

    fun loadLikeDetails(clipId: String, userToken: String?) {
        viewModelScope.launch {
            try {
                val countResponse = interactionApi.getLikesCount(clipId)
                val count = if (countResponse.isSuccessful) countResponse.body()?.count ?: 0 else 0

                var isLiked = false
                if (!userToken.isNullOrBlank()) {
                    val authHeader = if (userToken.startsWith("Bearer ", ignoreCase = true)) userToken else "Bearer $userToken"
                    val stateResponse = interactionApi.getLikeState(clipId, authHeader)
                    if (stateResponse.isSuccessful) {
                        isLiked = stateResponse.body()?.liked == true
                    }
                }

                _likeStates.value = _likeStates.value + (clipId to ClipLikeState(isLiked = isLiked, count = count))
            } catch (_: Exception) {}
        }
    }

    fun toggleLike(clipId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Utilizador não autenticado (token em falta)."
            return
        }

        val authHeader = if (userToken.startsWith("Bearer ", ignoreCase = true)) userToken else "Bearer $userToken"
        val currentState = _likeStates.value[clipId] ?: ClipLikeState()
        val currentlyLiked = currentState.isLiked
        val newLiked = !currentlyLiked
        val newCount = if (newLiked) currentState.count + 1 else maxOf(0, currentState.count - 1)

        _likeStates.value = _likeStates.value + (clipId to ClipLikeState(isLiked = newLiked, count = newCount))

        viewModelScope.launch {
            try {
                val isSuccess = if (newLiked) {
                    val res = interactionApi.likeClip(clipId, authHeader)
                    res.isSuccessful
                } else {
                    val res = interactionApi.unlikeClip(clipId, authHeader)
                    res.isSuccessful
                }

                if (!isSuccess) {
                    _likeStates.value = _likeStates.value + (clipId to currentState)
                    _errorMessage.value = "Erro ao atualizar like."
                }
            } catch (e: Exception) {
                _likeStates.value = _likeStates.value + (clipId to currentState)
                _errorMessage.value = "Erro ao atualizar like: ${e.localizedMessage}"
            }
        }
    }

    fun publishClip(
        context: Context,
        videoUri: Uri,
        title: String,
        category: String,
        description: String,
        userToken: String?,
        onSuccess: () -> Unit
    ) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Utilizador não autenticado (token em falta)."
            return
        }

        val authHeader = if (userToken.startsWith("Bearer ", ignoreCase = true)) userToken else "Bearer $userToken"

        viewModelScope.launch {
            _isPublishing.value = true
            try {
                val tempFile = File(context.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
                context.contentResolver.openInputStream(videoUri)?.use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                val mimeType = context.contentResolver.getType(videoUri) ?: "video/mp4"

                val titleBody = title.toRequestBody("text/plain".toMediaTypeOrNull())
                val categoryBody = category.toRequestBody("text/plain".toMediaTypeOrNull())
                val descBody = description.toRequestBody("text/plain".toMediaTypeOrNull())
                val requestFile = tempFile.asRequestBody(mimeType.toMediaTypeOrNull())
                val videoPart = MultipartBody.Part.createFormData("video", "clip.mp4", requestFile)

                val response = clipApi.uploadClip(
                    token = authHeader,
                    title = titleBody,
                    category = categoryBody,
                    description = descBody,
                    video = videoPart
                )

                if (response.isSuccessful) {
                    tempFile.delete()
                    loadClips(userToken = userToken)
                    onSuccess()
                } else {
                    _errorMessage.value = "Erro ao publicar clip (${response.code()}): ${response.errorBody()?.string()}"
                }
            } catch (e: Exception) {
                _errorMessage.value = "Exceção ao publicar clip: ${e.localizedMessage}"
            } finally {
                _isPublishing.value = false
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
