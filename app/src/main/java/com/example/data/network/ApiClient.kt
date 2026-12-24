package com.example.data.network

import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

enum class BackendHealthStatus(val displayLabel: String) {
    CHECKING("CHECKING CONNECTION"),
    CONNECTED("CONNECTED"),
    CONFIGURATION_MISSING("BACKEND NOT CONFIGURED"),
    AUTHENTICATION_FAILED("AUTHENTICATION FAILED"),
    DATABASE_NOT_CONFIGURED("DATABASE NOT CONFIGURED"),
    FUNCTION_NOT_DEPLOYED("ENDPOINT NOT REACHABLE"),
    NETWORK_ERROR("NETWORK ERROR"),
}

data class BackendHealthResult(
    val status: BackendHealthStatus,
    val title: String,
    val detail: String,
    val missingSettings: List<String> = emptyList(),
    val providerName: String? = null,
    val miniMothConfigured: Boolean? = null,
    val schemaReady: Boolean? = null,
) {
    val isConnected: Boolean get() = status == BackendHealthStatus.CONNECTED
}

object BackendHealthClassifier {
    private val mapAdapter = Moshi.Builder().build().adapter(Map::class.java)

    private fun parseJsonMap(raw: String?): Map<*, *>? =
        raw?.takeIf { it.isNotBlank() }?.let {
            runCatching { mapAdapter.fromJson(it) }.getOrNull()
        }

    fun missingConfigResult(missingSettings: List<String>): BackendHealthResult {
        val listText = missingSettings.joinToString(", ")
        return BackendHealthResult(
            status = BackendHealthStatus.CONFIGURATION_MISSING,
            title = BackendHealthStatus.CONFIGURATION_MISSING.displayLabel,
            detail = "Set $listText in AI Studio Secrets to connect live SMS OTP, ledger sync, and billing.",
            missingSettings = missingSettings,
        )
    }

