package com.tvlink

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.NetworkInterface
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private val port = 8080
    private lateinit var server: LocalServer
    private var count by mutableIntStateOf(0)
    private var servers by mutableStateOf(listOf<Repo.Server>())
    private var sel by mutableStateOf("auto")
    private var showList by mutableStateOf(false)
    private var msg by mutableStateOf("Ready")

    private fun reload() {
        servers = Repo.servers(this); count = servers.size; sel = Repo.selected(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reload()
        server = LocalServer(port) { text ->
            val m = Repo.add(this, text)
            reload()
            m
        }.also { it.start() }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                if (showList) ServerList() else Main()
            }
        }
    }

    override fun onDestroy() { server.stop(); super.onDestroy() }

    private fun ip(): String = NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { !it.isLoopbackAddress && it.hostAddress?.contains('.') == true }
        ?.hostAddress ?: "no network"

    private fun connectedLabel(): String {
        val c = TvVpnService.country.value
        val p = TvVpnService.ping.value
        return "● Connected" + (if (c.isNotEmpty()) "   $c" else "") + (if (p > 0) "   •   $p ms" else "")
    }

    private fun serverLabel(): String =
        "Server: " + (servers.firstOrNull { it.link == sel }?.name ?: "Auto · lowest ping")

    private fun pingText(p: Long?): String = when {
        p == null -> "—"
        p <= 0 -> "timeout"
        else -> "$p ms"
    }

    private fun startVpn() = startService(Intent(this, TvVpnService::class.java))

    private fun choose(v: String) {
        Repo.select(this, v); sel = v; showList = false
        if (TvVpnService.running.value && !TvVpnService.busy.value) startVpn()
    }

    private val bg = Brush.linearGradient(listOf(Color(0xFF0B0F1A), Color(0xFF1A1440)))

    @Composable
    private fun Main() {
        val perm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { startVpn() }
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { fr.requestFocus() }
        val on = TvVpnService.running.value
        val busy = TvVpnService.busy.value
        Box(Modifier.fillMaxSize().background(bg)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Row {
                    Text("MT", fontSize = 56.sp, fontFamily = FontFamily(Font(R.font.michroma)), color = Color.White)
                    Text("VPN", fontSize = 56.sp, fontFamily = FontFamily(Font(R.font.michroma)), color = Color(0xFF7C6CFF))
                }
                Spacer(Modifier.height(8.dp))
                Text("Open on your phone:  http://${ip()}:$port", fontSize = 20.sp, color = Color(0xFFA29BFE))
                Spacer(Modifier.height(4.dp))
                val err = TvVpnService.error.value
                val st = TvVpnService.status.value
                Text("$count server(s)  •  ${err.ifEmpty { st.ifEmpty { msg } }}", fontSize = 16.sp,
                    color = Color(0xFF8A90A6), textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 900.dp).padding(horizontal = 24.dp))
                if (count > 0) {
                    Spacer(Modifier.height(2.dp))
                    Text(serverLabel(), fontSize = 16.sp, color = Color(0xFF8A90A6), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 700.dp))
                }
                Spacer(Modifier.height(36.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    TvButton(if (busy) "Connecting…" else if (on) "Disconnect" else "Connect", true, Modifier.focusRequester(fr)) {
                        if (busy) Unit
                        else if (on) startService(Intent(this@MainActivity, TvVpnService::class.java).setAction("stop"))
                        else if (count == 0) msg = "Add a server from your phone first"
                        else VpnService.prepare(this@MainActivity)?.let { perm.launch(it) } ?: startVpn()
                    }
                    if (count > 0) TvButton("Servers", false) { showList = true }
                    TvButton("Update", false) {
                        msg = "Updating…"
                        thread { msg = Repo.update(this@MainActivity); reload() }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(if (on) connectedLabel() else "○ Not connected", fontSize = 22.sp,
                    color = if (on) Color(0xFF7CFFB2) else Color(0xFF8A90A6))
            }
        }
    }

    @Composable
    private fun ServerList() {
        BackHandler { showList = false }
        val testing = Core.testing.value
        val sorted = servers.sortedBy { s -> Core.pings[s.link]?.takeIf { it > 0 } ?: Long.MAX_VALUE }
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            fr.requestFocus()
            if (Core.pings.isEmpty() && !Core.testing.value) {
                thread { Core.init(this@MainActivity); Core.pingAll(servers.map { it.link }) }
            }
        }
        Box(Modifier.fillMaxSize().background(bg)) {
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 760.dp).fillMaxHeight().padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Servers", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(12.dp))
                TvButton(if (testing) "Testing…" else "Refresh ping", true, Modifier.focusRequester(fr)) {
                    if (!testing) thread { Core.init(this@MainActivity); Core.pingAll(servers.map { it.link }) }
                }
                Spacer(Modifier.height(14.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                    item {
                        TvRow("⚡ Auto — lowest ping", if (sel == "auto") "✓" else "") { choose("auto") }
                    }
                    items(sorted) { s ->
                        TvRow(s.name, pingText(Core.pings[s.link]) + (if (sel == s.link) "   ✓" else "")) { choose(s.link) }
                    }
                }
            }
        }
    }

    @Composable
    private fun TvRow(left: String, right: String, onClick: () -> Unit) {
        var f by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(18.dp)
        Row(
            Modifier.fillMaxWidth().height(60.dp).clip(shape)
                .background(if (f) Color(0xFF2A3350) else Color(0xFF1E2538))
                .border(if (f) 3.dp else 0.dp, Color.White, shape)
                .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick)
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(left, fontSize = 20.sp, color = Color.White, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(right, fontSize = 18.sp, color = Color(0xFFA29BFE))
        }
    }

    @Composable
    private fun TvButton(label: String, primary: Boolean, modifier: Modifier = Modifier, width: Dp = 240.dp, onClick: () -> Unit) {
        var f by remember { mutableStateOf(false) }
        val s by animateFloatAsState(if (f) 1.08f else 1f, label = "scale")
        val shape = RoundedCornerShape(36.dp)
        Box(modifier.scale(s).width(width).height(72.dp).clip(shape)
            .background(if (primary) Color(0xFF6C5CE7) else Color(0xFF1E2538))
            .border(if (f) 3.dp else 0.dp, Color.White, shape)
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
            contentAlignment = Alignment.Center) {
            Text(label, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}
