package com.pandr.chatpilot.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

private val Context.dataStore by preferencesDataStore(name = "connection")

data class Connection(val serverUrl: String, val apiToken: String) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank() && apiToken.isNotBlank()
}

class NotConfiguredException : IllegalStateException("Set the server URL and API token in Settings first.")

/** Single entry point the UI uses to talk to the ChatPilot server. */
class Repository(private val context: Context) {

    private object Keys {
        val serverUrl = stringPreferencesKey("server_url")
        val apiToken = stringPreferencesKey("api_token")
        val lastNotifiedAt = longPreferencesKey("last_notified_at")
    }

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    val connection: Flow<Connection> = context.dataStore.data.map {
        Connection(it[Keys.serverUrl].orEmpty(), it[Keys.apiToken].orEmpty())
    }

    suspend fun saveConnection(serverUrl: String, apiToken: String) {
        context.dataStore.edit {
            it[Keys.serverUrl] = serverUrl.trim()
            it[Keys.apiToken] = apiToken.trim()
        }
    }

    suspend fun lastNotifiedAt(): Long = context.dataStore.data.first()[Keys.lastNotifiedAt] ?: 0L

    suspend fun setLastNotifiedAt(value: Long) {
        context.dataStore.edit { it[Keys.lastNotifiedAt] = value }
    }

    private var cached: Pair<Connection, ApiService>? = null

    /** Builds (or reuses) a Retrofit client for the currently saved server. */
    suspend fun api(): ApiService {
        val conn = connection.first()
        if (!conn.isConfigured) throw NotConfiguredException()
        cached?.let { (c, service) -> if (c == conn) return service }

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer ${conn.apiToken}")
                        .build()
                )
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS) // AI calls can take a while
            .build()

        val base = conn.serverUrl.trimEnd('/') + "/"
        val service = Retrofit.Builder()
            .baseUrl(base)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ApiService::class.java)
        cached = conn to service
        return service
    }

    /** Turns any failure into a sentence suitable for a snackbar. */
    fun describe(t: Throwable): String = when (t) {
        is NotConfiguredException -> t.message!!
        is HttpException -> {
            val body = t.response()?.errorBody()?.string()
            val parsed = body?.let { runCatching { json.decodeFromString<ApiErrorBody>(it).error }.getOrNull() }
            when {
                parsed != null -> parsed
                t.code() == 401 -> "The server rejected the API token."
                else -> "Server error (${t.code()})"
            }
        }
        is IllegalArgumentException -> "Invalid server URL. It should look like https://bot.example.com"
        is IOException -> "Can't reach the server. Check the URL and your connection."
        else -> t.message ?: t.javaClass.simpleName
    }
}
