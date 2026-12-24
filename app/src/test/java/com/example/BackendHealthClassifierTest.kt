package com.example

import com.example.data.network.BackendHealthClassifier
import com.example.data.network.BackendHealthStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendHealthClassifierTest {
    @Test
    fun reportsConnectedOnlyWhenDatabaseReachableAndSchemaReady() {
        val result = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 200,
            body = """{"ok":true,"database_configured":true,"database_reachable":true,"schema_ready":true,"provider":"nhost-postgres"}""",
        )
        assertEquals(BackendHealthStatus.CONNECTED, result.status)
        assertTrue(result.isConnected)
        assertTrue(result.detail.contains("nhost-postgres"))
    }

    @Test
    fun reportsBackendServiceErrorOnUndeployedNhostFunctionsItemNotFound() {
        val result = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 500,
            body = "item not found",
            hasuraHealthy = true,
            authHealthy = true,
            storageHealthy = true,
            nhostSubdomain = "ugdxtpvtisosimjsbowt",
            nhostRegion = "ap-south-1",
        )
        assertEquals(BackendHealthStatus.FUNCTION_NOT_DEPLOYED, result.status)
        assertEquals("BACKEND SERVICE ERROR", result.title)
        assertTrue(result.detail.contains("Hasura is online"))
        assertTrue(result.detail.contains("Auth: OK"))
        assertTrue(result.detail.contains("Storage: OK"))
        assertTrue(result.detail.contains("nhost/functions/"))
        assertFalse(result.detail.contains("Dashboard Secrets"))
        assertFalse(result.isConnected)
    }

    @Test
    fun reportsBackendServiceErrorOn404AndGraphqlMissing() {
        val r404 = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 404,
            body = """{"message":"Not found"}""",
        )
        assertEquals(BackendHealthStatus.FUNCTION_NOT_DEPLOYED, r404.status)
        assertFalse(r404.isConnected)

        val rGql = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"ok":false,"database_configured":false,"database_error_code":"GRAPHQL_ENDPOINT_MISSING","database_error":"Missing GraphQL URL"}""",
        )
        assertEquals(BackendHealthStatus.FUNCTION_NOT_DEPLOYED, rGql.status)
    }

    @Test
    fun reportsAuthenticationErrorOnUnauthorizedOrInvalidAdminSecret() {
        val missingCreds = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":false,"database_error_code":"NHOST_AUTH_FAILED","database_error":"invalid x-hasura-admin-secret"}""",
        )
        assertEquals(BackendHealthStatus.AUTHENTICATION_FAILED, missingCreds.status)
        assertEquals("AUTHENTICATION ERROR", missingCreds.title)

        val unauth = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 401,
            body = """{"message":"Unauthorized"}""",
        )
        assertEquals(BackendHealthStatus.AUTHENTICATION_FAILED, unauth.status)
    }

    @Test
    fun reportsConfigurationErrorWhenTablesOrSchemaMissing() {
        val missingTables = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":true,"database_reachable":true,"schema_ready":false,"error_code":"SCHEMA_INCOMPLETE","missing_tables":["farmers","bills"]}""",
        )
        assertEquals(BackendHealthStatus.DATABASE_NOT_CONFIGURED, missingTables.status)
        assertEquals("CONFIGURATION ERROR", missingTables.title)
        assertTrue(missingTables.detail.contains("farmers"))
        assertTrue(missingTables.detail.contains("bills"))
        assertTrue(missingTables.detail.contains("nhost/migrations/"))
    }

    @Test
    fun reportsConnectionErrorOnDatabaseTimeoutOrRequestFailure() {
        val timeout = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":true,"database_error_code":"DATABASE_TIMEOUT","database_error":"Timed out"}""",
        )
        assertEquals(BackendHealthStatus.NETWORK_ERROR, timeout.status)
        assertEquals("CONNECTION ERROR", timeout.title)

        val reqFail = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":true,"database_error_code":"DATABASE_REQUEST_FAILED","database_error":"ECONNREFUSED"}""",
        )
        assertEquals(BackendHealthStatus.NETWORK_ERROR, reqFail.status)
    }

    @Test
    fun reportsConfigurationErrorWithExactMissingSettingNames() {
        val result = BackendHealthClassifier.missingConfigResult(listOf("NHOST_SUBDOMAIN", "NHOST_REGION"))
        assertEquals(BackendHealthStatus.CONFIGURATION_MISSING, result.status)
        assertEquals("CONFIGURATION ERROR", result.title)
        assertTrue(result.detail.contains("NHOST_SUBDOMAIN"))
        assertTrue(result.detail.contains("NHOST_REGION"))
        assertFalse(result.isConnected)
    }
}
