package com.stepq.app.data

import com.stepq.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Which "Continue with …" buttons work: Supabase's public /auth/v1/settings says which
 * providers are switched on. Apple's button only shows when Apple sign-in is on, so nobody
 * taps a button that can only fail. Asked once per app start.
 */
object SignInProviders {
    data class Providers(val apple: Boolean, val google: Boolean)

    private val _state = MutableStateFlow<Providers?>(null)
    val state: StateFlow<Providers?> = _state

    suspend fun load() {
        if (_state.value != null || BuildConfig.SUPABASE_ANON_KEY.isBlank()) return
        _state.value = withContext(Dispatchers.IO) {
            runCatching {
                val c = URL("${BuildConfig.SUPABASE_URL}/auth/v1/settings").openConnection() as HttpURLConnection
                c.connectTimeout = 5_000
                c.readTimeout = 5_000
                c.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
                try {
                    parse(c.inputStream.bufferedReader().use { it.readText() })
                } finally {
                    c.disconnect()
                }
            }.getOrNull()
        }
    }

    /** Null when the answer isn't readable; then Apple stays hidden and Google shows. */
    fun parse(json: String): Providers? = runCatching {
        val external = JSONObject(json).getJSONObject("external")
        Providers(apple = external.optBoolean("apple", false), google = external.optBoolean("google", true))
    }.getOrNull()
}
