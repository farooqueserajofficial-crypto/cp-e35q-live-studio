import express from 'express';
import cors from 'cors';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { StateStore } from './store.js';
import { discoverOnvifCameras, buildRtspUrl, probeTcpPort } from './onvifDiscovery.js';
import { OnvifCameraClient, probeCpE35qCamera } from './onvifClient.js';
import { TuyaCloudClient } from './tuyaClient.js';
import { YouTubeLiveClient } from './youtubeClient.js';
import { StreamManager } from './streamManager.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_DIR = path.resolve(__dirname, '../public');
const ENV_FILE = path.resolve(__dirname, '../.env');

function loadDotEnv(filePath = ENV_FILE) {
  if (!fs.existsSync(filePath)) return;
  try {
    const content = fs.readFileSync(filePath, 'utf8');
    for (const rawLine of content.split(/\r?\n/)) {
      const line = rawLine.trim();
      if (!line || line.startsWith('#')) continue;
      const eq = line.indexOf('=');
      if (eq <= 0) continue;
      const key = line.slice(0, eq).trim();
      let val = line.slice(eq + 1).trim();
      if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
        val = val.slice(1, -1);
      }
      if (key && process.env[key] === undefined) {
        process.env[key] = val;
      }
    }
  } catch {
    // ignore unreadable .env
  }
}

