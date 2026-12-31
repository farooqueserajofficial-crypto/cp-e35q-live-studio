import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import EventEmitter from 'node:events';
import { parseOnvifProbeMatch, buildRtspUrl } from '../src/onvifDiscovery.js';
import {
  buildWsSecurityHeader,
  parseOnvifProfiles,
  probeCpE35qCamera,
} from '../src/onvifClient.js';
import { TuyaCloudClient } from '../src/tuyaClient.js';
import { formatSessionTitle } from '../src/youtubeClient.js';
import { buildFfmpegArgs, computeSessionTimeoutMs, StreamManager } from '../src/streamManager.js';
import { StateStore } from '../src/store.js';
import { createRelayApp } from '../src/index.js';

function createFakeProcess() {
  const proc = new EventEmitter();
  proc.stderr = new EventEmitter();
  proc.stdout = new EventEmitter();
  proc.killed = false;
  proc.kill = (sig = 'SIGTERM') => {
    proc.killed = true;
    proc.signal = sig;
    queueMicrotask(() => proc.emit('exit', 0, sig));
  };
  return proc;
}

function makeTempDir() {
  return fs.mkdtempSync(path.join(os.tmpdir(), 'ezystream-test-'));
}

test('ONVIF probe match parser extracts IP, name, and CP Plus RTSP defaults', () => {
  const sampleXml = `
    <SOAP-ENV:Envelope>
      <SOAP-ENV:Body>
        <d:ProbeMatches>
          <d:ProbeMatch>
            <d:Scopes>onvif://www.onvif.org/name/CP_Plus_CP-E35Q onvif://www.onvif.org/hardware/CP-E35Q</d:Scopes>
            <d:XAddrs>http://192.168.1.42:8899/onvif/device_service</d:XAddrs>
          </d:ProbeMatch>
        </d:ProbeMatches>
      </SOAP-ENV:Body>
    </SOAP-ENV:Envelope>`;

  const parsed = parseOnvifProbeMatch(sampleXml, '192.168.1.42');
  assert.equal(parsed.host, '192.168.1.42');
  assert.equal(parsed.onvifPort, 8899);
  assert.equal(parsed.name, 'CP Plus CP-E35Q');
  assert.equal(parsed.hardware, 'CP-E35Q');
});

test('ONVIF WS-Security header builds valid SHA-1 PasswordDigest XML', () => {
  const header = buildWsSecurityHeader('admin', 'secret123', '2026-12-30T00:00:00Z', Buffer.alloc(16, 1));
  assert.match(header, /<Username>admin<\/Username>/);
  assert.match(header, /PasswordDigest/);
  assert.match(header, /<Created[^>]*>2026-12-30T00:00:00Z<\/Created>/);
});

test('parseOnvifProfiles parses CP-E35Q 3MP H.265 profile correctly', () => {
  const xml = `
    <trt:GetProfilesResponse>
      <trt:Profiles token="profile_main">
        <tt:Name>MainStream</tt:Name>
        <tt:VideoEncoderConfiguration>
          <tt:Encoding>H265</tt:Encoding>
          <tt:Resolution><tt:Width>2304</tt:Width><tt:Height>1296</tt:Height></tt:Resolution>
        </tt:VideoEncoderConfiguration>
      </trt:Profiles>
    </trt:GetProfilesResponse>`;
  const profiles = parseOnvifProfiles(xml);
  assert.equal(profiles.length, 1);
  assert.equal(profiles[0].token, 'profile_main');
  assert.equal(profiles[0].encoding, 'H265');
  assert.equal(profiles[0].width, 2304);
  assert.equal(profiles[0].height, 1296);
});

