package com.example.travelcalc

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Body
import java.io.IOException
import java.util.Base64

internal const val DATA_REPO = "444eBurashka/TravelCalc-Data"
private const val REPO = "repos/$DATA_REPO"
private const val FILE = "$REPO/contents/trips.json"

internal interface GitHubApi {
    @GET(REPO) suspend fun info(): retrofit2.Response<ResponseBody>
    @GET(FILE) suspend fun read(): retrofit2.Response<ResponseBody>
    @PUT(FILE) suspend fun write(@Body body: RequestBody): retrofit2.Response<ResponseBody>
}

internal class SyncIssue(val reason: String) : IOException(reason)

internal class GitHubSync(token: String, url: String = "https://api.github.com/") {
    private val api = Retrofit.Builder().baseUrl(url).client(OkHttpClient.Builder()
        .followRedirects(false)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder()
                .header("Authorization", "Bearer $token").build())
        }.build()).build().create(GitHubApi::class.java)

    private fun retrofit2.Response<ResponseBody>.checked(): JSONObject {
        if (isSuccessful) return JSONObject(requireNotNull(body()).string())
        errorBody()?.close()
        throw SyncIssue(when (code()) {
            401 -> "GitHub отклонил токен. Проверьте срок действия (401)"
            403 -> "Проверьте права Contents → Read and write и лимит запросов GitHub (403)"
            404 -> "Нет доступа к $DATA_REPO (404). В настройках токена GitHub выберите этот репозиторий в Repository access и повторите синхронизацию."
            else -> "Ошибка GitHub (HTTP ${code()})"
        })
    }

    suspend fun exchange(local: SharedTrips): SharedTrips {
        repeat(3) {
            val info = api.info().checked()
            if (!info.getBoolean("private") || info.getString("full_name") != DATA_REPO)
                throw SyncIssue("Нужен приватный репозиторий $DATA_REPO")
            val response = api.read()
            val file = if (response.code() == 404 ||
                (response.code() == 409 && info.optInt("size", -1) == 0)) {
                response.errorBody()?.close()
                null
            } else response.checked()
            if (file == null && info.optInt("size", 0) > 0) {
                throw SyncIssue("Нет trips.json. Проверьте репозиторий перед записью")
            }
            val server = file?.let {
                if (it.getString("encoding") != "base64") throw SyncIssue("Файл поездок больше 1 МБ")
                SharedTrips.parse(String(Base64.getMimeDecoder().decode(it.getString("content")), Charsets.UTF_8))
            } ?: SharedTrips()
            val merged = local.merge(server)
            if (server == merged && file != null) return merged
            val bytes = merged.json().toByteArray()
            if (bytes.size >= 1_000_000) throw SyncIssue("Превышен лимит файла поездок 1 МБ")
            val data = JSONObject().put("message", "Обновил поездки")
                .put("content", Base64.getEncoder().encodeToString(bytes))
            if (file != null) data.put("sha", file.getString("sha"))
            val result = api.write(data.toString().toRequestBody("application/json".toMediaType()))
            if (result.code() == 409 || (file == null && result.code() == 422)) {
                result.errorBody()?.close()
            } else {
                result.checked()
                return merged
            }
        }
        throw SyncIssue("Данные изменились, повторим синхронизацию")
    }
}
