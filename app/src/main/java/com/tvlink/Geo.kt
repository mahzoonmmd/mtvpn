package com.tvlink

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/** Finds the country of the IP the VPN exits from (asks through Xray's local SOCKS port). */
object Geo {
    const val SOCKS_PORT = 10808

    private fun get(url: String, proxy: Proxy): String {
        val c = URL(url).openConnection(proxy) as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "MTVPN")
        return c.inputStream.bufferedReader().readText()
    }

    fun flag(cc: String): String =
        cc.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

    fun lookup(): String? {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", SOCKS_PORT))
        repeat(4) {
            try {
                val j = JSONObject(get("https://ipwho.is/", proxy))
                if (j.optBoolean("success")) return flag(j.getString("country_code")) + " " + j.getString("country")
            } catch (_: Exception) {}
            try {
                val j = JSONObject(get("http://ip-api.com/json/?fields=status,country,countryCode", proxy))
                if (j.optString("status") == "success") return flag(j.getString("countryCode")) + " " + j.getString("country")
            } catch (_: Exception) {}
            Thread.sleep(1500)
        }
        return null
    }
}
