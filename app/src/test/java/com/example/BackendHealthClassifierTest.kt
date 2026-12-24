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
    fun reportsEndpointNotReachableOn404() {
        val result = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 404,
            body = """{"message":"Not found"}""",
        )
        assertEquals(BackendHealthStatus.FUNCTION_NOT_DEPLOYED, result.status)
        assertFalse(result.isConnected)
    }

    @Test
    fun reportsAuthenticationFailedOnUnauthorizedOrMissingCredentials() {
        val missingCreds = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":false,"database_error_code":"NHOST_AUTH_FAILED","database_error":"invalid x-hasura-admin-secret"}""",
        )
        assertEquals(BackendHealthStatus.AUTHENTICATION_FAILED, missingCreds.status)

        val unauth = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 401,
            body = """{"message":"Unauthorized"}""",
        )
        assertEquals(BackendHealthStatus.AUTHENTICATION_FAILED, unauth.status)
    }

    @Test
    fun reportsDatabaseNotConfiguredWhenAdapterMissingOrSchemaIncomplete() {
        val unconfigured = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"ok":false,"database_configured":false,"database_reachable":false,"schema_ready":false,"database_error_code":"DATABASE_NOT_CONFIGURED","database_error":"Missing Nhost env vars."}""",
        )
        assertEquals(BackendHealthStatus.DATABASE_NOT_CONFIGURED, unconfigured.status)
        assertFalse(unconfigured.isConnected)

        val missingTables = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":true,"database_reachable":true,"schema_ready":false,"missing_tables":["farmers","bills"]}""",
        )
        assertEquals(BackendHealthStatus.DATABASE_NOT_CONFIGURED, missingTables.status)
        assertTrue(missingTables.detail.contains("farmers"))
        assertTrue(missingTables.detail.contains("bills"))
    }

    @Test
    fun reportsNetworkErrorOnDatabaseTimeout() {
        val result = BackendHealthClassifier.classifyHealthResponse(
            httpCode = 503,
            body = """{"database_configured":true,"database_error_code":"DATABASE_TIMEOUT","database_error":"Timed out"}""",
        )
        assertEquals(BackendHealthStatus.NETWORK_ERROR, result.status)
    }

    @Test
    fun reportsConfigurationMissingWithExactSettingName() {
        val result = BackendHealthClassifier.missingConfigResult(listOf("NHOST_SUBDOMAIN", "NHOST_REGION"))
        assertEquals(BackendHealthStatus.CONFIGURATION_MISSING, result.status)
        assertTrue(result.detail.contains("NHOST_SUBDOMAIN"))
        assertTrue(result.detail.contains("NHOST_REGION"))
        assertFalse(result.isConnected)
    }
}
