package com.gyj99.socket5android.utils

import android.content.Context
import android.content.SharedPreferences
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.ProxyType
import org.json.JSONArray
import org.json.JSONObject

class PreferenceManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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
        val jsonArray = JSONArray()
        for (p in profiles) {
            val obj = JSONObject()
            obj.put("id", p.id)
            obj.put("name", p.name)
            obj.put("type", p.type.name)
            obj.put("host", p.host)
            obj.put("port", p.port)
            obj.put("username", p.username)
            obj.put("password", p.password)
            obj.put("udpEnabled", p.udpEnabled)
            obj.put("dnsRemote", p.dnsRemote)
            jsonArray.put(obj)
        }
        prefs.edit().putString(KEY_PROFILES, jsonArray.toString()).apply()
    }

    fun getProfiles(): MutableList<ProxyConfig> {
        val json = prefs.getString(KEY_PROFILES, null) ?: return mutableListOf()
        val list = mutableListOf<ProxyConfig>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val typeStr = obj.optString("type", ProxyType.SOCKS5.name)
                val type = try { ProxyType.valueOf(typeStr) } catch (e: Exception) { ProxyType.SOCKS5 }
                list.add(
                    ProxyConfig(
                        id = obj.optString("id", java.util.UUID.randomUUID().toString()),
                        name = obj.optString("name", ""),
                        type = type,
                        host = obj.optString("host", ""),
                        port = obj.optInt("port", 1080),
                        username = obj.optString("username", ""),
                        password = obj.optString("password", ""),
                        udpEnabled = obj.optBoolean("udpEnabled", true),
                        dnsRemote = obj.optBoolean("dnsRemote", true)
                    )
                )
            }
        } catch (e: Exception) {
            Logger.e("PreferenceManager: failed to parse profiles", e)
        }
        return list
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
