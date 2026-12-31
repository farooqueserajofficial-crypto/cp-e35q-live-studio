import { spawn } from 'node:child_process';
import crypto from 'node:crypto';
import EventEmitter from 'node:events';
import { buildRtspUrl } from './onvifDiscovery.js';
import { TuyaCloudClient } from './tuyaClient.js';
import { formatSessionTitle } from './youtubeClient.js';

export const QUALITY_PRESETS = {
  '720p': { scale: '1280:720', bitrate: '1800k', maxrate: '2200k', bufsize: '4400k', fps: 20 },
  '1080p': { scale: '1920:1080', bitrate: '3000k', maxrate: '3500k', bufsize: '7000k', fps: 20 },
  native_3mp: { scale: null, bitrate: '4500k', maxrate: '5200k', bufsize: '10400k', fps: 20 },
};

/**
 * Computes milliseconds until the current session should cleanly rotate into the next session.
 */
export function computeSessionTimeoutMs(youtubeConfig, now = new Date()) {
  if (youtubeConfig.alignToMidnight) {
    const nextMidnight = new Date(now);
    nextMidnight.setHours(24, 0, 0, 0);
    const diff = nextMidnight.getTime() - now.getTime();
    return Math.max(diff, 60_000);
  }
  const hours = Number(youtubeConfig.sessionDurationHours || 24);
  return Math.max(Math.round(hours * 3600 * 1000), 1000);
}

/**
 * Builds YouTube Live RTMP FFmpeg arguments tailored specifically for CP Plus CP-E35Q:
 * - CP-E35Q outputs 2304x1296 @ 20fps H.265 (HEVC) + G.711A audio.
 * - Standard YouTube RTMP (FLV) rejects H.265 and G.711A, so 'h265_to_h264' mode transcodes
 *   H.265 -> H.264 (2s GOP @ 20fps = -g 40) and G.711A -> AAC 44.1kHz stereo.
 * - 'copy' mode is also available for H.264 streams.
 */
export function buildFfmpegArgs({
  inputUrl,
  rtmpUrl,
  videoCodec = 'h265_to_h264',
  qualityPreset = '1080p',
  silentAudio = false,
}) {
  const isRtsp = inputUrl.toLowerCase().startsWith('rtsp://');
  const args = ['-hide_banner', '-loglevel', 'warning', '-stats'];

  if (isRtsp) {
    args.push('-rtsp_transport', 'tcp', '-timeout', '10000000');
  } else {
    args.push('-reconnect', '1', '-reconnect_streamed', '1', '-reconnect_delay_max', '5');
  }

  args.push('-fflags', '+genpts', '-i', inputUrl);

  if (silentAudio) {
    args.push(
      '-f', 'lavfi',
      '-i', 'anullsrc=channel_layout=stereo:sample_rate=44100',
      '-map', '0:v:0',
      '-map', '1:a:0'
    );
  } else {
    args.push('-map', '0:v:0', '-map', '0:a:0?');
  }

  if (videoCodec === 'copy') {
    args.push('-c:v', 'copy');
  } else {
    const preset = QUALITY_PRESETS[qualityPreset] || QUALITY_PRESETS['1080p'];
    if (preset.scale) {
      args.push('-vf', `scale=${preset.scale}:force_original_aspect_ratio=decrease,pad=${preset.scale}:(ow-iw)/2:(oh-ih)/2`);
    }
    const gop = preset.fps * 2; // YouTube requires a keyframe every 2 seconds
    args.push(
      '-c:v', 'libx264',
      '-preset', 'veryfast',
      '-tune', 'zerolatency',
      '-pix_fmt', 'yuv420p',
      '-r', String(preset.fps),
      '-g', String(gop),
      '-keyint_min', String(gop),
      '-sc_threshold', '0',
      '-b:v', preset.bitrate,
      '-maxrate', preset.maxrate,
      '-bufsize', preset.bufsize
    );
  }

  args.push(
    '-c:a', 'aac',
    '-ar', '44100',
    '-ac', '2',
    '-b:a', '128k',
    '-flvflags', 'no_duration_filesize',
    '-f', 'flv',
    rtmpUrl
  );

  return args;
}

