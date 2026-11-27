package pro.lurg.notes.shared

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

const val MAX_TITLE = 160
const val MAX_MARKDOWN = 65_536

data class Session(
    @SerializedName("access_token") val access: String,
    @SerializedName("refresh_token") val refresh: String,
    @SerializedName("user_email") val email: String,
    @SerializedName("user_id") val owner: String,
    @SerializedName("session_id") val id: String,
    val sharedWithPhone: Boolean = false,
    val lurgKey: String? = null,
) {
    internal val bearer get() = "Bearer $access"
    override fun toString() = "Session([redacted])"
}

internal data class Credentials(val email: String, val password: String) {
    override fun toString() = "Credentials([redacted])"
}
internal data class Refresh(@SerializedName("refresh_token") val token: String) {
    override fun toString() = "Refresh([redacted])"
}

internal data class Change(
    val id: String,
    val title: String,
    @SerializedName("content_md") val markdown: String,
    @SerializedName("is_pinned") val pinned: Boolean,
    @SerializedName("updated_at") val updatedAt: String,
    @SerializedName("deleted_at") val deletedAt: String?,
    val version: Int,
    @SerializedName("mutation_id") val mutation: String,
)

internal data class WriteResult(val notes: List<Change>)
internal data class Delta(
    val notes: List<Change>,
    @SerializedName("next_since") val next: String,
    @SerializedName("has_more") val hasMore: Boolean,
)

data class WearChallenge(
    @SerializedName("approval_code") val approval: String,
    @SerializedName("poll_token") val poll: String,
    @SerializedName("display_code") val displayCode: String,
    @SerializedName("expires_in") val expiresIn: Int,
) {
    val link: String get() = java.net.URI(BuildConfig.API_URL).resolve("$WEAR_APPROVAL_PATH#$approval").toASCIIString()
    override fun toString() = "WearChallenge([redacted])"
}

data class WearPairInfo(
    @SerializedName("device_name") val device: String,
    @SerializedName("display_code") val displayCode: String,
)

internal data class WearExchange(val status: String, val session: Session?)
internal data class WearDevice(@SerializedName("device_name") val name: String)
internal data class WearApproval(@SerializedName("approval_code") val code: String) {
    override fun toString() = "WearApproval([redacted])"
}
internal data class WearPoll(@SerializedName("poll_token") val token: String) {
    override fun toString() = "WearPoll([redacted])"
}

private const val WEAR_APPROVAL_PATH = "/wear/approve"

fun wearApprovalCode(uri: android.net.Uri): String? =
    uri.fragment?.takeIf {
        uri.scheme == "https" && uri.host == java.net.URI(BuildConfig.API_URL).host &&
            uri.path == WEAR_APPROVAL_PATH && uri.encodedQuery == null && it.matches(Regex("[A-Za-z0-9_-]{43}"))
    }

fun wearPairError(error: Exception): String = when ((error as? retrofit2.HttpException)?.code()) {
    401 -> "Войдите в аккаунт ещё раз."
    409 -> "Вход по этому QR уже подтверждён."
    410 -> "QR-код истёк. Обновите его на часах."
    429 -> "Слишком много попыток. Попробуйте через минуту."
    else -> if (error is java.io.IOException) "Нет связи с сервером." else "Сервер временно недоступен."
}

internal interface NotesApi {
    @POST("auth/login") suspend fun login(@Body input: Credentials): Session
    @POST("auth/register") suspend fun register(@Body input: Credentials): Session
    @POST("auth/refresh") suspend fun refresh(@Body input: Refresh): Session
    @POST("auth/logout") suspend fun logout(@Body input: Refresh)

    @POST("auth/wear/pair") suspend fun makeWearPair(@Body input: WearDevice): WearChallenge
    @POST("auth/wear/inspect")
    suspend fun inspectWearPair(@Header("Authorization") auth: String, @Body input: WearApproval): WearPairInfo
    @POST("auth/wear/approve")
    suspend fun approveWearPair(@Header("Authorization") auth: String, @Body input: WearApproval)
    @POST("auth/wear/exchange") suspend fun exchangeWearPair(@Body input: WearPoll): WearExchange

    @GET("notes/sync")
    suspend fun pull(@Header("Authorization") auth: String, @Query("since") since: String?, @Query("limit") limit: Int): Delta

    @POST("notes/sync")
    suspend fun push(@Header("Authorization") auth: String, @Body notes: List<Change>): WriteResult
}

internal fun notesApi(): NotesApi {
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    return Retrofit.Builder().baseUrl(BuildConfig.API_URL).client(client)
        .addConverterFactory(GsonConverterFactory.create(com.google.gson.GsonBuilder().serializeNulls().create()))
        .build().create(NotesApi::class.java)
}

fun authError(error: Exception): String = when ((error as? retrofit2.HttpException)?.code()) {
    400 -> "Проверьте почту и пароль. Для регистрации нужно от 12 до 128 символов."
    401 -> "Проверьте почту и пароль."
    403 -> "Регистрация на сервере закрыта."
    409 -> "Эта почта уже зарегистрирована."
    429 -> "Слишком много попыток. Попробуйте через минуту."
    else -> if (error is java.io.IOException) "Нет связи с сервером." else "Сервер временно недоступен."
}
