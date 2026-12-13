package com.example.redesocialfrontend.clipsnap.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.redesocialfrontend.clipsnap.app.data.FavoriteList
import com.example.redesocialfrontend.clipsnap.app.data.RatingSummary
import com.example.redesocialfrontend.clipsnap.app.data.Conversation
import com.example.redesocialfrontend.clipsnap.app.data.Message
import com.example.redesocialfrontend.clipsnap.app.data.MessageApiService
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.math.ln
import com.example.redesocialfrontend.clipsnap.app.data.AuthResponse
import com.example.redesocialfrontend.clipsnap.app.data.Clip
import com.example.redesocialfrontend.clipsnap.app.data.ClipApiService
import com.example.redesocialfrontend.clipsnap.app.data.Comment
import com.example.redesocialfrontend.clipsnap.app.data.InteractionApiService
import com.example.redesocialfrontend.clipsnap.app.data.Dashboard
import com.example.redesocialfrontend.clipsnap.app.data.ErrorResponse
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
import com.google.gson.Gson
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

data class ClipRatingState(
    val myStars: Int? = null,
    val average: Double = 0.0,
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

    private val userApi = userRetrofit.create(UserApiService::class.java)
    private val clipApi = clipRetrofit.create(ClipApiService::class.java)
    private val interactionApi = interactionRetrofit.create(InteractionApiService::class.java)

    private val messageApi = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:3004/")
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(MessageApiService::class.java)

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<Message>>(emptyList())
    val chatMessages: StateFlow<List<Message>> = _chatMessages.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    // Utilizadores a quem se pode partilhar: os seguidos ou o resultado da pesquisa
    private val _shareTargets = MutableStateFlow<List<User>>(emptyList())
    val shareTargets: StateFlow<List<User>> = _shareTargets.asStateFlow()

    private val _infoMessage = MutableStateFlow<String?>(null)
    val infoMessage: StateFlow<String?> = _infoMessage.asStateFlow()

    fun clearInfo() {
        _infoMessage.value = null
    }

    fun loadUnreadCount(userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                _unreadCount.value = messageApi.getUnreadCount(bearer(userToken)).body()?.count ?: 0
            } catch (_: Exception) {}
        }
    }

    fun loadConversations(userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val response = messageApi.getConversations(bearer(userToken))
                if (!response.isSuccessful) {
                    _errorMessage.value = errorText(response)
                    return@launch
                }
                val list = response.body()?.conversations ?: emptyList()
                _conversations.value = list
                list.forEach { fetchUserName(it.userId) }
                list.mapNotNull { it.lastMessage.clipId }.forEach { cacheClip(it) }
            } catch (e: Exception) {
                _errorMessage.value = "Serviço de mensagens indisponível."
            }
        }
    }

    fun loadChat(otherUserId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        fetchUserName(otherUserId)
        viewModelScope.launch {
            try {
                val response = messageApi.getMessagesWith(otherUserId, bearer(userToken))
                if (!response.isSuccessful) {
                    _errorMessage.value = errorText(response)
                    return@launch
                }
                val messages = response.body()?.messages ?: emptyList()
                _chatMessages.value = messages
                messages.mapNotNull { it.clipId }.distinct().forEach { cacheClip(it) }
                loadUnreadCount(userToken)
            } catch (e: Exception) {
                _errorMessage.value = "Serviço de mensagens indisponível."
            }
        }
    }

    fun sendMessage(recipientId: String, content: String, userToken: String?, clipId: String? = null) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Inicia sessão para enviar mensagens."
            return
        }
        val body = mutableMapOf<String, Any>("recipientId" to recipientId)
        if (content.isNotBlank()) body["content"] = content.trim()
        clipId?.toIntOrNull()?.let { body["clipId"] = it }
        viewModelScope.launch {
            try {
                val response = messageApi.sendMessage(bearer(userToken), body)
                if (!response.isSuccessful) {
                    _errorMessage.value = errorText(response)
                    return@launch
                }
                if (clipId != null) {
                    _infoMessage.value = "Clip partilhado com @${_userNames.value[recipientId] ?: "utilizador"}"
                } else {
                    response.body()?.let { _chatMessages.value = _chatMessages.value + it }
                }
            } catch (e: Exception) {
                _errorMessage.value = "Serviço de mensagens indisponível."
            }
        }
    }

    // Pesquisa de utilizadores por gamertag (disponível também para visitantes)
    private val _userSearchResults = MutableStateFlow<List<User>>(emptyList())
    val userSearchResults: StateFlow<List<User>> = _userSearchResults.asStateFlow()

    fun searchUsers(query: String) {
        if (query.isBlank()) {
            _userSearchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _userSearchResults.value = try {
                userApi.searchUsers(query.trim()).body()?.data ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    // Sem pesquisa mostra quem o utilizador segue; com pesquisa procura por gamertag
    fun loadShareTargets(currentUserId: String, query: String) {
        viewModelScope.launch {
            try {
                val users = if (query.isBlank()) {
                    userApi.getFollowing(currentUserId).body()?.users
                } else {
                    userApi.searchUsers(query.trim()).body()?.data
                } ?: emptyList()
                _shareTargets.value = users.filter { it.id != currentUserId }
                users.forEach { _userNames.value = _userNames.value + (it.id to it.gamertag) }
            } catch (_: Exception) {
                _shareTargets.value = emptyList()
            }
        }
    }

    private fun cacheClip(id: Int) {
        if (id in _favoriteClips.value) return
        viewModelScope.launch {
            try {
                clipApi.getClip(id.toString()).body()?.let { clip ->
                    _favoriteClips.value = _favoriteClips.value + (id to clip)
                }
            } catch (_: Exception) {}
        }
    }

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

    private val _ratingStates = MutableStateFlow<Map<String, ClipRatingState>>(emptyMap())
    val ratingStates: StateFlow<Map<String, ClipRatingState>> = _ratingStates.asStateFlow()

    // Modo do feed: for_you (personalizado), popular, recent, rating, views. null = escolher pelo tipo de utilizador
    private val _feedMode = MutableStateFlow<String?>(null)
    val feedMode: StateFlow<String?> = _feedMode.asStateFlow()

    // Categoria escolhida no feed (null = todas) e categorias disponíveis
    private val _selectedCategory = MutableStateFlow<String?>(null)
    val selectedCategory: StateFlow<String?> = _selectedCategory.asStateFlow()

    private val _categories = MutableStateFlow<List<String>>(emptyList())
    val categories: StateFlow<List<String>> = _categories.asStateFlow()

    private val _followStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val followStates: StateFlow<Map<String, Boolean>> = _followStates.asStateFlow()

    private val _favoriteLists = MutableStateFlow<List<FavoriteList>>(emptyList())
    val favoriteLists: StateFlow<List<FavoriteList>> = _favoriteLists.asStateFlow()

    // Cache dos clips mostrados no ecrã de favoritos (por id)
    private val _favoriteClips = MutableStateFlow<Map<Int, Clip>>(emptyMap())
    val favoriteClips: StateFlow<Map<Int, Clip>> = _favoriteClips.asStateFlow()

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

    private val _isAuthenticating = MutableStateFlow(false)
    val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _dashboard = MutableStateFlow<Dashboard?>(null)
    val dashboard: StateFlow<Dashboard?> = _dashboard.asStateFlow()

    private fun bearer(token: String) =
        if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"

    /** Extrai a mensagem `{ "error": "..." }` que os serviços devolvem. */
    private fun errorText(response: retrofit2.Response<*>): String {
        val raw = response.errorBody()?.string()
        val parsed = try { Gson().fromJson(raw, ErrorResponse::class.java)?.error } catch (_: Exception) { null }
        return parsed ?: "Erro ${response.code()}"
    }

    fun clearAuthError() {
        _authError.value = null
    }

    /** Login (email + password) ou registo (com gamertag). Chama onSuccess com o utilizador e o token. */
    fun authenticate(
        isRegister: Boolean,
        email: String,
        password: String,
        gamertag: String,
        onSuccess: (AuthResponse) -> Unit
    ) {
        viewModelScope.launch {
            _isAuthenticating.value = true
            _authError.value = null
            try {
                val response = if (isRegister) {
                    userApi.register(mapOf("gamertag" to gamertag, "email" to email, "password" to password))
                } else {
                    userApi.login(mapOf("email" to email, "password" to password))
                }
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    _userNames.value = _userNames.value + (body.user.id to body.user.gamertag)
                    onSuccess(body)
                } else {
                    _authError.value = errorText(response)
                }
            } catch (e: Exception) {
                _authError.value = "Serviço de utilizadores indisponível. Tenta mais tarde."
            } finally {
                _isAuthenticating.value = false
            }
        }
    }

    // Histograma de ratings de todos os clips do utilizador (dashboard)
    private val _ratingHistogram = MutableStateFlow<RatingSummary?>(null)
    val ratingHistogram: StateFlow<RatingSummary?> = _ratingHistogram.asStateFlow()

    fun loadDashboard(userId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val response = clipApi.getUserDashboard(userId, bearer(userToken))
                if (response.isSuccessful) _dashboard.value = response.body()
            } catch (_: Exception) {
                // Degradação graciosa: sem dashboard, o perfil continua a funcionar
            }
        }
        viewModelScope.launch {
            try {
                val clipIds = userApi.getUserProfile(userId).body()?.clips?.map { it.id } ?: emptyList()
                _ratingHistogram.value = interactionApi.getRatingHistogram(clipIds.joinToString(",")).body()
            } catch (_: Exception) {
                _ratingHistogram.value = null
            }
        }
    }

    fun reportError(message: String) {
        _errorMessage.value = message
    }

    fun clearError() {
        _errorMessage.value = null
    }

    /*init {
        loadClips()
    }*/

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
                        loadRating(clip.id, userToken)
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

    fun setFeedMode(mode: String) {
        _feedMode.value = mode
    }

    fun setCategory(category: String?) {
        _selectedCategory.value = category
    }

    fun loadCategories() {
        viewModelScope.launch {
            try {
                clipApi.getCategories().body()?.categories?.let { list ->
                    _categories.value = list.map { it.category }
                }
            } catch (_: Exception) {}
        }
    }

    // Carrega o feed conforme o modo; visitantes não têm "Para ti" e veem os mais populares
    fun loadFeed(userToken: String?, currentUserId: String) {
        val loggedIn = !userToken.isNullOrBlank() && currentUserId.isNotBlank()
        val mode = _feedMode.value?.takeIf { loggedIn || it != "for_you" } ?: if (loggedIn) "for_you" else "popular"
        when (mode) {
            "for_you" -> loadClips(category = _selectedCategory.value, userToken = userToken, sort = "recent", personalizeFor = currentUserId)
            "popular" -> loadClips(category = _selectedCategory.value, userToken = userToken, sort = "interactions")
            else -> loadClips(category = _selectedCategory.value, userToken = userToken, sort = mode)
        }
    }

    // Ordena os clips pelos interesses do utilizador: autores seguidos, categorias com likes,
    // ratings altos ou favoritos, e popularidade. Se os serviços falharem, fica a ordem original.
    private suspend fun personalize(clips: List<Clip>, userId: String, userToken: String?): List<Clip> = coroutineScope {
        val followingJob = async {
            try { userApi.getFollowing(userId).body()?.users?.map { it.id }?.toSet() } catch (_: Exception) { null }
        }
        val interactionsJob = async {
            try { interactionApi.getMyInteractions(bearer(userToken.orEmpty())).body() } catch (_: Exception) { null }
        }
        val following = followingJob.await() ?: emptySet()
        val interactions = interactionsJob.await()
        if (following.isEmpty() && interactions == null) return@coroutineScope clips

        val categoryById = clips.associate { it.id to it.category }
        val interest = mutableMapOf<String, Double>()
        fun addInterest(clipId: Int, weight: Double) {
            categoryById[clipId.toString()]?.let { interest[it] = (interest[it] ?: 0.0) + weight }
        }
        interactions?.likedClipIds?.forEach { addInterest(it, 1.0) }
        interactions?.favoriteClipIds?.forEach { addInterest(it, 2.0) }
        interactions?.ratings?.forEach { addInterest(it.clipId, (it.stars - 3).toDouble()) }

        fun score(clip: Clip): Double {
            var score = 0.0
            if (clip.userId in following) score += 5.0
            score += (interest[clip.category] ?: 0.0).coerceIn(-3.0, 6.0) * 0.5
            score += (clip.ratingAvg ?: 0.0) * 0.3
            score += ln(1.0 + clip.views) * 0.2
            score += ln(1.0 + clip.likesCount + clip.commentsCount) * 0.3
            return score
        }
        clips.sortedWith(compareByDescending<Clip> { score(it) }.thenByDescending { it.createdAt })
    }

    fun loadFollowState(userId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val following = userApi.getFollowState(userId, bearer(userToken)).body()?.following ?: return@launch
                _followStates.value = _followStates.value + (userId to following)
            } catch (_: Exception) {}
        }
    }

    fun toggleFollow(userId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Inicia sessão para seguir utilizadores."
            return
        }
        val wasFollowing = _followStates.value[userId] == true
        _followStates.value = _followStates.value + (userId to !wasFollowing)
        viewModelScope.launch {
            try {
                val response = if (wasFollowing) userApi.unfollow(userId, bearer(userToken))
                               else userApi.follow(userId, bearer(userToken))
                if (!response.isSuccessful) {
                    _followStates.value = _followStates.value + (userId to wasFollowing)
                    _errorMessage.value = errorText(response)
                } else {
                    loadUserProfile(userId, userToken)
                }
            } catch (e: Exception) {
                _followStates.value = _followStates.value + (userId to wasFollowing)
                _errorMessage.value = "Erro ao seguir: ${e.localizedMessage}"
            }
        }
    }

    fun loadClips(category: String? = null, userToken: String? = null, sort: String? = null, personalizeFor: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val response = clipApi.getClips(category = category, sort = sort)
                if (response.isSuccessful) {
                    var fetchedClips = response.body() ?: emptyList()
                    if (personalizeFor != null) {
                        fetchedClips = personalize(fetchedClips, personalizeFor, userToken)
                    }
                    _clips.value = fetchedClips
                    fetchedClips.forEach { clip ->
                        fetchUserName(clip.userId)
                        loadLikeDetails(clip.id, userToken)
                        loadRating(clip.id, userToken)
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

    fun loadRating(clipId: String, userToken: String?) {
        viewModelScope.launch {
            try {
                val summary = interactionApi.getRatingSummary(clipId).body()
                var myStars: Int? = null
                if (!userToken.isNullOrBlank()) {
                    myStars = interactionApi.getMyRating(clipId, bearer(userToken)).body()?.stars
                }
                _ratingStates.value = _ratingStates.value + (clipId to ClipRatingState(
                    myStars = myStars,
                    average = summary?.average ?: 0.0,
                    count = summary?.count ?: 0
                ))
            } catch (_: Exception) {}
        }
    }

    // Tocar na mesma estrela outra vez remove o rating
    fun rateClip(clipId: String, stars: Int, userToken: String?) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Inicia sessão para avaliar clips."
            return
        }
        val previous = _ratingStates.value[clipId] ?: ClipRatingState()
        val newStars = if (previous.myStars == stars) null else stars
        _ratingStates.value = _ratingStates.value + (clipId to previous.copy(myStars = newStars))

        viewModelScope.launch {
            try {
                val ok = if (newStars == null) {
                    interactionApi.deleteRating(clipId, bearer(userToken)).isSuccessful
                } else {
                    interactionApi.rateClip(clipId, bearer(userToken), mapOf("stars" to newStars)).isSuccessful
                }
                if (ok) {
                    loadRating(clipId, userToken)
                } else {
                    _ratingStates.value = _ratingStates.value + (clipId to previous)
                    _errorMessage.value = "Erro ao guardar rating."
                }
            } catch (e: Exception) {
                _ratingStates.value = _ratingStates.value + (clipId to previous)
                _errorMessage.value = "Erro ao guardar rating: ${e.localizedMessage}"
            }
        }
    }

    fun loadFavoriteLists(userToken: String?, withClips: Boolean = false) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val response = interactionApi.getFavoriteLists(bearer(userToken))
                if (!response.isSuccessful) {
                    _errorMessage.value = errorText(response)
                    return@launch
                }
                val lists = response.body()?.lists ?: emptyList()
                _favoriteLists.value = lists
                if (withClips) {
                    lists.flatMap { it.clipIds }.distinct()
                        .filter { it !in _favoriteClips.value }
                        .forEach { id ->
                            launch {
                                try {
                                    clipApi.getClip(id.toString()).body()?.let { clip ->
                                        _favoriteClips.value = _favoriteClips.value + (id to clip)
                                    }
                                } catch (_: Exception) {}
                            }
                        }
                }
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao carregar favoritos: ${e.localizedMessage}"
            }
        }
    }

    // Cria uma lista e, se clipId for dado, adiciona logo esse clip
    fun createFavoriteList(name: String, userToken: String?, clipId: String? = null) {
        if (userToken.isNullOrBlank() || name.isBlank()) return
        viewModelScope.launch {
            try {
                val response = interactionApi.createFavoriteList(bearer(userToken), mapOf("name" to name.trim()))
                val list = response.body()
                if (!response.isSuccessful || list == null) {
                    _errorMessage.value = errorText(response)
                    return@launch
                }
                clipId?.toIntOrNull()?.let { interactionApi.addClipToList(list.id, bearer(userToken), mapOf("clipId" to it)) }
                loadFavoriteLists(userToken, withClips = true)
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao criar lista: ${e.localizedMessage}"
            }
        }
    }

    fun deleteFavoriteList(listId: Int, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val response = interactionApi.deleteFavoriteList(listId, bearer(userToken))
                if (!response.isSuccessful) _errorMessage.value = errorText(response)
                loadFavoriteLists(userToken)
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao apagar lista: ${e.localizedMessage}"
            }
        }
    }

    // Adiciona ou remove o clip da lista, conforme já lá esteja
    fun toggleClipInList(listId: Int, clipId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        val id = clipId.toIntOrNull() ?: return
        val list = _favoriteLists.value.find { it.id == listId } ?: return
        viewModelScope.launch {
            try {
                val response = if (id in list.clipIds) {
                    interactionApi.removeClipFromList(listId, id, bearer(userToken))
                } else {
                    interactionApi.addClipToList(listId, bearer(userToken), mapOf("clipId" to id))
                }
                if (!response.isSuccessful) _errorMessage.value = errorText(response)
                loadFavoriteLists(userToken, withClips = true)
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao atualizar lista: ${e.localizedMessage}"
            }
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
        metadata: RecordingMetadata = RecordingMetadata(),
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

                val textType = "text/plain".toMediaTypeOrNull()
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
                    video = videoPart,
                    durationSeconds = metadata.durationSeconds?.toString()?.toRequestBody(textType),
                    latitude = metadata.latitude?.toString()?.toRequestBody(textType),
                    longitude = metadata.longitude?.toString()?.toRequestBody(textType),
                    sensorData = metadata.sensorDataJson?.toRequestBody(textType)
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

    @Suppress("UNUSED_PARAMETER")
    fun recordView(clipId: String, userId: String?) {
        viewModelScope.launch {
            try {
                clipApi.recordView(clipId)
            } catch (_: Exception) {}
        }
    }

    fun deleteClip(clipId: String, userToken: String?, onComplete: (() -> Unit)? = null) {
        if (userToken.isNullOrBlank()) {
            _errorMessage.value = "Utilizador não autenticado."
            return
        }
        val authHeader = bearer(userToken)
        viewModelScope.launch {
            try {
                val response = clipApi.deleteClip(clipId, authHeader)
                if (response.isSuccessful) {
                    _infoMessage.value = "Clip eliminado com sucesso."
                    _clips.value = _clips.value.filter { it.id != clipId }
                    onComplete?.invoke()
                } else {
                    _errorMessage.value = errorText(response)
                }
            } catch (e: Exception) {
                _errorMessage.value = "Erro ao eliminar clip: ${e.localizedMessage}"
            }
        }
    }
}

/** Metadados recolhidos com o hardware do dispositivo durante a gravação/publicação. */
data class RecordingMetadata(
    val durationSeconds: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val sensorDataJson: String? = null
)