test('probeCpE35qCamera auto-discovers CP-E35Q firmware, H.265 stream URI, snapshot URI, and PTZ', async () => {
  const fakeFetch = async (_url, init) => {
    const body = String(init.body || '');
    if (body.includes('GetDeviceInformation')) {
      return {
        ok: true,
        text: async () =>
          '<tds:GetDeviceInformationResponse><tds:Manufacturer>CP PLUS</tds:Manufacturer><tds:Model>CP-E35Q</tds:Model><tds:FirmwareVersion>v2.21.051</tds:FirmwareVersion></tds:GetDeviceInformationResponse>',
      };
    }
    if (body.includes('GetCapabilities')) {
      return {
        ok: true,
        text: async () =>
          '<tds:GetCapabilitiesResponse><tt:Media><tt:XAddr>http://192.168.1.42:8899/onvif/media</tt:XAddr></tt:Media><tt:PTZ><tt:XAddr>http://192.168.1.42:8899/onvif/ptz</tt:XAddr></tt:PTZ></tds:GetCapabilitiesResponse>',
      };
    }
    if (body.includes('GetProfiles')) {
      return {
        ok: true,
        text: async () =>
          '<trt:GetProfilesResponse><trt:Profiles token="main_0"><tt:Name>CP-E35Q Main</tt:Name><tt:Encoding>H265</tt:Encoding><tt:Width>2304</tt:Width><tt:Height>1296</tt:Height></trt:Profiles></trt:GetProfilesResponse>',
      };
    }
    if (body.includes('GetStreamUri')) {
      return {
        ok: true,
        text: async () =>
          '<trt:GetStreamUriResponse><tt:MediaUri><tt:Uri>rtsp://192.168.1.42:5543/live/channel0</tt:Uri></tt:MediaUri></trt:GetStreamUriResponse>',
      };
    }
    if (body.includes('GetSnapshotUri')) {
      return {
        ok: true,
        text: async () =>
          '<trt:GetSnapshotUriResponse><tt:MediaUri><tt:Uri>http://192.168.1.42:8899/snapshot.jpg</tt:Uri></tt:MediaUri></trt:GetSnapshotUriResponse>',
      };
    }
    return { ok: false, status: 404, statusText: 'Not Found', text: async () => '' };
  };

  const result = await probeCpE35qCamera({
    host: '192.168.1.42',
    onvifPort: 8899,
    username: 'admin',
    password: 'pw',
    fetchImpl: fakeFetch,
  });

  assert.equal(result.ok, true);
  assert.equal(result.method, 'onvif_soap');
  assert.equal(result.deviceInfo.model, 'CP-E35Q');
  assert.equal(result.deviceInfo.firmwareVersion, 'v2.21.051');
  assert.equal(result.rtspPort, 5543);
  assert.equal(result.rtspPath, '/live/channel0');
  assert.equal(result.videoEncoding, 'H265');
  assert.equal(result.ptzSupported, true);
});

test('buildRtspUrl formats ezyKam+ credentials and default channel0 path', () => {
  const url = buildRtspUrl({
    host: '192.168.1.55',
    port: 5543,
    username: 'admin',
    password: 'p@ss#word',
    streamPath: '/live/channel0',
  });
  assert.equal(url, 'rtsp://admin:p%40ss%23word@192.168.1.55:5543/live/channel0');
});

test('TuyaCloudClient signs requests with HMAC-SHA256 and allocates RTSP stream', async () => {
  const calls = [];
  const fakeFetch = async (url, init) => {
    calls.push({ url, headers: init.headers, body: init.body });
    if (url.includes('/v1.0/token')) {
      return {
        ok: true,
        json: async () => ({ success: true, result: { access_token: 'tok-123', expire_time: 7200 } }),
      };
    }
    return {
      ok: true,
      json: async () => ({
        success: true,
        result: { url: 'rtsp://stream.tuyain.com:554/live/device-abc' },
      }),
    };
  };

  const client = new TuyaCloudClient({
    endpoint: 'https://openapi.tuyain.com',
    accessId: 'acc-id',
    accessSecret: 'acc-secret',
    fetchImpl: fakeFetch,
  });

  const allocated = await client.allocateCameraStream('device-abc', 'rtsp');
  assert.equal(allocated.url, 'rtsp://stream.tuyain.com:554/live/device-abc');
  assert.equal(calls.length, 2);
  assert.equal(calls[1].headers.sign_method, 'HMAC-SHA256');
});

test('buildFfmpegArgs transcodes CP-E35Q H.265 -> H.264 (2s GOP @ 20fps) and G.711A -> AAC for YouTube RTMP', () => {
  const args = buildFfmpegArgs({
    inputUrl: 'rtsp://admin:1234@192.168.1.20:5543/live/channel0',
    rtmpUrl: 'rtmp://a.rtmp.youtube.com/live2/test-key',
    videoCodec: 'h265_to_h264',
    qualityPreset: '1080p',
  });
  assert.ok(args.includes('-rtsp_transport'));
  assert.ok(args.includes('tcp'));
  assert.ok(args.includes('libx264'));
  assert.ok(args.includes('-g'));
  assert.ok(args.includes('40'));
  assert.ok(args.includes('aac'));
  assert.equal(args[args.length - 1], 'rtmp://a.rtmp.youtube.com/live2/test-key');

  const copyArgs = buildFfmpegArgs({
    inputUrl: 'rtsp://admin:1234@192.168.1.20:5543/live/channel0',
    rtmpUrl: 'rtmp://a.rtmp.youtube.com/live2/test-key',
    videoCodec: 'copy',
  });
  assert.ok(copyArgs.includes('copy'));
});

