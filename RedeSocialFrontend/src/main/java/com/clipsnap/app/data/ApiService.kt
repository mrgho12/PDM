package com.clipsnap.app.data

import retrofit2.Response
import retrofit2.http.*

data class User(val id: String, val gamertag: String, val bio: String?)
data class AuthResponse(val user: User, val token: String)

data class Clip(
    val id: String,
    val title: String,
    val description: String?,
    val category: String,
    val videoUrl: String,
    val userId: String,
    val durationSeconds: Float,
    val createdAt: String
)

data class Comment(
    val id: Int,
    val clipId: String,
    val userId: String,
    val gamertag: String,
    val content: String,
    val createdAt: String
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
}

interface InteractionApiService {
    @POST("/api/clips/{clipId}/likes")
    suspend fun likeClip(@Path("clipId") clipId: String, @Body body: Map<String, String>): Response<Map<String, Any>>

    @DELETE("/api/clips/{clipId}/likes")
    suspend fun unlikeClip(@Path("clipId") clipId: String, @Body body: Map<String, String>): Response<Map<String, Any>>

    @GET("/api/clips/{clipId}/likes")
    suspend fun getLikes(@Path("clipId") clipId: String): Response<Map<String, Any>>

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
