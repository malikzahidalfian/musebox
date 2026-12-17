package com.musebox.mobile

import android.content.Context
import android.net.Uri
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class MuseProfile(
    val id: String,
    val name: String,
    val museAccount: String,
    val profileKey: String,
    val createdAtMs: Long
)

data class AppSettings(
    val museUrl: String = "https://muse.ai/",
    val domainGuardEnabled: Boolean = true
)

class ProfileRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getProfiles(): MutableList<MuseProfile> {
        val raw = prefs.getString(KEY_PROFILES, "[]") ?: "[]"
        val result = mutableListOf<MuseProfile>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    MuseProfile(
                        id = obj.optString("id"),
                        name = obj.optString("name"),
                        museAccount = obj.optString("museAccount", ""),
                        profileKey = obj.optString("profileKey"),
                        createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis())
                    )
                )
            }
        } catch (_: Exception) {
            // Kembalikan list kosong jika parsing gagal
        }
        return result
    }

    private fun saveProfiles(list: List<MuseProfile>) {
        val arr = JSONArray()
        for (p in list) {
            val obj = JSONObject()
            obj.put("id", p.id)
            obj.put("name", p.name)
            obj.put("museAccount", p.museAccount)
            obj.put("profileKey", p.profileKey)
            obj.put("createdAtMs", p.createdAtMs)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_PROFILES, arr.toString()).apply()
    }

    fun addProfile(name: String, museAccount: String): MuseProfile {
        val list = getProfiles()
        val shortId = UUID.randomUUID().toString().replace("-", "").take(8)
        val profile = MuseProfile(
            id = "muse-$shortId",
            name = name.trim(),
            museAccount = museAccount.trim(),
            profileKey = "musebox_$shortId",
            createdAtMs = System.currentTimeMillis()
        )
        list.add(profile)
        saveProfiles(list)
        return profile
    }

    fun addBulkProfiles(prefix: String, startNumber: Int, count: Int): Int {
        val list = getProfiles()
        val safeCount = count.coerceIn(1, 100)
        val safeStart = startNumber.coerceAtLeast(1)
        val safePrefix = prefix.trim().ifEmpty { "Muse" }
        val now = System.currentTimeMillis()

        for (i in 0 until safeCount) {
            val num = (safeStart + i).toString().padStart(2, '0')
            val shortId = UUID.randomUUID().toString().replace("-", "").take(8)
            list.add(
                MuseProfile(
                    id = "muse-$shortId",
                    name = "$safePrefix $num",
                    museAccount = "",
                    profileKey = "musebox_$shortId",
                    createdAtMs = now + i
                )
            )
        }
        saveProfiles(list)
        return safeCount
    }

    fun updateProfile(id: String, name: String, museAccount: String) {
        val list = getProfiles()
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val old = list[idx]
            list[idx] = old.copy(
                name = name.trim(),
                museAccount = museAccount.trim()
            )
            saveProfiles(list)
        }
    }

    fun deleteProfile(profile: MuseProfile) {
        val list = getProfiles()
        list.removeAll { it.id == profile.id }
        saveProfiles(list)

        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().deleteProfile(profile.profileKey)
            } catch (_: Exception) {
                // Abaikan jika profil belum pernah dibuka
            }
        }
    }

    fun getSettings(): AppSettings {
        val url = prefs.getString(KEY_MUSE_URL, "https://muse.ai/") ?: "https://muse.ai/"
        val guard = prefs.getBoolean(KEY_DOMAIN_GUARD, true)
        return AppSettings(museUrl = url, domainGuardEnabled = guard)
    }

    fun saveSettings(museUrl: String, domainGuardEnabled: Boolean): AppSettings {
        val cleaned = normalizeUrl(museUrl)
        prefs.edit()
            .putString(KEY_MUSE_URL, cleaned)
            .putBoolean(KEY_DOMAIN_GUARD, domainGuardEnabled)
            .apply()
        return AppSettings(cleaned, domainGuardEnabled)
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim().ifEmpty { "https://muse.ai/" }
        val uri = Uri.parse(trimmed)
        return if (uri.scheme == "http" || uri.scheme == "https") {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    companion object {
        private const val PREFS_NAME = "musebox_prefs"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_MUSE_URL = "muse_url"
        private const val KEY_DOMAIN_GUARD = "domain_guard"
    }
}
