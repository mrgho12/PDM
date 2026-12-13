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

// se o pedido falhar tenta outra vez com o outro endereco
// 10.0.2.2 funciona no emulador e 127.0.0.1 no telemovel ligado por usb com adb reverse
// assim a mesma build da para os dois sem mudar nada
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

// estado do like de cada clip se o user deu like e quantos likes tem
data class ClipLikeState(
    val isLiked: Boolean = false,
    val count: Int = 0
)

// rating de cada clip as estrelas que o user deu a media e o total de avaliacoes
data class ClipRatingState(
    val myStars: Int? = null,
    val average: Double = 0.0,
    val count: Int = 0
)

// viewmodel partilhado por todos os ecras da app
// guarda o estado em StateFlow e os ecras so leem com collectAsState
// todas as chamadas a api passam por aqui
class ClipViewModel : ViewModel() {
    // timeouts curtos para a app nao ficar presa se um servico estiver em baixo
    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(HostFallbackInterceptor())
        .retryOnConnectionFailure(true)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    // um retrofit por microsservico cada um na sua porta
    // 3001 users 3002 clips 3003 interacoes 3004 mensagens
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

    // ---------- mensagens ----------
    // os _ sao privados e so o viewmodel mexe os de fora sao so de leitura para os ecras
    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<Message>>(emptyList())
    val chatMessages: StateFlow<List<Message>> = _chatMessages.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    // a quem se pode partilhar os seguidos ou o resultado da pesquisa
    private val _shareTargets = MutableStateFlow<List<User>>(emptyList())
    val shareTargets: StateFlow<List<User>> = _shareTargets.asStateFlow()

    // mensagens de sucesso tipo clip partilhado ou clip eliminado
    private val _infoMessage = MutableStateFlow<String?>(null)
    val infoMessage: StateFlow<String?> = _infoMessage.asStateFlow()

    fun clearInfo() {
        _infoMessage.value = null
    }