    fun classifyHealthResponse(
        httpCode: Int,
        body: String?,
        miniMothConfigured: Boolean? = null,
    ): BackendHealthResult {
        val json = parseJsonMap(body)
        val errorCode = (json?.get("error_code") as? String)?.trim().orEmpty()
            .ifBlank { (json?.get("database_error_code") as? String)?.trim().orEmpty() }
        val rawError = (json?.get("error") as? String)?.trim().orEmpty()
            .ifBlank { (json?.get("database_error") as? String)?.trim().orEmpty() }
            .ifBlank { (json?.get("message") as? String)?.trim().orEmpty() }
        val provider = (json?.get("provider") as? String)?.trim()?.takeIf { it.isNotBlank() }
        val dbReachable = (json?.get("database_reachable") as? Boolean)
            ?: (json?.get("connected") as? Boolean)
            ?: false
        val dbConfigured = (json?.get("database_configured") as? Boolean) ?: dbReachable
        val schemaReady = if (json != null && json.containsKey("schema_ready")) {
            json["schema_ready"] as? Boolean ?: false
        } else {
            null
        }
        val missingTables = ((json?.get("missing_tables") as? List<*>)
            ?: (json?.get("missing_collections") as? List<*>))
            ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()
        val okFlag = json?.get("ok") as? Boolean ?: false
        val miniMothFlag = (json?.get("minimoth_configured") as? Boolean) ?: miniMothConfigured

        if (httpCode == 404) {
            return BackendHealthResult(
                status = BackendHealthStatus.FUNCTION_NOT_DEPLOYED,
                title = BackendHealthStatus.FUNCTION_NOT_DEPLOYED.displayLabel,
                detail = "The Nhost Functions health endpoint was not found. Deploy nhost/functions/ and verify NHOST_SUBDOMAIN / NHOST_REGION / API_BASE_URL.",
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
            )
        }

        if (httpCode == 401 || httpCode == 403 ||
            errorCode.equals("DATABASE_CREDENTIALS_MISSING", ignoreCase = true) ||
            errorCode.equals("NHOST_AUTH_FAILED", ignoreCase = true) ||
            rawError.contains("unauthorized", ignoreCase = true) ||
            rawError.contains("invalid api key", ignoreCase = true) ||
            rawError.contains("invalid x-hasura-admin-secret", ignoreCase = true)
        ) {
            return BackendHealthResult(
                status = BackendHealthStatus.AUTHENTICATION_FAILED,
                title = BackendHealthStatus.AUTHENTICATION_FAILED.displayLabel,
                detail = rawError.ifBlank { "Nhost backend rejected authentication. Verify NHOST_ADMIN_SECRET and JWT_SECRET in Nhost Dashboard Secrets." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
            )
        }

        if (errorCode.equals("DATABASE_TIMEOUT", ignoreCase = true) ||
            errorCode.equals("DATABASE_NETWORK_ERROR", ignoreCase = true)
        ) {
            return BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = rawError.ifBlank { "The Nhost Function could not reach Hasura GraphQL / PostgreSQL." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
            )
        }

        if (!dbConfigured ||
            errorCode.equals("DATABASE_NOT_CONFIGURED", ignoreCase = true) ||
            errorCode.equals("SCHEMA_INCOMPLETE", ignoreCase = true) ||
            schemaReady == false ||
            missingTables.isNotEmpty()
        ) {
            val detailMsg = when {
                missingTables.isNotEmpty() ->
                    "Nhost PostgreSQL/Hasura schema is missing required tables: ${missingTables.take(5).joinToString(", ")}."
                rawError.isNotBlank() -> rawError
                else -> "Nhost PostgreSQL database is not configured in Nhost Dashboard Secrets yet."
            }
            return BackendHealthResult(
                status = BackendHealthStatus.DATABASE_NOT_CONFIGURED,
                title = BackendHealthStatus.DATABASE_NOT_CONFIGURED.displayLabel,
                detail = detailMsg,
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
            )
        }

        if (httpCode in 200..299 && (okFlag || (dbReachable && schemaReady == true))) {
            val suffix = provider?.let { " ($it)" }.orEmpty()
            return BackendHealthResult(
                status = BackendHealthStatus.CONNECTED,
                title = BackendHealthStatus.CONNECTED.displayLabel,
                detail = "Connected to live Nhost backend$suffix.",
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = true,
            )
        }

        if (httpCode in 500..599) {
            return BackendHealthResult(
                status = BackendHealthStatus.DATABASE_NOT_CONFIGURED,
                title = BackendHealthStatus.DATABASE_NOT_CONFIGURED.displayLabel,
                detail = rawError.ifBlank { "Backend health check failed (HTTP $httpCode). Verify database and server configuration." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = schemaReady,
            )
        }

        return BackendHealthResult(
            status = BackendHealthStatus.NETWORK_ERROR,
            title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
            detail = rawError.ifBlank { "Unexpected response from backend server (HTTP $httpCode)." },
            providerName = provider,
            miniMothConfigured = miniMothFlag,
            schemaReady = schemaReady,
        )
    }
}

object BackendConfig {
    private val SAFE_NHOST_TOKEN = Regex("^[a-z0-9][a-z0-9-]{0,62}$", RegexOption.IGNORE_CASE)

    fun isLegacyOrPlaceholderUrl(value: String): Boolean {
        val cleaned = value.trim()
        return cleaned.isBlank() ||
            cleaned.contains("YOUR_BACKEND_", ignoreCase = true) ||
            cleaned.contains("YOUR_API_", ignoreCase = true) ||
            cleaned.contains("YOUR_PROJECT_", ignoreCase = true) ||
            cleaned.contains("YOUR_NHOST_", ignoreCase = true) ||
            cleaned.contains("YOUR_SUBDOMAIN", ignoreCase = true) ||
            cleaned.contains("YOUR_REGION", ignoreCase = true) ||
            cleaned.contains("example.com", ignoreCase = true) ||
            cleaned.contains("supabase.co", ignoreCase = true) ||
            cleaned.contains("onrender.com", ignoreCase = true) ||
            cleaned.contains("appwrite.io", ignoreCase = true)
    }

    fun isPlaceholder(value: String): Boolean = isLegacyOrPlaceholderUrl(value)

    private fun cleanNhostToken(raw: String): String {
        val cleaned = raw.trim().lowercase()
        if (isLegacyOrPlaceholderUrl(cleaned) || !SAFE_NHOST_TOKEN.matches(cleaned)) return ""
        return cleaned
    }

    /**
     * Resolves the active Nhost Functions API base URL (`https://{sub}.functions.{reg}.nhost.run/v1/api/`
     * when subdomain + region are set, or normalized explicit HTTPS `API_BASE_URL`).
     * Rejects insecure HTTP and obsolete Supabase/Render/Appwrite URLs.
     */
    fun resolveApiBaseUrl(
        rawExplicit: String = BuildConfig.API_BASE_URL,
        rawSubdomain: String = BuildConfig.NHOST_SUBDOMAIN,
        rawRegion: String = BuildConfig.NHOST_REGION,
    ): String {
        val explicitNorm = normalizeApiBaseUrl(rawExplicit)
        if (explicitNorm.isNotBlank()) return explicitNorm
        val sub = cleanNhostToken(rawSubdomain)
        val reg = cleanNhostToken(rawRegion)
        if (sub.isNotBlank() && reg.isNotBlank()) {
            return "https://$sub.functions.$reg.nhost.run/v1/api/"
        }
        return ""
    }

    fun normalizeApiBaseUrl(rawExplicit: String): String {
        val explicit = rawExplicit.trim().trimEnd('/')
        if (!explicit.startsWith("https://", ignoreCase = true) || isLegacyOrPlaceholderUrl(explicit)) {
            return ""
        }
        return when {
            explicit.endsWith("/v1/api", ignoreCase = true) -> "$explicit/"
            explicit.endsWith("/api", ignoreCase = true) -> "$explicit/"
            explicit.contains(".functions.", ignoreCase = true) && explicit.endsWith(".nhost.run/v1", ignoreCase = true) -> "$explicit/api/"
            explicit.contains(".functions.", ignoreCase = true) && explicit.endsWith(".nhost.run", ignoreCase = true) -> "$explicit/v1/api/"
            else -> "$explicit/api/"
        }
    }

    fun normalizeRootUrl(rawExplicit: String): String =
        normalizeApiBaseUrl(rawExplicit).removeSuffix("/api/").trimEnd('/')

    fun healthUrl(
        rawExplicit: String = BuildConfig.API_BASE_URL,
        rawSubdomain: String = BuildConfig.NHOST_SUBDOMAIN,
        rawRegion: String = BuildConfig.NHOST_REGION,
    ): String {
        val base = resolveApiBaseUrl(rawExplicit, rawSubdomain, rawRegion)
        if (base.isBlank()) return ""
        return "${base.trimEnd('/')}/health"
    }

    fun missingSettings(
        rawApiBaseUrl: String = BuildConfig.API_BASE_URL,
        rawSubdomain: String = BuildConfig.NHOST_SUBDOMAIN,
        rawRegion: String = BuildConfig.NHOST_REGION,
    ): List<String> {
        if (resolveApiBaseUrl(rawApiBaseUrl, rawSubdomain, rawRegion).isNotBlank()) {
            return emptyList()
        }
        val cleanedUrl = rawApiBaseUrl.trim()
        if (cleanedUrl.contains("supabase.co", ignoreCase = true) ||
            cleanedUrl.contains("onrender.com", ignoreCase = true) ||
            cleanedUrl.contains("appwrite.io", ignoreCase = true)
        ) {
            return listOf("API_BASE_URL (obsolete URL rejected — set NHOST_SUBDOMAIN + NHOST_REGION)")
        }
        return buildList {
            if (cleanNhostToken(rawSubdomain).isBlank()) add("NHOST_SUBDOMAIN")
            if (cleanNhostToken(rawRegion).isBlank()) add("NHOST_REGION")
            if (isEmpty()) add("API_BASE_URL")
        }
    }

    val nhostSubdomain: String
        get() = cleanNhostToken(BuildConfig.NHOST_SUBDOMAIN)

    val nhostRegion: String
        get() = cleanNhostToken(BuildConfig.NHOST_REGION)

    val apiBaseUrl: String
        get() = resolveApiBaseUrl()

    val rootUrl: String
        get() = apiBaseUrl.removeSuffix("/api/").trimEnd('/')

    val isConfigured: Boolean
        get() = apiBaseUrl.startsWith("https://", ignoreCase = true) &&
            !isLegacyOrPlaceholderUrl(apiBaseUrl)
}

class ApiClient(private val tokenProvider: () -> String?) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val authInterceptor = Interceptor { chain ->
        val token = tokenProvider()?.trim()
        val request = chain.request()
        val builder = request.newBuilder()
            .header("Accept", "application/json")
            .header("x-client-info", "skas-android/${BuildConfig.VERSION_NAME}")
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
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val healthClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    val service: AgroApiService by lazy {
        val safeBase = if (BackendConfig.apiBaseUrl.startsWith("https://", ignoreCase = true)) {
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

    /**
     * Performs a real live health check against the configured backend API server.
     * Never reports CONNECTED based solely on environment variable presence.
     */
    suspend fun probeBackendHealth(): BackendHealthResult = withContext(Dispatchers.IO) {
        val missing = BackendConfig.missingSettings()
        if (missing.isNotEmpty()) {
            return@withContext BackendHealthClassifier.missingConfigResult(missing)
        }

        val healthEndpoint = BackendConfig.healthUrl()
        return@withContext try {
            val req = Request.Builder()
                .url(healthEndpoint)
                .header("Accept", "application/json")
                .get()
                .build()
            healthClient.newCall(req).execute().use { resp ->
                BackendHealthClassifier.classifyHealthResponse(
                    httpCode = resp.code,
                    body = resp.body?.string(),
                )
            }
        } catch (_: SocketTimeoutException) {
            BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = "Timed out reaching the Nhost backend API. Free projects may be waking from auto-pause — retry shortly.",
            )
        } catch (_: IOException) {
            BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = "Unable to connect to the Nhost Functions backend. Verify NHOST_SUBDOMAIN, NHOST_REGION, and deployment.",
            )
        }
    }
}
