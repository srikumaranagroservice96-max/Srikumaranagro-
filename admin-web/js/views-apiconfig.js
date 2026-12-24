import {
  apiFetch, clearPublicConfigOverride, escHtml, fmtDateTime,
  getConfig, normalizeApiBase, savePublicConfigOverride, statusBadge,
} from './api.js';

export async function renderApiConfig(el, ctx) {
  const cfg = getConfig();
  let status = null;
  let statusErr = '';
  try {
    status = await apiFetch('/api/master/api-config/status');
  } catch (err) {
    statusErr = err?.message || 'Unable to fetch server API configuration status.';
  }

  const db = status?.db || {};
  const badgeBool = (ok, yes = 'configured', no = 'missing') =>
    ok ? `<span class="badge badge-green">${escHtml(yes)}</span>` : `<span class="badge badge-red">${escHtml(no)}</span>`;

  el.innerHTML = `
    <div class="alert alert-info">
      <strong>Security Boundary:</strong> Private secrets (<code>NHOST_ADMIN_SECRET</code>, <code>JWT_SECRET</code>, <code>CRON_SECRET</code>, <code>MINIMOTH_API_KEY</code>) are managed strictly in <strong>Nhost Dashboard Secrets</strong>. They are never exposed to the browser, stored in <code>localStorage</code>, or saved in database tables.
    </div>

    ${statusErr ? `<div class="alert alert-error">${escHtml(statusErr)}</div>` : ''}

    <div class="panel">
      <div class="panel-head">
        <h3>Backend Configuration Status</h3>
        <div class="actions-row">
          <button id="refreshApiStatusBtn" class="btn btn-secondary btn-sm" type="button">↻ Refresh Status</button>
          ${cfg.hasOverride ? '<button id="resetOverrideBtn" class="btn btn-danger-soft btn-sm" type="button">Reset Session Override</button>' : ''}
        </div>
      </div>
      <div class="panel-body">
        <div class="kv-grid">
          <div class="kv-item"><div class="k">Database Connection</div><div class="v">${status ? statusBadge(db.connected ? 'connected' : 'disconnected') : statusBadge('inactive')}</div></div>
          <div class="kv-item"><div class="k">Schema Readiness</div><div class="v">${status ? badgeBool(db.schema_ready, 'ready', 'incomplete') : '—'}</div></div>
          <div class="kv-item"><div class="k">JWT Configuration</div><div class="v">${status ? badgeBool(status.jwt_configured && status.jwt_length_ok !== false, 'configured', 'missing/weak') : '—'}</div></div>
          <div class="kv-item"><div class="k">Database Credentials (Server)</div><div class="v">${status ? badgeBool(status.database_credentials_configured, 'set (server)', 'missing') : '—'}</div></div>
          <div class="kv-item"><div class="k">MiniMoth OTP API Key</div><div class="v">${status ? badgeBool(status.minimoth_configured, 'set (server)', 'missing') : '—'}</div></div>
          <div class="kv-item"><div class="k">CORS Allowed Origins</div><div class="v">${status ? badgeBool(status.cors_origins_configured, 'configured', 'missing') : '—'}</div></div>
          <div class="kv-item"><div class="k">DB Latency</div><div class="v">${db.latency_ms != null ? `${Number(db.latency_ms)} ms` : '—'}</div></div>
          <div class="kv-item"><div class="k">Database Name</div><div class="v mono">${escHtml(status?.database_id || '—')}</div></div>
          <div class="kv-item"><div class="k">Secret Storage Mode</div><div class="v mono">${escHtml(status?.secrets_storage_mode || 'server_environment_variables')}</div></div>
          <div class="kv-item"><div class="k">SMS Provider</div><div class="v">${escHtml(status?.sms_provider || 'minimoth')}</div></div>
          <div class="kv-item"><div class="k">Checked At</div><div class="v">${status ? fmtDateTime(status.timestamp) : '—'}</div></div>
        </div>
        ${db.error ? `<div class="alert alert-error" style="margin-top:12px;margin-bottom:0">${escHtml(db.error)}</div>` : ''}
      </div>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Backend &amp; MiniMoth API Configuration (Master Admin Only)</h3></div>
      <form id="apiConfigForm" class="panel-body" autocomplete="off">
        <div class="form-grid">
          <div class="field">
            <label for="cfgApiBaseUrl">Nhost Functions API Base URL</label>
            <input id="cfgApiBaseUrl" class="input mono" name="api_base_url" placeholder="https://<subdomain>.functions.<region>.nhost.run/v1" value="${escHtml(cfg.apiBaseUrl || '')}" />
            <span class="hint">Public HTTPS Nhost Functions URL (without trailing <code>/api</code>).</span>
          </div>
          <div class="field">
            <label for="cfgDatabaseId">Database Name / ID</label>
            <input id="cfgDatabaseId" class="input mono" name="database_id" placeholder="skas_db" value="${escHtml(status?.database_id || 'skas_db')}" />
            <span class="hint">Target database identifier configured on the server.</span>
          </div>
          <div class="field">
            <label for="cfgMiniMothUrl">MiniMoth API Base URL</label>
            <input id="cfgMiniMothUrl" class="input mono" name="minimoth_api_url" placeholder="https://api.minimoth.dev" value="${escHtml(status?.minimoth_api_url || 'https://api.minimoth.dev')}" />
            <span class="hint">Official MiniMoth HTTPS endpoint.</span>
          </div>
          <div class="field">
            <label for="cfgMiniMothKey">MiniMoth API Key (Write-Only Validation)</label>
            <input id="cfgMiniMothKey" class="input mono" name="minimoth_api_key" type="password" placeholder="Leave blank if already set in server variables" />
            <span class="hint">Never stored in browser or DB. Configure securely in server environment variables.</span>
          </div>
        </div>

        <div class="actions-row" style="margin-top:8px;">
          <button id="saveCfgBtn" class="btn btn-primary" type="submit">Save Configuration</button>
          <button id="updateCredsBtn" class="btn btn-soft" type="button">Validate Credentials</button>
          <button id="testDatabaseBtn" class="btn btn-secondary" type="button">Test Database Connection</button>
          <button id="testServerBtn" class="btn btn-secondary" type="button">Test API Server</button>
          <button id="testMiniMothBtn" class="btn btn-secondary" type="button">Test MiniMoth</button>
        </div>
      </form>
    </div>

    <div class="panel">
      <div class="panel-head"><h3>Send Live Test OTP (MiniMoth Server-Side Key)</h3></div>
      <div class="panel-body">
        <div class="toolbar" style="margin-bottom:8px;">
          <input id="testOtpMobile" class="input mono" type="tel" maxlength="13" placeholder="10-digit Indian mobile (e.g. 9876543210)" />
          <button id="sendTestOtpBtn" class="btn btn-primary btn-sm" type="button">Send Test OTP</button>
        </div>
        <div class="text-subtle" style="font-size:12px;">Dispatches a real WhatsApp/SMS OTP using your server-side <code>MINIMOTH_API_KEY</code> variable. Rate-limited to 1 request per 60 seconds.</div>
      </div>
    </div>

    <div id="apiDiagBox" class="panel hidden">
      <div class="panel-head"><h3 id="apiDiagTitle">Diagnostic Result</h3></div>
      <div id="apiDiagBody" class="panel-body"></div>
    </div>`;

  const showDiag = (title, obj, isError = false) => {
    const box = el.querySelector('#apiDiagBox');
    box.classList.remove('hidden');
    el.querySelector('#apiDiagTitle').textContent = title;
    const warnings = Array.isArray(obj?.warnings) ? obj.warnings : [];
    const vars = Array.isArray(obj?.recommended_variables) ? obj.recommended_variables : [];
    el.querySelector('#apiDiagBody').innerHTML = `
      ${obj?.message ? `<div class="alert ${isError ? 'alert-error' : 'alert-success'}">${escHtml(obj.message)}</div>` : ''}
      ${obj?.error ? `<div class="alert alert-error">${escHtml(obj.error)}</div>` : ''}
      ${warnings.map((w) => `<div class="alert alert-warning">${escHtml(w)}</div>`).join('')}
      ${vars.length ? `<div class="field"><label>Server Environment Variables:</label><pre class="kv-item mono" style="overflow-x:auto;margin:0">${escHtml(vars.join('\n'))}</pre></div>` : ''}
      <pre class="kv-item mono" style="overflow-x:auto;margin:0;white-space:pre-wrap">${escHtml(JSON.stringify(obj, null, 2))}</pre>`;
  };

  el.querySelector('#refreshApiStatusBtn').onclick = () => ctx.reload();
  el.querySelector('#resetOverrideBtn')?.addEventListener('click', () => {
    clearPublicConfigOverride();
    ctx.toast('Session configuration override cleared. Using config.js.');
    ctx.reload();
  });

  const submitConfig = async (isCredentialUpdate) => {
    const fd = new FormData(el.querySelector('#apiConfigForm'));
    const rawUrl = String(fd.get('api_base_url') || '').trim();
    const databaseId = String(fd.get('database_id') || 'skas_db').trim();
    const minimothApiUrl = String(fd.get('minimoth_api_url') || '').trim();
    const minimothApiKey = String(fd.get('minimoth_api_key') || '').trim();

    if (rawUrl) {
      savePublicConfigOverride({ apiBaseUrl: normalizeApiBase(rawUrl) });
    }

    const res = await ctx.runAction(() => apiFetch('/api/master/api-config', {
      method: 'PUT',
      body: {
        database_id: databaseId,
        minimoth_api_url: minimothApiUrl,
        minimoth_api_key: isCredentialUpdate ? minimothApiKey : (minimothApiKey || undefined),
      },
    }));
    el.querySelector('#cfgMiniMothKey').value = '';
    if (res) {
      showDiag(isCredentialUpdate ? 'Credential Update Guidance' : 'Configuration Saved & Validated', res, false);
      ctx.toast(res.message || 'Configuration saved (public URL in session only).');
    }
  };

  el.querySelector('#apiConfigForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    await submitConfig(false);
  });
  el.querySelector('#updateCredsBtn').onclick = () => submitConfig(true);

  el.querySelector('#testDatabaseBtn').onclick = async () => {
    try {
      const res = await apiFetch('/api/master/api-config/test-database', { method: 'POST', body: {} });
      showDiag('Database Connection Test', res, !res.ok);
      ctx.toast(res.ok ? `Database connected (${res.latency_ms} ms).` : 'Database schema/connection issue detected.', res.ok ? 'ok' : 'warn');
    } catch (err) {
      showDiag('Database Connection Test Failed', { error: err.message }, true);
      ctx.toast(err.message, 'error');
    }
  };

  el.querySelector('#testServerBtn').onclick = async () => {
    try {
      const res = await apiFetch('/api/master/api-config/test-function', { method: 'POST', body: {} });
      showDiag('Backend API Health & JWT Self-Test', res, !res.ok);
      ctx.toast(res.ok ? `Backend API healthy (${res.route_count} routes).` : 'Backend API reported degraded state.', res.ok ? 'ok' : 'warn');
    } catch (err) {
      showDiag('API Server Test Failed', { error: err.message }, true);
      ctx.toast(err.message, 'error');
    }
  };

  el.querySelector('#testMiniMothBtn').onclick = async () => {
    try {
      const res = await apiFetch('/api/master/api-config/test-minimoth', { method: 'POST', body: {} });
      showDiag('MiniMoth Connectivity Probe', res, !res.ok);
      ctx.toast(res.ok ? 'MiniMoth API reachable & authenticated.' : (res.error || 'MiniMoth check failed.'), res.ok ? 'ok' : 'warn');
    } catch (err) {
      showDiag('MiniMoth Test Failed', { error: err.message }, true);
      ctx.toast(err.message, 'error');
    }
  };

  el.querySelector('#sendTestOtpBtn').onclick = async () => {
    const mobile = el.querySelector('#testOtpMobile').value.trim();
    if (!mobile) return ctx.toast('Enter a 10-digit Indian mobile number.', 'warn');
    try {
      const res = await apiFetch('/api/master/api-config/send-test-otp', {
        method: 'POST',
        body: { mobile_number: mobile },
      });
      showDiag('Live Test OTP Sent', res, false);
      ctx.toast(res.message || 'Test OTP dispatched.');
    } catch (err) {
      showDiag('Send Test OTP Failed', { error: err.message }, true);
      ctx.toast(err.message, 'error');
    }
  };
}