export class StreamManager extends EventEmitter {
  constructor({
    store,
    youtubeClient,
    ffmpegPath = process.env.FFMPEG_PATH || 'ffmpeg',
    spawnFn = spawn,
    tuyaFactory = (cfg) => new TuyaCloudClient(cfg),
    sleepFn = (ms) => new Promise((r) => setTimeout(r, ms)),
  }) {
    super();
    this.store = store;
    this.youtubeClient = youtubeClient;
    this.ffmpegPath = ffmpegPath;
    this.spawnFn = spawnFn;
    this.tuyaFactory = tuyaFactory;
    this.sleepFn = sleepFn;

    this.status = 'disconnected';
    this.activeProcess = null;
    this.rotationTimer = null;
    this.reconnectTimer = null;
    this.currentSession = null;
    this.lastError = null;
    this.lastStats = null;
    this.reconnectAttempts = 0;
    this.silentAudioFallback = false;
    this.logs = [];
    this._stopping = false;
    this._rotating = false;
  }

  log(level, message) {
    const entry = {
      at: new Date().toISOString(),
      level,
      message,
    };
    this.logs.unshift(entry);
    if (this.logs.length > 80) {
      this.logs.length = 80;
    }
  }

  getLogs() {
    return this.logs;
  }

  getStatus() {
    const now = Date.now();
    const { camera } = this.store.getState();
    let session = null;
    if (this.currentSession) {
      const { _rtmpUrl, ...publicSession } = this.currentSession;
      session = {
        ...publicSession,
        elapsedSeconds: Math.max(
          0,
          Math.floor((now - new Date(this.currentSession.startedAt).getTime()) / 1000)
        ),
        remainingSeconds: this.currentSession.nextRotationAt
          ? Math.max(
              0,
              Math.floor((new Date(this.currentSession.nextRotationAt).getTime() - now) / 1000)
            )
          : null,
      };
    }

    return {
      status: this.status,
      phoneIndependent: true,
      cameraModel: camera.cameraModel || 'CP-E35Q',
      codecPipeline:
        camera.videoCodec === 'copy'
          ? 'H.264 Direct Copy + AAC'
          : `CP-E35Q H.265 → H.264 (${camera.qualityPreset || '1080p'}) + G.711A → AAC`,
      desiredConnected: this.store.getState().desiredConnected,
      currentSession: session,
      lastStats: this.lastStats,
      lastError: this.lastError,
      reconnectAttempts: this.reconnectAttempts,
      serverTime: new Date(now).toISOString(),
    };
  }

  _emitStatus() {
    this.emit('status', this.getStatus());
  }

  async resolveCameraInputUrl() {
    const { camera } = this.store.getState();
    if (!camera.consentGranted) {
      throw new Error('CP-E35Q ezyKam+ camera consent has not been granted yet.');
    }

    if (camera.sourceType === 'tuya_cloud') {
      const tuya = this.tuyaFactory({
        endpoint: camera.tuyaEndpoint,
        accessId: camera.tuyaAccessId,
        accessSecret: camera.tuyaAccessSecret,
      });
      const allocated = await tuya.allocateCameraStream(camera.tuyaDeviceId, camera.tuyaStreamType);
      this.log('info', `Allocated Tuya Cloud ${allocated.streamType.toUpperCase()} feed for CP-E35Q.`);
      return allocated.url;
    }

    return buildRtspUrl(camera);
  }

