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
    val clips: List<Clip>? = emptyList()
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
    @SerializedName("created_at") val createdAt: String
)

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

interface UserApiService {
    @POST("/api/auth/register")
    suspend fun register(@Body body: Map<String, String>): Response<AuthResponse>

    @POST("/api/auth/login")
    suspend fun login(@Body body: Map<String, String>): Response<AuthResponse>

    @GET("/api/users/{id}")
    suspend fun getUserProfile(@Path("id") id: String): Response<User>
}

interface ClipApiService {
    @GET("/api/clips")
    suspend fun getClips(@Query("category") category: String? = null): Response<List<Clip>>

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
        @Part video: MultipartBody.Part
    ): Response<Clip>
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

    @POST("/api/clips/{clipId}/comments")
    suspend fun addComment(@Path("clipId") clipId: String, @Body body: Map<String, String>): Response<Map<String, Any>>

    @GET("/api/clips/{clipId}/comments")
    suspend fun getComments(@Path("clipId") clipId: String): Response<Map<String, Any>>
}

interface StatsApiService {
    @POST("/api/clips/{clipId}/views")
    suspend fun recordView(@Path("clipId") clipId: String, @Body body: Map<String, String?>): Response<Map<String, Any>>

    @GET("/api/clips/{clipId}/stats")
    suspend fun getClipStats(@Path("clipId") clipId: String): Response<Map<String, Any>>

    @GET("/api/users/{userId}/dashboard")
    suspend fun getUserDashboard(@Path("userId") userId: String): Response<Map<String, Any>>
}
