import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';

const DEFAULT_STATE = {
  pairingToken: '',
  camera: {
    consentGranted: false,
    consentGrantedAt: null,
    cameraModel: 'CP-E35Q',
    cameraName: 'CP Plus CP-E35Q',
    firmwareVersion: '',
    sourceType: 'onvif_rtsp', // 'onvif_rtsp' | 'tuya_cloud'
    // ONVIF / RTSP settings (auto-populated by ONVIF SOAP GetStreamUri probe)
    host: '',
    onvifPort: 8899,
    onvifProfileToken: '',
    snapshotUri: '',
    ptzSupported: true,
    port: 5543,
    username: 'admin',
    password: '',
    streamPath: '/live/channel0',
    customRtspUrl: '',
    // CP-E35Q outputs H.265 (2304x1296@20fps) + G.711A.
    // Standard YouTube RTMP requires H.264 + AAC, so h265_to_h264 is default for CP-E35Q.
    videoCodec: 'h265_to_h264', // 'h265_to_h264' | 'copy'
    qualityPreset: '1080p', // '720p' | '1080p' | 'native_3mp'
    // Tuya / Smart Life Cloud settings (fallback when ONVIF is not enabled)
    tuyaEndpoint: 'https://openapi.tuyain.com',
    tuyaAccessId: '',
    tuyaAccessSecret: '',
    tuyaDeviceId: '',
    tuyaStreamType: 'rtsp',
  },
  youtube: {
    mode: 'stream_key', // 'stream_key' | 'youtube_api'
    rtmpIngestUrl: 'rtmp://a.rtmp.youtube.com/live2',
    streamKey: '',
    sessionDurationHours: 24,
    autoRotate: true,
    alignToMidnight: false,
    splitGapSeconds: 40,
    titleTemplate: '{cameraName} - {date} (Session #{sessionNumber})',
    privacyStatus: 'unlisted',
    oauthTokens: null,
  },
  desiredConnected: false,
  sessionCounter: 0,
  sessions: [],
};

export class StateStore {
  constructor(dataDir = process.env.DATA_DIR || './data') {
    this.dataDir = path.resolve(dataDir);
    this.filePath = path.join(this.dataDir, 'state.json');
    this.state = this._load();
  }

  _load() {
    fs.mkdirSync(this.dataDir, { recursive: true });
    if (!fs.existsSync(this.filePath)) {
      const initial = structuredClone(DEFAULT_STATE);
      initial.pairingToken = crypto.randomBytes(16).toString('hex');
      this._persist(initial);
      return initial;
    }
    try {
      const raw = fs.readFileSync(this.filePath, 'utf8');
      const parsed = JSON.parse(raw);
      return {
        ...structuredClone(DEFAULT_STATE),
        ...parsed,
        camera: { ...DEFAULT_STATE.camera, ...(parsed.camera || {}) },
        youtube: { ...DEFAULT_STATE.youtube, ...(parsed.youtube || {}) },
        sessions: Array.isArray(parsed.sessions) ? parsed.sessions : [],
      };
    } catch {
      const fallback = structuredClone(DEFAULT_STATE);
      fallback.pairingToken = crypto.randomBytes(16).toString('hex');
      this._persist(fallback);
      return fallback;
    }
  }

  _persist(nextState = this.state) {
    fs.mkdirSync(this.dataDir, { recursive: true });
    const tmp = `${this.filePath}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(nextState, null, 2), { mode: 0o600 });
    fs.renameSync(tmp, this.filePath);
  }

  getState() {
    return this.state;
  }

  getSanitizedConfig() {
    const { camera, youtube, desiredConnected, sessionCounter, sessions } = this.state;
    return {
      desiredConnected,
      sessionCounter,
      camera: {
        ...camera,
        hasPassword: Boolean(camera.password),
        password: camera.password ? '********' : '',
        hasTuyaSecret: Boolean(camera.tuyaAccessSecret),
        tuyaAccessSecret: camera.tuyaAccessSecret ? '********' : '',
      },
      youtube: {
        ...youtube,
        hasStreamKey: Boolean(youtube.streamKey),
        streamKey: youtube.streamKey
          ? youtube.streamKey.length <= 8
            ? '********'
            : `${youtube.streamKey.slice(0, 4)}****${youtube.streamKey.slice(-4)}`
          : '',
        oauthConnected: Boolean(youtube.oauthTokens?.refresh_token || youtube.oauthTokens?.access_token),
        channelTitle: youtube.oauthTokens?.channelTitle || null,
        oauthTokens: undefined,
      },
      recentSessions: sessions.slice(0, 30),
    };
  }

  updateCamera(patch) {
    const current = this.state.camera;
    const next = { ...current };
    for (const [key, value] of Object.entries(patch || {})) {
      if (value === undefined) continue;
      if ((key === 'password' || key === 'tuyaAccessSecret') && value === '********') {
        continue;
      }
      if (key in DEFAULT_STATE.camera) {
        next[key] = value;
      }
    }
    if (next.port !== undefined) {
      const p = Number(next.port);
      next.port = Number.isInteger(p) && p >= 1 && p <= 65535 ? p : DEFAULT_STATE.camera.port;
    }
    if (next.onvifPort !== undefined) {
      const p = Number(next.onvifPort);
      next.onvifPort = Number.isInteger(p) && p >= 1 && p <= 65535 ? p : DEFAULT_STATE.camera.onvifPort;
    }
    if (patch?.consentGranted === true && !current.consentGrantedAt) {
      next.consentGrantedAt = new Date().toISOString();
    } else if (patch?.consentGranted === false) {
      next.consentGrantedAt = null;
    }
    this.state.camera = next;
    this._persist();
    return this.state.camera;
  }

  updateYouTube(patch) {
    const current = this.state.youtube;
    const next = { ...current };
    for (const [key, value] of Object.entries(patch || {})) {
      if (value === undefined) continue;
      if (key === 'streamKey' && typeof value === 'string' && value.includes('****')) {
        continue;
      }
      if (key in DEFAULT_STATE.youtube) {
        next[key] = value;
      }
    }
    if (next.sessionDurationHours !== undefined) {
      const hours = Number(next.sessionDurationHours);
      next.sessionDurationHours = Number.isFinite(hours) && hours >= 0.05 && hours <= 168 ? hours : 24;
    }
    if (next.splitGapSeconds !== undefined) {
      const gap = Number(next.splitGapSeconds);
      next.splitGapSeconds = Number.isFinite(gap) && gap >= 5 && gap <= 300 ? gap : 40;
    }
    this.state.youtube = next;
    this._persist();
    return this.state.youtube;
  }

  setOAuthTokens(tokens) {
    this.state.youtube.oauthTokens = tokens;
    this._persist();
  }

  setDesiredConnected(flag) {
    this.state.desiredConnected = Boolean(flag);
    this._persist();
  }

  nextSessionNumber() {
    this.state.sessionCounter += 1;
    this._persist();
    return this.state.sessionCounter;
  }

  addSessionRecord(record) {
    this.state.sessions.unshift(record);
    if (this.state.sessions.length > 100) {
      this.state.sessions.length = 100;
    }
    this._persist();
  }

  updateSessionRecord(sessionId, patch) {
    const idx = this.state.sessions.findIndex((s) => s.id === sessionId);
    if (idx >= 0) {
      this.state.sessions[idx] = { ...this.state.sessions[idx], ...patch };
      this._persist();
      return this.state.sessions[idx];
    }
    return null;
  }
}
