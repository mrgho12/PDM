package com.example.redesocialfrontend.clipsnap.app.data

import com.google.gson.annotations.SerializedName
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

data class User(
    val id: String,
    val gamertag: String,
    val bio: String?,
    @SerializedName("created_at") val createdAt: String? = null,
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val clips: List<Clip>? = emptyList(),
    val clipsUnavailable: Boolean = false
)

data class CategoryCount(val category: String, val count: Int)

data class CategoriesResponse(val categories: List<CategoryCount>)

data class Message(
    val id: Int,
    val senderId: String,
    val recipientId: String,
    val content: String?,
    val clipId: Int?,
    val createdAt: String?,
    val readAt: String?
)

data class Conversation(val userId: String, val unread: Int, val lastMessage: Message)

data class ConversationsResponse(val conversations: List<Conversation>)

data class MessagesResponse(val messages: List<Message>)

data class UnreadCountResponse(val count: Int)

data class UserSearchResponse(val data: List<User>)

data class UsersResponse(val users: List<User>)

data class FollowStateResponse(val userId: String?, val following: Boolean)

data class RatingEntry(val clipId: Int, val stars: Int)

data class MyInteractions(
    val likedClipIds: List<Int> = emptyList(),
    val ratings: List<RatingEntry> = emptyList(),
    val favoriteClipIds: List<Int> = emptyList()
)
data class AuthResponse(val user: User, val token: String)

