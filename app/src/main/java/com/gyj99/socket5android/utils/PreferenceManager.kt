package com.gyj99.socket5android.utils

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.gyj99.socket5android.model.ProxyConfig

class PreferenceManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        private const val PREFS_NAME = "proxy_prefs"
        private const val KEY_PROFILES = "proxy_profiles"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val KEY_VPN_DNS = "vpn_dns"
        private const val KEY_BYPASS_LAN = "bypass_lan"

        @Volatile
        private var instance: PreferenceManager? = null

        fun getInstance(context: Context): PreferenceManager =
            instance ?: synchronized(this) {
                instance ?: PreferenceManager(context.applicationContext).also { instance = it }
            }
    }

    fun saveProfiles(profiles: List<ProxyConfig>) {
        prefs.edit().putString(KEY_PROFILES, gson.toJson(profiles)).apply()
    }

    fun getProfiles(): MutableList<ProxyConfig> {
        val json = prefs.getString(KEY_PROFILES, null) ?: return mutableListOf()
        val type = object : TypeToken<List<ProxyConfig>>() {}.type
        return try {
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun saveProfile(config: ProxyConfig) {
        val profiles = getProfiles()
        val index = profiles.indexOfFirst { it.id == config.id }
        if (index >= 0) profiles[index] = config else profiles.add(config)
        saveProfiles(profiles)
    }

    fun deleteProfile(id: String) {
        val profiles = getProfiles().filter { it.id != id }
        saveProfiles(profiles)
        if (getActiveProfileId() == id) setActiveProfileId(null)
    }

    fun getActiveProfileId(): String? = prefs.getString(KEY_ACTIVE_PROFILE_ID, null)

    fun setActiveProfileId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, id).apply()
    }

    fun getActiveProfile(): ProxyConfig? {
        val id = getActiveProfileId() ?: return null
        return getProfiles().find { it.id == id }
    }

    fun getVpnDns(): String = prefs.getString(KEY_VPN_DNS, "8.8.8.8") ?: "8.8.8.8"

    fun setVpnDns(dns: String) {
        prefs.edit().putString(KEY_VPN_DNS, dns).apply()
    }

    fun isBypassLan(): Boolean = prefs.getBoolean(KEY_BYPASS_LAN, true)

    fun setBypassLan(bypass: Boolean) {
        prefs.edit().putBoolean(KEY_BYPASS_LAN, bypass).apply()
    }
}
