import crypto from 'node:crypto';

const GOOGLE_AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth';
const GOOGLE_TOKEN_URL = 'https://oauth2.googleapis.com/token';
const YOUTUBE_API_BASE = 'https://www.googleapis.com/youtube/v3';
const YOUTUBE_SCOPE = 'https://www.googleapis.com/auth/youtube';
const OAUTH_STATE_TTL_MS = 10 * 60 * 1000;

/**
 * YouTube Data API v3 Live Streaming client for automatic, cleanly-separated 24-hour broadcasts.
 * Creates a brand-new titled broadcast for each session and transitions the previous broadcast to
 * "complete" so consecutive 24-hour recordings never intermix on the user's YouTube channel.
 */
export class YouTubeLiveClient {
  constructor({ clientId, clientSecret, redirectUri, store, fetchImpl = fetch }) {
    this.clientId = (clientId || '').trim();
    this.clientSecret = (clientSecret || '').trim();
    this.redirectUri = redirectUri;
    this.store = store;
    this.fetch = fetchImpl;
    this._pendingOAuthStates = new Map();
  }

  isOAuthConfigured() {
    return Boolean(this.clientId && this.clientSecret);
  }

  createOAuthState() {
    const now = Date.now();
    for (const [k, exp] of this._pendingOAuthStates.entries()) {
      if (exp <= now) this._pendingOAuthStates.delete(k);
    }
    if (this._pendingOAuthStates.size >= 50) {
      const oldestKey = this._pendingOAuthStates.keys().next().value;
      this._pendingOAuthStates.delete(oldestKey);
    }
    const state = crypto.randomBytes(24).toString('base64url');
    this._pendingOAuthStates.set(state, now + OAUTH_STATE_TTL_MS);
    return state;
  }

  consumeOAuthState(state) {
    if (!state || typeof state !== 'string') return false;
    const exp = this._pendingOAuthStates.get(state);
    if (!exp) return false;
    this._pendingOAuthStates.delete(state);
    return exp > Date.now();
  }

  buildAuthUrl(state = this.createOAuthState()) {
    if (!this.isOAuthConfigured()) {
      throw new Error('YOUTUBE_CLIENT_ID and YOUTUBE_CLIENT_SECRET are not configured on the relay server.');
    }
    const params = new URLSearchParams({
      client_id: this.clientId,
      redirect_uri: this.redirectUri,
      response_type: 'code',
      scope: YOUTUBE_SCOPE,
      access_type: 'offline',
      prompt: 'consent',
      state,
    });
    return `${GOOGLE_AUTH_URL}?${params.toString()}`;
  }

  async exchangeCodeForTokens(code) {
    const body = new URLSearchParams({
      code,
      client_id: this.clientId,
      client_secret: this.clientSecret,
      redirect_uri: this.redirectUri,
      grant_type: 'authorization_code',
    });

    const res = await this.fetch(GOOGLE_TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
      signal: AbortSignal.timeout(15_000),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.error) {
      throw new Error(`Google OAuth exchange failed: ${data.error_description || data.error || res.status}`);
    }

    const tokens = {
      access_token: data.access_token,
      refresh_token: data.refresh_token || this.store.getState().youtube.oauthTokens?.refresh_token,
      expiry_date: Date.now() + Number(data.expires_in || 3600) * 1000,
      channelTitle: null,
    };

    try {
      const channel = await this._api('GET', '/channels?part=snippet&mine=true', null, tokens.access_token);
      tokens.channelTitle = channel.items?.[0]?.snippet?.title || null;
    } catch {
      // Non-fatal if channel title fetch fails
    }

    this.store.setOAuthTokens(tokens);
    return tokens;
  }

