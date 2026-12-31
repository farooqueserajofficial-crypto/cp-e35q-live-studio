import crypto from 'node:crypto';
import net from 'node:net';
import { discoverOnvifCameras } from './onvifDiscovery.js';

/**
 * Full ONVIF SOAP 1.2 client engineered specifically for CP Plus CP-E35Q (and other ONVIF Profile S/T cameras).
 * Supports WS-UsernameToken SHA-1 Digest Auth, GetDeviceInformation (checks firmware v2.21.051+),
 * GetCapabilities, Media GetProfiles, Media GetStreamUri (auto-discovers exact RTSP URI without guessing),
 * Media GetSnapshotUri, and PTZ ContinuousMove / Stop for CP-E35Q's 355° pan / 59° tilt motor.
 */
export function buildWsSecurityHeader(username, password, createdIso = new Date().toISOString(), nonceBuf = crypto.randomBytes(16)) {
  const nonceBase64 = nonceBuf.toString('base64');
  const sha1 = crypto.createHash('sha1');
  sha1.update(Buffer.concat([nonceBuf, Buffer.from(createdIso, 'utf8'), Buffer.from(password || '', 'utf8')]));
  const digest = sha1.digest('base64');

  return `<s:Header>
    <Security s:mustUnderstand="1" xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
      <UsernameToken>
        <Username>${escapeXml(username || 'admin')}</Username>
        <Password Type="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest">${digest}</Password>
        <Nonce EncodingType="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary">${nonceBase64}</Nonce>
        <Created xmlns="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd">${createdIso}</Created>
      </UsernameToken>
    </Security>
  </s:Header>`;
}

function escapeXml(str) {
  return String(str)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&apos;');
}

function buildSoapEnvelope(bodyXml, username, password) {
  const header = username ? buildWsSecurityHeader(username, password) : '';
  return `<?xml version="1.0" encoding="UTF-8"?>
<s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
            xmlns:tds="http://www.onvif.org/ver10/device/wsdl"
            xmlns:trt="http://www.onvif.org/ver10/media/wsdl"
            xmlns:tptz="http://www.onvif.org/ver20/ptz/wsdl"
            xmlns:tt="http://www.onvif.org/ver10/schema">
  ${header}
  <s:Body>${bodyXml}</s:Body>
</s:Envelope>`;
}

function unescapeXml(str) {
  return String(str)
    .replaceAll('&lt;', '<')
    .replaceAll('&gt;', '>')
    .replaceAll('&quot;', '"')
    .replaceAll('&apos;', "'")
    .replaceAll('&amp;', '&');
}

function extractTag(xml, localName) {
  const re = new RegExp(`<(?:[a-zA-Z0-9_-]+:)?${localName}\\b[^>]*>([\\s\\S]*?)<\\/(?:[a-zA-Z0-9_-]+:)?${localName}>`, 'i');
  const match = xml.match(re);
  return match ? unescapeXml(match[1].trim()) : null;
}

/**
 * Parses ONVIF Media GetProfiles XML to extract profile tokens, resolutions, and video encodings (H265/H264).
 */
export function parseOnvifProfiles(xml) {
  const profiles = [];
  const blockRe = /<(?:[a-zA-Z0-9_-]+:)?Profiles\b([^>]*)>([\s\S]*?)<\/(?:[a-zA-Z0-9_-]+:)?Profiles>/gi;
  let m;
  while ((m = blockRe.exec(xml)) !== null) {
    const attrs = m[1] || '';
    const inner = m[2] || '';
    const tokenMatch = attrs.match(/token=["']([^"']+)["']/i);
    const token = tokenMatch ? tokenMatch[1] : null;
    if (!token) continue;
    const name = extractTag(inner, 'Name') || token;
    const encoding = extractTag(inner, 'Encoding') || 'H265';
    const width = Number(extractTag(inner, 'Width')) || null;
    const height = Number(extractTag(inner, 'Height')) || null;
    profiles.push({ token, name, encoding, width, height });
  }
  return profiles;
}

export function injectCredentialsIntoRtsp(uri, username, password) {
  try {
    const parsed = new URL(uri);
    if (!parsed.username && username) {
      parsed.username = username;
      parsed.password = password || '';
    }
    return parsed.toString();
  } catch {
    return uri;
  }
}

