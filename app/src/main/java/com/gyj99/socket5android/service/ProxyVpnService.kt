package com.gyj99.socket5android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.gyj99.socket5android.R
import com.gyj99.socket5android.model.ProxyConfig
import com.gyj99.socket5android.model.VpnStatus
import com.gyj99.socket5android.tunnel.TunForwarder
import com.gyj99.socket5android.ui.MainActivity
import com.gyj99.socket5android.utils.Logger
import com.gyj99.socket5android.utils.PreferenceManager
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Core VPN service that:
 * 1. Creates a TUN interface via VpnService.Builder
 * 2. Routes all device traffic through the TUN
 * 3. Starts TunForwarder to handle packet processing
 * 4. Shows a persistent notification while active
 */
class ProxyVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private var tunForwarder: TunForwarder? = null

    companion object {
        const val ACTION_START = "com.gyj99.socket5android.START_VPN"
        const val ACTION_STOP = "com.gyj99.socket5android.STOP_VPN"
        const val EXTRA_PROFILE_ID = "profile_id"
        const val NOTIFICATION_ID = 1
        const val CHANNEL_ID = "vpn_service"
        const val CHANNEL_NAME = "VPN Service"

        // Broadcast actions for status updates
        const val BROADCAST_STATUS = "com.gyj99.socket5android.VPN_STATUS"
        const val EXTRA_STATUS = "status"

        // TUN interface configuration
        private const val TUN_ADDRESS = "10.0.0.2"
        private const val TUN_ADDRESS_PREFIX = 32
        private const val TUN_ROUTE = "0.0.0.0"
        private const val TUN_ROUTE_PREFIX = 0
        private const val TUN_MTU = 1500
    }

    override fun onCreate() {
        super.onCreate()
        Logger.i("ProxyVpnService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
                val config = if (profileId != null) {
                    PreferenceManager.getInstance(this).getProfiles().find { it.id == profileId }
                } else {
                    PreferenceManager.getInstance(this).getActiveProfile()
                }

                if (config == null) {
                    Logger.w("ProxyVpnService: no proxy config found, stopping")
                    broadcastStatus(VpnStatus.ERROR)
                    stopSelf()
                    return START_NOT_STICKY
                }

                startVpn(config)
            }
            ACTION_STOP -> stopVpn()
            else -> stopVpn()
        }
        return START_STICKY
    }

    private fun startVpn(config: ProxyConfig) {
        broadcastStatus(VpnStatus.CONNECTING)
        // Android 14+ requires foreground service type to be passed to startForeground()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(VpnStatus.CONNECTING, config),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )

        try {
            val prefs = PreferenceManager.getInstance(this)
            val dns = prefs.getVpnDns()
            val bypassLan = prefs.isBypassLan()

            val builder = Builder()
                .setSession(config.name.ifEmpty { "Proxy VPN" })
                .addAddress(TUN_ADDRESS, TUN_ADDRESS_PREFIX)
                .addRoute(TUN_ROUTE, TUN_ROUTE_PREFIX)
                .addDnsServer(dns)
                .setMtu(TUN_MTU)
                .setBlocking(true)

            // Allow VPN app itself to bypass the tunnel (prevent routing loop)
            builder.addDisallowedApplication(packageName)

            val pfd = builder.establish()
                ?: throw IllegalStateException("VpnService.Builder.establish() returned null")

            tunInterface = pfd

            val tunIn = FileInputStream(pfd.fileDescriptor)
            val tunOut = FileOutputStream(pfd.fileDescriptor)

            tunForwarder = TunForwarder(tunIn, tunOut, config, bypassLan)
            tunForwarder?.start()

            broadcastStatus(VpnStatus.CONNECTED)
            startForeground(NOTIFICATION_ID, buildNotification(VpnStatus.CONNECTED, config))
            Logger.i("ProxyVpnService: VPN started with config: ${config.name}")

        } catch (e: Exception) {
            Logger.e("ProxyVpnService: failed to start VPN", e)
            broadcastStatus(VpnStatus.ERROR)
            stopVpn()
        }
    }

    private fun stopVpn() {
        broadcastStatus(VpnStatus.DISCONNECTING)
        Logger.i("ProxyVpnService: stopping VPN")

        tunForwarder?.stop()
        tunForwarder = null

        try { tunInterface?.close() } catch (e: Exception) { Logger.w("Error closing TUN", e) }
        tunInterface = null

        broadcastStatus(VpnStatus.DISCONNECTED)
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
        Logger.i("ProxyVpnService destroyed")
    }

    override fun onRevoke() {
        Logger.i("ProxyVpnService: VPN revoked by system")
        stopVpn()
        super.onRevoke()
    }

    private fun broadcastStatus(status: VpnStatus) {
        val intent = Intent(BROADCAST_STATUS).apply {
            putExtra(EXTRA_STATUS, status.name)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    // -------------------------------------------------------------------------
    // Notification
    // -------------------------------------------------------------------------

    private fun buildNotification(status: VpnStatus, config: ProxyConfig): Notification {
        createNotificationChannel()

        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this, 0, mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ProxyVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (status) {
            VpnStatus.CONNECTING -> "Connecting..."
            VpnStatus.CONNECTED -> "Connected"
            VpnStatus.DISCONNECTING -> "Disconnecting..."
            else -> "VPN"
        }
        val text = when (status) {
            VpnStatus.CONNECTED -> "${config.name} (${config.type.displayName} ${config.host}:${config.port})"
            VpnStatus.CONNECTING -> "Connecting to ${config.name}..."
            else -> ""
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_key)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_stop, "Disconnect", stopPi)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Proxy VPN service status"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
