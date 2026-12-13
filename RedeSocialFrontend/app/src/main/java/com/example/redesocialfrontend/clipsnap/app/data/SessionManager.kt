package com.example.redesocialfrontend.clipsnap.app.data

import android.content.Context

data class Session(val userId: String, val gamertag: String, val token: String)

/** Guarda a sessão (token JWT) para o utilizador não ter de fazer login sempre que abre a app. */
class SessionManager(context: Context) {
    private val prefs = context.getSharedPreferences("clipsnap_session", Context.MODE_PRIVATE)

    fun load(): Session? {
        val userId = prefs.getString(KEY_USER_ID, null) ?: return null
        val token = prefs.getString(KEY_TOKEN, null) ?: return null
        val gamertag = prefs.getString(KEY_GAMERTAG, "") ?: ""
        return Session(userId, gamertag, token)
    }

    fun save(session: Session) {
        prefs.edit()
            .putString(KEY_USER_ID, session.userId)
            .putString(KEY_GAMERTAG, session.gamertag)
            .putString(KEY_TOKEN, session.token)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_USER_ID = "user_id"
        const val KEY_GAMERTAG = "gamertag"
        const val KEY_TOKEN = "token"
    }
}