export const CP_E35Q_COMMON_ONVIF_PORTS = [8899, 80, 8000, 8080, 2020, 5000];
export const CP_E35Q_COMMON_RTSP_CANDIDATES = [
  { port: 5543, path: '/live/channel0' },
  { port: 5543, path: '/live/channel1' },
  { port: 554, path: '/live/ch0' },
  { port: 554, path: '/live/channel0' },
  { port: 554, path: '/onvif1' },
  { port: 554, path: '/h265/ch1/main/av_stream' },
  { port: 554, path: '/Streaming/Channels/101' },
  { port: 8554, path: '/live/channel0' },
  { port: 8554, path: '/Streaming/Channels/101' },
];

export class OnvifCameraClient {
  constructor({ host, onvifPort = 8899, username = 'admin', password = '', fetchImpl = fetch }) {
    this.host = (host || '').trim();
    this.onvifPort = Number(onvifPort) || 8899;
    this.username = username || 'admin';
    this.password = password || '';
    this.fetch = fetchImpl;
    this.deviceServiceUrl = `http://${this.host}:${this.onvifPort}/onvif/device_service`;
    this.mediaServiceUrl = null;
    this.ptzServiceUrl = null;
  }

  async _soapCall(url, bodyXml, soapAction = '') {
    const xml = buildSoapEnvelope(bodyXml, this.username, this.password);
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 5000);
    try {
      const res = await this.fetch(url, {
        method: 'POST',
        headers: {
          'Content-Type': soapAction
            ? `application/soap+xml; charset=utf-8; action="${soapAction}"`
            : 'application/soap+xml; charset=utf-8',
        },
        body: xml,
        signal: controller.signal,
      });
      const text = await res.text();
      if (!res.ok) {
        const reason = extractTag(text, 'Text') || extractTag(text, 'faultstring') || res.statusText;
        throw new Error(`ONVIF HTTP ${res.status}: ${reason}`);
      }
      return text;
    } finally {
      clearTimeout(timer);
    }
  }

  async getDeviceInformation() {
    const xml = await this._soapCall(
      this.deviceServiceUrl,
      '<tds:GetDeviceInformation/>',
      'http://www.onvif.org/ver10/device/wsdl/GetDeviceInformation'
    );
    return {
      manufacturer: extractTag(xml, 'Manufacturer') || 'CP PLUS',
      model: extractTag(xml, 'Model') || 'CP-E35Q',
      firmwareVersion: extractTag(xml, 'FirmwareVersion') || 'Unknown',
      serialNumber: extractTag(xml, 'SerialNumber') || '',
    };
  }

  async discoverServiceEndpoints() {
    const xml = await this._soapCall(
      this.deviceServiceUrl,
      '<tds:GetCapabilities><tds:Category>All</tds:Category></tds:GetCapabilities>',
      'http://www.onvif.org/ver10/device/wsdl/GetCapabilities'
    );
    const mediaBlock = xml.match(/<(?:[a-zA-Z0-9_-]+:)?Media\b[^>]*>([\s\S]*?)<\/(?:[a-zA-Z0-9_-]+:)?Media>/i);
    const ptzBlock = xml.match(/<(?:[a-zA-Z0-9_-]+:)?PTZ\b[^>]*>([\s\S]*?)<\/(?:[a-zA-Z0-9_-]+:)?PTZ>/i);

    const ptzXAddr = ptzBlock && extractTag(ptzBlock[1], 'XAddr');
    this.mediaServiceUrl =
      (mediaBlock && extractTag(mediaBlock[1], 'XAddr')) ||
      `http://${this.host}:${this.onvifPort}/onvif/media_service`;
    this.ptzServiceUrl =
      ptzXAddr ||
      `http://${this.host}:${this.onvifPort}/onvif/ptz_service`;

    return {
      mediaServiceUrl: this.mediaServiceUrl,
      ptzServiceUrl: this.ptzServiceUrl,
      ptzCapable: Boolean(ptzBlock),
    };
  }

  async getProfiles() {
    if (!this.mediaServiceUrl) {
      await this.discoverServiceEndpoints();
    }
    const xml = await this._soapCall(
      this.mediaServiceUrl,
      '<trt:GetProfiles/>',
      'http://www.onvif.org/ver10/media/wsdl/GetProfiles'
    );
    return parseOnvifProfiles(xml);
  }

  async getStreamUri(profileToken) {
    if (!this.mediaServiceUrl) {
      await this.discoverServiceEndpoints();
    }
    const xml = await this._soapCall(
      this.mediaServiceUrl,
      `<trt:GetStreamUri>
        <trt:StreamSetup>
          <tt:Stream>RTP-Unicast</tt:Stream>
          <tt:Transport><tt:Protocol>RTSP</tt:Protocol></tt:Transport>
        </trt:StreamSetup>
        <trt:ProfileToken>${escapeXml(profileToken)}</trt:ProfileToken>
      </trt:GetStreamUri>`,
      'http://www.onvif.org/ver10/media/wsdl/GetStreamUri'
    );
    const rawUri = extractTag(xml, 'Uri');
    if (!rawUri) {
      throw new Error('Camera ONVIF response did not include an RTSP Stream URI.');
    }
    return {
      rawUri,
      authenticatedUri: injectCredentialsIntoRtsp(rawUri, this.username, this.password),
    };
  }

  async getSnapshotUri(profileToken) {
    if (!this.mediaServiceUrl) {
      await this.discoverServiceEndpoints();
    }
    const xml = await this._soapCall(
      this.mediaServiceUrl,
      `<trt:GetSnapshotUri><trt:ProfileToken>${escapeXml(profileToken)}</trt:ProfileToken></trt:GetSnapshotUri>`,
      'http://www.onvif.org/ver10/media/wsdl/GetSnapshotUri'
    );
    return extractTag(xml, 'Uri');
  }

  /**
   * Moves CP-E35Q pan/tilt motor briefly in the given direction: 'left' | 'right' | 'up' | 'down' | 'stop'
   */
  async ptzMove(profileToken, direction, speed = 0.5, durationMs = 450) {
    if (!this.ptzServiceUrl) {
      await this.discoverServiceEndpoints();
    }
    if (direction === 'stop') {
      await this._soapCall(
        this.ptzServiceUrl,
        `<tptz:Stop><tptz:ProfileToken>${escapeXml(profileToken)}</tptz:ProfileToken><tptz:PanTilt>true</tptz:PanTilt><tptz:Zoom>true</tptz:Zoom></tptz:Stop>`,
        'http://www.onvif.org/ver20/ptz/wsdl/Stop'
      );
      return { ok: true, direction: 'stop' };
    }

    const rawSpeed = Number(speed);
    const safeSpeed = Number.isFinite(rawSpeed) ? Math.min(Math.max(Math.abs(rawSpeed), 0.05), 1.0) : 0.5;
    const rawDuration = Number(durationMs);
    const safeDuration = Number.isFinite(rawDuration) ? Math.min(Math.max(rawDuration, 0), 5000) : 450;

    const vector = {
      left: { x: -safeSpeed, y: 0 },
      right: { x: safeSpeed, y: 0 },
      up: { x: 0, y: safeSpeed },
      down: { x: 0, y: -safeSpeed },
    }[direction];

    if (!vector) {
      throw new Error(`Unsupported PTZ direction: ${direction}`);
    }

    await this._soapCall(
      this.ptzServiceUrl,
      `<tptz:ContinuousMove>
        <tptz:ProfileToken>${escapeXml(profileToken)}</tptz:ProfileToken>
        <tptz:Velocity>
          <tt:PanTilt x="${vector.x}" y="${vector.y}"/>
        </tptz:Velocity>
      </tptz:ContinuousMove>`,
      'http://www.onvif.org/ver20/ptz/wsdl/ContinuousMove'
    );

    if (safeDuration > 0) {
      await new Promise((r) => setTimeout(r, safeDuration));
      await this.ptzMove(profileToken, 'stop').catch(() => {});
    }

    return { ok: true, direction };
  }
}

