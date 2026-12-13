package com.example.redesocialfrontend.clipsnap.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.redesocialfrontend.MainActivity
import com.example.redesocialfrontend.clipsnap.app.ui.HostFallbackInterceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Verifica se há clips novos de quem o utilizador segue e mensagens novas,
 * e mostra notificações Android. Usado em segundo plano (WorkManager) e com a app aberta.
 */
object NotificationChecker {
    private const val CHANNEL_ID = "clipsnap_updates"
    private const val WORK_NAME = "clipsnap_notification_check"
    private const val PREFS = "clipsnap_notifications"

    private val client = OkHttpClient.Builder()
        .addInterceptor(HostFallbackInterceptor())
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun <T> api(port: Int, type: Class<T>): T = Retrofit.Builder()
        .baseUrl("http://10.0.2.2:$port/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(type)

    private val userApi by lazy { api(3001, UserApiService::class.java) }
    private val clipApi by lazy { api(3002, ClipApiService::class.java) }
    private val messageApi by lazy { api(3004, MessageApiService::class.java) }

    fun schedule(context: Context) {
        createChannel(context)
        val request = PeriodicWorkRequestBuilder<NotificationWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    suspend fun check(context: Context) {
        val session = SessionManager(context).load() ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val auth = "Bearer ${session.token}"

        // Clips novos de utilizadores seguidos (cada serviço falha de forma independente)
        try {
            val lastCheck = prefs.getLong("last_clip_check", 0L)
            val now = System.currentTimeMillis()
            if (lastCheck > 0L) {
                val following = userApi.getFollowing(session.userId).body()?.users
                    ?.associate { it.id to it.gamertag }.orEmpty()
                if (following.isNotEmpty()) {
                    val newClips = clipApi.getClips(sort = "recent").body().orEmpty().filter { clip ->
                        clip.userId in following && parseMillis(clip.createdAt) > lastCheck
                    }
                    if (newClips.size == 1) {
                        val clip = newClips.first()
                        notify(context, 1001, "Novo clip de @${following[clip.userId]}", clip.title)
                    } else if (newClips.size > 1) {
                        notify(context, 1001, "${newClips.size} clips novos", "Quem segues publicou conteúdo novo.")
                    }
                }
            }
            prefs.edit().putLong("last_clip_check", now).apply()
        } catch (_: Exception) {}

        // Mensagens não lidas
        try {
            val unread = messageApi.getUnreadCount(auth).body()?.count ?: return
            val lastUnread = prefs.getInt("last_unread", 0)
            if (unread > lastUnread) {
                notify(context, 1002, "Mensagens novas", "Tens $unread mensagem(ns) por ler.")
            }
            prefs.edit().putInt("last_unread", unread).apply()
        } catch (_: Exception) {}
    }

    private fun parseMillis(value: String): Long =
        try { Instant.parse(value).toEpochMilli() } catch (_: Exception) { 0L }

    private fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Novidades", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Clips novos de quem segues e mensagens"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notify(context: Context, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        createChannel(context)
        val intent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}

class NotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        NotificationChecker.check(applicationContext)
        return Result.success()
    }
}
