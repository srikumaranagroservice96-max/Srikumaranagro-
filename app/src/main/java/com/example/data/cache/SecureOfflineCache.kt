package com.example.data.cache

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.Farmer
import com.example.data.model.FarmerOfflineSnapshot
import com.example.data.model.OfflineBillDraft
import com.example.data.model.OfflineCatalogItem
import com.example.data.model.StaffUser
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Security-hardened local cache & session vault for Phase 11.
 * - Encrypts session token & private farmer offline snapshot with Android Keystore AES-256-GCM.
 * - NEVER stores OTPs, passwords, payment secrets, or server API keys.
 * - Strictly wipes all cached account data on logout or account switch.
 */
class SecureOfflineCache(context: Context) {
    private val prefs = context.getSharedPreferences("skas_secure_offline", Context.MODE_PRIVATE)
    private val moshi = Moshi.Builder().build()

    private val farmerSnapAdapter = moshi.adapter(FarmerOfflineSnapshot::class.java)
    private val draftListType = Types.newParameterizedType(List::class.java, OfflineBillDraft::class.java)
    private val draftListAdapter = moshi.adapter<List<OfflineBillDraft>>(draftListType)
    private val catalogListType = Types.newParameterizedType(List::class.java, OfflineCatalogItem::class.java)
    private val catalogListAdapter = moshi.adapter<List<OfflineCatalogItem>>(catalogListType)
    private val farmerAdapter = moshi.adapter(Farmer::class.java)
    private val staffAdapter = moshi.adapter(StaffUser::class.java)

    private fun getOrCreateKey(): SecretKey {
        val alias = "skas_offline_aes_key"
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        "${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(ct, Base64.NO_WRAP)}"
    }.getOrNull()

    private fun decrypt(encoded: String?): String? = runCatching {
        if (encoded.isNullOrBlank()) return null
        val parts = encoded.split(":")
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    // ─── Encrypted Session Persistence ───────────────────────────────────────
    fun saveFarmerSession(token: String, farmer: Farmer, refreshHandle: String? = null) {
        val currentId = prefs.getString("session_account_id", null)
        if (currentId != null && currentId != farmer.id) {
            clearSensitiveData()
        }
        val editor = prefs.edit()
            .putString("session_role", "farmer")
            .putString("session_account_id", farmer.id)
            .putString("session_token_enc", encrypt(token))
            .putString("session_farmer_enc", encrypt(farmerAdapter.toJson(farmer)))
        if (!refreshHandle.isNullOrBlank()) {
            editor.putString("session_refresh_handle_enc", encrypt(refreshHandle))
        }
        editor.apply()
    }

    fun updateFarmerTokens(token: String, refreshHandle: String? = null) {
        val editor = prefs.edit().putString("session_token_enc", encrypt(token))
        if (!refreshHandle.isNullOrBlank()) {
            editor.putString("session_refresh_handle_enc", encrypt(refreshHandle))
        }
        editor.apply()
    }

    fun saveStaffSession(token: String, staff: StaffUser, roleApi: String) {
        val currentId = prefs.getString("session_account_id", null)
        if (currentId != null && currentId != staff.id) {
            clearSensitiveData()
        }
        prefs.edit()
            .putString("session_role", roleApi)
            .putString("session_account_id", staff.id)
            .putString("session_token_enc", encrypt(token))
            .putString("session_staff_enc", encrypt(staffAdapter.toJson(staff)))
            .remove("session_refresh_handle_enc")
            .apply()
    }

    data class RestoredSession(
        val roleApi: String,
        val token: String,
        val refreshHandle: String? = null,
        val farmer: Farmer? = null,
        val staff: StaffUser? = null,
    )

    fun restoreSession(): RestoredSession? {
        val role = prefs.getString("session_role", null) ?: return null
        val token = decrypt(prefs.getString("session_token_enc", null)) ?: return null
        if (token.isBlank()) return null
        return if (role == "farmer") {
            val f = decrypt(prefs.getString("session_farmer_enc", null))?.let {
                runCatching { farmerAdapter.fromJson(it) }.getOrNull()
            } ?: return null
            val rh = decrypt(prefs.getString("session_refresh_handle_enc", null))?.takeIf { it.isNotBlank() }
            RestoredSession("farmer", token, refreshHandle = rh, farmer = f)
        } else {
            val st = decrypt(prefs.getString("session_staff_enc", null))?.let {
                runCatching { staffAdapter.fromJson(it) }.getOrNull()
            } ?: return null
            RestoredSession(role, token, staff = st)
        }
    }

    // ─── Encrypted Farmer Offline Snapshot ───────────────────────────────────
    fun saveFarmerSnapshot(snapshot: FarmerOfflineSnapshot) {
        val json = farmerSnapAdapter.toJson(snapshot)
        encrypt(json)?.let { enc ->
            prefs.edit()
                .putString("farmer_snapshot_enc", enc)
                .putString("farmer_last_sync", snapshot.lastSyncedAt)
                .apply()
        }
    }

    fun loadFarmerSnapshot(expectedAccountId: String? = null): FarmerOfflineSnapshot? {
        val json = decrypt(prefs.getString("farmer_snapshot_enc", null)) ?: return null
        val snap = runCatching { farmerSnapAdapter.fromJson(json) }.getOrNull() ?: return null
        if (expectedAccountId != null && snap.accountId.isNotBlank() && snap.accountId != expectedAccountId) {
            return null
        }
        return snap
    }

    // ─── Staff Offline Catalog & Pending Draft Queue ─────────────────────────
    fun saveOfflineCatalog(items: List<OfflineCatalogItem>, snapshotAt: String) {
        encrypt(catalogListAdapter.toJson(items))?.let { enc ->
            prefs.edit()
                .putString("offline_catalog_enc", enc)
                .putString("offline_catalog_at", snapshotAt)
                .apply()
        }
    }

    fun loadOfflineCatalog(): Pair<List<OfflineCatalogItem>, String> {
        val json = decrypt(prefs.getString("offline_catalog_enc", null)) ?: return emptyList<OfflineCatalogItem>() to ""
        val items = runCatching { catalogListAdapter.fromJson(json) }.getOrNull().orEmpty()
        return items to prefs.getString("offline_catalog_at", "").orEmpty()
    }

    fun saveOfflineDrafts(drafts: List<OfflineBillDraft>) {
        encrypt(draftListAdapter.toJson(drafts))?.let { enc ->
            prefs.edit().putString("offline_drafts_enc", enc).apply()
        }
    }

    fun loadOfflineDrafts(): List<OfflineBillDraft> {
        val json = decrypt(prefs.getString("offline_drafts_enc", null)) ?: return emptyList()
        return runCatching { draftListAdapter.fromJson(json) }.getOrNull().orEmpty()
    }

    /** Completely clears all cached account data, offline snapshots, and tokens on logout. */
    fun clearSensitiveData() {
        prefs.edit().clear().apply()
    }
}