  async captureSnapshotBuffer() {
    const { camera } = this.store.getState();
    if (camera.snapshotUri) {
      try {
        const headers = {};
        if (camera.username) {
          const b64 = Buffer.from(`${camera.username}:${camera.password || ''}`).toString('base64');
          headers.Authorization = `Basic ${b64}`;
        }
        const res = await fetch(camera.snapshotUri, { headers, signal: AbortSignal.timeout(3500) });
        if (res.ok) {
          return Buffer.from(await res.arrayBuffer());
        }
      } catch {
        // fall through to FFmpeg 1-frame capture
      }
    }

    const inputUrl = await this.resolveCameraInputUrl();
    const isRtsp = inputUrl.toLowerCase().startsWith('rtsp://');
    const args = ['-hide_banner', '-loglevel', 'error'];
    if (isRtsp) args.push('-rtsp_transport', 'tcp');
    args.push('-i', inputUrl, '-frames:v', '1', '-q:v', '4', '-f', 'image2pipe', '-vcodec', 'mjpeg', 'pipe:1');

    return new Promise((resolve, reject) => {
      const proc = this.spawnFn(this.ffmpegPath, args, { stdio: ['ignore', 'pipe', 'pipe'] });
      const chunks = [];
      let errBuf = '';
      const timer = setTimeout(() => {
        try {
          proc.kill('SIGKILL');
        } catch {}
        reject(new Error('Snapshot capture timed out.'));
      }, 6000);

      proc.stdout?.on('data', (c) => chunks.push(c));
      proc.stderr?.on('data', (c) => {
        errBuf += c.toString('utf8');
      });
      proc.on('error', (err) => {
        clearTimeout(timer);
        reject(err);
      });
      proc.on('exit', (code) => {
        clearTimeout(timer);
        if (code === 0 && chunks.length > 0) {
          resolve(Buffer.concat(chunks));
        } else {
          reject(new Error(errBuf.trim() || `Snapshot failed (exit ${code})`));
        }
      });
    });
  }

  async _prepareYouTubeTarget(sessionNumber) {
    const { camera, youtube } = this.store.getState();
    const title = formatSessionTitle(youtube.titleTemplate, {
      cameraName: camera.cameraName,
      sessionNumber,
    });

    if (youtube.mode === 'youtube_api') {
      const created = await this.youtubeClient.createSessionBroadcast({
        title,
        privacyStatus: youtube.privacyStatus || 'unlisted',
      });
      return {
        title,
        rtmpUrl: created.rtmpUrl,
        broadcastId: created.broadcastId,
        watchUrl: created.watchUrl,
      };
    }

    const key = (youtube.streamKey || '').trim();
    if (!key) {
      throw new Error('YouTube Stream Key is missing. Add your stream key or sign in with YouTube.');
    }
    const base = (youtube.rtmpIngestUrl || 'rtmp://a.rtmp.youtube.com/live2').replace(/\/+$/, '');
    return {
      title,
      rtmpUrl: `${base}/${key}`,
      broadcastId: null,
      watchUrl: null,
    };
  }

  async connect() {
    if (this.status === 'live' || this.status === 'connecting' || this.status === 'rotating') {
      return this.getStatus();
    }

    const { camera, youtube } = this.store.getState();
    if (!camera.consentGranted) {
      throw new Error('Please grant ezyKam+ camera connection consent first.');
    }
    if (youtube.mode === 'stream_key' && !youtube.streamKey) {
      throw new Error('Please enter your YouTube Stream Key first.');
    }

    this._stopping = false;
    this._rotating = false;
    this.reconnectAttempts = 0;
    this.lastError = null;
    this.store.setDesiredConnected(true);
    this.log('info', `Connecting ${camera.cameraName} (${camera.cameraModel}) to YouTube Live...`);

    await this._startFreshSession('user_connect');
    return this.getStatus();
  }

  async disconnect(reason = 'user_disconnect') {
    this._stopping = true;
    this._rotating = false;
    this.store.setDesiredConnected(false);
    this._clearTimers();

    const activeSession = this.currentSession;
    await this._stopFfmpegProcess();

    if (activeSession) {
      await this._finalizeSession(activeSession, reason);
    }

    this.currentSession = null;
    this.lastStats = null;
    this.status = 'disconnected';
    this.log('info', `Disconnected cleanly (${reason}).`);
    this._emitStatus();
    return this.getStatus();
  }

  async rotateSessionNow(reason = 'manual_rotate') {
    if (!this.currentSession || this._stopping || this._rotating) {
      return this.getStatus();
    }
    await this._performSessionRotation(reason);
    return this.getStatus();
  }

