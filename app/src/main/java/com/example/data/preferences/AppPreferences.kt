package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.skasDataStore by preferencesDataStore(name = "skas_prefs")

class AppPreferences(private val context: Context) {
    private val keyLanguage = stringPreferencesKey("app_language")

    val language: Flow<AppLanguage> = context.skasDataStore.data.map { prefs ->
        val code = prefs[keyLanguage] ?: AppLanguage.ENGLISH.code
        if (code == AppLanguage.TAMIL.code) AppLanguage.TAMIL else AppLanguage.ENGLISH
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.skasDataStore.edit { prefs ->
            prefs[keyLanguage] = language.code
        }
    }
}
