package com.personal.flacdriveplayer

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class StorageManager(context: Context) {
    private val prefs = context.getSharedPreferences("flac_drive_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun getSources(): List<DriveSource> {
        val json = prefs.getString("sources", null) ?: return emptyList()
        val type = object : TypeToken<List<DriveSource>>() {}.type
        return try {
            gson.fromJson(json, type)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveSources(sources: List<DriveSource>) {
        prefs.edit().putString("sources", gson.toJson(sources)).apply()
    }

    fun getActiveSourceId(): String? {
        return prefs.getString("active_source_id", null)
    }

    fun setActiveSourceId(id: String?) {
        prefs.edit().putString("active_source_id", id).apply()
    }
}