function escapeHtml(str) {
  return String(str ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

export function createRelayApp(options = {}) {
  const dataDir = options.dataDir || process.env.DATA_DIR || './data';
  const pairingPin = options.pairingPin ?? (process.env.PAIRING_PIN || '').trim();
  const publicBaseUrl = (options.publicBaseUrl || process.env.PUBLIC_BASE_URL || 'http://localhost:8787').replace(/\/+$/, '');

  const store = options.store || new StateStore(dataDir);
  const youtubeClient =
    options.youtubeClient ||
    new YouTubeLiveClient({
      clientId: process.env.YOUTUBE_CLIENT_ID || '',
      clientSecret: process.env.YOUTUBE_CLIENT_SECRET || '',
      redirectUri: `${publicBaseUrl}/api/youtube/oauth/callback`,
      store,
    });

  const streamManager =
    options.streamManager ||
    new StreamManager({
      store,
      youtubeClient,
      ffmpegPath: options.ffmpegPath || process.env.FFMPEG_PATH || 'ffmpeg',
      spawnFn: options.spawnFn,
      tuyaFactory: options.tuyaFactory,
      sleepFn: options.sleepFn,
    });

  const app = express();
  app.use(cors());
  app.use(express.json({ limit: '256kb' }));
  app.use(express.static(PUBLIC_DIR));

  // Optional Pairing PIN check for /api/* routes except health & OAuth callback
  app.use('/api', (req, res, next) => {
    if (!pairingPin) return next();
    if (req.path === '/health' || req.path === '/youtube/oauth/callback') return next();
    const provided = req.header('x-pairing-pin') || req.query.pin || '';
    if (String(provided) !== String(pairingPin)) {
      return res.status(401).json({ error: 'Invalid or missing Pairing PIN (x-pairing-pin header).' });
    }
    return next();
  });

  app.get('/api/health', (_req, res) => {
    res.json({
      ok: true,
      service: 'cp-e35q-live-studio-relay',
      cameraModel: store.getState().camera.cameraModel || 'CP-E35Q',
      pinRequired: Boolean(pairingPin),
      oauthConfigured: youtubeClient.isOAuthConfigured(),
      status: streamManager.getStatus().status,
      serverTime: new Date().toISOString(),
    });
  });

  const getEnrichedRecentSessions = (statusObj) => {
    const active = statusObj?.currentSession;
    return store.getSanitizedConfig().recentSessions.map((s) =>
      active && s.id === active.id
        ? { ...s, elapsedSeconds: active.elapsedSeconds, remainingSeconds: active.remainingSeconds }
        : s
    );
  };

  app.get('/api/config', (_req, res) => {
    const status = streamManager.getStatus();
    const config = store.getSanitizedConfig();
    config.recentSessions = getEnrichedRecentSessions(status);
    res.json({
      config,
      status,
      oauthConfigured: youtubeClient.isOAuthConfigured(),
    });
  });

  app.put('/api/camera', (req, res) => {
    const updated = store.updateCamera(req.body || {});
    streamManager.log('info', `Updated camera config (${updated.cameraName}, ${updated.sourceType}, ${updated.videoCodec}).`);
    res.json({
      ok: true,
      camera: store.getSanitizedConfig().camera,
      consentGranted: updated.consentGranted,
    });
  });

  app.post('/api/camera/discover', async (req, res) => {
    try {
      const timeoutMs = Math.min(Math.max(Number(req.body?.timeoutMs) || 2500, 500), 8000);
      const cameras = await discoverOnvifCameras(timeoutMs);
      res.json({ ok: true, cameras });
    } catch (err) {
      res.status(500).json({ ok: false, error: err.message });
    }
  });

  /**
   * Smart CP-E35Q ONVIF SOAP probe: auto-detects firmware version, exact RTSP port & path
   * via GetStreamUri, video codec (H.265/H.264), snapshot URI, and PTZ profile token.
   */
  app.post('/api/camera/probe', async (req, res) => {
    try {
      const merged = { ...store.getState().camera, ...(req.body || {}) };
      if (merged.password === '********') {
        merged.password = store.getState().camera.password;
      }
      const result = await probeCpE35qCamera({
        host: merged.host,
        onvifPort: merged.onvifPort,
        username: merged.username,
        password: merged.password,
      });

      if (result.ok && req.body?.autoSave !== false) {
        const isH265 = /265|hevc/i.test(result.videoEncoding || 'H265');
        store.updateCamera({
          host: merged.host,
          username: merged.username,
          password: merged.password,
          onvifPort: result.onvifPort || merged.onvifPort,
          port: result.rtspPort,
          streamPath: result.rtspPath,
          onvifProfileToken: result.selectedProfileToken || '',
          snapshotUri: result.snapshotUri || '',
          ptzSupported: result.ptzSupported,
          firmwareVersion: result.deviceInfo?.firmwareVersion || '',
          videoCodec: isH265 ? 'h265_to_h264' : 'copy',
        });
      }

      return res.status(result.ok ? 200 : 400).json(result);
    } catch (err) {
      return res.status(400).json({ ok: false, error: err.message });
    }
  });

  app.post('/api/camera/test', async (req, res) => {
    try {
      const mergedCamera = { ...store.getState().camera, ...(req.body || {}) };
      if (mergedCamera.password === '********') {
        mergedCamera.password = store.getState().camera.password;
      }
      if (mergedCamera.tuyaAccessSecret === '********') {
        mergedCamera.tuyaAccessSecret = store.getState().camera.tuyaAccessSecret;
      }

      if (mergedCamera.sourceType === 'tuya_cloud') {
        const tuya = new TuyaCloudClient({
          endpoint: mergedCamera.tuyaEndpoint,
          accessId: mergedCamera.tuyaAccessId,
          accessSecret: mergedCamera.tuyaAccessSecret,
        });
        const allocated = await tuya.allocateCameraStream(
          mergedCamera.tuyaDeviceId,
          mergedCamera.tuyaStreamType
        );
        return res.json({
          ok: true,
          sourceType: 'tuya_cloud',
          message: 'Tuya Cloud CP-E35Q stream allocated successfully.',
          streamType: allocated.streamType,
        });
      }

      const rtspUrl = buildRtspUrl(mergedCamera);
      const parsed = new URL(rtspUrl);
      const probe = await probeTcpPort(parsed.hostname, Number(parsed.port) || 5543, 3000);
      return res.json({
        ok: probe.reachable,
        sourceType: 'onvif_rtsp',
        host: probe.host,
        port: probe.port,
        message: probe.reachable
          ? `CP-E35Q reachable at ${probe.host}:${probe.port}`
          : `CP-E35Q not reachable at ${probe.host}:${probe.port} (${probe.error})`,
      });
    } catch (err) {
      return res.status(400).json({ ok: false, error: err.message });
    }
  });

  app.post('/api/camera/ptz', async (req, res) => {
    try {
      const { direction = 'stop', speed = 0.5, durationMs = 450 } = req.body || {};
      const cam = store.getState().camera;
      if (cam.sourceType !== 'onvif_rtsp' || !cam.host) {
        return res.status(400).json({ ok: false, error: 'ONVIF PTZ requires a configured CP-E35Q LAN IP.' });
      }
      const client = new OnvifCameraClient({
        host: cam.host,
        onvifPort: cam.onvifPort || 8899,
        username: cam.username,
        password: cam.password,
      });
      const profileToken = cam.onvifProfileToken || (await client.getProfiles())[0]?.token;
      if (!profileToken) {
        return res.status(400).json({ ok: false, error: 'No ONVIF media profile found for PTZ.' });
      }
      const moved = await client.ptzMove(profileToken, direction, Number(speed), Number(durationMs));
      return res.json(moved);
    } catch (err) {
      return res.status(400).json({ ok: false, error: err.message });
    }
  });

  app.get('/api/camera/snapshot', async (_req, res) => {
    try {
      const jpg = await streamManager.captureSnapshotBuffer();
      res.setHeader('Content-Type', 'image/jpeg');
      res.setHeader('Cache-Control', 'no-store');
      res.send(jpg);
    } catch (err) {
      res.status(503).json({ ok: false, error: err.message });
    }
  });

  app.put('/api/youtube', (req, res) => {
    store.updateYouTube(req.body || {});
    res.json({
      ok: true,
      youtube: store.getSanitizedConfig().youtube,
    });
  });

  app.get('/api/youtube/oauth/start', (_req, res) => {
    try {
      const url = youtubeClient.buildAuthUrl();
      res.redirect(url);
    } catch (err) {
      res.status(400).json({ ok: false, error: err.message });
    }
  });

  app.get('/api/youtube/oauth/callback', async (req, res) => {
    const code = String(req.query.code || '');
    const state = String(req.query.state || '');
    if (!code) {
      return res.status(400).type('text/plain').send('Missing OAuth authorization code.');
    }
    if (typeof youtubeClient.consumeOAuthState === 'function' && !youtubeClient.consumeOAuthState(state)) {
      return res.status(400).type('text/plain').send('Invalid or expired OAuth state. Please start YouTube sign-in again.');
    }
    try {
      const tokens = await youtubeClient.exchangeCodeForTokens(code);
      store.updateYouTube({ mode: 'youtube_api' });
      res.type('html').send(
        `<html><body style="font-family:system-ui,sans-serif;background:#090d16;color:#f8fafc;padding:32px">
          <h2>YouTube Channel Connected!</h2>
          <p>Channel: <strong>${escapeHtml(tokens.channelTitle || 'Authorized Account')}</strong></p>
          <p>You can return to CP-E35Q Live Studio and tap Connect.</p>
        </body></html>`
      );
    } catch (err) {
      res.status(500).type('text/plain').send(`YouTube authorization failed: ${err.message}`);
    }
  });

  app.get('/api/stream/status', (_req, res) => {
    const status = streamManager.getStatus();
    res.json({
      ...status,
      recentSessions: getEnrichedRecentSessions(status),
    });
  });

  app.post('/api/stream/connect', async (_req, res) => {
    try {
      const status = await streamManager.connect();
      res.json({ ok: true, status });
    } catch (err) {
      res.status(400).json({ ok: false, error: err.message, status: streamManager.getStatus() });
    }
  });

  app.post('/api/stream/disconnect', async (_req, res) => {
    try {
      const status = await streamManager.disconnect('user_disconnect');
      res.json({ ok: true, status });
    } catch (err) {
      res.status(500).json({ ok: false, error: err.message, status: streamManager.getStatus() });
    }
  });

  app.post('/api/stream/rotate', async (_req, res) => {
    try {
      const status = await streamManager.rotateSessionNow('manual_rotate');
      res.json({ ok: true, status });
    } catch (err) {
      res.status(500).json({ ok: false, error: err.message, status: streamManager.getStatus() });
    }
  });

  app.get('/api/sessions', (_req, res) => {
    const status = streamManager.getStatus();
    res.json({
      sessions: getEnrichedRecentSessions(status),
    });
  });

  app.get('/api/logs', (_req, res) => {
    res.json({ logs: streamManager.getLogs() });
  });

  return { app, store, streamManager, youtubeClient };
}

const isMain = process.argv[1] && pathToFileURL(path.resolve(process.argv[1])).href === import.meta.url;
if (isMain) {
  loadDotEnv();
  const port = Number(process.env.PORT || 8787);
  const host = process.env.HOST || '0.0.0.0';
  const { app, store, streamManager } = createRelayApp();

  const server = app.listen(port, host, async () => {
    console.log(`[CP-E35Q Live Studio Relay] Listening on http://${host}:${port}`);
    if (store.getState().desiredConnected && store.getState().camera.consentGranted) {
      console.log('[CP-E35Q Live Studio Relay] Restoring previous active stream session...');
      try {
        await streamManager.connect();
      } catch (err) {
        console.error('[CP-E35Q Live Studio Relay] Auto-resume failed:', err.message);
      }
    }
  });

  let shuttingDown = false;
  for (const sig of ['SIGINT', 'SIGTERM']) {
    process.on(sig, async () => {
      if (shuttingDown) return;
      shuttingDown = true;
      console.log(`[CP-E35Q Live Studio Relay] Received ${sig}, shutting down cleanly...`);
      streamManager._stopping = true;
      streamManager._clearTimers();
      await streamManager._stopFfmpegProcess();
      server.close(() => process.exit(0));
      setTimeout(() => process.exit(0), 2000).unref();
    });
  }
}
