package ai.opencode.feature.settings.connection

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.NetworkInterface

/** What the phone can tell about Tailscale without embedding its VPN. */
data class TailscaleStatus(
    val installed: Boolean = false,
    val vpnActive: Boolean = false,
    val tailnetAddress: String? = null,
) {
    val active: Boolean get() = vpnActive || tailnetAddress != null
}

@Composable
fun rememberTailscaleStatus(): TailscaleStatus {
    val context = androidx.compose.ui.platform.LocalContext.current
    var status by remember(context) { mutableStateOf(TailscaleStatus()) }
    LaunchedEffect(context) {
        status = withContext(Dispatchers.IO) { readTailscaleStatus(context) }
    }
    return status
}

fun openTailscale(context: Context): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(TAILSCALE_PACKAGE) ?: return false
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { context.startActivity(intent) }.isSuccess
}

private fun readTailscaleStatus(context: Context): TailscaleStatus {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val capabilities = manager?.activeNetwork?.let { manager.getNetworkCapabilities(it) }
    val vpn = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    val installed = runCatching { context.packageManager.getLaunchIntentForPackage(TAILSCALE_PACKAGE) != null }.getOrDefault(false)
    val address = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it.isTailnet() }
            ?.hostAddress
    }.getOrNull()
    return TailscaleStatus(installed, vpn, address)
}

private fun java.net.InetAddress.isTailnet(): Boolean {
    val bytes = address
    if (bytes.size == 4) {
        val a = bytes[0].toInt() and 0xff
        val b = bytes[1].toInt() and 0xff
        return a == 100 && b in 64..127
    }
    if (bytes.size == 16) {
        val prefix = intArrayOf(0xfd, 0x7a, 0x11, 0x5c, 0xa1, 0xe0)
        return prefix.indices.all { (bytes[it].toInt() and 0xff) == prefix[it] }
    }
    return false
}

private const val TAILSCALE_PACKAGE = "com.tailscale.ipn"