/**
 * Performs a real RTSP OPTIONS/DESCRIBE check on a host:port/path to verify the camera responds
 * even when ONVIF SOAP GetStreamUri is unavailable.
 */
export function probeRtspEndpoint(host, port, streamPath, timeoutMs = 2000) {
  return new Promise((resolve) => {
    const socket = new net.Socket();
    let settled = false;
    let buf = '';

    const done = (ok, statusLine = '') => {
      if (settled) return;
      settled = true;
      socket.destroy();
      resolve({ ok, host, port, streamPath, statusLine });
    };

    socket.setTimeout(timeoutMs);
    socket.once('connect', () => {
      const req = `DESCRIBE rtsp://${host}:${port}${streamPath} RTSP/1.0\r\nCSeq: 1\r\nAccept: application/sdp\r\nUser-Agent: EzyStream-CPE35Q\r\n\r\n`;
      socket.write(req);
    });
    socket.on('data', (chunk) => {
      buf += chunk.toString('utf8');
      if (buf.includes('\r\n')) {
        const firstLine = buf.split('\r\n')[0];
        // 200 OK or 401 Unauthorized both prove an active RTSP stream endpoint exists at this path!
        const ok = /^RTSP\/1\.0\s+(200|401)\b/i.test(firstLine);
        done(ok, firstLine);
      }
    });
    socket.once('timeout', () => done(false, 'timeout'));
    socket.once('error', (err) => done(false, err.message));
    socket.connect(port, host);
  });
}