test('computeSessionTimeoutMs defaults to 24 hours and supports midnight alignment', () => {
  assert.equal(computeSessionTimeoutMs({ sessionDurationHours: 24, alignToMidnight: false }), 24 * 3600 * 1000);
  const now = new Date(2026, 11, 30, 23, 0, 0, 0);
  assert.equal(computeSessionTimeoutMs({ alignToMidnight: true }, now), 3600 * 1000);
});

test('StreamManager enforces camera consent and rotates 24h sessions cleanly without intermixing', async () => {
  const dir = makeTempDir();
  const store = new StateStore(dir);

  const createdBroadcasts = [];
  const completedBroadcasts = [];
  const fakeYouTube = {
    isOAuthConfigured: () => true,
    createSessionBroadcast: async ({ title }) => {
      const id = `bc-${createdBroadcasts.length + 1}`;
      createdBroadcasts.push({ id, title });
      return {
        broadcastId: id,
        streamId: `st-${createdBroadcasts.length}`,
        watchUrl: `https://www.youtube.com/watch?v=${id}`,
        rtmpUrl: `rtmp://a.rtmp.youtube.com/live2/key-${id}`,
      };
    },
    completeBroadcast: async (id) => {
      completedBroadcasts.push(id);
    },
  };

  const spawned = [];
  const manager = new StreamManager({
    store,
    youtubeClient: fakeYouTube,
    spawnFn: (_bin, args) => {
      const p = createFakeProcess();
      spawned.push({ args, proc: p });
      return p;
    },
    sleepFn: async () => {},
  });

  await assert.rejects(() => manager.connect(), /consent/i);

  store.updateCamera({
    consentGranted: true,
    cameraName: 'CP-E35Q Hall',
    sourceType: 'onvif_rtsp',
    host: '192.168.1.99',
    port: 5543,
    username: 'admin',
    password: 'secret',
  });
  store.updateYouTube({
    mode: 'youtube_api',
    sessionDurationHours: 24,
    autoRotate: true,
  });

  const s1 = await manager.connect();
  assert.equal(s1.status, 'live');
  assert.equal(s1.cameraModel, 'CP-E35Q');
  assert.match(s1.codecPipeline, /H\.265 → H\.264/);
  assert.equal(s1.currentSession.sessionNumber, 1);

  const s2 = await manager.rotateSessionNow('scheduled_24h_rotation');
  assert.equal(s2.status, 'live');
  assert.equal(s2.currentSession.sessionNumber, 2);
  assert.deepEqual(completedBroadcasts, ['bc-1']);
  assert.equal(spawned[0].proc.killed, true);

  const s3 = await manager.disconnect();
  assert.equal(s3.status, 'disconnected');
  assert.deepEqual(completedBroadcasts, ['bc-1', 'bc-2']);

  fs.rmSync(dir, { recursive: true, force: true });
});

