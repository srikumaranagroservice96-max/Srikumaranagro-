package com.example.data.network

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object BackendConfig {
    val apiBaseUrl: String
        get() {
            val raw = BuildConfig.API_BASE_URL.trim().trimEnd('/')
            if (raw.isBlank()) return ""
            return if (raw.endsWith("/api", ignoreCase = true)) "$raw/" else "$raw/api/"
        }

    val supabaseUrl: String
        get() = BuildConfig.SUPABASE_URL.trim()

    val supabaseAnonKey: String
        get() = BuildConfig.SUPABASE_ANON_KEY.trim()

    val isConfigured: Boolean
        get() {
            val url = BuildConfig.API_BASE_URL.trim()
            return url.startsWith("https://") &&
                !url.contains("YOUR_RENDER_BACKEND", ignoreCase = true) &&
                !url.contains("example.com", ignoreCase = true)
        }
}

class ApiClient(private val tokenProvider: () -> String?) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val authInterceptor = Interceptor { chain ->
        val token = tokenProvider()
        val builder = chain.request().newBuilder()
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        chain.proceed(builder.build())
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                level = if (BuildConfig.DEBUG) {
                    HttpLoggingInterceptor.Level.BASIC
                } else {
                    HttpLoggingInterceptor.Level.NONE
                }
            },
        )
        .connectTimeout(35, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .build()

    val service: AgroApiService by lazy {
        val safeBase = if (BackendConfig.apiBaseUrl.startsWith("https://")) {
            BackendConfig.apiBaseUrl
        } else {
            "https://unconfigured.invalid/api/"
        }
        Retrofit.Builder()
            .baseUrl(safeBase)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AgroApiService::class.java)
    }
}
