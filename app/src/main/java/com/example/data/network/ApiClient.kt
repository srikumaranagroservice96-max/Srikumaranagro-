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
    CONFIGURATION_MISSING("CONFIGURATION ERROR"),
    AUTHENTICATION_FAILED("AUTHENTICATION ERROR"),
    DATABASE_NOT_CONFIGURED("CONFIGURATION ERROR"),
    FUNCTION_NOT_DEPLOYED("BACKEND SERVICE ERROR"),
    NETWORK_ERROR("CONNECTION ERROR"),
}

data class BackendHealthResult(
    val status: BackendHealthStatus,
    val title: String,
    val detail: String,
    val missingSettings: List<String> = emptyList(),
    val providerName: String? = null,
    val miniMothConfigured: Boolean? = null,
    val schemaReady: Boolean? = null,
    val functionsHealthy: Boolean? = null,
    val authHealthy: Boolean? = null,
    val graphqlHealthy: Boolean? = null,
    val databaseHealthy: Boolean? = null,
    val miniMothAvailable: Boolean? = null,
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
        hasuraHealthy: Boolean? = null,
        authHealthy: Boolean? = null,
        storageHealthy: Boolean? = null,
        nhostSubdomain: String? = null,
        nhostRegion: String? = null,
    ): BackendHealthResult {
        val json = parseJsonMap(body)
        val rawBodyTrimmed = body?.trim().orEmpty()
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
        val servicesMap = json?.get("services") as? Map<*, *>
        val svcAuth = servicesMap?.get("auth") as? Map<*, *>
        val svcGraphql = servicesMap?.get("graphql") as? Map<*, *>
        val svcDatabase = servicesMap?.get("database") as? Map<*, *>
        val svcFunctions = servicesMap?.get("functions") as? Map<*, *>
        val svcOtp = servicesMap?.get("otp_provider") as? Map<*, *>
        val isFunctionMissing = httpCode == 404 ||
            (httpCode in 500..599 && json == null && rawBodyTrimmed.contains("item not found", ignoreCase = true))

        val authOk = (svcAuth?.get("ok") as? Boolean) ?: authHealthy
        val graphqlOk = (svcGraphql?.get("ok") as? Boolean) ?: hasuraHealthy
        val dbOk = (svcDatabase?.get("ok") as? Boolean)
            ?: if (json != null && json.containsKey("database_reachable")) dbReachable else null
        val fnOk = if (isFunctionMissing) {
            false
        } else {
            (svcFunctions?.get("ok") as? Boolean) ?: if (httpCode in 200..299 && json != null) true else null
        }
        val miniMothFlag = (json?.get("minimoth_configured") as? Boolean)
            ?: (svcOtp?.get("configured") as? Boolean)
            ?: miniMothConfigured
        val miniMothAvail = (json?.get("minimoth_available") as? Boolean)
            ?: (svcOtp?.get("available") as? Boolean)

        if (isFunctionMissing) {
            val targetLabel = if (!nhostSubdomain.isNullOrBlank() && !nhostRegion.isNullOrBlank()) {
                " on project $nhostSubdomain ($nhostRegion)"
            } else {
                ""
            }
            val serviceSummary = buildList {
                authHealthy?.let { add("Auth: ${if (it) "OK" else "DOWN"}") }
                storageHealthy?.let { add("Storage: ${if (it) "OK" else "DOWN"}") }
                hasuraHealthy?.let { add("GraphQL: ${if (it) "OK" else "DOWN"}") }
                add("DB: —")
                add("Functions: NOT DEPLOYED")
            }.joinToString(" · ")
            val detail = when (hasuraHealthy) {
                true -> {
                    val extras = if (serviceSummary.isNotBlank()) " [$serviceSummary]" else ""
                    "Nhost PostgreSQL/Hasura is online$targetLabel$extras, but the Nhost Functions API (/v1/api/health) is not deployed yet (HTTP $httpCode). Deploy nhost/functions/ to connect."
                }
                false -> {
                    val extras = if (serviceSummary.isNotBlank()) " [$serviceSummary]" else ""
                    "Nhost Functions API is not deployed or unreachable$targetLabel$extras (HTTP $httpCode), and Hasura GraphQL did not respond."
                }
                null -> "Nhost Functions API (/v1/api/health) was not found$targetLabel [$serviceSummary] (HTTP $httpCode). Deploy nhost/functions/ to connect."
            }
            return BackendHealthResult(
                status = BackendHealthStatus.FUNCTION_NOT_DEPLOYED,
                title = BackendHealthStatus.FUNCTION_NOT_DEPLOYED.displayLabel,
                detail = detail,
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
                functionsHealthy = false,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = dbOk,
                miniMothAvailable = miniMothAvail,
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
                detail = rawError.ifBlank { "Invalid backend credentials. Verify NHOST_ADMIN_SECRET and JWT signing configuration on Nhost." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
                functionsHealthy = fnOk,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = dbOk,
                miniMothAvailable = miniMothAvail,
            )
        }

        if (errorCode.equals("DATABASE_TIMEOUT", ignoreCase = true) ||
            errorCode.equals("DATABASE_NETWORK_ERROR", ignoreCase = true) ||
            errorCode.equals("DATABASE_REQUEST_FAILED", ignoreCase = true)
        ) {
            return BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = rawError.ifBlank { "Could not reach the Nhost PostgreSQL database through Hasura GraphQL." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                functionsHealthy = fnOk,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = false,
                miniMothAvailable = miniMothAvail,
            )
        }

        if (httpCode in 500..599 && json == null) {
            return BackendHealthResult(
                status = BackendHealthStatus.FUNCTION_NOT_DEPLOYED,
                title = BackendHealthStatus.FUNCTION_NOT_DEPLOYED.displayLabel,
                detail = rawBodyTrimmed.take(160).ifBlank { "Backend service returned HTTP $httpCode without a health payload." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
                functionsHealthy = false,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = dbOk,
                miniMothAvailable = miniMothAvail,
            )
        }

        if (errorCode.equals("GRAPHQL_ENDPOINT_MISSING", ignoreCase = true) ||
            errorCode.equals("HEALTH_INIT_ERROR", ignoreCase = true)
        ) {
            return BackendHealthResult(
                status = BackendHealthStatus.FUNCTION_NOT_DEPLOYED,
                title = BackendHealthStatus.FUNCTION_NOT_DEPLOYED.displayLabel,
                detail = rawError.ifBlank { "Nhost Hasura GraphQL service endpoint is unavailable in the Functions runtime." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
                functionsHealthy = fnOk,
                authHealthy = authOk,
                graphqlHealthy = if (errorCode.equals("GRAPHQL_ENDPOINT_MISSING", ignoreCase = true)) false else graphqlOk,
                databaseHealthy = dbOk,
                miniMothAvailable = miniMothAvail,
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
                    "Required database tables or Hasura tracking are missing: ${missingTables.take(5).joinToString(", ")}. Apply nhost/migrations/ and nhost/metadata/."
                rawError.isNotBlank() -> rawError
                else -> "Required database schema or Hasura permissions are incomplete. Apply nhost/migrations/ and nhost/metadata/."
            }
            return BackendHealthResult(
                status = BackendHealthStatus.DATABASE_NOT_CONFIGURED,
                title = BackendHealthStatus.DATABASE_NOT_CONFIGURED.displayLabel,
                detail = detailMsg,
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = false,
                functionsHealthy = fnOk,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = dbOk,
                miniMothAvailable = miniMothAvail,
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
                functionsHealthy = fnOk ?: true,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = dbOk ?: true,
                miniMothAvailable = miniMothAvail,
            )
        }

        if (httpCode in 500..599) {
            return BackendHealthResult(
                status = BackendHealthStatus.FUNCTION_NOT_DEPLOYED,
                title = BackendHealthStatus.FUNCTION_NOT_DEPLOYED.displayLabel,
                detail = rawError.ifBlank { "Nhost backend service error (HTTP $httpCode). Check Functions and Hasura logs." },
                providerName = provider,
                miniMothConfigured = miniMothFlag,
                schemaReady = schemaReady,
                functionsHealthy = false,
                authHealthy = authOk,
                graphqlHealthy = graphqlOk,
                databaseHealthy = dbOk,
                miniMothAvailable = miniMothAvail,
            )
        }

        return BackendHealthResult(
            status = BackendHealthStatus.NETWORK_ERROR,
            title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
            detail = rawError.ifBlank { "Unexpected response from backend server (HTTP $httpCode)." },
            providerName = provider,
            miniMothConfigured = miniMothFlag,
            schemaReady = schemaReady,
            functionsHealthy = fnOk,
            authHealthy = authOk,
            graphqlHealthy = graphqlOk,
            databaseHealthy = dbOk,
            miniMothAvailable = miniMothAvail,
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
        val sub = BackendConfig.nhostSubdomain
        val reg = BackendConfig.nhostRegion
        return@withContext try {
            val req = Request.Builder()
                .url(healthEndpoint)
                .cacheControl(okhttp3.CacheControl.FORCE_NETWORK)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            val (code, body) = healthClient.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string()
            }
            val isMinimalHealth = code in 200..299 &&
                body != null &&
                !body.contains("database_reachable", ignoreCase = true) &&
                sub.isNotBlank() && reg.isNotBlank()
            val needsServiceCheck = (code == 404 || (code in 500..599 && body?.contains("item not found", ignoreCase = true) == true)) &&
                sub.isNotBlank() && reg.isNotBlank()
            val hasuraHealthy = if (needsServiceCheck) probeUrlOk("https://$sub.hasura.$reg.nhost.run/healthz") else null
            val authHealthy = if (needsServiceCheck) probeUrlOk("https://$sub.auth.$reg.nhost.run/v1/healthz") else null
            val storageHealthy = if (needsServiceCheck) probeUrlOk("https://$sub.storage.$reg.nhost.run/healthz") else null
            // Follow up missing OR minimal /v1/api/health with /v1/health for full 6-service status
            if (needsServiceCheck || isMinimalHealth) {
                val (altCode, altBody) = fetchHealthRaw("https://$sub.functions.$reg.nhost.run/v1/health")
                val altMissing = altCode == 0 || altCode == 404 ||
                    (altCode in 500..599 && altBody?.contains("item not found", ignoreCase = true) == true)
                val altHasDetails = altBody != null &&
                    (altBody.contains("database_reachable", ignoreCase = true) || altBody.contains("\"services\"", ignoreCase = true))
                if (!altMissing && altBody != null && (needsServiceCheck || altHasDetails)) {
                    return@withContext BackendHealthClassifier.classifyHealthResponse(
                        httpCode = altCode,
                        body = altBody,
                        hasuraHealthy = hasuraHealthy,
                        authHealthy = authHealthy,
                        storageHealthy = storageHealthy,
                        nhostSubdomain = sub,
                        nhostRegion = reg,
                    )
                }
            }
            BackendHealthClassifier.classifyHealthResponse(
                httpCode = code,
                body = body,
                hasuraHealthy = hasuraHealthy,
                authHealthy = authHealthy,
                storageHealthy = storageHealthy,
                nhostSubdomain = sub,
                nhostRegion = reg,
            )
        } catch (_: SocketTimeoutException) {
            BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = "Timed out reaching the Nhost backend API. Free projects may be waking from auto-pause — tap Retry Check.",
            )
        } catch (_: IOException) {
            BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = "Unable to connect to the Nhost Functions backend. Check internet connection and NHOST_SUBDOMAIN / NHOST_REGION.",
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            BackendHealthResult(
                status = BackendHealthStatus.NETWORK_ERROR,
                title = BackendHealthStatus.NETWORK_ERROR.displayLabel,
                detail = "Unable to complete backend health check. Tap Retry Check to try again.",
            )
        }
    }

    private fun fetchHealthRaw(url: String): Pair<Int, String?> = try {
        val req = Request.Builder()
            .url(url)
            .cacheControl(okhttp3.CacheControl.FORCE_NETWORK)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        healthClient.newCall(req).execute().use { resp -> resp.code to resp.body?.string() }
    } catch (_: Exception) {
        0 to null
    }

    private fun probeUrlOk(url: String): Boolean = try {
        val req = Request.Builder()
            .url(url)
            .cacheControl(okhttp3.CacheControl.FORCE_NETWORK)
            .get()
            .build()
        healthClient.newCall(req).execute().use { resp -> resp.isSuccessful }
    } catch (_: Exception) {
        false
    }
}
