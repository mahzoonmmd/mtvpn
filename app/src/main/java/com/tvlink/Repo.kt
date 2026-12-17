package com.tvlink

import android.content.Context
import android.util.Base64
import java.net.URL
import java.net.URLDecoder

object Repo {
    private val LINK = Regex("^(vless|vmess|trojan|ss|hysteria2|tuic)://.+")
    private fun p(c: Context) = c.getSharedPreferences("tvlink", Context.MODE_PRIVATE)

    fun links(c: Context): List<String> =
        p(c).getString("links", "")!!.lines().filter { it.isNotBlank() }

    data class Server(val link: String, val name: String)

    fun servers(c: Context): List<Server> =
        links(c).filter { it.startsWith("vless://") }.map { Server(it, nameOf(it)) }

    private fun nameOf(link: String): String {
        val f = link.substringAfter('#', "")
        val n = runCatching { URLDecoder.decode(f, "UTF-8") }.getOrDefault(f)
        return n.ifBlank { link.removePrefix("vless://").substringAfter('@').substringBefore('?') }
    }

    fun selected(c: Context): String = p(c).getString("sel", "auto")!!
    fun select(c: Context, v: String) { p(c).edit().putString("sel", v).apply() }

    /** Accepts a subscription URL or one/many server links. Returns a status message. */
    fun add(c: Context, input: String): String {
        val t = input.trim()
        if (t.startsWith("http")) {
            p(c).edit().putString("sub", t).apply()
            return update(c)
        }
        val l = t.lines().map { it.trim() }.filter { LINK.matches(it) }
        if (l.isEmpty()) return "No valid link found"
        p(c).edit().putString("links", l.joinToString("\n")).remove("sub").apply()
        return "Added ${l.size} server(s)"
    }

    fun update(c: Context): String {
        val url = p(c).getString("sub", null) ?: return "No subscription saved"
        return try {
            val conn = URL(url).openConnection().apply {
                connectTimeout = 10000; readTimeout = 15000
                setRequestProperty("User-Agent", "v2rayN")
            }
            val raw = conn.getInputStream().readBytes().toString(Charsets.UTF_8).trim()
            val text = if ("://" in raw) raw else String(
                Base64.decode(raw.replace('-', '+').replace('_', '/'), Base64.DEFAULT))
            val l = text.lines().map { it.trim() }.filter { LINK.matches(it) }
            if (l.isEmpty()) "Subscription is empty" else {
                p(c).edit().putString("links", l.joinToString("\n")).apply()
                "Updated: ${l.size} servers"
            }
        } catch (e: Exception) { "Update failed: ${e.message}" }
    }
}