    // numero de mensagens por ler para o badge no feed
    // se falhar fica o valor antigo nao vale a pena mostrar erro
    fun loadUnreadCount(userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                _unreadCount.value = messageApi.getUnreadCount(bearer(userToken)).body()?.count ?: 0
            } catch (_: Exception) {}
        }
    }

    // lista de conversas e ja vai buscar os nomes e os clips partilhados para mostrar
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

    // abrir o chat marca as mensagens como lidas no servidor por isso atualiza o contador no fim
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

    // serve para mensagens normais e para partilhar clips
    // so manda content e clipId se existirem o servidor aceita um ou outro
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

    // pesquisa de utilizadores por gamertag tambem da para visitantes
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

    // sem pesquisa mostra os seguidos com pesquisa procura por gamertag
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

    // guarda o clip em cache para mostrar a preview nas mensagens sem pedir outra vez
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

    // ---------- feed e perfis ----------
    private val _clips = MutableStateFlow<List<Clip>>(emptyList())
    val clips: StateFlow<List<Clip>> = _clips.asStateFlow()

    // cache id -> gamertag para nao pedir o mesmo nome varias vezes
    private val _userNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val userNames: StateFlow<Map<String, String>> = _userNames.asStateFlow()

    private val _userProfiles = MutableStateFlow<Map<String, User>>(emptyMap())
    val userProfiles: StateFlow<Map<String, User>> = _userProfiles.asStateFlow()

    private val _isLoadingProfile = MutableStateFlow(false)
    val isLoadingProfile: StateFlow<Boolean> = _isLoadingProfile.asStateFlow()

    // likes e ratings guardados por id do clip
    private val _likeStates = MutableStateFlow<Map<String, ClipLikeState>>(emptyMap())
    val likeStates: StateFlow<Map<String, ClipLikeState>> = _likeStates.asStateFlow()

    private val _ratingStates = MutableStateFlow<Map<String, ClipRatingState>>(emptyMap())
    val ratingStates: StateFlow<Map<String, ClipRatingState>> = _ratingStates.asStateFlow()

    // modo do feed for_you popular recent rating ou views null escolhe conforme o tipo de utilizador
    private val _feedMode = MutableStateFlow<String?>(null)
    val feedMode: StateFlow<String?> = _feedMode.asStateFlow()

    // categoria escolhida null sao todas e lista de categorias
    private val _selectedCategory = MutableStateFlow<String?>(null)
    val selectedCategory: StateFlow<String?> = _selectedCategory.asStateFlow()

    private val _categories = MutableStateFlow<List<String>>(emptyList())
    val categories: StateFlow<List<String>> = _categories.asStateFlow()

    private val _followStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val followStates: StateFlow<Map<String, Boolean>> = _followStates.asStateFlow()

    private val _favoriteLists = MutableStateFlow<List<FavoriteList>>(emptyList())
    val favoriteLists: StateFlow<List<FavoriteList>> = _favoriteLists.asStateFlow()

    // cache dos clips do ecra de favoritos por id
    private val _favoriteClips = MutableStateFlow<Map<Int, Clip>>(emptyMap())
    val favoriteClips: StateFlow<Map<Int, Clip>> = _favoriteClips.asStateFlow()

    // comentarios por clip e os clips que ainda estao a carregar comentarios
    private val _commentsState = MutableStateFlow<Map<String, List<Comment>>>(emptyMap())
    val commentsState: StateFlow<Map<String, List<Comment>>> = _commentsState.asStateFlow()

    private val _loadingComments = MutableStateFlow<Set<String>>(emptySet())
    val loadingComments: StateFlow<Set<String>> = _loadingComments.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isPublishing = MutableStateFlow(false)
    val isPublishing: StateFlow<Boolean> = _isPublishing.asStateFlow()

    // erro geral que os ecras mostram num snackbar
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isAuthenticating = MutableStateFlow(false)
    val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _dashboard = MutableStateFlow<Dashboard?>(null)
    val dashboard: StateFlow<Dashboard?> = _dashboard.asStateFlow()

    // os servicos querem o header Authorization: Bearer <token>
    private fun bearer(token: String) =
        if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"

    // tira a mensagem de erro que os servicos devolvem no campo error
    private fun errorText(response: retrofit2.Response<*>): String {
        val raw = response.errorBody()?.string()
        val parsed = try { Gson().fromJson(raw, ErrorResponse::class.java)?.error } catch (_: Exception) { null }
        return parsed ?: "Erro ${response.code()}"
    }

    fun clearAuthError() {
        _authError.value = null
    }

    // login com email e password ou registo com gamertag chama onSuccess com o user e o token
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

    // histograma dos ratings de todos os clips do utilizador para o dashboard
    private val _ratingHistogram = MutableStateFlow<RatingSummary?>(null)
    val ratingHistogram: StateFlow<RatingSummary?> = _ratingHistogram.asStateFlow()

    // dashboard do perfil proprio sao dois pedidos em paralelo
    // totais ao clip service e histograma de ratings ao interaction service
    fun loadDashboard(userId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val response = clipApi.getUserDashboard(userId, bearer(userToken))
                if (response.isSuccessful) _dashboard.value = response.body()
            } catch (_: Exception) {
                // sem dashboard o perfil continua a funcionar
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

    // vai buscar o gamertag de um user so se ainda nao estiver em cache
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

    // perfil com os clips do user e depois carrega likes ratings e comentarios de cada clip
    // se o clip service falhar o perfil vem na mesma com clipsUnavailable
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

    // categorias para os chips de filtro no feed
    fun loadCategories() {
        viewModelScope.launch {
            try {
                clipApi.getCategories().body()?.categories?.let { list ->
                    _categories.value = list.map { it.category }
                }
            } catch (_: Exception) {}
        }
    }

    // carrega o feed conforme o modo visitantes nao tem para ti e veem os populares
    fun loadFeed(userToken: String?, currentUserId: String) {
        val loggedIn = !userToken.isNullOrBlank() && currentUserId.isNotBlank()
        val mode = _feedMode.value?.takeIf { loggedIn || it != "for_you" } ?: if (loggedIn) "for_you" else "popular"
        when (mode) {
            "for_you" -> loadClips(category = _selectedCategory.value, userToken = userToken, sort = "recent", personalizeFor = currentUserId)
            "popular" -> loadClips(category = _selectedCategory.value, userToken = userToken, sort = "interactions")
            else -> loadClips(category = _selectedCategory.value, userToken = userToken, sort = mode)
        }
    }

    // ordena pelos interesses do user autores que segue categorias com likes
    // ratings altos favoritos e popularidade se os servicos falharem fica a ordem original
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

        // interesse por categoria like vale 1 favorito vale 2
        // rating de 4 ou 5 soma e de 1 ou 2 tira
        val categoryById = clips.associate { it.id to it.category }
        val interest = mutableMapOf<String, Double>()
        fun addInterest(clipId: Int, weight: Double) {
            categoryById[clipId.toString()]?.let { interest[it] = (interest[it] ?: 0.0) + weight }
        }
        interactions?.likedClipIds?.forEach { addInterest(it, 1.0) }
        interactions?.favoriteClipIds?.forEach { addInterest(it, 2.0) }
        interactions?.ratings?.forEach { addInterest(it.clipId, (it.stars - 3).toDouble()) }

        // pontuacao final quem segues pesa mais o resto e categoria rating e popularidade
        // o ln e para clips com muitas views nao ganharem sempre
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

    // ve se o user ja segue este perfil para mostrar seguir ou deixar de seguir
    fun loadFollowState(userId: String, userToken: String?) {
        if (userToken.isNullOrBlank()) return
        viewModelScope.launch {
            try {
                val following = userApi.getFollowState(userId, bearer(userToken)).body()?.following ?: return@launch
                _followStates.value = _followStates.value + (userId to following)
            } catch (_: Exception) {}
        }
    }

    // muda logo o botao na ui e so depois chama o servidor
    // se falhar volta ao estado anterior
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

    // vai buscar os clips com filtro e ordenacao e se for para ti ainda personaliza
    // depois pede likes ratings comentarios e autor de cada clip
    // isto sao muitos pedidos e e a razao do feed demorar um bocado a carregar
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

    // comentarios de um clip mais os nomes de quem comentou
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

    // publica o comentario e recarrega a lista para aparecer logo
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

    // numero de likes e se o user ja deu like visitantes so veem o numero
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

    // media e total de ratings e as estrelas que o user deu se tiver sessao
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

    // carregar outra vez na mesma estrela tira o rating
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

    // listas de favoritos do user com withClips vai buscar tambem os clips de cada lista
    // os pedidos dos clips sao em paralelo cada um no seu launch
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

    // cria a lista e se vier clipId adiciona logo o clip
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

    // apaga a lista e recarrega para desaparecer do ecra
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

    // adiciona ou tira o clip da lista conforme ja la esteja ou nao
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

    // like otimista atualiza a ui na hora e manda o pedido em segundo plano
    // se o servidor falhar repoe o like e o contador como estavam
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

    // publica um clip novo da galeria ou gravado na camara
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
                // o uri da galeria nao da para enviar direto por isso copia para um ficheiro temporario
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

                // multipart com o video os campos de texto e os metadados de gps e sensores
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
                    // ja foi enviado apaga o temporario para nao encher a cache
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

    // conta uma visualizacao quando o video comeca a dar
    @Suppress("UNUSED_PARAMETER")
    fun recordView(clipId: String, userId: String?) {
        viewModelScope.launch {
            try {
                clipApi.recordView(clipId)
            } catch (_: Exception) {}
        }
    }

    // so o autor pode apagar o servidor confirma isso pelo token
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

// metadados do hardware do telemovel na gravacao ou publicacao
data class RecordingMetadata(
    val durationSeconds: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val sensorDataJson: String? = null
)