  async getValidAccessToken() {
    const tokens = this.store.getState().youtube.oauthTokens;
    if (!tokens?.access_token && !tokens?.refresh_token) {
      throw new Error('YouTube account is not signed in. Authorize via YouTube OAuth or use Stream Key mode.');
    }
    if (tokens.access_token && tokens.expiry_date && Date.now() < tokens.expiry_date - 120_000) {
      return tokens.access_token;
    }
    if (!tokens.refresh_token) {
      throw new Error('YouTube OAuth session expired and no refresh token is stored. Please sign in again.');
    }

    const body = new URLSearchParams({
      client_id: this.clientId,
      client_secret: this.clientSecret,
      refresh_token: tokens.refresh_token,
      grant_type: 'refresh_token',
    });
    const res = await this.fetch(GOOGLE_TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
      signal: AbortSignal.timeout(15_000),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.error) {
      throw new Error(`YouTube token refresh failed: ${data.error_description || data.error || res.status}`);
    }

    const updated = {
      ...tokens,
      access_token: data.access_token,
      expiry_date: Date.now() + Number(data.expires_in || 3600) * 1000,
    };
    this.store.setOAuthTokens(updated);
    return updated.access_token;
  }

  async _api(method, endpoint, bodyObj = null, explicitToken = null) {
    const token = explicitToken || (await this.getValidAccessToken());
    const res = await this.fetch(`${YOUTUBE_API_BASE}${endpoint}`, {
      method,
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
      },
      body: bodyObj ? JSON.stringify(bodyObj) : undefined,
      signal: AbortSignal.timeout(15_000),
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      const msg = data?.error?.message || res.statusText;
      throw new Error(`YouTube API error (${res.status}): ${msg}`);
    }
    return data;
  }

  /**
   * Creates a fresh broadcast + bound RTMP liveStream for a single non-intermixing 24h session.
   * enableAutoStart=true & enableAutoStop=true ensures YouTube starts recording immediately
   * when RTMP arrives and cleanly archives the broadcast when FFmpeg stops at the 24h mark.
   */
  async createSessionBroadcast({ title, privacyStatus = 'unlisted' }) {
    const nowIso = new Date().toISOString();
    const broadcast = await this._api('POST', '/liveBroadcasts?part=snippet,status,contentDetails', {
      snippet: {
        title,
        scheduledStartTime: nowIso,
      },
      status: {
        privacyStatus,
        selfDeclaredMadeForKids: false,
      },
      contentDetails: {
        enableAutoStart: true,
        enableAutoStop: true,
        enableDvr: true,
        recordFromStart: true,
        latencyPreference: 'normal',
      },
    });

    const stream = await this._api('POST', '/liveStreams?part=snippet,cdn', {
      snippet: {
        title: `${title} [Ingest]`,
      },
      cdn: {
        frameRate: 'variable',
        ingestionType: 'rtmp',
        resolution: 'variable',
      },
    });

    await this._api(
      'POST',
      `/liveBroadcasts/bind?id=${encodeURIComponent(broadcast.id)}&part=id,contentDetails&streamId=${encodeURIComponent(stream.id)}`
    );

    const ingestion = stream.cdn?.ingestionInfo || {};
    if (!ingestion.ingestionAddress || !ingestion.streamName) {
      throw new Error('YouTube API did not return an RTMP ingestion address or stream name.');
    }
    return {
      broadcastId: broadcast.id,
      streamId: stream.id,
      watchUrl: `https://www.youtube.com/watch?v=${broadcast.id}`,
      rtmpUrl: `${ingestion.ingestionAddress.replace(/\/+$/, '')}/${ingestion.streamName}`,
    };
  }

  /**
   * Explicitly completes a broadcast so YouTube seals and archives that 24h session independently.
   */
  async completeBroadcast(broadcastId) {
    if (!broadcastId) return;
    try {
      await this._api(
        'POST',
        `/liveBroadcasts/transition?broadcastStatus=complete&id=${encodeURIComponent(broadcastId)}&part=status`
      );
    } catch {
      // Broadcast may already have transitioned via enableAutoStop
    }
  }
}

export function formatSessionTitle(template, { cameraName, sessionNumber, date = new Date() }) {
  const yyyy = date.getFullYear();
  const mm = String(date.getMonth() + 1).padStart(2, '0');
  const dd = String(date.getDate()).padStart(2, '0');
  const dateStr = `${yyyy}-${mm}-${dd}`;
  return (template || '{cameraName} - {date} (Session #{sessionNumber})')
    .replaceAll('{cameraName}', cameraName || 'ezyKam+ Camera')
    .replaceAll('{date}', dateStr)
    .replaceAll('{sessionNumber}', String(sessionNumber));
}
