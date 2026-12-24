package com.example

import com.example.data.network.BackendConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendConfigTest {
    @Test
    fun resolvesNhostFunctionsUrlFromSubdomainAndRegion() {
        assertEquals(
            "https://skasprod.functions.ap-south-1.nhost.run/v1/api/",
            BackendConfig.resolveApiBaseUrl(rawExplicit = "", rawSubdomain = "skasprod", rawRegion = "ap-south-1"),
        )
        assertEquals(
            "https://skasprod.functions.ap-south-1.nhost.run/v1/api/health",
            BackendConfig.healthUrl(rawExplicit = "", rawSubdomain = "skasprod", rawRegion = "ap-south-1"),
        )
        assertEquals(
            "https://skasprod.functions.ap-south-1.nhost.run/v1/api/",
            BackendConfig.normalizeApiBaseUrl("https://skasprod.functions.ap-south-1.nhost.run/v1"),
        )
        assertEquals(
            "https://skasprod.functions.ap-south-1.nhost.run/v1/api/",
            BackendConfig.normalizeApiBaseUrl("https://skasprod.functions.ap-south-1.nhost.run/v1/api/"),
        )
    }

    @Test
    fun rejectsInsecureLegacyAndPlaceholderUrls() {
        assertTrue(BackendConfig.isLegacyOrPlaceholderUrl("https://agro.onrender.com"))
        assertTrue(BackendConfig.isLegacyOrPlaceholderUrl("https://demo.supabase.co/rest/v1"))
        assertTrue(BackendConfig.isLegacyOrPlaceholderUrl("https://cloud.appwrite.io/v1"))
        assertTrue(BackendConfig.isLegacyOrPlaceholderUrl("https://YOUR_NHOST_SUBDOMAIN.functions.YOUR_NHOST_REGION.nhost.run/v1/api/"))
        assertEquals("", BackendConfig.normalizeApiBaseUrl("http://skasprod.functions.ap-south-1.nhost.run/v1/api/"))
        assertEquals("", BackendConfig.normalizeApiBaseUrl("https://agro.onrender.com"))
        assertEquals("", BackendConfig.normalizeApiBaseUrl("https://demo.supabase.co/rest/v1"))
        assertEquals("", BackendConfig.normalizeApiBaseUrl("https://cloud.appwrite.io/v1"))
        assertFalse(BackendConfig.isLegacyOrPlaceholderUrl("https://skasprod.functions.ap-south-1.nhost.run/v1/api/"))
    }

    @Test
    fun missingSettingsIdentifiesExactObsoleteAndBlankValues() {
        val obsolete = BackendConfig.missingSettings("https://demo.supabase.co/rest/v1", "", "")
        assertEquals(1, obsolete.size)
        assertTrue(obsolete.first().contains("obsolete", ignoreCase = true))

        val blank = BackendConfig.missingSettings("", "", "")
        assertEquals(listOf("NHOST_SUBDOMAIN", "NHOST_REGION"), blank)

        val validFromSub = BackendConfig.missingSettings("", "skasprod", "ap-south-1")
        assertTrue(validFromSub.isEmpty())

        val validExplicit = BackendConfig.missingSettings("https://skasprod.functions.ap-south-1.nhost.run/v1/api/", "", "")
        assertTrue(validExplicit.isEmpty())
    }
}
