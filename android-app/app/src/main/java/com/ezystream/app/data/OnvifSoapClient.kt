package com.ezystream.app.data

import android.util.Base64
import com.ezystream.app.model.CameraProbeResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * On-phone ONVIF SOAP client for CP Plus CP-E35Q cameras.
 * Queries GetDeviceInformation, GetCapabilities, GetProfiles, and GetStreamUri directly
 * on the local Wi-Fi network so users never have to guess hidden RTSP URLs.
 */
object OnvifSoapClient {
    private val commonPorts = listOf(8899, 80, 8000, 8080, 2020)

    suspend fun probeLocally(
        host: String,
        preferredPort: Int,
        username: String,
        password: String,
    ): CameraProbeResult = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) {
            return@withContext CameraProbeResult(ok = false, error = "Enter your CP-E35Q camera IP first.")
        }

        val portsToTry = buildList {
            if (preferredPort > 0) add(preferredPort)
            commonPorts.filter { it != preferredPort }.forEach { add(it) }
        }

        for (port in portsToTry) {
            val deviceUrl = "http://$cleanHost:$port/onvif/device_service"
            val capsXml = runCatching {
                soapPost(
                    deviceUrl,
                    "<tds:GetCapabilities><tds:Category>All</tds:Category></tds:GetCapabilities>",
                    username,
                    password,
                )
            }.getOrNull() ?: continue

            val mediaBlock = Regex("<[^>]*Media\\b[^>]*>([\\s\\S]*?)</[^>]*Media>", RegexOption.IGNORE_CASE).find(capsXml)?.groupValues?.getOrNull(1)
            val ptzBlock = Regex("<[^>]*PTZ\\b[^>]*>([\\s\\S]*?)</[^>]*PTZ>", RegexOption.IGNORE_CASE).find(capsXml)?.groupValues?.getOrNull(1)
            val mediaUrl = mediaBlock?.let { extractTag(it, "XAddr") } ?: "http://$cleanHost:$port/onvif/media_service"

            val infoXml = runCatching {
                soapPost(deviceUrl, "<tds:GetDeviceInformation/>", username, password)
            }.getOrNull()
            val model = infoXml?.let { extractTag(it, "Model") } ?: "CP-E35Q"
            val firmware = infoXml?.let { extractTag(it, "FirmwareVersion") } ?: "Detected"

            val profilesXml = runCatching {
                soapPost(mediaUrl, "<trt:GetProfiles/>", username, password)
            }.getOrNull() ?: continue

            val profileToken = Regex("Profiles\\b[^>]*token=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(profilesXml)?.groupValues?.getOrNull(1) ?: continue
            val encoding = extractTag(profilesXml, "Encoding") ?: "H265"

            val uriXml = runCatching {
                soapPost(
                    mediaUrl,
                    """<trt:GetStreamUri>
                        <trt:StreamSetup>
                          <tt:Stream>RTP-Unicast</tt:Stream>
                          <tt:Transport><tt:Protocol>RTSP</tt:Protocol></tt:Transport>
                        </trt:StreamSetup>
                        <trt:ProfileToken>${escapeXml(profileToken)}</trt:ProfileToken>
                      </trt:GetStreamUri>""".trimIndent(),
                    username,
                    password,
                )
            }.getOrNull() ?: continue

            val rawUri = extractTag(uriXml, "Uri") ?: continue
            val parsed = runCatching {
                URL(rawUri.replaceFirst(Regex("^rtsp://", RegexOption.IGNORE_CASE), "http://"))
            }.getOrNull()
            val rtspPort = parsed?.port?.takeIf { it > 0 } ?: 554
            val rtspPath = (parsed?.path?.ifBlank { "/live/channel0" } ?: "/live/channel0") + (parsed?.query?.let { "?$it" } ?: "")

            return@withContext CameraProbeResult(
                ok = true,
                method = "local_onvif_soap",
                model = model,
                firmwareVersion = firmware,
                onvifPort = port,
                rtspPort = rtspPort,
                rtspPath = rtspPath,
                videoEncoding = encoding,
                profileToken = profileToken,
                ptzSupported = ptzBlock != null,
            )
        }

        CameraProbeResult(
            ok = false,
            error = "CP-E35Q did not answer ONVIF on local Wi-Fi. Confirm firmware v2.21.051+ and ONVIF is toggled ON inside ezyKam+ (⋮ → ONVIF).",
        )
    }

    private val secureRandom = SecureRandom()

    private fun soapPost(urlStr: String, bodyXml: String, user: String, pass: String): String {
        val envelope = buildEnvelope(bodyXml, user, pass)
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 2500
            readTimeout = 3500
            doOutput = true
            setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8")
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(envelope) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() } } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun buildEnvelope(bodyXml: String, user: String, pass: String): String {
        val headerXml = if (user.isNotBlank()) {
            val nonce = ByteArray(16).also { secureRandom.nextBytes(it) }
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val created = fmt.format(Date())
            val sha1 = MessageDigest.getInstance("SHA-1").apply {
                update(nonce)
                update(created.toByteArray(Charsets.UTF_8))
                update(pass.toByteArray(Charsets.UTF_8))
            }.digest()
            val digestB64 = Base64.encodeToString(sha1, Base64.NO_WRAP)
            val nonceB64 = Base64.encodeToString(nonce, Base64.NO_WRAP)

            """  <s:Header>
    <Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
      <UsernameToken>
        <Username>${escapeXml(user)}</Username>
        <Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">$digestB64</Password>
        <Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">$nonceB64</Nonce>
        <Created xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">$created</Created>
      </UsernameToken>
    </Security>
  </s:Header>"""
        } else {
            ""
        }

        return """<?xml version="1.0" encoding="UTF-8"?>
<s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
            xmlns:tds="http://www.onvif.org/ver10/device/wsdl"
            xmlns:trt="http://www.onvif.org/ver10/media/wsdl"
            xmlns:tt="http://www.onvif.org/ver10/schema">
$headerXml
  <s:Body>$bodyXml</s:Body>
</s:Envelope>"""
    }

    private fun escapeXml(str: String): String = str
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun unescapeXml(str: String): String = str
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    private fun extractTag(xml: String, localName: String): String? {
        val re = Regex("<(?:[a-zA-Z0-9_-]+:)?$localName\\b[^>]*>([\\s\\S]*?)</(?:[a-zA-Z0-9_-]+:)?$localName>", RegexOption.IGNORE_CASE)
        return re.find(xml)?.groupValues?.getOrNull(1)?.trim()?.let { unescapeXml(it) }
    }
}