test('Express API serves CP-E35Q Studio Web UI, enforces Pairing PIN, and exposes logs', async () => {
  const dir = makeTempDir();
  const { app } = createRelayApp({
    dataDir: dir,
    pairingPin: '2468',
    spawnFn: () => createFakeProcess(),
    sleepFn: async () => {},
  });

  const server = await new Promise((resolve) => {
    const s = app.listen(0, '127.0.0.1', () => resolve(s));
  });
  const base = `http://127.0.0.1:${server.address().port}`;

  try {
    const html = await fetch(`${base}/`).then((r) => r.text());
    assert.match(html, /CP-E35Q Live Studio/);

    const health = await fetch(`${base}/api/health`).then((r) => r.json());
    assert.equal(health.ok, true);
    assert.equal(health.cameraModel, 'CP-E35Q');

    const unauth = await fetch(`${base}/api/config`);
    assert.equal(unauth.status, 401);

    const headers = { 'Content-Type': 'application/json', 'x-pairing-pin': '2468' };
    await fetch(`${base}/api/camera`, {
      method: 'PUT',
      headers,
      body: JSON.stringify({
        consentGranted: true,
        cameraName: 'CP-E35Q Shop',
        sourceType: 'onvif_rtsp',
        host: '192.168.1.77',
        password: 'mypassword',
      }),
    });

    await fetch(`${base}/api/youtube`, {
      method: 'PUT',
      headers,
      body: JSON.stringify({
        mode: 'stream_key',
        streamKey: 'yt-live-key-9999',
        sessionDurationHours: 24,
      }),
    });

    const conn = await fetch(`${base}/api/stream/connect`, { method: 'POST', headers }).then((r) => r.json());
    assert.equal(conn.ok, true);
    assert.equal(conn.status.status, 'live');

    const logsRes = await fetch(`${base}/api/logs`, { headers }).then((r) => r.json());
    assert.ok(Array.isArray(logsRes.logs) && logsRes.logs.length > 0);

    const disc = await fetch(`${base}/api/stream/disconnect`, { method: 'POST', headers }).then((r) => r.json());
    assert.equal(disc.status.status, 'disconnected');
  } finally {
    server.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('formatSessionTitle formats camera name, ISO date, and session number', () => {
  const title = formatSessionTitle('{cameraName} - {date} (Session #{sessionNumber})', {
    cameraName: 'CP-E35Q Roof',
    sessionNumber: 7,
    date: new Date(2026, 11, 30),
  });
  assert.equal(title, 'CP-E35Q Roof - 2026-12-30 (Session #7)');
});

test('Regression: parseOnvifProbeMatch handles malformed percent encoding safely', () => {
  const xml = `
    <d:ProbeMatch>
      <d:Scopes>onvif://www.onvif.org/name/Cam_100%_HD onvif://www.onvif.org/hardware/CP%ZZ</d:Scopes>
      <d:XAddrs>http://192.168.1.88:8899/onvif/device_service</d:XAddrs>
    </d:ProbeMatch>`;
  const parsed = parseOnvifProbeMatch(xml, '192.168.1.88');
  assert.equal(parsed.host, '192.168.1.88');
  assert.equal(parsed.name, 'Cam 100% HD');
  assert.equal(parsed.hardware, 'CP%ZZ');
});

test('Regression: probeCpE35qCamera unescapes XML entities in GetStreamUri and accurately detects absent PTZ', async () => {
  const fakeFetch = async (_url, init) => {
    const body = String(init.body || '');
    if (body.includes('GetDeviceInformation')) {
      return { ok: true, text: async () => '<tds:Model>CP-E35Q</tds:Model>' };
    }
    if (body.includes('GetCapabilities')) {
      return {
        ok: true,
        text: async () => '<tt:Media><tt:XAddr>http://192.168.1.42:8899/onvif/media</tt:XAddr></tt:Media>',
      };
    }
    if (body.includes('GetProfiles')) {
      return {
        ok: true,
        text: async () => '<trt:Profiles token="p0"><tt:Encoding>H265</tt:Encoding></trt:Profiles>',
      };
    }
    if (body.includes('GetStreamUri')) {
      return {
        ok: true,
        text: async () => '<tt:Uri>rtsp://192.168.1.42:5543/live/channel0?ch=1&amp;sub=0</tt:Uri>',
      };
    }
    return { ok: false, status: 404, statusText: 'Not Found', text: async () => '' };
  };

  const result = await probeCpE35qCamera({
    host: '192.168.1.42',
    onvifPort: 8899,
    username: 'admin',
    password: 'pw',
    fetchImpl: fakeFetch,
  });
  assert.equal(result.ok, true);
  assert.equal(result.rtspPath, '/live/channel0?ch=1&sub=0');
  assert.equal(result.ptzSupported, false);
});

test('Regression: status API redacts _rtmpUrl, masks short stream keys, and rejects invalid OAuth state', async () => {
  const dir = makeTempDir();
  const { app, store } = createRelayApp({
    dataDir: dir,
    spawnFn: () => createFakeProcess(),
    sleepFn: async () => {},
  });

  store.updateCamera({ consentGranted: true, host: '192.168.1.50', password: 'pw' });
  store.updateYouTube({ mode: 'stream_key', streamKey: 'shortkey' });
  assert.equal(store.getSanitizedConfig().youtube.streamKey, '********');

  const server = await new Promise((resolve) => {
    const s = app.listen(0, '127.0.0.1', () => resolve(s));
  });
  const base = `http://127.0.0.1:${server.address().port}`;

  try {
    const conn = await fetch(`${base}/api/stream/connect`, { method: 'POST' }).then((r) => r.json());
    assert.equal(conn.ok, true);
    assert.equal(conn.status.currentSession._rtmpUrl, undefined);

    const status = await fetch(`${base}/api/stream/status`).then((r) => r.json());
    assert.equal(status.currentSession._rtmpUrl, undefined);
    assert.equal(typeof status.recentSessions[0].elapsedSeconds, 'number');

    const badOauth = await fetch(`${base}/api/youtube/oauth/callback?code=abc&state=forged`);
    assert.equal(badOauth.status, 400);

    await fetch(`${base}/api/stream/disconnect`, { method: 'POST' });
  } finally {
    server.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