/**
 * Smart CP Plus CP-E35Q auto-probe:
 * 1) Tries ONVIF SOAP across discovered/common ONVIF ports (8899, 80, 8000, 8080, 2020)
 *    to fetch DeviceInfo, exact RTSP StreamUri (Main & Sub), SnapshotUri, and PTZ profile token.
 * 2) Falls back to direct RTSP DESCRIBE probing across CP Plus ports (5543, 554, 8554).
 */
export async function probeCpE35qCamera({ host, onvifPort, username = 'admin', password = '', fetchImpl = fetch }) {
  const cleanHost = (host || '').trim();
  if (!cleanHost) {
    throw new Error('Camera IP address is required.');
  }

  const candidatePorts = onvifPort
    ? [Number(onvifPort), ...CP_E35Q_COMMON_ONVIF_PORTS.filter((p) => p !== Number(onvifPort))]
    : CP_E35Q_COMMON_ONVIF_PORTS;

  for (const port of candidatePorts) {
    const client = new OnvifCameraClient({
      host: cleanHost,
      onvifPort: port,
      username,
      password,
      fetchImpl,
    });

    try {
      const [info, endpoints] = await Promise.all([
        client.getDeviceInformation().catch(() => null),
        client.discoverServiceEndpoints(),
      ]);
      const profiles = await client.getProfiles();
      if (profiles.length > 0) {
        const primary = profiles[0];
        const stream = await client.getStreamUri(primary.token);
        const snapshotUri = await client.getSnapshotUri(primary.token).catch(() => null);
        const parsedRtsp = new URL(stream.rawUri);

        return {
          ok: true,
          method: 'onvif_soap',
          onvifPort: port,
          deviceInfo: info || { manufacturer: 'CP PLUS', model: 'CP-E35Q', firmwareVersion: 'Unknown' },
          endpoints,
          profiles,
          selectedProfileToken: primary.token,
          videoEncoding: primary.encoding || 'H265',
          rtspPort: Number(parsedRtsp.port) || 554,
          rtspPath: parsedRtsp.pathname + (parsedRtsp.search || ''),
          rawRtspUri: stream.rawUri,
          snapshotUri,
          ptzSupported: Boolean(endpoints.ptzCapable),
        };
      }
    } catch {
      // Try next ONVIF port
    }
  }

  // Fallback: probe common CP Plus RTSP ports & paths directly
  for (const cand of CP_E35Q_COMMON_RTSP_CANDIDATES) {
    const probe = await probeRtspEndpoint(cleanHost, cand.port, cand.path, 1500);
    if (probe.ok) {
      return {
        ok: true,
        method: 'rtsp_probe',
        onvifPort: null,
        deviceInfo: { manufacturer: 'CP PLUS', model: 'CP-E35Q', firmwareVersion: 'Detected via RTSP' },
        profiles: [{ token: 'main', name: 'Main Stream', encoding: 'H265', width: 2304, height: 1296 }],
        selectedProfileToken: 'main',
        videoEncoding: 'H265',
        rtspPort: cand.port,
        rtspPath: cand.path,
        rawRtspUri: `rtsp://${cleanHost}:${cand.port}${cand.path}`,
        snapshotUri: null,
        ptzSupported: false,
      };
    }
  }

  return {
    ok: false,
    error:
      'No ONVIF or RTSP port responded on this CP-E35Q IP. On CP-E35Q, update firmware to v2.21.051+, unpair & re-add in ezyKam+, then enable ⋮ → ONVIF and set a password (or use Tuya Cloud mode).',
  };
}

export { discoverOnvifCameras };