  async _startFreshSession(startReason = 'user_connect') {
    if (this._stopping) return;
    this.status = 'connecting';
    this.lastError = null;
    this._emitStatus();

    const { camera, youtube } = this.store.getState();
    const sessionNumber = this.store.nextSessionNumber();
    const startedAt = new Date();
    const timeoutMs = youtube.autoRotate ? computeSessionTimeoutMs(youtube, startedAt) : null;
    const nextRotationAt = timeoutMs ? new Date(startedAt.getTime() + timeoutMs).toISOString() : null;

    let target;
    let inputUrl;
    try {
      [inputUrl, target] = await Promise.all([
        this.resolveCameraInputUrl(),
        this._prepareYouTubeTarget(sessionNumber),
      ]);
    } catch (err) {
      this.status = 'error';
      this.lastError = err.message;
      this.log('error', `Start session #${sessionNumber} failed: ${err.message}`);
      this.store.setDesiredConnected(false);
      this._emitStatus();
      throw err;
    }

    if (this._stopping) return;

    const sessionRecord = {
      id: crypto.randomUUID(),
      sessionNumber,
      title: target.title,
      mode: youtube.mode,
      broadcastId: target.broadcastId,
      watchUrl: target.watchUrl,
      startedAt: startedAt.toISOString(),
      nextRotationAt,
      endedAt: null,
      status: 'live',
      startReason,
      endReason: null,
      durationSeconds: 0,
    };

    this.currentSession = {
      ...sessionRecord,
      _rtmpUrl: target.rtmpUrl,
    };
    this.store.addSessionRecord(sessionRecord);
    this.log('info', `Started Session #${sessionNumber}: ${target.title}`);

    if (timeoutMs) {
      this._scheduleRotation(timeoutMs);
    }

    this._launchFfmpeg(inputUrl, target.rtmpUrl, camera);
  }

  _scheduleRotation(timeoutMs) {
    if (this.rotationTimer) {
      clearTimeout(this.rotationTimer);
    }
    const safeDelay = Math.min(timeoutMs, 2_147_483_647);
    this.rotationTimer = setTimeout(() => {
      this._performSessionRotation('scheduled_24h_rotation').catch((err) => {
        this.lastError = `Rotation failed: ${err.message}`;
        this.status = 'error';
        this.log('error', this.lastError);
        this._emitStatus();
      });
    }, safeDelay);
  }

  async _performSessionRotation(reason) {
    if (this._stopping || this._rotating) return;
    this._rotating = true;
    this._clearTimers();
    this.status = 'rotating';
    this.log('info', `Rotating to a fresh YouTube session (${reason})...`);
    this._emitStatus();

    const oldSession = this.currentSession;
    await this._stopFfmpegProcess();

    if (oldSession) {
      await this._finalizeSession(oldSession, reason);
    }
    this.currentSession = null;
    this.lastStats = null;

    if (this._stopping) {
      this._rotating = false;
      return;
    }

    const { youtube } = this.store.getState();
    if (youtube.mode === 'stream_key') {
      const gapMs = Math.max(Number(youtube.splitGapSeconds || 40), 1) * 1000;
      this.log('info', `Waiting ${Math.round(gapMs / 1000)}s cooldown so YouTube seals Session #${oldSession?.sessionNumber} cleanly...`);
      await this.sleepFn(gapMs);
    }

    this._rotating = false;
    if (!this._stopping && this.store.getState().desiredConnected) {
      await this._startFreshSession('auto_rotation');
    }
  }

  async _finalizeSession(session, endReason) {
    const endedAt = new Date();
    const durationSeconds = Math.max(
      0,
      Math.floor((endedAt.getTime() - new Date(session.startedAt).getTime()) / 1000)
    );

    if (session.mode === 'youtube_api' && session.broadcastId) {
      await this.youtubeClient.completeBroadcast(session.broadcastId);
    }

    this.store.updateSessionRecord(session.id, {
      endedAt: endedAt.toISOString(),
      status: 'completed',
      endReason,
      durationSeconds,
    });
    this.log('info', `Archived Session #${session.sessionNumber} (${durationSeconds}s, ${endReason}).`);
  }

