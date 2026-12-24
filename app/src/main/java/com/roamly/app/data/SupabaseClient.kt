package com.roamly.app.data

import android.content.Context
import com.roamly.app.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Minimal Supabase Auth + PostgREST client. Uses only the publishable key. */
class SupabaseClient(context: Context) {
    private val prefs = context.getSharedPreferences("roamly_session", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY

    val isConfigured: Boolean get() = baseUrl.startsWith("https://") && apiKey.isNotBlank()
    val isSignedIn: Boolean get() = !prefs.getString("access_token", null).isNullOrBlank()
    val userId: String? get() = prefs.getString("user_id", null)

    private fun request(path: String, method: String, body: String? = null, authenticated: Boolean = true): String {
        check(isConfigured) { "Supabase is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY to Gradle properties." }
        val builder = Request.Builder().url("$baseUrl$path").header("apikey", apiKey).header("Accept", "application/json")
        val token = prefs.getString("access_token", null)
        builder.header("Authorization", "Bearer " + if (authenticated && !token.isNullOrBlank()) token else apiKey)
        if (body != null) builder.header("Content-Type", "application/json").method(method, body.toRequestBody(jsonType))
        else builder.method(method, if (method == "GET" || method == "DELETE") null else "".toRequestBody(jsonType))
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Supabase ${response.code}: $text")
            return text
        }
    }

    fun signUp(email: String, password: String, displayName: String): JSONObject {
        val payload = JSONObject().put("email", email).put("password", password).put("data", JSONObject().put("display_name", displayName))
        val result = JSONObject(request("/auth/v1/signup", "POST", payload.toString(), false))
        saveSession(result)
        return result
    }

    fun signIn(email: String, password: String): JSONObject {
        val payload = JSONObject().put("email", email).put("password", password)
        val result = JSONObject(request("/auth/v1/token?grant_type=password", "POST", payload.toString(), false))
        saveSession(result)
        return result
    }

    fun signOut() {
        if (isSignedIn) request("/auth/v1/logout", "POST", "{}", true)
        prefs.edit().clear().apply()
    }

    fun select(table: String, query: String = "select=*"): JSONArray = JSONArray(request("/rest/v1/$table?$query", "GET"))
    fun insert(table: String, value: JSONObject): String = request("/rest/v1/$table", "POST", value.toString())
    fun upsert(table: String, value: JSONObject, onConflict: String): String =
        request("/rest/v1/$table?on_conflict=$onConflict", "POST", value.toString())

    private fun saveSession(result: JSONObject) {
        val access = result.optString("access_token")
        val user = result.optJSONObject("user")
        if (access.isNotBlank() && user != null) prefs.edit()
            .putString("access_token", access)
            .putString("refresh_token", result.optString("refresh_token"))
            .putString("user_id", user.optString("id")).apply()
    }
}
