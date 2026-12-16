package com.tvlink

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.mutableStateOf
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import kotlin.concurrent.thread

/** Wraps the Xray core (libv2ray.aar). */
object Core {
    private var ctl: CoreController? = null

    fun start(vpn: VpnService, tunFd: Int, link: String) {
        Libv2ray.initCoreEnv(vpn.filesDir.absolutePath, "mtvpn")
        val c = Libv2ray.newCoreController(object : CoreCallbackHandler {
            override fun onEmitStatus(l: Long, s: String?): Long = 0
            override fun shutdown(): Long = 0
            override fun startup(): Long = 0
        })
        c.startLoop(VlessConfig.build(link), tunFd)
        ctl = c
    }

    fun stop() { runCatching { ctl?.stopLoop() }; ctl = null }
}

class TvVpnService : VpnService() {
    companion object {
        val running = mutableStateOf(false)
        val error = mutableStateOf("")
    }
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == "stop") { stopVpn(); return START_NOT_STICKY }
        val link = Repo.links(this).firstOrNull { it.startsWith("vless://") }
        if (link == null) { error.value = "No VLESS server found"; stopSelf(); return START_NOT_STICKY }
        error.value = ""
        thread {
            try {
                tun = Builder().setSession("MTVPN").setMtu(1500)
                    .addAddress("172.19.0.1", 30).addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1").addDnsServer("8.8.8.8")
                    .addDisallowedApplication(packageName).establish()
                Core.start(this, tun!!.fd, link)
                running.value = true
            } catch (e: Throwable) {
                error.value = "Connect failed: ${e.message}"
                stopVpn()
            }
        }
        return START_STICKY
    }

    private fun stopVpn() {
        Core.stop()
        runCatching { tun?.close() }; tun = null
        running.value = false
        stopSelf()
    }

    override fun onDestroy() { stopVpn(); super.onDestroy() }
}
