package com.tvlink

import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.URLDecoder

/** Turns a vless:// link into a complete Xray config (TUN inbound + proxy outbound). */
object VlessConfig {
    fun build(link: String, full: Boolean = true): String {
        val raw = link.trim().removePrefix("vless://").substringBefore('#')
        val main = raw.substringBefore('?')
        val q = raw.substringAfter('?', "")
        val id = main.substringBefore('@')
        val hp = main.substringAfter('@')
        val host = if (hp.startsWith("[")) hp.substring(1, hp.indexOf(']')) else hp.substringBeforeLast(':')
        val port = hp.substringAfterLast(':').toInt()
        val p = q.split('&').filter { it.contains('=') }
            .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }

        val net = (p["type"] ?: "tcp").let { if (it == "splithttp") "xhttp" else it }
        val sec = p["security"] ?: "none"
        val ss = JSONObject().put("network", net).put("security", sec)

        if (sec == "tls") {
            val tls = JSONObject()
                .put("serverName", p["sni"] ?: p["host"] ?: host)
                .put("fingerprint", p["fp"] ?: "chrome")
            p["alpn"]?.let { tls.put("alpn", JSONArray(it.split(','))) }
            if (p["allowInsecure"] == "1") tls.put("allowInsecure", true)
            ss.put("tlsSettings", tls)
        } else if (sec == "reality") {
            ss.put("realitySettings", JSONObject()
                .put("serverName", p["sni"] ?: "")
                .put("fingerprint", p["fp"] ?: "chrome")
                .put("publicKey", p["pbk"] ?: "")
                .put("shortId", p["sid"] ?: "")
                .put("spiderX", p["spx"] ?: ""))
        }

        val path = p["path"] ?: "/"
        when (net) {
            "ws" -> ss.put("wsSettings", JSONObject().put("path", path).apply {
                p["host"]?.let { put("headers", JSONObject().put("Host", it)) } })
            "grpc" -> ss.put("grpcSettings", JSONObject()
                .put("serviceName", p["serviceName"] ?: "").put("multiMode", p["mode"] == "multi"))
            "httpupgrade" -> ss.put("httpupgradeSettings", JSONObject().put("path", path)
                .apply { p["host"]?.let { put("host", it) } })
            "xhttp" -> ss.put("xhttpSettings", JSONObject().put("path", path)
                .apply { p["host"]?.let { put("host", it) }; p["mode"]?.let { put("mode", it) } })
        }

        val user = JSONObject().put("id", id).put("encryption", p["encryption"] ?: "none").put("level", 8)
        p["flow"]?.takeIf { it.isNotBlank() }?.let { user.put("flow", it) }

        val proxy = JSONObject().put("tag", "proxy").put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject()
                .put("address", host).put("port", port).put("users", JSONArray().put(user)))))
            .put("streamSettings", ss)

        // Resolve the server's domain here (this app is excluded from the VPN) so Xray never needs to.
        val hosts = JSONObject()
        if (!host.first().isDigit() && !host.contains(':')) {
            runCatching { hosts.put(host, InetAddress.getAllByName(host).first().hostAddress) }
        }

        val sniff = JSONObject().put("enabled", true)
            .put("destOverride", JSONArray(listOf("http", "tls", "quic")))
        val tun = JSONObject().put("tag", "tun-in").put("protocol", "tun")
            .put("settings", JSONObject().put("name", "xray0").put("mtu", 1500).put("userLevel", 8))
            .put("sniffing", sniff)

        val socks = JSONObject().put("tag", "socks-in").put("protocol", "socks")
            .put("listen", "127.0.0.1").put("port", Geo.SOCKS_PORT)
            .put("settings", JSONObject().put("auth", "noauth").put("udp", false))

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("dns", JSONObject().put("hosts", hosts).put("servers", JSONArray(listOf("1.1.1.1", "8.8.8.8"))))
            .put("inbounds", JSONArray().apply { if (full) { put(tun); put(socks) } })
            .put("outbounds", JSONArray().put(proxy)
                .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
                .put(JSONObject().put("tag", "block").put("protocol", "blackhole")))
            .put("routing", JSONObject().put("domainStrategy", "AsIs").put("rules", JSONArray().put(
                JSONObject().put("type", "field").put("outboundTag", "direct")
                    .put("ip", JSONArray(listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16"))))))
            .toString()
    }
}
