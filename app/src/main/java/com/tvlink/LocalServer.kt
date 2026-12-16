package com.tvlink

import java.net.*
import kotlin.concurrent.thread

/** Tiny HTTP server: GET shows a form, POST (field "v") hands text to [onInput]. */
class LocalServer(private val port: Int, private val onInput: (String) -> String) {
    private var ss: ServerSocket? = null

    fun start() = thread(isDaemon = true) {
        try {
            ss = ServerSocket(port)
            while (ss?.isClosed == false) {
                val s = ss!!.accept()
                thread { try { handle(s) } catch (_: Exception) {} }
            }
        } catch (_: Exception) {}
    }

    fun stop() { ss?.close() }

    private fun handle(s: Socket): Unit = s.use {
        val r = it.getInputStream().bufferedReader()
        val first = r.readLine() ?: return
        var len = 0
        while (true) {
            val h = r.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length", true)) len = h.substringAfter(":").trim().toInt()
        }
        var note = ""
        if (first.startsWith("POST") && len in 1..1_000_000) {
            val buf = CharArray(len); var n = 0
            while (n < len) { val k = r.read(buf, n, len - n); if (k < 0) break; n += k }
            val v = String(buf, 0, n).substringAfter("v=", "")
            note = "<p class=ok>" + onInput(URLDecoder.decode(v, "UTF-8")) + "</p>"
        }
        val html = """<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1">
<style>body{background:#0b0f1a;color:#fff;font-family:sans-serif;max-width:520px;margin:40px auto;padding:0 20px}
textarea{width:100%;background:#1e2538;color:#fff;border:0;border-radius:14px;padding:14px;box-sizing:border-box}
button{width:100%;margin-top:12px;padding:16px;border:0;border-radius:14px;background:#6c5ce7;color:#fff;font-size:18px}
.ok{background:#1e2538;padding:12px;border-radius:12px;color:#7CFFB2}</style>
<h2>MTVPN</h2><p>Paste a server link or subscription URL</p>$note
<form method=post><textarea name=v rows=7 placeholder="vless://… or https://…"></textarea>
<button>Send to TV</button></form>"""
        val body = html.toByteArray()
        it.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(body); flush()
        }
    }
}
