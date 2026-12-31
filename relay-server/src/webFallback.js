function escapeHtml(str) {
  return String(str ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

/**
 * Minimal browser status page served at GET / on the relay server.
 * Useful for confirming the headless relay is reachable and completing YouTube OAuth sign-in.
 */
export function renderStatusHtml({ status, config, oauthConfigured }) {
  const isLive = status.status === 'live';
  const badgeColor = isLive ? '#16a34a' : status.status === 'rotating' ? '#d97706' : '#64748b';
  const session = status.currentSession;

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>EzyStream Relay Server</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #0f172a; color: #f8fafc; margin: 0; padding: 24px; }
    .card { max-width: 680px; margin: 0 auto; background: #1e293b; border-radius: 16px; padding: 24px; border: 1px solid #334155; }
    .badge { display: inline-block; padding: 4px 12px; border-radius: 999px; font-weight: 600; font-size: 13px; background: ${badgeColor}; color: #fff; text-transform: uppercase; }
    .meta { color: #94a3b8; font-size: 14px; line-height: 1.6; }
    .box { background: #0f172a; border-radius: 12px; padding: 14px; margin-top: 16px; border: 1px solid #334155; }
    a.btn { display: inline-block; margin-top: 12px; background: #ef4444; color: #fff; text-decoration: none; padding: 10px 16px; border-radius: 10px; font-weight: 600; }
    code { background: #0f172a; padding: 2px 6px; border-radius: 6px; }
  </style>
</head>
<body>
  <div class="card">
    <h1 style="margin-top:0">EzyStream Headless Relay</h1>
    <span class="badge">${escapeHtml(status.status)}</span>
    <p class="meta">
      Streaming runs independently on this relay server — your Android phone is only used to connect or disconnect.
    </p>
    <div class="box">
      <div><strong>Camera:</strong> ${escapeHtml(config.camera.cameraName)} (${config.camera.sourceType === 'tuya_cloud' ? 'Tuya Cloud' : 'ezyKam+ ONVIF/RTSP'})</div>
      <div><strong>Consent Granted:</strong> ${config.camera.consentGranted ? 'Yes' : 'Not yet'}</div>
      <div><strong>Session Rotation:</strong> Every ${escapeHtml(config.youtube.sessionDurationHours)}h (${config.youtube.autoRotate ? 'Auto-split ON' : 'OFF'})</div>
      ${session ? `<div><strong>Active Session:</strong> #${escapeHtml(session.sessionNumber)} — ${escapeHtml(session.title)}</div>` : '<div><strong>Active Session:</strong> None (disconnected)</div>'}
    </div>
    ${
      oauthConfigured
        ? `<a class="btn" href="/api/youtube/oauth/start">${config.youtube.oauthConnected ? 'Reconnect YouTube Channel' : 'Authorize YouTube Channel (OAuth)'}</a>`
        : '<p class="meta" style="margin-top:16px">YouTube Stream Key mode is ready. Set <code>YOUTUBE_CLIENT_ID</code> &amp; <code>YOUTUBE_CLIENT_SECRET</code> in <code>.env</code> if you also want YouTube OAuth Auto-Broadcast mode.</p>'
    }
  </div>
</body>
</html>`;
}
