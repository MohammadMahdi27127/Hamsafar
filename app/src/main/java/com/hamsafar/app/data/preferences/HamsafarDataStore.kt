package com.hamsafar.app.data.preferences

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

/**
 * One DataStore instance per application process.
 * Theme values are non-sensitive; authentication metadata is encrypted before it is written.
 */
val Context.hamsafarDataStore by preferencesDataStore(name = "hamsafar_preferences")