data class Clip(
    val id: String,
    val title: String,
    val description: String?,
    val category: String,
    @SerializedName("video_url") val videoUrl: String,
    @SerializedName("user_id") val userId: String,
    @SerializedName("duration_seconds") val durationSeconds: Float?,
    @SerializedName("created_at") val createdAt: String,
    val views: Int = 0,
    @SerializedName("likes_count") val likesCount: Int = 0,
    @SerializedName("comments_count") val commentsCount: Int = 0,
    @SerializedName("rating_avg") val ratingAvg: Double? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class ViewResponse(val id: Any?, val views: Int)

data class ClipStats(
    val clipId: Any?,
    val views: Int,
    val likes: Int,
    val ratingCount: Int,
    val ratingAvg: Double
)

data class MostViewedClip(val id: Any?, val title: String, val views: Int)

data class Dashboard(
    val userId: String,
    val totalClips: Int,
    val totalViews: Int,
    val totalLikes: Int,
    val mostViewedClip: MostViewedClip?
)

data class ErrorResponse(val error: String?)

data class Comment(
    val id: Int,
    @SerializedName("clip_id") val clipId: Any?,
    @SerializedName("user_id") val userId: String?,
    val gamertag: String?,
    val content: String,
    @SerializedName("created_at") val createdAt: String?
)

data class CommentsResponse(
    val comments: List<Comment>
)

data class LikeStateResponse(
    @SerializedName("clipId") val clipId: Any,
    val liked: Boolean
)

data class LikesCountResponse(
    @SerializedName("clipId") val clipId: Any,
    val count: Int
)

data class MyRatingResponse(val clipId: Any?, val stars: Int?)

data class RatingSummary(
    val clipId: Any?,
    val count: Int,
    val average: Double,
    val histogram: Map<String, Int>
)

data class FavoriteList(
    val id: Int,
    val name: String,
    val createdAt: String?,
    val clipIds: List<Int> = emptyList()
)

data class FavoriteListsResponse(val lists: List<FavoriteList>)

interface UserApiService {
    @POST("/api/auth/register")
    suspend fun register(@Body body: Map<String, String>): Response<AuthResponse>

    @POST("/api/auth/login")
    suspend fun login(@Body body: Map<String, String>): Response<AuthResponse>

    @GET("/api/users/{id}")
    suspend fun getUserProfile(@Path("id") id: String): Response<User>

    @GET("/api/users")
    suspend fun searchUsers(@Query("q") q: String): Response<UserSearchResponse>

    @GET("/api/users/{id}/following")
    suspend fun getFollowing(@Path("id") id: String): Response<UsersResponse>

    @GET("/api/users/{id}/followers")
    suspend fun getFollowers(@Path("id") id: String): Response<UsersResponse>

    @GET("/api/users/{id}/follow")
    suspend fun getFollowState(
        @Path("id") id: String,
        @Header("Authorization") token: String
    ): Response<FollowStateResponse>

    @POST("/api/users/{id}/follow")
    suspend fun follow(
        @Path("id") id: String,
        @Header("Authorization") token: String
    ): Response<FollowStateResponse>

    @DELETE("/api/users/{id}/follow")
    suspend fun unfollow(
        @Path("id") id: String,
        @Header("Authorization") token: String
    ): Response<ResponseBody>
}

interface ClipApiService {
    @GET("/api/clips")
    suspend fun getClips(
        @Query("category") category: String? = null,
        @Query("sort") sort: String? = null,
        @Query("order") order: String? = null
    ): Response<List<Clip>>

    @GET("/api/categories")
    suspend fun getCategories(): Response<CategoriesResponse>

    @DELETE("/api/clips/{id}")
    suspend fun deleteClip(
        @Path("id") id: String,
        @Header("Authorization") token: String
    ): Response<ResponseBody>

    @GET("/api/clips/{id}")
    suspend fun getClip(@Path("id") id: String): Response<Clip>

    @GET("/api/clips/{clipId}/comments")
    suspend fun getComments(@Path("clipId") clipId: String): Response<CommentsResponse>

    @POST("/api/clips/{clipId}/comments")
    suspend fun addComment(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String,
        @Body body: Map<String, String>
    ): Response<Comment>

    @Multipart
    @POST("/api/clips")
    suspend fun uploadClip(
        @Header("Authorization") token: String,
        @Part("title") title: RequestBody,
        @Part("category") category: RequestBody,
        @Part("description") description: RequestBody,
        @Part video: MultipartBody.Part,
        @Part("durationSeconds") durationSeconds: RequestBody? = null,
        @Part("latitude") latitude: RequestBody? = null,
        @Part("longitude") longitude: RequestBody? = null,
        @Part("sensorData") sensorData: RequestBody? = null
    ): Response<Clip>

    // As estatísticas vivem no Clip Service (porta 3002), não num serviço próprio
    @POST("/api/clips/{clipId}/view")
    suspend fun recordView(@Path("clipId") clipId: String): Response<ViewResponse>

    @GET("/api/clips/{clipId}/stats")
    suspend fun getClipStats(@Path("clipId") clipId: String): Response<ClipStats>

    @GET("/api/users/{userId}/dashboard")
    suspend fun getUserDashboard(
        @Path("userId") userId: String,
        @Header("Authorization") token: String
    ): Response<Dashboard>
}

interface InteractionApiService {
    @POST("/api/clips/{clipId}/like")
    suspend fun likeClip(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String
    ): Response<LikeStateResponse>

    @DELETE("/api/clips/{clipId}/like")
    suspend fun unlikeClip(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String
    ): Response<ResponseBody>

    @GET("/api/clips/{clipId}/like")
    suspend fun getLikeState(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String
    ): Response<LikeStateResponse>

    @GET("/api/clips/{clipId}/likes")
    suspend fun getLikesCount(
        @Path("clipId") clipId: String
    ): Response<LikesCountResponse>

    @GET("/api/clips/{clipId}/ratings")
    suspend fun getRatingSummary(@Path("clipId") clipId: String): Response<RatingSummary>

    @GET("/api/clips/{clipId}/rating")
    suspend fun getMyRating(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String
    ): Response<MyRatingResponse>

    @PUT("/api/clips/{clipId}/rating")
    suspend fun rateClip(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String,
        @Body body: Map<String, Int>
    ): Response<MyRatingResponse>

    @DELETE("/api/clips/{clipId}/rating")
    suspend fun deleteRating(
        @Path("clipId") clipId: String,
        @Header("Authorization") token: String
    ): Response<ResponseBody>

    @GET("/api/ratings/histogram")
    suspend fun getRatingHistogram(@Query("clipIds") clipIds: String): Response<RatingSummary>

    @GET("/api/me/interactions")
    suspend fun getMyInteractions(@Header("Authorization") token: String): Response<MyInteractions>

    @GET("/api/favorites/lists")
    suspend fun getFavoriteLists(@Header("Authorization") token: String): Response<FavoriteListsResponse>

    @POST("/api/favorites/lists")
    suspend fun createFavoriteList(
        @Header("Authorization") token: String,
        @Body body: Map<String, String>
    ): Response<FavoriteList>

    @DELETE("/api/favorites/lists/{listId}")
    suspend fun deleteFavoriteList(
        @Path("listId") listId: Int,
        @Header("Authorization") token: String
    ): Response<ResponseBody>

    @POST("/api/favorites/lists/{listId}/clips")
    suspend fun addClipToList(
        @Path("listId") listId: Int,
        @Header("Authorization") token: String,
        @Body body: Map<String, Int>
    ): Response<ResponseBody>

    @DELETE("/api/favorites/lists/{listId}/clips/{clipId}")
    suspend fun removeClipFromList(
        @Path("listId") listId: Int,
        @Path("clipId") clipId: Int,
        @Header("Authorization") token: String
    ): Response<ResponseBody>
}

interface MessageApiService {
    @POST("/api/messages")
    suspend fun sendMessage(
        @Header("Authorization") token: String,
        @Body body: Map<String, @JvmSuppressWildcards Any>
    ): Response<Message>

    @GET("/api/messages/conversations")
    suspend fun getConversations(@Header("Authorization") token: String): Response<ConversationsResponse>

    @GET("/api/messages/with/{userId}")
    suspend fun getMessagesWith(
        @Path("userId") userId: String,
        @Header("Authorization") token: String
    ): Response<MessagesResponse>

    @GET("/api/messages/unread-count")
    suspend fun getUnreadCount(@Header("Authorization") token: String): Response<UnreadCountResponse>
}
