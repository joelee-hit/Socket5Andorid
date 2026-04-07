package com.gyj99.socket5android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.VpnStatus
import com.gyj99.socket5android.utils.Logger

/**
 * Singleton manager that controls the VPN service lifecycle
 * and exposes VPN status as LiveData.
 */
object VpnManager {

    private val _status = MutableLiveData(VpnStatus.DISCONNECTED)
    val status: LiveData<VpnStatus> = _status

    private var receiver: BroadcastReceiver? = null

    fun registerReceiver(context: Context) {
        if (receiver != null) return
        val filter = IntentFilter(ProxyVpnService.BROADCAST_STATUS)
        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val statusName = intent?.getStringExtra(ProxyVpnService.EXTRA_STATUS) ?: return
                try {
                    _status.postValue(VpnStatus.valueOf(statusName))
                } catch (e: IllegalArgumentException) {
                    Logger.w("VpnManager: unknown status: $statusName")
                }
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        Logger.d("VpnManager: receiver registered")
    }

    fun unregisterReceiver(context: Context) {
        receiver?.let {
            try { context.unregisterReceiver(it) } catch (e: Exception) { /* ignore */ }
            receiver = null
        }
    }

    /**
     * Returns a VPN prepare intent, or null if already prepared.
     * The caller should use startActivityForResult with the returned intent.
     */
    fun prepareVpn(context: Context): Intent? = VpnService.prepare(context)

    /**
     * Start the VPN with the given proxy configuration.
     */
    fun startVpn(context: Context, config: ProxyConfig) {
        val intent = Intent(context, ProxyVpnService::class.java).apply {
            action = ProxyVpnService.ACTION_START
            putExtra(ProxyVpnService.EXTRA_PROFILE_ID, config.id)
        }
        ContextCompat.startForegroundService(context, intent)
        Logger.i("VpnManager: start VPN with ${config.name}")
    }

    /**
     * Stop the running VPN.
     */
    fun stopVpn(context: Context) {
        val intent = Intent(context, ProxyVpnService::class.java).apply {
            action = ProxyVpnService.ACTION_STOP
        }
        context.startService(intent)
        Logger.i("VpnManager: stop VPN")
    }

    fun isConnected(): Boolean = _status.value == VpnStatus.CONNECTED

    fun isBusy(): Boolean = _status.value == VpnStatus.CONNECTING ||
                            _status.value == VpnStatus.DISCONNECTING
}
