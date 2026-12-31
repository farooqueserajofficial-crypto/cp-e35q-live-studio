package com.ezystream.app.data

import android.content.Context
import android.net.wifi.WifiManager
import com.ezystream.app.model.DiscoveredCamera
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.util.UUID

/**
 * Lightweight on-device ONVIF WS-Discovery scanner to auto-find local CP Plus ezyKam+ cameras
 * on the phone's Wi-Fi network without requiring manual IP lookup.
 */
object LocalOnvifScanner {

    private const val MULTICAST_IP = "239.255.255.250"
    private const val ONVIF_PORT = 3702

    suspend fun discover(context: Context, timeoutMs: Int = 2500): List<DiscoveredCamera> =
        withContext(Dispatchers.IO) {
            val found = LinkedHashMap<String, DiscoveredCamera>()
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = runCatching { wifi?.createMulticastLock("ezystream_onvif") }.getOrNull()

            try {
                runCatching {
                    lock?.setReferenceCounted(true)
                    lock?.acquire()
                }

                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 400

                    val probeXml = buildProbeXml()
                    val probeBytes = probeXml.toByteArray(Charsets.UTF_8)
                    val dest = InetAddress.getByName(MULTICAST_IP)
                    socket.send(DatagramPacket(probeBytes, probeBytes.size, dest, ONVIF_PORT))

                    val deadline = System.currentTimeMillis() + timeoutMs
                    val buffer = ByteArray(8192)
                    while (System.currentTimeMillis() < deadline) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                            val xml = String(packet.data, 0, packet.length, Charsets.UTF_8)
                            if (xml.contains("ProbeMatch", ignoreCase = true)) {
                                val cam = parseProbeMatch(xml, packet.address.hostAddress ?: "")
                                if (cam.host.isNotBlank()) {
                                    found[cam.host] = cam
                                }
                            }
                        } catch (_: SocketTimeoutException) {
                            // keep listening until deadline
                        }
                    }
                }
            } catch (_: Exception) {
                // Return whatever was discovered before any network error
            } finally {
                runCatching { if (lock?.isHeld == true) lock.release() }
            }

            found.values.toList()
        }

    private fun buildProbeXml(): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                    xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                    xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                    xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
          <e:Header>
            <w:MessageID>uuid:${UUID.randomUUID()}</w:MessageID>
            <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
            <w:Action a:mustUnderstand="true" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
          </e:Header>
          <e:Body>
            <d:Probe>
              <d:Types>dn:NetworkVideoTransmitter</d:Types>
            </d:Probe>
          </e:Body>
        </e:Envelope>
    """.trimIndent()

    private fun parseProbeMatch(xml: String, fallbackIp: String): DiscoveredCamera {
        val xaddrsRegex = Regex("<[^>]*XAddrs[^>]*>([^<]+)</[^>]*XAddrs>", RegexOption.IGNORE_CASE)
        val scopesRegex = Regex("<[^>]*Scopes[^>]*>([^<]+)</[^>]*Scopes>", RegexOption.IGNORE_CASE)

        val xaddrs = xaddrsRegex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.split(Regex("\\s+")) ?: emptyList()
        val scopes = scopesRegex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.split(Regex("\\s+")) ?: emptyList()

        var host = fallbackIp
        var onvifPort = 80
        var parsedXAddr = false
        for (addr in xaddrs) {
            runCatching {
                val url = URL(addr)
                if (!url.host.isNullOrBlank()) {
                    host = url.host
                    onvifPort = if (url.port > 0) url.port else 80
                    parsedXAddr = true
                }
            }
            if (parsedXAddr) break
        }

        var name = "ezyKam+ Camera"
        var hardware = ""
        for (scope in scopes) {
            val nameMatch = Regex("onvif://www\\.onvif\\.org/name/(.+)", RegexOption.IGNORE_CASE).find(scope)
            if (nameMatch != null) {
                name = runCatching { URLDecoder.decode(nameMatch.groupValues[1], "UTF-8") }
                    .getOrDefault(nameMatch.groupValues[1])
                    .replace('_', ' ')
            }
            val hwMatch = Regex("onvif://www\\.onvif\\.org/hardware/(.+)", RegexOption.IGNORE_CASE).find(scope)
            if (hwMatch != null) {
                hardware = runCatching { URLDecoder.decode(hwMatch.groupValues[1], "UTF-8") }
                    .getOrDefault(hwMatch.groupValues[1])
            }
        }

        return DiscoveredCamera(
            host = host,
            onvifPort = onvifPort,
            suggestedRtspPort = 5543,
            suggestedRtspPath = "/live/channel0",
            name = name,
            hardware = hardware,
        )
    }
}
