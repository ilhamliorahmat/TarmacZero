package com.example.game.net

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.example.game.model.DiscoveredHost

class NsdDiscoveryManager(
    context: Context,
    private val onHostsChanged: (List<DiscoveredHost>) -> Unit
) {
    private val nsdManager: NsdManager? = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null
    private val discoveredMap = linkedMapOf<String, DiscoveredHost>()
    private val resolveLock = Any()

    fun registerHost(serviceLabel: String, port: Int) {
        unregisterHost()
        val mgr = nsdManager ?: return
        acquireMulticastLock()
        val cleanLabel = serviceLabel.replace(Regex("[^A-Za-z0-9_-]"), "").take(18).ifBlank { "Host" }
        val info = NsdServiceInfo().apply {
            serviceName = "TZ_$cleanLabel"
            serviceType = SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                registeredServiceName = serviceInfo.serviceName
                Log.i(TAG, "Registered NSD service: ${serviceInfo.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                Log.i(TAG, "Unregistered NSD service: ${serviceInfo.serviceName}")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD unregistration failed: $errorCode")
            }
        }
        registrationListener = listener
        try {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "registerService exception", e)
        }
    }

    fun unregisterHost() {
        val listener = registrationListener ?: return
        registrationListener = null
        try {
            nsdManager?.unregisterService(listener)
        } catch (e: Exception) {
            Log.w(TAG, "unregisterService exception", e)
        }
        registeredServiceName = null
        releaseMulticastLock()
    }

    fun startDiscovery() {
        stopDiscovery()
        val mgr = nsdManager ?: return
        acquireMulticastLock()
        synchronized(resolveLock) {
            discoveredMap.clear()
        }
        onHostsChanged(emptyList())

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.i(TAG, "NSD discovery started for $regType")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType?.contains(SERVICE_TYPE_TOKEN) != true) return
                if (registeredServiceName != null && service.serviceName == registeredServiceName) return
                tryResolveService(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                synchronized(resolveLock) {
                    discoveredMap.remove(service.serviceName)
                    onHostsChanged(discoveredMap.values.toList())
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                Log.i(TAG, "NSD discovery stopped")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "Start discovery failed: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "Stop discovery failed: $errorCode")
            }
        }
        discoveryListener = listener
        try {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "discoverServices exception", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun tryResolveService(service: NsdServiceInfo) {
        val mgr = nsdManager ?: return
        try {
            mgr.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "Resolve failed for ${serviceInfo.serviceName}: $errorCode")
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            resolved.hostAddresses.firstOrNull { it.address.size == 4 }?.hostAddress
                                ?: resolved.host?.hostAddress
                        } else {
                            resolved.host?.hostAddress
                        } ?: return
                        val entry = DiscoveredHost(
                            serviceName = resolved.serviceName,
                            hostIp = hostAddress,
                            port = resolved.port
                        )
                        synchronized(resolveLock) {
                            discoveredMap[entry.serviceName] = entry
                            onHostsChanged(discoveredMap.values.toList())
                        }
                    }
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "resolveService exception", e)
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        try {
            nsdManager?.stopServiceDiscovery(listener)
        } catch (e: Exception) {
            Log.w(TAG, "stopServiceDiscovery exception", e)
        }
        synchronized(resolveLock) {
            discoveredMap.clear()
        }
        releaseMulticastLock()
    }

    fun releaseAll() {
        unregisterHost()
        stopDiscovery()
        releaseMulticastLock()
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("tarmac_zero_nsd")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire multicast lock", e)
        }
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release multicast lock", e)
        }
    }

    companion object {
        private const val TAG = "NsdDiscoveryManager"
        const val SERVICE_TYPE = "_racepoc._udp."
        private const val SERVICE_TYPE_TOKEN = "_racepoc._udp"
    }
}
