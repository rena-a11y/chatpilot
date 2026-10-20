package com.pandr.chatpilot.data

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {
    @GET("api/conversations")
    suspend fun conversations(@Query("since") since: Long = 0): List<Conversation>

    @GET("api/conversations/{id}")
    suspend fun conversation(@Path("id") id: String): Conversation

    @GET("api/conversations/{id}/messages")
    suspend fun messages(@Path("id") id: String): List<ChatMessage>

    @POST("api/conversations/{id}/read")
    suspend fun markRead(@Path("id") id: String): Conversation

    @POST("api/conversations/{id}/send")
    suspend fun send(@Path("id") id: String, @Body body: SendRequest): Conversation

    @POST("api/conversations/{id}/bot")
    suspend fun setBotPaused(@Path("id") id: String, @Body body: BotPauseRequest): Conversation

    @POST("api/conversations/{id}/suggest")
    suspend fun suggest(@Path("id") id: String, @Body body: SuggestRequest): Suggestions

    @POST("api/conversations/{id}/summarize")
    suspend fun summarize(@Path("id") id: String): ChatSummary

    @GET("api/rules")
    suspend fun rules(): List<Rule>

    @POST("api/rules")
    suspend fun createRule(@Body rule: Rule): Rule

    @PUT("api/rules/{id}")
    suspend fun updateRule(@Path("id") id: Long, @Body rule: Rule): Rule

    @DELETE("api/rules/{id}")
    suspend fun deleteRule(@Path("id") id: Long)

    @GET("api/settings")
    suspend fun settings(): BotSettings

    @PUT("api/settings")
    suspend fun saveSettings(@Body settings: BotSettings): BotSettings

    @GET("api/presence")
    suspend fun presence(): Presence

    @POST("api/presence/heartbeat")
    suspend fun heartbeat(): Presence

    @PUT("api/presence")
    suspend fun setPresence(@Body body: PresenceRequest): Presence

    @GET("api/pages")
    suspend fun pages(): List<ConnectedPage>

    @POST("api/pages")
    suspend fun addPage(@Body page: PageInput): ConnectedPage

    @DELETE("api/pages/{id}")
    suspend fun deletePage(@Path("id") id: String)
}
