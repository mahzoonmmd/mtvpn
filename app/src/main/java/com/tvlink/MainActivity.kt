package com.tvlink

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.NetworkInterface
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    private val port = 8080
    private lateinit var server: LocalServer
    private var count by mutableIntStateOf(0)
    private var msg by mutableStateOf("Ready")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        count = Repo.links(this).size
        server = LocalServer(port) { text ->
            val m = Repo.add(this, text)
            count = Repo.links(this).size
            m
        }.also { it.start() }
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Screen() } }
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

    private fun startVpn() = startService(Intent(this, TvVpnService::class.java))

    @Composable
    private fun Screen() {
        val perm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { startVpn() }
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { fr.requestFocus() }
        val on = TvVpnService.running.value
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF0B0F1A), Color(0xFF1A1440))))) {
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
                Spacer(Modifier.height(40.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    TvButton(if (TvVpnService.busy.value) "Connecting…" else if (on) "Disconnect" else "Connect", true, Modifier.focusRequester(fr)) {
                        if (TvVpnService.busy.value) Unit else if (on) startService(Intent(this@MainActivity, TvVpnService::class.java).setAction("stop"))
                        else if (count == 0) msg = "Add a server from your phone first"
                        else VpnService.prepare(this@MainActivity)?.let { perm.launch(it) } ?: startVpn()
                    }
                    TvButton("Update", false) {
                        msg = "Updating…"
                        thread { msg = Repo.update(this@MainActivity); count = Repo.links(this@MainActivity).size }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(if (on) connectedLabel() else "○ Not connected", fontSize = 22.sp,
                    color = if (on) Color(0xFF7CFFB2) else Color(0xFF8A90A6))
            }
        }
    }

    @Composable
    private fun TvButton(label: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
        var f by remember { mutableStateOf(false) }
        val s by animateFloatAsState(if (f) 1.08f else 1f, label = "scale")
        val shape = RoundedCornerShape(36.dp)
        Box(modifier.scale(s).width(280.dp).height(72.dp).clip(shape)
            .background(if (primary) Color(0xFF6C5CE7) else Color(0xFF1E2538))
            .border(if (f) 3.dp else 0.dp, Color.White, shape)
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
            contentAlignment = Alignment.Center) {
            Text(label, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}
