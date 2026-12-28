package dev.lily.companion.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Docked mode (USB cable) helper - owner-approved "Why Docked mode?" copy lives
 * in the README.
 *
 * When USB tethering is enabled on the phone, Android creates a private
 * Ethernet-like network over the cable (rndis0/usb0; the phone is DHCP server
 * and gateway, the PC/laptop gets an address on the same subnet). This helper
 * uses NO Wi-Fi, cellular data, internet, or extra Android permissions.
 *
 * The phone finds the laptop without any external service: it reads its own
 * USB-tether IPv4 subnet, does a quick TCP-connect scan of port 3443 on that
 * subnet ONLY, and then LilyApi validates each candidate with the pinned PC
 * certificate (DNS name "lily-pc") + pairing token over HTTPS. An open port
 * alone is never trusted; scanning stops when a host fails validation.
 */
object UsbDock {
    data class TetherNet(val iface: String, val ip: String, val prefix: Int, val hosts: List<String>)

    /** The phone's current USB-tether network, or null when USB tethering is off. */
    fun tetherNet(): TetherNet? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: return null
        for (nif in ifaces) {
            if (!nif.isUp || nif.isLoopback) continue
            val name = nif.name.lowercase()
            // Android USB-tether interfaces: rndis0 (Samsung/Pixel), usb0/eth0 on some OEMs,
            // ncm0 on Android 8.x CDC-NCM devices (e.g. BlackBerry KEYone).
            if (!(name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("ncm") || name.startsWith("eth"))) continue
            for (ia in nif.interfaceAddresses) {
                val addr = ia.address
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                val prefix = ia.networkPrefixLength.toInt().coerceIn(8, 30)
                val b = addr.address
                val ipInt = ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or
                    ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
                val mask = -1 shl (32 - prefix)
                val base = ipInt and mask
                // Keep the scan small: /24 is the normal tether subnet, so probe
                // the first 254 host addresses and skip our own address.
                val hosts = ArrayList<String>(254)
                for (h in (base + 1)..(base + 254)) {
                    if (h == ipInt) continue
                    hosts.add("${(h ushr 24) and 0xFF}.${(h ushr 16) and 0xFF}.${(h ushr 8) and 0xFF}.${h and 0xFF}")
                }
                return TetherNet(nif.name, addr.hostAddress ?: "", prefix, hosts)
            }
        }
        null
    }.getOrNull()

    fun isTetherUp(): Boolean = tetherNet() != null

    private fun tcpOpen(host: String, port: Int, timeoutMs: Int = 350): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    } catch (e: Exception) {
        false
    }

    /**
     * TCP-connect sweep of the phone's USB-tether subnet for hosts with the
     * HTTPS phone door open. These are only [candidates] - the caller MUST
     * verify each one with pinned TLS + token (LilyApi.probeUsb) before trust.
     */
    suspend fun findCandidates(port: Int = 3443): List<String> = withContext(Dispatchers.IO) {
        val net = tetherNet() ?: return@withContext emptyList()
        val gate = Semaphore(32)
        coroutineScope {
            net.hosts.map { host ->
                async { if (gate.withPermit { tcpOpen(host, port) }) host else null }
            }.awaitAll().filterNotNull()
        }
    }
}
