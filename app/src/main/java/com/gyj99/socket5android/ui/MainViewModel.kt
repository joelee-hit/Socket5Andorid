package com.gyj99.socket5android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.VpnStatus
import com.gyj99.socket5android.service.VpnManager
import com.gyj99.socket5android.utils.PreferenceManager

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = PreferenceManager.getInstance(application)

    val vpnStatus: LiveData<VpnStatus> = VpnManager.status

    private val _profiles = MutableLiveData<List<ProxyConfig>>()
    val profiles: LiveData<List<ProxyConfig>> = _profiles

    private val _activeProfile = MutableLiveData<ProxyConfig?>()
    val activeProfile: LiveData<ProxyConfig?> = _activeProfile

    init {
        loadProfiles()
    }

    fun loadProfiles() {
        _profiles.value = prefs.getProfiles()
        _activeProfile.value = prefs.getActiveProfile()
    }

    fun saveProfile(config: ProxyConfig) {
        prefs.saveProfile(config)
        loadProfiles()
    }

    fun deleteProfile(id: String) {
        prefs.deleteProfile(id)
        loadProfiles()
    }

    fun setActiveProfile(config: ProxyConfig) {
        prefs.setActiveProfileId(config.id)
        _activeProfile.value = config
    }

    fun getActiveProfile(): ProxyConfig? = prefs.getActiveProfile()

    fun getDns(): String = prefs.getVpnDns()

    fun setDns(dns: String) = prefs.setVpnDns(dns)

    fun isBypassLan(): Boolean = prefs.isBypassLan()

    fun setBypassLan(v: Boolean) = prefs.setBypassLan(v)
}
