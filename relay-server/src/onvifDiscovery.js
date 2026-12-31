import dgram from 'node:dgram';
import crypto from 'node:crypto';
import net from 'node:net';

const MULTICAST_ADDR = '239.255.255.250';
const ONVIF_PORT = 3702;

/**
 * Builds an ONVIF WS-Discovery Probe XML message.
 */
export function buildOnvifProbeXml(messageId = `uuid:${crypto.randomUUID()}`) {
  return `<?xml version="1.0" encoding="UTF-8"?>
<e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
            xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
            xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
            xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
  <e:Header>
    <w:MessageID>${messageId}</w:MessageID>
    <w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
    <w:Action a:mustUnderstand="true" xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
  </e:Header>
  <e:Body>
    <d:Probe>
      <d:Types>dn:NetworkVideoTransmitter</d:Types>
    </d:Probe>
  </e:Body>
</e:Envelope>`;
}

/**
 * Extracts XAddrs and hardware/name scopes from a WS-Discovery ProbeMatch XML response.
 */
export function parseOnvifProbeMatch(xml, remoteIp = '') {
  const xaddrsMatch = xml.match(/<[^>]*XAddrs[^>]*>([^<]+)<\/[^>]*XAddrs>/i);
  const scopesMatch = xml.match(/<[^>]*Scopes[^>]*>([^<]+)<\/[^>]*Scopes>/i);

  const xaddrs = xaddrsMatch ? xaddrsMatch[1].trim().split(/\s+/).filter(Boolean) : [];
  const scopes = scopesMatch ? scopesMatch[1].trim().split(/\s+/).filter(Boolean) : [];

  let host = remoteIp;
  let onvifPort = 80;
  for (const addr of xaddrs) {
    try {
      const parsed = new URL(addr);
      if (parsed.hostname) {
        host = parsed.hostname;
        onvifPort = parsed.port ? Number(parsed.port) : 80;
        break;
      }
    } catch {
      // ignore malformed XAddr
    }
  }

  const safeDecode = (val) => {
    try {
      return decodeURIComponent(val);
    } catch {
      return val;
    }
  };

  let name = 'ONVIF Camera';
  let hardware = '';
  for (const scope of scopes) {
    const nameMatch = scope.match(/onvif:\/\/www\.onvif\.org\/name\/(.+)/i);
    if (nameMatch) name = safeDecode(nameMatch[1].replace(/_/g, ' '));
    const hwMatch = scope.match(/onvif:\/\/www\.onvif\.org\/hardware\/(.+)/i);
    if (hwMatch) hardware = safeDecode(hwMatch[1]);
  }

  return {
    host,
    onvifPort,
    suggestedRtspPort: 5543, // CP Plus ezyKam+ default RTSP port
    suggestedRtspPath: '/live/channel0',
    name,
    hardware,
    xaddrs,
  };
}

/**
 * Broadcasts an ONVIF WS-Discovery probe on the local LAN to find CP Plus ezyKam+ and other ONVIF cameras.
 */
export async function discoverOnvifCameras(timeoutMs = 2500) {
  return new Promise((resolve) => {
    const found = new Map();
    const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });

    const finish = () => {
      try {
        socket.close();
      } catch {
        // already closed
      }
      resolve(Array.from(found.values()));
    };

    const timer = setTimeout(finish, timeoutMs);

    socket.on('error', () => {
      clearTimeout(timer);
      finish();
    });

    socket.on('message', (msg, rinfo) => {
      const text = msg.toString('utf8');
      if (!/ProbeMatch/i.test(text)) return;
      const parsed = parseOnvifProbeMatch(text, rinfo.address);
      if (parsed.host) {
        found.set(parsed.host, parsed);
      }
    });

    socket.bind(() => {
      try {
        socket.setBroadcast(true);
        const probe = Buffer.from(buildOnvifProbeXml(), 'utf8');
        socket.send(probe, 0, probe.length, ONVIF_PORT, MULTICAST_ADDR);
      } catch {
        clearTimeout(timer);
        finish();
      }
    });
  });
}

/**
 * Builds the RTSP URL for an ezyKam+ camera from structured fields or a custom URL.
 */
export function buildRtspUrl(camera) {
  if (camera.customRtspUrl && /^rtsp:\/\//i.test(camera.customRtspUrl.trim())) {
    return camera.customRtspUrl.trim();
  }
  const host = (camera.host || '').trim();
  if (!host) {
    throw new Error('Camera IP address or custom RTSP URL is required.');
  }
  const port = Number(camera.port) || 5543;
  const user = encodeURIComponent(camera.username || 'admin');
  const pass = encodeURIComponent(camera.password || '');
  const rawPath = (camera.streamPath || '/live/channel0').trim();
  const streamPath = rawPath.startsWith('/') ? rawPath : `/${rawPath}`;
  const auth = pass ? `${user}:${pass}@` : user ? `${user}@` : '';
  return `rtsp://${auth}${host}:${port}${streamPath}`;
}

/**
 * Checks basic TCP reachability of a camera host:port before launching FFmpeg.
 */
export function probeTcpPort(host, port, timeoutMs = 3000) {
  return new Promise((resolve) => {
    const socket = new net.Socket();
    let settled = false;

    const done = (reachable, error = null) => {
      if (settled) return;
      settled = true;
      socket.destroy();
      resolve({ reachable, host, port, error });
    };

    socket.setTimeout(timeoutMs);
    socket.once('connect', () => done(true));
    socket.once('timeout', () => done(false, 'Connection timed out'));
    socket.once('error', (err) => done(false, err.message));
    socket.connect(port, host);
  });
}
