import crypto from 'node:crypto';

/**
 * Official Tuya IoT Platform OpenAPI v2.0 client.
 * CP Plus ezyKam+ cameras use Tuya's IoT platform under the hood. When linked via Tuya/Smart Life
 * to a Tuya Developer project, this client allocates temporary cloud RTSP or HLS stream URLs
 * without requiring local LAN access or port forwarding.
 */
export class TuyaCloudClient {
  constructor({ endpoint, accessId, accessSecret, fetchImpl = fetch }) {
    this.endpoint = (endpoint || 'https://openapi.tuyain.com').replace(/\/+$/, '');
    this.accessId = (accessId || '').trim();
    this.accessSecret = (accessSecret || '').trim();
    this.fetch = fetchImpl;
    this.cachedToken = null;
    this.tokenExpiresAt = 0;
  }

  /**
   * Computes Tuya OpenAPI v2.0 HMAC-SHA256 request signature.
   */
  signRequest({ method, pathWithQuery, body = '', accessToken = '', timestamp, nonce = '' }) {
    const upperMethod = method.toUpperCase();
    const contentHash = crypto.createHash('sha256').update(body, 'utf8').digest('hex');
    const stringToSign = [upperMethod, contentHash, '', pathWithQuery].join('\n');
    const payload = `${this.accessId}${accessToken}${timestamp}${nonce}${stringToSign}`;
    const sign = crypto
      .createHmac('sha256', this.accessSecret)
      .update(payload, 'utf8')
      .digest('hex')
      .toUpperCase();

    return { sign, timestamp, nonce, contentHash };
  }

  async _request(method, pathWithQuery, bodyObj = null, needsToken = true) {
    if (!this.accessId || !this.accessSecret) {
      throw new Error('Tuya Access ID and Access Secret are required.');
    }
    const accessToken = needsToken ? await this.getAccessToken() : '';
    const timestamp = String(Date.now());
    const body = bodyObj ? JSON.stringify(bodyObj) : '';
    const { sign } = this.signRequest({
      method,
      pathWithQuery,
      body,
      accessToken,
      timestamp,
    });

    const headers = {
      client_id: this.accessId,
      sign,
      t: timestamp,
      sign_method: 'HMAC-SHA256',
      'Content-Type': 'application/json',
    };
    if (accessToken) {
      headers.access_token = accessToken;
    }

    const res = await this.fetch(`${this.endpoint}${pathWithQuery}`, {
      method: method.toUpperCase(),
      headers,
      body: body || undefined,
      signal: AbortSignal.timeout(10_000),
    });

    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.success === false) {
      throw new Error(`Tuya API error (${data.code || res.status}): ${data.msg || res.statusText}`);
    }
    return data.result;
  }

  async getAccessToken() {
    if (this.cachedToken && Date.now() < this.tokenExpiresAt - 60_000) {
      return this.cachedToken;
    }
    const result = await this._request('GET', '/v1.0/token?grant_type=1', null, false);
    if (!result?.access_token) {
      throw new Error('Tuya Cloud did not return an access token.');
    }
    this.cachedToken = result.access_token;
    this.tokenExpiresAt = Date.now() + Number(result.expire_time || 7200) * 1000;
    return this.cachedToken;
  }

  /**
   * Allocates a live RTSP or HLS stream URL for a Tuya-linked ezyKam+ device.
   */
  async allocateCameraStream(deviceId, streamType = 'rtsp') {
    const trimmedId = (deviceId || '').trim();
    if (!trimmedId) {
      throw new Error('Tuya Device ID is required.');
    }
    const normalizedType = streamType === 'hls' ? 'hls' : 'rtsp';
    const result = await this._request(
      'POST',
      `/v1.0/devices/${encodeURIComponent(trimmedId)}/stream/actions/allocate`,
      { type: normalizedType },
      true
    );
    if (!result?.url) {
      throw new Error('Tuya Cloud did not return a playable stream URL for this camera.');
    }
    return {
      url: result.url,
      streamType: normalizedType,
      allocatedAt: new Date().toISOString(),
    };
  }
}