  _launchFfmpeg(inputUrl, rtmpUrl, camera = this.store.getState().camera) {
    const args = buildFfmpegArgs({
      inputUrl,
      rtmpUrl,
      videoCodec: camera.videoCodec || 'h265_to_h264',
      qualityPreset: camera.qualityPreset || '1080p',
      silentAudio: this.silentAudioFallback,
    });

    const child = this.spawnFn(this.ffmpegPath, args, {
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    this.activeProcess = child;
    this.status = 'live';
    this.reconnectAttempts = 0;
    this._emitStatus();

    let stderrTail = '';

    child.stderr?.on('data', (chunk) => {
      const text = chunk.toString('utf8');
      stderrTail = `${stderrTail}${text}`.slice(-2000);
      const fpsMatch = text.match(/fps=\s*([\d.]+)/);
      const bitrateMatch = text.match(/bitrate=\s*([\d.]+\s*\w+\/s)/);
      const timeMatch = text.match(/time=(\d{2}:\d{2}:\d{2})/);
      if (fpsMatch || bitrateMatch || timeMatch) {
        this.lastStats = {
          fps: fpsMatch ? Number(fpsMatch[1]) : this.lastStats?.fps ?? null,
          bitrate: bitrateMatch ? bitrateMatch[1] : this.lastStats?.bitrate ?? null,
          streamTime: timeMatch ? timeMatch[1] : this.lastStats?.streamTime ?? null,
          updatedAt: new Date().toISOString(),
        };
      } else if (/error|failed|invalid|refused|timed out/i.test(text)) {
        this.log('warn', text.trim().slice(0, 220));
      }
    });

    child.on('error', (err) => {
      this.activeProcess = null;
      this.lastError =
        err.code === 'ENOENT'
          ? `FFmpeg binary "${this.ffmpegPath}" not found on relay server.`
          : err.message;
      this.status = 'error';
      this.log('error', this.lastError);
      this._emitStatus();
    });

    child.on('exit', (code, signal) => {
      if (this.activeProcess === child) {
        this.activeProcess = null;
      }
      if (this._stopping || this._rotating) {
        return;
      }

      if (!this.silentAudioFallback && /does not contain any stream|no audio/i.test(stderrTail)) {
        this.silentAudioFallback = true;
        this.log('warn', 'Camera reported no audio track — switching to silent AAC audio for YouTube.');
      }

      this.lastError = `Stream interrupted (exit ${code ?? signal}). Auto-reconnecting...`;
      this.log('warn', this.lastError);
      this._scheduleReconnect();
    });
  }

  _scheduleReconnect() {
    if (this._stopping || this._rotating || !this.store.getState().desiredConnected) {
      return;
    }
    this.status = 'reconnecting';
    this.reconnectAttempts += 1;
    this._emitStatus();

    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
    }
    const delayMs = Math.min(3000 * Math.pow(1.5, Math.min(this.reconnectAttempts - 1, 6)), 30_000);
    this.reconnectTimer = setTimeout(async () => {
      if (this._stopping || this._rotating || !this.currentSession) return;
      try {
        const freshInputUrl = await this.resolveCameraInputUrl();
        this._launchFfmpeg(freshInputUrl, this.currentSession._rtmpUrl);
      } catch (err) {
        this.lastError = `Reconnect failed: ${err.message}`;
        this.log('error', this.lastError);
        this._scheduleReconnect();
      }
    }, delayMs);
  }

  _stopFfmpegProcess() {
    return new Promise((resolve) => {
      const child = this.activeProcess;
      if (!child) return resolve();

      let done = false;
      const finish = () => {
        if (done) return;
        done = true;
        if (this.activeProcess === child) {
          this.activeProcess = null;
        }
        resolve();
      };

      child.once('exit', finish);
      try {
        child.kill('SIGTERM');
      } catch {
        return finish();
      }

      setTimeout(() => {
        if (!done) {
          try {
            child.kill('SIGKILL');
          } catch {}
          finish();
        }
      }, 4000);
    });
  }

  _clearTimers() {
    if (this.rotationTimer) {
      clearTimeout(this.rotationTimer);
      this.rotationTimer = null;
    }
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }
}
