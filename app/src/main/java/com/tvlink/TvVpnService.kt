package com.tvlink

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Wraps the Xray core (libv2ray.aar). */
object Core {
    private var ctl: CoreController? = null
    private var inited = false

    /** link -> delay in ms (-1 = failed). Missing = not tested yet. */
    val pings = mutableStateMapOf<String, Long>()
    val testing = mutableStateOf(false)

    @Synchronized
    fun init(c: Context) {
        if (inited) return
        val p = c.getSharedPreferences("tvlink", Context.MODE_PRIVATE)
        var k = p.getString("xudp", null)
        if (k == null) {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            k = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            p.edit().putString("xudp", k).apply()
        }
        Libv2ray.initCoreEnv(c.filesDir.absolutePath, k)
        inited = true
    }

    /** Delay in ms through this server, or -1 if it fails. */
    fun ping(link: String): Long = try {
        Libv2ray.measureOutboundDelay(VlessConfig.build(link, false), "https://www.gstatic.com/generate_204")
    } catch (e: Throwable) { -1L }

    /** Tests all servers in parallel and stores results in [pings]. */
    fun pingAll(links: List<String>) {
        testing.value = true
        try {
            val pool = Executors.newFixedThreadPool(8)
            val jobs = links.take(60).map { l -> pool.submit(Runnable { pings[l] = ping(l) }) }
            jobs.forEach { runCatching { it.get(45, TimeUnit.SECONDS) } }
            pool.shutdownNow()
        } finally { testing.value = false }
    }

    fun start(vpn: VpnService, tunFd: Int, link: String) {
        init(vpn)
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
        val busy = mutableStateOf(false)
        val error = mutableStateOf("")
        val status = mutableStateOf("")
        val country = mutableStateOf("")
        val ping = mutableStateOf(-1L)
    }
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == "stop") { stopVpn(); return START_NOT_STICKY }
        val links = Repo.servers(this).map { it.link }
        if (links.isEmpty()) { error.value = "No VLESS server found"; stopSelf(); return START_NOT_STICKY }
        if (busy.value) return START_STICKY
        if (running.value) teardown()   // reconnect with a new choice
        error.value = ""
        busy.value = true
        thread {
            try {
                Core.init(this)
                val sel = Repo.selected(this)
                val link: String
                if (sel != "auto" && sel in links) {
                    link = sel
                    status.value = "Testing server…"
                    Core.pings[link] = Core.ping(link)
                } else {
                    status.value = if (links.size > 1) "Testing ${links.size} servers…" else "Testing server…"
                    Core.pingAll(links)
                    link = links.filter { (Core.pings[it] ?: -1L) > 0 }
                        .minByOrNull { Core.pings[it] ?: Long.MAX_VALUE } ?: links.first()
                }
                ping.value = Core.pings[link] ?: -1L
                status.value = "Connecting…"
                val fd = Builder().setSession("MTVPN").setMtu(1500)
                    .addAddress("172.19.0.1", 30).addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1").addDnsServer("8.8.8.8")
                    .addDisallowedApplication(packageName).establish()
                    ?: throw IllegalStateException("VPN permission missing")
                tun = fd
                Core.start(this, fd.fd, link)
                running.value = true
                status.value = ""
                thread {
                    val g = Geo.lookup()
                    if (running.value && g != null) country.value = g
                }
            } catch (e: Throwable) {
                error.value = "Connect failed: ${e.message}"
                stopVpn()
            } finally {
                busy.value = false
            }
        }
        return START_STICKY
    }

    private fun teardown() {
        Core.stop()
        runCatching { tun?.close() }; tun = null
        running.value = false
        country.value = ""; ping.value = -1L
    }

    private fun stopVpn() {
        teardown()
        status.value = ""
        stopSelf()
    }

    override fun onDestroy() { stopVpn(); super.onDestroy() }
}
