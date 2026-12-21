import crypto from 'node:crypto';
import express from 'express';
import cors from 'cors';
import jwt from 'jsonwebtoken';
import { createClient } from '@supabase/supabase-js';
import {
  MiniMothError,
  getMiniMothOtpStatus,
  isMiniMothConfigured,
  normalizeIndianMobile10,
  sendMiniMothOtp,
  verifyMiniMothOtp,
} from './minimothOtp.js';

const app = express();
app.disable('x-powered-by');
app.set('trust proxy', 1);
app.use(express.json({ limit: '2mb' }));

// Minimal production security headers (no extra dependency needed)
app.use((_req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  res.setHeader('X-Frame-Options', 'DENY');
  next();
});

// Support comma-separated origins from ALLOWED_ORIGIN and FRONTEND_URL; allow mobile/server requests with no Origin header.
const allowedOrigins = Array.from(
  new Set(
    [process.env.ALLOWED_ORIGIN, process.env.FRONTEND_URL]
      .filter(Boolean)
      .flatMap((v) => String(v).split(','))
      .map((s) => s.trim().replace(/\/+$/, ''))
      .filter(Boolean),
  ),
);

app.use(
  cors({
    origin(origin, callback) {
      if (!origin) return callback(null, true); // Android Retrofit / server-to-server / Render health check
      const normalized = origin.replace(/\/+$/, '');
      if (allowedOrigins.includes(normalized)) return callback(null, true);
      if (process.env.NODE_ENV !== 'production' && /^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(normalized)) {
        return callback(null, true);
      }
      return callback(null, false);
    },
    credentials: true,
    methods: ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'],
    allowedHeaders: ['Content-Type', 'Authorization'],
  }),
);

const supabaseUrl = process.env.SUPABASE_URL;
const supabaseServiceKey = process.env.SUPABASE_SERVICE_ROLE_KEY;
const jwtSecret = process.env.JWT_SECRET;

if (!supabaseUrl || !supabaseServiceKey || !jwtSecret) {
  console.warn('Configure SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, and JWT_SECRET on the server.');
}

const supabase = supabaseUrl && supabaseServiceKey
  ? createClient(supabaseUrl, supabaseServiceKey)
  : null;

function hashOtp(otp, salt) {
  return crypto.scryptSync(otp, salt, 32).toString('hex');
}

function verifyPassword(password, storedHash) {
  const [salt, key] = storedHash.split(':');
  if (!salt || !key) return false;
  const derived = crypto.scryptSync(password, salt, 64);
  return crypto.timingSafeEqual(Buffer.from(key, 'hex'), derived);
}

function hashPassword(password) {
  const salt = crypto.randomBytes(16).toString('hex');
  const key = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${key}`;
}

async function logAudit(reqOrRole, actionOrActorId, entityTypeOrAction, entityIdOrType = null, detailsOrId = {}, reasonOrDetails = '', branchId = null) {
  if (!supabase) return;
  try {
    if (typeof reqOrRole === 'string') {
      await supabase.from('audit_logs').insert({
        actor_role: reqOrRole,
        actor_id: actionOrActorId || null,
        action: entityTypeOrAction,
        entity_type: entityIdOrType,
        entity_id: detailsOrId || null,
        details: typeof reasonOrDetails === 'object' && reasonOrDetails !== null ? reasonOrDetails : {},
      });
      return;
    }
    const req = reqOrRole;
    await supabase.from('audit_logs').insert({
      actor_role: req?.user?.role || 'system',
      actor_id: req?.user?.staff_id || req?.user?.farmer_id || null,
      action: actionOrActorId,
      entity_type: entityTypeOrAction,
      entity_id: entityIdOrType,
      details: detailsOrId || {},
      reason: String(reasonOrDetails || ''),
      branch_id: branchId || req?.user?.branch_id || null,
      ip_address: String(req?.headers?.['x-forwarded-for'] || req?.socket?.remoteAddress || '').slice(0, 64),
    });
  } catch (err) {
    console.warn('Audit log failed:', err?.message || err);
  }
}

function escapeCsvCell(value) {
  const s = String(value ?? '');
  const safe = /^[=+\-@\t\r]/.test(s) ? `'${s}` : s;
  return `"${safe.replace(/"/g, '""')}"`;
}

function toCsv(rows, columns) {
  const header = columns.map((c) => escapeCsvCell(c)).join(',');
  const body = (rows || []).map((r) => columns.map((c) => escapeCsvCell(r[c])).join(','));
  return [header, ...body].join('\n');
}

async function requireAuth(req, res, next) {
  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7) : null;
  if (!token || !jwtSecret) return res.status(401).json({ error: 'Authentication required' });
  try {
    const decoded = jwt.verify(token, jwtSecret);
    if (decoded.staff_id && supabase) {
      const { data: st } = await supabase
        .from('staff_users')
        .select('id, role, is_active, branch_id, token_version, permissions')
        .eq('id', decoded.staff_id)
        .maybeSingle();
      if (!st || !st.is_active) {
        return res.status(401).json({ error: 'Staff account is inactive or suspended' });
      }
      if (decoded.tv && st.token_version && Number(decoded.tv) !== Number(st.token_version)) {
        return res.status(401).json({ error: 'Session revoked. Please sign in again.' });
      }
      decoded.role = st.role;
      decoded.branch_id = st.branch_id || null;
      decoded.permissions = st.permissions || {};
    } else if (decoded.farmer_id && decoded.role === 'farmer' && supabase) {
      const { data: fr, error: frErr } = await supabase
        .from('farmers')
        .select('id, is_active, is_approved, token_version')
        .eq('id', decoded.farmer_id)
        .maybeSingle();
      if (frErr) {
        // Fallback if token_version column is not yet migrated
        const { data: frFallback } = await supabase
          .from('farmers')
          .select('id, is_active, is_approved')
          .eq('id', decoded.farmer_id)
          .maybeSingle();
        if (!frFallback || !frFallback.is_active || !frFallback.is_approved) {
          return res.status(401).json({ error: 'Farmer account is inactive or suspended.' });
        }
      } else {
        if (!fr || !fr.is_active || !fr.is_approved) {
          return res.status(401).json({ error: 'Farmer account is inactive or suspended.' });
        }
        if (decoded.tv && fr.token_version && Number(decoded.tv) !== Number(fr.token_version)) {
          return res.status(401).json({ error: 'Session revoked. Please sign in again.' });
        }
      }
    }
    req.user = decoded;
    next();
  } catch {
    return res.status(401).json({ error: 'Invalid or expired session' });
  }
}

app.get('/api/health', async (_req, res) => {
  let dbReachable = false;
  let staffTableReady = false;
  let farmersTableReady = false;
  if (supabase) {
    try {
      const [staffRes, farmerRes] = await Promise.all([
        supabase.from('staff_users').select('id').limit(1),
        supabase.from('farmers').select('id').limit(1),
      ]);
      const isMissingTable = (err) => err && (err.code === '42P01' || err.code === 'PGRST205');
      const isConnErr = (err) => err && ['ECONNREFUSED', 'ENOTFOUND', 'FETCH_ERROR'].includes(err.code);
      staffTableReady = !staffRes.error;
      farmersTableReady = !farmerRes.error;
      dbReachable = !isConnErr(staffRes.error) && !isConnErr(farmerRes.error) && (!staffRes.error || isMissingTable(staffRes.error) || !farmerRes.error);
    } catch {
      dbReachable = false;
    }
  }
  const ok = Boolean(supabase && jwtSecret && dbReachable && staffTableReady && farmersTableReady);
  res.status(200).json({
    ok,
    service: 'sri-kumaran-agro-service-api',
    env: process.env.NODE_ENV || 'development',
    database_configured: Boolean(supabase),
    database_reachable: dbReachable,
    schema_ready: staffTableReady && farmersTableReady,
    staff_users_ready: staffTableReady,
    farmers_ready: farmersTableReady,
    jwt_configured: Boolean(jwtSecret),
    sms_provider: String(process.env.SMS_PROVIDER || 'minimoth').trim().toLowerCase(),
    minimoth_configured: isMiniMothConfigured(),
    cors_origins_configured: allowedOrigins.length > 0,
    timestamp: new Date().toISOString(),
  });
});

app.get('/api/auth/me', requireAuth, async (req, res) => {
  if (!supabase) return res.status(503).json({ error: 'Database not configured' });
  if (req.user.role === 'farmer' && req.user.farmer_id) {
    const { data: farmer } = await supabase
      .from('farmers')
      .select('id, farmer_code, full_name, mobile_number, village, district, credit_limit, opening_balance, total_purchase, total_paid, outstanding_balance, credit_status, whatsapp_consent, is_approved, is_active')
      .eq('id', req.user.farmer_id)
      .maybeSingle();
    if (!farmer) return res.status(404).json({ error: 'Farmer profile not found.' });
    return res.json({ role: 'farmer', farmer });
  }
  if (req.user.staff_id) {
    const { data: staff } = await supabase
      .from('staff_users')
      .select('id, full_name, email, mobile_number, role, is_active, branch_id, permissions, must_change_password, last_login_at')
      .eq('id', req.user.staff_id)
      .maybeSingle();
    if (!staff) return res.status(404).json({ error: 'Staff profile not found.' });
    return res.json({ role: staff.role, staff });
  }
  return res.status(401).json({ error: 'Invalid session.' });
});

app.post('/api/auth/logout', requireAuth, async (req, res) => {
  try {
    if (supabase) {
      if (req.user.staff_id) {
        const { data: st } = await supabase
          .from('staff_users')
          .select('token_version')
          .eq('id', req.user.staff_id)
          .maybeSingle();
        if (st) {
          await supabase
            .from('staff_users')
            .update({ token_version: Number(st.token_version || 1) + 1 })
            .eq('id', req.user.staff_id);
        }
        await logAudit(req, 'USER_LOGOUT', 'staff', req.user.staff_id, { role: req.user.role });
      } else if (req.user.farmer_id) {
        const { data: fr, error: frErr } = await supabase
          .from('farmers')
          .select('token_version')
          .eq('id', req.user.farmer_id)
          .maybeSingle();
        if (!frErr && fr) {
          await supabase
            .from('farmers')
            .update({ token_version: Number(fr.token_version || 1) + 1 })
            .eq('id', req.user.farmer_id);
        }
        await logAudit('farmer', req.user.farmer_id, 'USER_LOGOUT', 'farmer', req.user.farmer_id, {});
      }
    }
    res.json({ success: true, message: 'Signed out successfully.' });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Logout failed.' });
  }
});

function requireRoles(...roles) {
  return (req, res, next) => {
    if (!req.user || !roles.includes(req.user.role)) {
      return res.status(403).json({ error: 'Access denied' });
    }
    next();
  };
}

async function sendSmsOtp(mobileNumber, otpCode) {
  if (process.env.SMS_PROVIDER === 'msg91' && process.env.MSG91_AUTH_KEY) {
    const resp = await fetch('https://control.msg91.com/api/v5/otp', {
      method: 'POST',
      headers: {
        authkey: process.env.MSG91_AUTH_KEY,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        template_id: process.env.MSG91_TEMPLATE_ID,
        mobile: `91${mobileNumber}`,
        otp: otpCode,
      }),
    });
    if (!resp.ok) throw new Error('SMS gateway rejected OTP request');
    return;
  }
  throw new Error('SMS provider is not configured on backend server');
}

// ─── Farmer OTP Send (Official MiniMoth API or MSG91; cooldown, hourly limit & expiry) ──
const otpStatusBuckets = new Map();
function checkOtpStatusRateLimit(ip) {
  const now = Date.now();
  const list = (otpStatusBuckets.get(ip) || []).filter((ts) => now - ts < 60_000);
  if (list.length >= 20) return false;
  list.push(now);
  otpStatusBuckets.set(ip, list);
  return true;
}

app.post('/api/auth/farmer/send-otp', async (req, res) => {
  try {
    if (!supabase) return res.status(503).json({ error: 'Database not configured' });
    const mobile = normalizeIndianMobile10(req.body?.mobile_number);

    const { data: farmer } = await supabase
      .from('farmers')
      .select('id, is_active, is_approved')
      .eq('mobile_number', mobile)
      .maybeSingle();

    // Block explicitly deactivated/suspended existing farmer accounts; allow genuinely new farmers to verify & register.
    if (farmer && !farmer.is_active) {
      return res.status(403).json({
        error: 'This farmer account is suspended or inactive. Please contact Sri Kumaran Agro Service.',
      });
    }

    const oneHourAgo = new Date(Date.now() - 60 * 60 * 1000).toISOString();
    const { data: recent } = await supabase
      .from('otp_challenges')
      .select('created_at')
      .eq('mobile_number', mobile)
      .gte('created_at', oneHourAgo)
      .order('created_at', { ascending: false });

    if (recent && recent.length >= 5) {
      return res.status(429).json({
        error: 'Too many OTP requests. Please try again after an hour.',
      });
    }
    if (recent && recent[0]) {
      const elapsedMs = Date.now() - new Date(recent[0].created_at).getTime();
      if (elapsedMs < 60000) {
        const waitSec = Math.max(1, Math.ceil((60000 - elapsedMs) / 1000));
        return res.status(429).json({
          error: `Please wait ${waitSec} seconds before requesting another OTP.`,
          resend_after_seconds: waitSec,
        });
      }
    }

    const provider = String(process.env.SMS_PROVIDER || 'minimoth').trim().toLowerCase();

    if (provider === 'minimoth') {
      if (!isMiniMothConfigured()) {
        return res.status(503).json({
          error: 'MiniMoth OTP service is not configured on the server. Set MINIMOTH_API_KEY in backend environment variables.',
        });
      }

      // Send via official MiniMoth API BEFORE persisting challenge so failed dispatches do not consume cooldown.
      const sent = await sendMiniMothOtp(mobile);
      const refSeed = sent.otpId || crypto.randomUUID();
      const refHash = crypto.createHash('sha256').update(`minimoth:${refSeed}`).digest('hex');
      const expiresIn = Math.min(Math.max(Number(sent.expiresInSeconds) || 300, 120), 600);
      const expiresAt = new Date(Date.now() + expiresIn * 1000).toISOString();

      await supabase.from('otp_challenges').insert({
        mobile_number: mobile,
        otp_hash: refHash,
        salt: 'provider:minimoth',
        expires_at: expiresAt,
      });

      await logAudit('farmer', farmer?.id || null, 'farmer_otp_sent', 'farmer', farmer?.id || null, {
        provider: 'minimoth',
        delivery_channel: sent.channel,
        is_new_farmer: !farmer,
      });

      return res.json({
        success: true,
        provider: 'minimoth',
        otp_id: sent.otpId || null,
        delivery_channel: sent.channel,
        is_new_farmer: !farmer,
        resend_after_seconds: 60,
        expires_in_seconds: expiresIn,
      });
    }

    if (provider === 'msg91' && process.env.MSG91_AUTH_KEY) {
      const otpCode = String(crypto.randomInt(100000, 999999));
      const salt = crypto.randomBytes(16).toString('hex');
      const otpHash = hashOtp(otpCode, salt);
      const expiresAt = new Date(Date.now() + 5 * 60 * 1000).toISOString();

      await sendSmsOtp(mobile, otpCode);
      await supabase.from('otp_challenges').insert({
        mobile_number: mobile,
        otp_hash: otpHash,
        salt,
        expires_at: expiresAt,
      });

      await logAudit('farmer', farmer?.id || null, 'farmer_otp_sent', 'farmer', farmer?.id || null, {
        provider: 'msg91',
        is_new_farmer: !farmer,
      });

      return res.json({
        success: true,
        provider: 'msg91',
        delivery_channel: 'sms',
        is_new_farmer: !farmer,
        resend_after_seconds: 60,
        expires_in_seconds: 300,
      });
    }

    return res.status(503).json({
      error: 'OTP SMS provider is not configured on backend server.',
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      await logAudit('farmer', null, 'farmer_otp_send_error', 'otp', null, {
        provider: 'minimoth',
        code: err.code,
        status: err.status,
      });
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: err.message || 'Unable to send OTP.' });
  }
});

// ─── MiniMoth OTP Delivery Status (Official GET /v1/otp/status/:otp_id) ───────
app.get('/api/auth/farmer/otp-status/:otp_id', async (req, res) => {
  try {
    const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
    if (!checkOtpStatusRateLimit(ip)) {
      return res.status(429).json({ error: 'Too many status requests. Please wait a moment.' });
    }
    const status = await getMiniMothOtpStatus(req.params.otp_id);
    if (!status) return res.status(404).json({ error: 'OTP delivery status not found.' });
    return res.json(status);
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: 'Unable to check OTP delivery status.' });
  }
});

// ─── Farmer OTP Verify (Official MiniMoth API or scrypt-hashed MSG91 challenge) ──
app.post('/api/auth/farmer/verify-otp', async (req, res) => {
  try {
    if (!supabase || !jwtSecret) return res.status(503).json({ error: 'Server not configured' });
    const mobile = normalizeIndianMobile10(req.body?.mobile_number);
    const otp = String(req.body?.otp || '').trim();
    if (!/^\d{6}$/.test(otp)) {
      return res.status(400).json({ error: 'Enter the 6-digit OTP sent to your mobile.' });
    }

    const { data: challenge } = await supabase
      .from('otp_challenges')
      .select('*')
      .eq('mobile_number', mobile)
      .is('consumed_at', null)
      .order('created_at', { ascending: false })
      .limit(1)
      .maybeSingle();

    if (!challenge || new Date(challenge.expires_at).getTime() < Date.now()) {
      return res.status(400).json({ error: 'OTP expired. Please request a new OTP.' });
    }
    if (challenge.attempts >= challenge.max_attempts) {
      return res.status(429).json({ error: 'Too many attempts. Please request a new OTP.' });
    }

    const isMiniMothChallenge = challenge.salt === 'provider:minimoth';
    let verifiedIdentityId = null;

    if (isMiniMothChallenge) {
      try {
        const verified = await verifyMiniMothOtp(mobile, otp);
        verifiedIdentityId = verified?.identityId || null;
      } catch (err) {
        if (err instanceof MiniMothError) {
          if (err.incrementAttempt) {
            const nextAttempts = challenge.attempts + 1;
            await supabase
              .from('otp_challenges')
              .update({ attempts: nextAttempts })
              .eq('id', challenge.id);
            const remaining = Math.max(0, challenge.max_attempts - nextAttempts);
            await logAudit('farmer', null, 'farmer_otp_failed', 'otp_challenge', challenge.id, {
              provider: 'minimoth',
              code: err.code,
              attempts_remaining: remaining,
            });
            return res.status(err.status).json({
              error: remaining > 0
                ? `${err.message} (${remaining} attempts left)`
                : 'Too many attempts. Please request a new OTP.',
              code: err.code,
              attempts_remaining: remaining,
            });
          }
          await logAudit('farmer', null, 'farmer_otp_failed', 'otp_challenge', challenge.id, {
            provider: 'minimoth',
            code: err.code,
          });
          return res.status(err.status).json({ error: err.message, code: err.code });
        }
        throw err;
      }
    } else {
      const candidateHash = hashOtp(otp, challenge.salt);
      const matches = crypto.timingSafeEqual(
        Buffer.from(candidateHash, 'hex'),
        Buffer.from(challenge.otp_hash, 'hex'),
      );
      if (!matches) {
        const nextAttempts = challenge.attempts + 1;
        await supabase
          .from('otp_challenges')
          .update({ attempts: nextAttempts })
          .eq('id', challenge.id);
        const remaining = Math.max(0, challenge.max_attempts - nextAttempts);
        await logAudit('farmer', null, 'farmer_otp_failed', 'otp_challenge', challenge.id, {
          provider: 'msg91',
          code: 'INVALID_OTP',
          attempts_remaining: remaining,
        });
        return res.status(401).json({
          error: remaining > 0
            ? `Invalid OTP. Please check the 6-digit code and try again. (${remaining} attempts left)`
            : 'Too many attempts. Please request a new OTP.',
          attempts_remaining: remaining,
        });
      }
    }

    // Atomically consume challenge to prevent concurrent replay attacks
    const { data: consumed } = await supabase
      .from('otp_challenges')
      .update({ consumed_at: new Date().toISOString() })
      .eq('id', challenge.id)
      .is('consumed_at', null)
      .select('id')
      .maybeSingle();

    if (!consumed) {
      return res.status(400).json({ error: 'OTP has already been used. Please request a new OTP.' });
    }

    // Find existing farmer profile or securely create a new profile AFTER verified OTP only.
    let { data: farmer } = await supabase
      .from('farmers')
      .select('*')
      .eq('mobile_number', mobile)
      .maybeSingle();

    let isNewFarmer = false;
    if (farmer) {
      if (!farmer.is_active) {
        return res.status(403).json({
          error: 'Farmer account is inactive or suspended. Please contact Sri Kumaran Agro Service.',
        });
      }
      if (!farmer.is_approved) {
        // Auto-approve only after server-verified OTP if pending approval was not explicitly deactivated.
        const { data: approved } = await supabase
          .from('farmers')
          .update({ is_approved: true, updated_at: new Date().toISOString() })
          .eq('id', farmer.id)
          .select('*')
          .single();
        if (approved) farmer = approved;
      }
    } else {
      const requestedName = String(req.body?.full_name || '').trim().slice(0, 80);
      const requestedVillage = String(req.body?.village || '').trim().slice(0, 80);
      const requestedDistrict = String(req.body?.district || '').trim().slice(0, 80);
      const farmerCode = `SKAS-F${mobile.slice(-4)}-${crypto.randomBytes(2).toString('hex').toUpperCase()}`;

      const { data: created, error: createErr } = await supabase
        .from('farmers')
        .insert({
          farmer_code: farmerCode,
          full_name: requestedName || `Farmer ${mobile.slice(-4)}`,
          mobile_number: mobile,
          village: requestedVillage,
          district: requestedDistrict,
          credit_limit: 0,
          opening_balance: 0,
          total_purchase: 0,
          total_paid: 0,
          outstanding_balance: 0,
          is_approved: true,
          is_active: true,
        })
        .select('*')
        .single();

      if (createErr) {
        return res.status(500).json({ error: createErr.message || 'Unable to create verified farmer profile.' });
      }
      farmer = created;
      isNewFarmer = true;
    }

    // Record stable MiniMoth <-> Farmer identity mapping (non-fatal if migration not yet executed)
    try {
      await supabase.from('farmer_auth_identities').upsert({
        farmer_id: farmer.id,
        phone_e164: `+91${mobile}`,
        provider: isMiniMothChallenge ? 'minimoth' : 'msg91',
        provider_identity_id: verifiedIdentityId,
        last_verified_at: new Date().toISOString(),
      }, { onConflict: 'phone_e164' });
    } catch {
      // Optional identity table may not exist yet before SQL migration is run
    }

    const tv = Number(farmer.token_version || 1);
    const token = jwt.sign(
      {
        sub: farmer.id,
        farmer_id: farmer.id,
        role: 'farmer',
        name: farmer.full_name,
        tv,
        auth_provider: isMiniMothChallenge ? 'minimoth' : 'msg91',
      },
      jwtSecret,
      { expiresIn: '24h' },
    );

    await logAudit('farmer', farmer.id, isNewFarmer ? 'farmer_registered_via_otp' : 'farmer_otp_verified', 'farmer', farmer.id, {
      provider: isMiniMothChallenge ? 'minimoth' : 'msg91',
      is_new_farmer: isNewFarmer,
    });

    res.json({ access_token: token, role: 'farmer', farmer, is_new_farmer: isNewFarmer });
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: err.message || 'Verification failed.' });
  }
});

// ─── Farmer Registration Request (Admin review notification; never grants login without OTP) ──
app.post('/api/auth/farmer/register-request', async (req, res) => {
  try {
    if (!supabase) return res.status(503).json({ error: 'Database not configured' });
    const fullName = String(req.body?.full_name || '').trim().slice(0, 80);
    const village = String(req.body?.village || '').trim().slice(0, 80);
    const district = String(req.body?.district || '').trim().slice(0, 80);
    const mobile = normalizeIndianMobile10(req.body?.mobile_number);
    if (!fullName) {
      return res.status(400).json({ error: 'Full name is required.' });
    }

    const { data: existing } = await supabase
      .from('farmers')
      .select('id, is_active')
      .eq('mobile_number', mobile)
      .maybeSingle();

    if (existing) {
      return res.json({
        success: true,
        already_registered: true,
        message: existing.is_active
          ? 'This mobile number is already registered. Use Send OTP to sign in.'
          : 'This account is currently inactive. Please contact Sri Kumaran Agro Service.',
      });
    }

    await logAudit('public', null, 'farmer_registration_requested', 'farmer', null, {
      mobile_last4: mobile.slice(-4),
      village,
      district,
    });
    await supabase.from('notifications').insert({
      title: 'New Farmer Registration Request',
      message: `${fullName} (${village || district || 'Location pending'}) requested account access.`,
      category: 'registration',
      is_read: false,
    });

    res.status(201).json({
      success: true,
      message: 'Registration request recorded. You can also verify directly with your mobile number via Send OTP.',
    });
  } catch (err) {
    if (err instanceof MiniMothError) {
      return res.status(err.status).json({ error: err.message, code: err.code });
    }
    res.status(500).json({ error: err.message || 'Unable to submit registration request.' });
  }
});

// ─── Staff / Master Admin Login (Rate-limited, Account Lockout & First-Login Rotation) ──
const adminIpBuckets = new Map();
const ADMIN_MAX_ATTEMPTS = Math.max(3, Number(process.env.ADMIN_LOGIN_MAX_ATTEMPTS || 5));
const ADMIN_LOCKOUT_MS = Math.max(5, Number(process.env.ADMIN_LOCKOUT_MINUTES || 15)) * 60 * 1000;

function checkAdminIpRateLimit(ip) {
  const now = Date.now();
  const bucket = adminIpBuckets.get(ip) || [];
  const fresh = bucket.filter((ts) => now - ts < ADMIN_LOCKOUT_MS);
  adminIpBuckets.set(ip, fresh);
  return fresh.length < ADMIN_MAX_ATTEMPTS * 2;
}

function recordAdminIpAttempt(ip) {
  const bucket = adminIpBuckets.get(ip) || [];
  bucket.push(Date.now());
  adminIpBuckets.set(ip, bucket);
}

app.post('/api/auth/staff/login', async (req, res) => {
  if (!supabase || !jwtSecret) return res.status(503).json({ error: 'Server not configured' });
  const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
  if (!checkAdminIpRateLimit(ip)) {
    return res.status(429).json({ error: 'Too many login attempts. Please wait before trying again.' });
  }

  const email = String(req.body?.email || '').trim().toLowerCase();
  const password = String(req.body?.password || '');
  if (!email || !password) {
    return res.status(400).json({ error: 'Email and password are required' });
  }

  const { data: staff } = await supabase
    .from('staff_users')
    .select('*')
    .eq('email', email)
    .eq('is_active', true)
    .maybeSingle();

  if (staff?.locked_until && new Date(staff.locked_until).getTime() > Date.now()) {
    return res.status(429).json({ error: 'Account temporarily locked due to failed attempts. Try again later.' });
  }

  if (!staff || !verifyPassword(password, staff.password_hash)) {
    recordAdminIpAttempt(ip);
    if (staff) {
      const nextAttempts = Number(staff.failed_login_attempts || 0) + 1;
      const updates = { failed_login_attempts: nextAttempts };
      if (nextAttempts >= ADMIN_MAX_ATTEMPTS) {
        updates.locked_until = new Date(Date.now() + ADMIN_LOCKOUT_MS).toISOString();
      }
      await supabase.from('staff_users').update(updates).eq('id', staff.id);
    }
    await logAudit(req, 'STAFF_LOGIN_FAILED', 'staff', staff?.id || null, { email });
    return res.status(401).json({ error: 'Invalid credentials' });
  }

  const nowIso = new Date().toISOString();
  await supabase
    .from('staff_users')
    .update({ last_login_at: nowIso, failed_login_attempts: 0, locked_until: null })
    .eq('id', staff.id);

  const tv = Number(staff.token_version || 1);
  const token = jwt.sign(
    {
      sub: staff.id,
      staff_id: staff.id,
      role: staff.role,
      name: staff.full_name,
      branch_id: staff.branch_id || null,
      tv,
      must_change_password: Boolean(staff.must_change_password),
    },
    jwtSecret,
    { expiresIn: '12h' },
  );
  req.user = { staff_id: staff.id, role: staff.role, branch_id: staff.branch_id || null };
  await logAudit(req, 'STAFF_LOGIN_SUCCESS', 'staff', staff.id, { email: staff.email, role: staff.role });
  res.json({
    access_token: token,
    role: staff.role,
    must_change_password: Boolean(staff.must_change_password),
    staff: {
      id: staff.id,
      full_name: staff.full_name,
      email: staff.email,
      mobile_number: staff.mobile_number,
      role: staff.role,
      is_active: staff.is_active,
      branch_id: staff.branch_id || null,
      permissions: staff.permissions || {},
      must_change_password: Boolean(staff.must_change_password),
      mfa_enabled: Boolean(staff.mfa_enabled),
      last_login_at: nowIso,
    },
  });
});

// ─── Mandatory First-Login / Self-Service Admin Password Change ──────────────
app.post('/api/auth/staff/change-password', requireAuth, async (req, res) => {
  if (!supabase || !jwtSecret) return res.status(503).json({ error: 'Server not configured' });
  if (!req.user?.staff_id) return res.status(403).json({ error: 'Admin/staff session required' });

  const currentPassword = String(req.body?.current_password || '');
  const newPassword = String(req.body?.new_password || '');
  if (newPassword.length < 10) {
    return res.status(400).json({ error: 'New password must be at least 10 characters long.' });
  }
  if (currentPassword === newPassword) {
    return res.status(400).json({ error: 'New password must be different from the current password.' });
  }

  const { data: staff } = await supabase
    .from('staff_users')
    .select('*')
    .eq('id', req.user.staff_id)
    .eq('is_active', true)
    .maybeSingle();

  if (!staff || !verifyPassword(currentPassword, staff.password_hash)) {
    return res.status(401).json({ error: 'Current password is incorrect.' });
  }

  const nextTv = Number(staff.token_version || 1) + 1;
  const nowIso = new Date().toISOString();
  await supabase
    .from('staff_users')
    .update({
      password_hash: hashPassword(newPassword),
      must_change_password: false,
      password_changed_at: nowIso,
      token_version: nextTv,
      failed_login_attempts: 0,
      locked_until: null,
    })
    .eq('id', staff.id);

  const token = jwt.sign(
    {
      sub: staff.id,
      staff_id: staff.id,
      role: staff.role,
      name: staff.full_name,
      branch_id: staff.branch_id || null,
      tv: nextTv,
      must_change_password: false,
    },
    jwtSecret,
    { expiresIn: '12h' },
  );

  await logAudit(req, 'STAFF_PASSWORD_CHANGED', 'staff', staff.id, { role: staff.role });
  res.json({
    access_token: token,
    role: staff.role,
    must_change_password: false,
    staff: {
      id: staff.id,
      full_name: staff.full_name,
      email: staff.email,
      mobile_number: staff.mobile_number,
      role: staff.role,
      is_active: staff.is_active,
      branch_id: staff.branch_id || null,
      permissions: staff.permissions || {},
      must_change_password: false,
      mfa_enabled: Boolean(staff.mfa_enabled),
      last_login_at: staff.last_login_at || nowIso,
    },
  });
});

// ─── Secure Admin Password Reset (Non-Enumerating, Rate-Limited) ─────────────
app.post('/api/auth/staff/request-password-reset', async (req, res) => {
  if (!supabase) return res.status(503).json({ error: 'Server not configured' });
  const ip = String(req.headers['x-forwarded-for'] || req.socket?.remoteAddress || 'unknown').split(',')[0].trim();
  if (!checkAdminIpRateLimit(ip)) {
    return res.status(429).json({ error: 'Too many requests. Please wait before trying again.' });
  }
  recordAdminIpAttempt(ip);

  const email = String(req.body?.email || '').trim().toLowerCase();
  // Always return a generic message to avoid revealing whether an account exists
  const genericResponse = {
    success: true,
    message: 'If this email matches an active Admin account, a reset request has been registered. Configure email delivery on the backend to send the link.',
  };
  if (!email) return res.json(genericResponse);

  const { data: staff } = await supabase
    .from('staff_users')
    .select('id, email')
    .eq('email', email)
    .eq('is_active', true)
    .maybeSingle();

  if (staff) {
    const rawToken = crypto.randomBytes(24).toString('hex');
    const salt = crypto.randomBytes(16).toString('hex');
    const tokenHash = hashOtp(rawToken, salt);
    const expiresAt = new Date(Date.now() + 15 * 60 * 1000).toISOString();
    await supabase.from('admin_password_resets').insert({
      staff_id: staff.id,
      token_hash: tokenHash,
      salt,
      expires_at: expiresAt,
    });
    await logAudit(req, 'ADMIN_PASSWORD_RESET_REQUESTED', 'staff', staff.id, { email: staff.email });
    // Note: intentionally NOT logging or returning rawToken in HTTP response.
  }

  res.json(genericResponse);
});

app.post('/api/auth/staff/confirm-password-reset', async (req, res) => {
  if (!supabase) return res.status(503).json({ error: 'Server not configured' });
  const email = String(req.body?.email || '').trim().toLowerCase();
  const resetToken = String(req.body?.reset_token || '').trim();
  const newPassword = String(req.body?.new_password || '');
  if (!email || !resetToken || newPassword.length < 10) {
    return res.status(400).json({ error: 'Valid email, reset token, and new password (min 10 chars) are required.' });
  }

  const { data: staff } = await supabase
    .from('staff_users')
    .select('id, token_version, role')
    .eq('email', email)
    .eq('is_active', true)
    .maybeSingle();

  if (!staff) return res.status(400).json({ error: 'Invalid or expired reset token.' });

  const { data: resetRow } = await supabase
    .from('admin_password_resets')
    .select('*')
    .eq('staff_id', staff.id)
    .is('consumed_at', null)
    .order('created_at', { ascending: false })
    .limit(1)
    .maybeSingle();

  if (!resetRow || new Date(resetRow.expires_at).getTime() < Date.now()) {
    return res.status(400).json({ error: 'Invalid or expired reset token.' });
  }

  const candidateHash = hashOtp(resetToken, resetRow.salt);
  const matches = crypto.timingSafeEqual(
    Buffer.from(candidateHash, 'hex'),
    Buffer.from(resetRow.token_hash, 'hex'),
  );
  if (!matches) return res.status(400).json({ error: 'Invalid or expired reset token.' });

  const nowIso = new Date().toISOString();
  await supabase.from('admin_password_resets').update({ consumed_at: nowIso }).eq('id', resetRow.id);
  await supabase
    .from('staff_users')
    .update({
      password_hash: hashPassword(newPassword),
      must_change_password: false,
      password_changed_at: nowIso,
      token_version: Number(staff.token_version || 1) + 1,
      failed_login_attempts: 0,
      locked_until: null,
    })
    .eq('id', staff.id);

  await logAudit(req, 'ADMIN_PASSWORD_RESET_COMPLETED', 'staff', staff.id, { role: staff.role });
  res.json({ success: true, message: 'Password updated successfully. You may now sign in.' });
});

// ─── Farmer Dashboard, Bills, Ledger, Payments, Visits ───────────────────────
app.get('/api/farmer/dashboard', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const [{ data: farmer }, { data: latestBill }] = await Promise.all([
    supabase.from('farmers').select('*').eq('id', farmerId).single(),
    supabase.from('bills').select('*').eq('farmer_id', farmerId).order('bill_date', { ascending: false }).limit(1).maybeSingle(),
  ]);
  res.json({ farmer, latest_bill: latestBill });
});

app.get('/api/farmer/bills', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await supabase
    .from('bills')
    .select('*, bill_items(*)')
    .eq('farmer_id', req.user.farmer_id)
    .order('bill_date', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.get('/api/farmer/ledger', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await supabase
    .from('account_ledger')
    .select('*')
    .eq('farmer_id', req.user.farmer_id)
    .order('txn_date', { ascending: true })
    .order('created_at', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.get('/api/farmer/payments', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await supabase
    .from('payments')
    .select('*')
    .eq('farmer_id', req.user.farmer_id)
    .order('payment_date', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/farmer/field-visits', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const { data: farmer } = await supabase.from('farmers').select('full_name, mobile_number').eq('id', farmerId).single();
  const code = `SKAS-FV-${Date.now().toString().slice(-6)}`;
  const { data, error } = await supabase.from('field_visit_requests').insert({
    request_code: code,
    farmer_id: farmerId,
    farmer_name: farmer.full_name,
    mobile_number: farmer.mobile_number,
    village: req.body.village,
    district: req.body.district,
    crop_name: req.body.crop_name,
    field_location: req.body.field_location,
    request_type: req.body.request_type,
    problem_description: req.body.problem_description,
    preferred_visit_date: req.body.preferred_visit_date,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.get('/api/farmer/field-visits', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await supabase
    .from('field_visit_requests')
    .select('*, field_visit_reports(*)')
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

// ─── Admin / Staff Atomic Billing Endpoint ───────────────────────────────────
app.post('/api/admin/bills', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await supabase.from('farmers').select('*').eq('id', req.body.farmer_id).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });

  const items = Array.isArray(req.body.items) ? req.body.items : [];
  const billTotal = items.reduce((sum, it) => {
    const base = Number(it.quantity || 0) * Number(it.unit_price || 0);
    const taxable = Math.max(0, base - Number(it.discount_amount || 0));
    return sum + taxable + (taxable * Number(it.gst_percent || 0)) / 100;
  }, 0);
  const amountPaid = Number(req.body.amount_paid || 0);
  const projectedDue = Number(farmer.outstanding_balance) + Math.max(0, billTotal - amountPaid);

  const creditBlocked =
    farmer.credit_status === 'disabled' ||
    farmer.credit_status === 'on_hold' ||
    projectedDue > Number(farmer.credit_limit || 0);

  if (creditBlocked && req.user.role !== 'master_admin') {
    const overrideId = req.body.credit_override_id;
    let approved = false;
    if (overrideId) {
      const { data: ov } = await supabase
        .from('credit_override_requests')
        .select('id, status, farmer_id')
        .eq('id', overrideId)
        .eq('farmer_id', farmer.id)
        .eq('status', 'approved')
        .maybeSingle();
      approved = Boolean(ov);
    }
    if (!approved) {
      return res.status(409).json({
        error: 'Farmer Credit Limit Exceeded. Collect more payment or request Admin approval.',
        code: 'CREDIT_LIMIT_EXCEEDED',
        projected_outstanding: projectedDue,
        credit_limit: Number(farmer.credit_limit || 0),
      });
    }
  }

  const allowNegative = req.user.role === 'master_admin' && Boolean(req.body.allow_negative_stock);
  const { data, error } = await supabase.rpc('create_bill_with_stock_atomic', {
    p_farmer_id: req.body.farmer_id,
    p_staff_id: req.user.staff_id,
    p_items: items,
    p_amount_paid: amountPaid,
    p_payment_mode: req.body.payment_mode || 'cash',
    p_notes: req.body.notes || '',
    p_allow_negative: allowNegative,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.post('/api/admin/bills/:id/cancel', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const reason = String(req.body?.reason || '').trim();
  if (reason.length < 3) return res.status(400).json({ error: 'A cancellation reason is required.' });
  const { data, error } = await supabase.rpc('cancel_bill_reverse_stock_atomic', {
    p_bill_id: req.params.id,
    p_staff_id: req.user.staff_id,
    p_reason: reason,
  });
  if (error) return res.status(400).json({ error: error.message });
  // Phase 6: Reverse any loyalty points awarded on this bill
  await supabase.rpc('reverse_bill_loyalty_points_atomic', {
    p_bill_id: req.params.id,
    p_staff_id: req.user.staff_id,
    p_reason: reason,
  }).catch(() => {});
  res.json(data);
});

// ─── PHASE 2: Official WhatsApp Business Cloud API Helper ────────────────────
const waApiVersion = process.env.WHATSAPP_API_VERSION || 'v21.0';
const waAccessToken = process.env.WHATSAPP_ACCESS_TOKEN;
const waPhoneNumberId = process.env.WHATSAPP_PHONE_NUMBER_ID;
const shopWhatsAppNumber = process.env.SHOP_WHATSAPP_NUMBER || '';

async function dispatchWhatsAppMessage({ mobile, templateName, bodyText, parameters = [] }) {
  if (!waAccessToken || !waPhoneNumberId) {
    throw new Error('WhatsApp Business API credentials are not configured on the backend.');
  }
  const to = `91${String(mobile).replace(/\D/g, '').slice(-10)}`;
  const endpoint = `https://graph.facebook.com/${waApiVersion}/${waPhoneNumberId}/messages`;

  const payload = templateName
    ? {
        messaging_product: 'whatsapp',
        to,
        type: 'template',
        template: {
          name: templateName,
          language: { code: 'en' },
          components: parameters.length
            ? [{ type: 'body', parameters: parameters.map((text) => ({ type: 'text', text: String(text) })) }]
            : undefined,
        },
      }
    : {
        messaging_product: 'whatsapp',
        to,
        type: 'text',
        text: { body: bodyText },
      };

  const resp = await fetch(endpoint, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${waAccessToken}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(payload),
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    throw new Error(data?.error?.message || `WhatsApp API rejected request (${resp.status})`);
  }
  return data?.messages?.[0]?.id || null;
}

function formatBillMessage(farmer, bill) {
  return [
    'SRI KUMARAN AGRO SERVICE',
    `Dear ${farmer.full_name},`,
    'Your purchase bill has been generated successfully.',
    `Bill Number: ${bill.bill_number}`,
    `Bill Date: ${String(bill.bill_date || '').slice(0, 10)}`,
    `Total Amount: ₹${Number(bill.total_amount).toFixed(2)}`,
    `Amount Paid: ₹${Number(bill.amount_paid).toFixed(2)}`,
    `Outstanding Amount: ₹${Number(farmer.outstanding_balance).toFixed(2)}`,
    'Thank you for choosing Sri Kumaran Agro Service.',
    'Your trusted farming partner.',
  ].join('\n');
}

function formatReminderMessage(farmer, template) {
  const base = template ||
    'SRI KUMARAN AGRO SERVICE\nDear {Farmer Name},\nYour account currently has an outstanding balance of ₹{Outstanding Balance}.\nPlease contact our shop for payment or account clarification.\nThank you.';
  return base
    .replaceAll('{Farmer Name}', farmer.full_name)
    .replaceAll('{Outstanding Balance}', Number(farmer.outstanding_balance).toFixed(2));
}

// ─── Farmer Account Statement & Consent Endpoints ────────────────────────────
app.get('/api/farmer/statement', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const from = req.query.from ? String(req.query.from) : null;
  const to = req.query.to ? String(req.query.to) : null;
  const [{ data: farmer }, { data: bills }, { data: payments }, { data: ledger }, rpcRes] = await Promise.all([
    supabase.from('farmers').select('*').eq('id', farmerId).single(),
    supabase.from('bills').select('*, bill_items(*)').eq('farmer_id', farmerId).order('bill_date', { ascending: false }),
    supabase.from('payments').select('*').eq('farmer_id', farmerId).order('payment_date', { ascending: false }),
    supabase.from('account_ledger').select('*').eq('farmer_id', farmerId).order('txn_date', { ascending: true }),
    supabase.rpc('get_farmer_account_statement', { p_farmer_id: farmerId, p_from: from, p_to: to }),
  ]);
  res.json({
    farmer,
    bills: bills || [],
    payments: payments || [],
    ledger: ledger || [],
    statement_rows: (!rpcRes.error && rpcRes.data) ? rpcRes.data : (ledger || []),
    payment_due_date: farmer?.payment_due_date || null,
    shop_whatsapp_number: shopWhatsAppNumber,
  });
});

app.patch('/api/farmer/profile', requireAuth, requireRoles('farmer'), async (req, res) => {
  if (!supabase) return res.status(503).json({ error: 'Database not configured' });
  const updates = { updated_at: new Date().toISOString() };
  if (typeof req.body?.full_name === 'string' && req.body.full_name.trim().length >= 2) {
    updates.full_name = req.body.full_name.trim().slice(0, 80);
  }
  if (typeof req.body?.village === 'string') {
    updates.village = req.body.village.trim().slice(0, 80);
  }
  if (typeof req.body?.district === 'string') {
    updates.district = req.body.district.trim().slice(0, 80);
  }
  if (typeof req.body?.whatsapp_consent === 'boolean') {
    updates.whatsapp_consent = req.body.whatsapp_consent;
  }
  const { data, error } = await supabase
    .from('farmers')
    .update(updates)
    .eq('id', req.user.farmer_id)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit('farmer', req.user.farmer_id, 'FARMER_PROFILE_UPDATED', 'farmer', req.user.farmer_id, {
    fields: Object.keys(updates).filter((k) => k !== 'updated_at'),
  });
  res.json(data);
});

app.patch('/api/farmer/whatsapp-consent', requireAuth, requireRoles('farmer'), async (req, res) => {
  const consent = Boolean(req.body?.whatsapp_consent);
  const { data, error } = await supabase
    .from('farmers')
    .update({
      whatsapp_consent: consent,
      whatsapp_opt_out_at: consent ? null : new Date().toISOString(),
      updated_at: new Date().toISOString(),
    })
    .eq('id', req.user.farmer_id)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit('farmer', req.user.farmer_id, 'UPDATE_WHATSAPP_CONSENT', 'farmer', req.user.farmer_id, { consent });
  res.json(data);
});

// ─── Admin WhatsApp Communication Center ─────────────────────────────────────
app.patch('/api/admin/farmers/:id/whatsapp-consent', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const consent = Boolean(req.body?.whatsapp_consent);
  const updates = {
    whatsapp_consent: consent,
    whatsapp_opt_out_at: consent ? null : new Date().toISOString(),
    updated_at: new Date().toISOString(),
  };
  if (req.body?.payment_due_date !== undefined) {
    updates.payment_due_date = req.body.payment_due_date || null;
  }
  const { data, error } = await supabase.from('farmers').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'ADMIN_UPDATE_WHATSAPP_CONSENT', 'farmer', req.params.id, updates);
  res.json(data);
});

app.get('/api/admin/whatsapp/messages', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await supabase
    .from('whatsapp_message_logs')
    .select('*, farmers(full_name, farmer_code)')
    .order('sent_at', { ascending: false })
    .limit(100);
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: (data || []).map((row) => ({ ...row, farmer_name: row.farmers?.full_name || '', farmer_code: row.farmers?.farmer_code || '' })) });
});

app.get('/api/admin/whatsapp/reminder-settings', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await supabase.from('payment_reminder_settings').select('*').eq('id', 1).single();
  if (error) return res.status(500).json({ error: error.message });
  res.json(data);
});

app.put('/api/admin/whatsapp/reminder-settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const payload = {
    enabled: Boolean(req.body?.enabled),
    frequency_days: Math.min(Math.max(Number(req.body?.frequency_days || 7), 1), 90),
    due_date: req.body?.due_date || null,
    min_outstanding_amount: Math.max(Number(req.body?.min_outstanding_amount || 0), 0),
    message_template: String(req.body?.message_template || '').trim(),
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('payment_reminder_settings').update(payload).eq('id', 1).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_REMINDER_SETTINGS', 'payment_reminder_settings', null, payload);
  res.json(data);
});

app.post('/api/admin/whatsapp/send-bill', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: bill } = await supabase.from('bills').select('*').eq('id', req.body?.bill_id).single();
  if (!bill) return res.status(404).json({ error: 'Bill not found' });
  const { data: farmer } = await supabase.from('farmers').select('*').eq('id', bill.farmer_id).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });

  const body = formatBillMessage(farmer, bill);
  if (!farmer.whatsapp_consent) {
    const { data: skipped } = await supabase.from('whatsapp_message_logs').insert({
      farmer_id: farmer.id, bill_id: bill.id, message_type: 'bill', recipient_mobile: farmer.mobile_number,
      message_body: body, status: 'skipped_opt_out', error_message: 'Farmer has opted out of WhatsApp messages.',
      sent_by: req.user.staff_id,
    }).select().single();
    return res.status(409).json({ error: 'Farmer opted out of WhatsApp communication', log: skipped });
  }

  let status = 'sent';
  let providerId = null;
  let errorMsg = null;
  try {
    providerId = await dispatchWhatsAppMessage({
      mobile: farmer.mobile_number,
      templateName: process.env.WHATSAPP_BILL_TEMPLATE || 'skas_bill_notification',
      bodyText: body,
      parameters: [farmer.full_name, bill.bill_number, String(bill.bill_date).slice(0, 10), bill.total_amount, bill.amount_paid, farmer.outstanding_balance],
    });
  } catch (err) {
    status = 'failed';
    errorMsg = err.message;
  }

  const { data: log } = await supabase.from('whatsapp_message_logs').insert({
    farmer_id: farmer.id, bill_id: bill.id, message_type: 'bill',
    template_name: process.env.WHATSAPP_BILL_TEMPLATE || 'skas_bill_notification',
    recipient_mobile: farmer.mobile_number, message_body: body, pdf_attached: Boolean(req.body?.attach_pdf),
    provider_message_id: providerId, status, error_message: errorMsg, sent_by: req.user.staff_id,
  }).select().single();

  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_BILL', 'bill', bill.id, { status, providerId });
  res.status(status === 'sent' ? 200 : 502).json({ ...log, farmer_name: farmer.full_name, farmer_code: farmer.farmer_code });
});

app.post('/api/admin/whatsapp/send-statement', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await supabase.from('farmers').select('*').eq('id', req.body?.farmer_id).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });
  const period = String(req.body?.period_label || 'All Transactions');
  const body = `SRI KUMARAN AGRO SERVICE\nDear ${farmer.full_name} (${farmer.farmer_code}),\nYour Account Statement (${period}) is ready.\nOpening Balance: ₹${Number(farmer.opening_balance).toFixed(2)}\nTotal Purchase: ₹${Number(farmer.total_purchase).toFixed(2)}\nTotal Paid: ₹${Number(farmer.total_paid).toFixed(2)}\nClosing Outstanding: ₹${Number(farmer.outstanding_balance).toFixed(2)}`;

  if (!farmer.whatsapp_consent) {
    return res.status(409).json({ error: 'Farmer opted out of WhatsApp communication' });
  }

  let status = 'sent';
  let providerId = null;
  let errorMsg = null;
  try {
    providerId = await dispatchWhatsAppMessage({
      mobile: farmer.mobile_number,
      templateName: process.env.WHATSAPP_STATEMENT_TEMPLATE || 'skas_account_statement',
      bodyText: body,
      parameters: [farmer.full_name, period, farmer.outstanding_balance],
    });
  } catch (err) {
    status = 'failed';
    errorMsg = err.message;
  }

  const { data: log } = await supabase.from('whatsapp_message_logs').insert({
    farmer_id: farmer.id, message_type: 'statement',
    template_name: process.env.WHATSAPP_STATEMENT_TEMPLATE || 'skas_account_statement',
    recipient_mobile: farmer.mobile_number, message_body: body, pdf_attached: true,
    provider_message_id: providerId, status, error_message: errorMsg, sent_by: req.user.staff_id,
  }).select().single();

  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_STATEMENT', 'farmer', farmer.id, { status, period });
  res.status(status === 'sent' ? 200 : 502).json({ ...log, farmer_name: farmer.full_name, farmer_code: farmer.farmer_code });
});

app.post('/api/admin/whatsapp/send-reminder', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await supabase.from('farmers').select('*').eq('id', req.body?.farmer_id).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });
  if (Number(farmer.outstanding_balance) <= 0) {
    return res.status(400).json({ error: 'Account is settled. Payment reminder is not sent for ₹0 balance.' });
  }
  if (!farmer.whatsapp_consent) {
    return res.status(409).json({ error: 'Farmer opted out of WhatsApp reminders' });
  }
  const { data: settings } = await supabase.from('payment_reminder_settings').select('*').eq('id', 1).single();
  if (settings && Number(farmer.outstanding_balance) < Number(settings.min_outstanding_amount)) {
    return res.status(400).json({ error: `Balance is below configured minimum reminder amount (₹${settings.min_outstanding_amount}).` });
  }

  const periodKey = new Date().toISOString().slice(0, 10);
  const { data: duplicate } = await supabase
    .from('whatsapp_message_logs')
    .select('id')
    .eq('farmer_id', farmer.id)
    .eq('message_type', 'reminder')
    .eq('reminder_period_key', periodKey)
    .neq('status', 'failed')
    .maybeSingle();
  if (duplicate) {
    return res.status(409).json({ error: 'A reminder was already sent to this farmer today.' });
  }

  const body = formatReminderMessage(farmer, settings?.message_template);
  let status = 'sent';
  let providerId = null;
  let errorMsg = null;
  try {
    providerId = await dispatchWhatsAppMessage({
      mobile: farmer.mobile_number,
      templateName: settings?.template_name || process.env.WHATSAPP_REMINDER_TEMPLATE || 'skas_payment_reminder',
      bodyText: body,
      parameters: [farmer.full_name, farmer.outstanding_balance],
    });
  } catch (err) {
    status = 'failed';
    errorMsg = err.message;
  }

  const { data: log } = await supabase.from('whatsapp_message_logs').insert({
    farmer_id: farmer.id, message_type: 'reminder',
    template_name: settings?.template_name || 'skas_payment_reminder',
    recipient_mobile: farmer.mobile_number, message_body: body,
    provider_message_id: providerId, status, error_message: errorMsg,
    reminder_period_key: periodKey, sent_by: req.user.staff_id,
  }).select().single();

  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_SEND_REMINDER', 'farmer', farmer.id, { status, periodKey });
  res.status(status === 'sent' ? 200 : 502).json({ ...log, farmer_name: farmer.full_name, farmer_code: farmer.farmer_code });
});

app.post('/api/admin/whatsapp/retry/:id', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: existing } = await supabase.from('whatsapp_message_logs').select('*').eq('id', req.params.id).single();
  if (!existing) return res.status(404).json({ error: 'Message log not found' });

  let status = 'sent';
  let providerId = null;
  let errorMsg = null;
  try {
    providerId = await dispatchWhatsAppMessage({
      mobile: existing.recipient_mobile,
      templateName: existing.template_name || undefined,
      bodyText: existing.message_body,
    });
  } catch (err) {
    status = 'failed';
    errorMsg = err.message;
  }

  const { data: updated } = await supabase.from('whatsapp_message_logs').update({
    status, provider_message_id: providerId, error_message: errorMsg,
    retry_count: Number(existing.retry_count || 0) + 1, updated_at: new Date().toISOString(),
  }).eq('id', existing.id).select().single();

  await logAudit(req.user.role, req.user.staff_id, 'WHATSAPP_RETRY', 'whatsapp_message_logs', existing.id, { status });
  res.status(status === 'sent' ? 200 : 502).json(updated);
});

// Official Meta WhatsApp Delivery Status Webhook
app.get('/api/webhooks/whatsapp', (req, res) => {
  if (req.query['hub.mode'] === 'subscribe' && req.query['hub.verify_token'] === process.env.WHATSAPP_VERIFY_TOKEN) {
    return res.status(200).send(req.query['hub.challenge']);
  }
  return res.sendStatus(403);
});

app.post('/api/webhooks/whatsapp', async (req, res) => {
  try {
    const statuses = req.body?.entry?.[0]?.changes?.[0]?.value?.statuses || [];
    for (const s of statuses) {
      if (s.id && s.status) {
        await supabase.from('whatsapp_message_logs')
          .update({ status: s.status, updated_at: new Date().toISOString() })
          .eq('provider_message_id', s.id);
      }
    }
    res.sendStatus(200);
  } catch {
    res.sendStatus(200);
  }
});

// ─── PHASE 3: Credit Management, Overdue, Collections, BI & Profit Reports ───
function computeCreditStatus(farmer) {
  if (farmer.credit_status === 'on_hold' || farmer.credit_status === 'disabled') return farmer.credit_status;
  const limit = Number(farmer.credit_limit || 0);
  const due = Number(farmer.outstanding_balance || 0);
  if (due > limit) return 'over_limit';
  if (limit > 0 && due === limit) return 'limit_reached';
  return 'approved';
}

function daysBetween(dateStr) {
  if (!dateStr) return 0;
  const due = new Date(`${String(dateStr).slice(0, 10)}T00:00:00Z`).getTime();
  const today = new Date();
  const todayUtc = Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate());
  return Math.max(0, Math.floor((todayUtc - due) / 86400000));
}

function overdueCategory(days) {
  if (days <= 0) return 'not_due';
  if (days <= 15) return 'days_1_15';
  if (days <= 30) return 'days_16_30';
  if (days <= 60) return 'days_31_60';
  if (days <= 90) return 'days_61_90';
  return 'above_90';
}

app.patch('/api/admin/farmers/:id/credit', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data: existing } = await supabase.from('farmers').select('*').eq('id', req.params.id).single();
  if (!existing) return res.status(404).json({ error: 'Farmer not found' });

  const updates = {
    credit_limit: Math.max(0, Number(req.body?.credit_limit ?? existing.credit_limit)),
    credit_start_date: req.body?.credit_start_date || existing.credit_start_date || null,
    credit_due_period_days: Math.max(0, Number(req.body?.credit_due_period_days ?? existing.credit_due_period_days ?? 30)),
    credit_status: req.body?.credit_status || existing.credit_status,
    credit_admin_notes: String(req.body?.credit_admin_notes ?? existing.credit_admin_notes ?? ''),
    assigned_collector_id: req.body?.assigned_collector_id ?? existing.assigned_collector_id ?? null,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('farmers').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });

  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_CREDIT_LIMIT', 'farmer', req.params.id, {
    previous_limit: existing.credit_limit,
    new_limit: updates.credit_limit,
    previous_status: existing.credit_status,
    new_status: updates.credit_status,
    notes: updates.credit_admin_notes,
  });
  res.json(data);
});

app.get('/api/admin/credit-overrides', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await supabase
    .from('credit_override_requests')
    .select('*, farmers(full_name, farmer_code)')
    .order('created_at', { ascending: false });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: (data || []).map((r) => ({ ...r, farmer_name: r.farmers?.full_name || '', farmer_code: r.farmers?.farmer_code || '' })) });
});

app.post('/api/admin/credit-overrides', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await supabase.from('farmers').select('*').eq('id', req.body?.farmer_id).single();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found' });
  const billAmt = Number(req.body?.requested_bill_amount || 0);
  const paid = Number(req.body?.amount_paid || 0);
  const projected = Number(farmer.outstanding_balance) + Math.max(0, billAmt - paid);
  const { data, error } = await supabase.from('credit_override_requests').insert({
    farmer_id: farmer.id,
    requested_by: req.user.staff_id,
    requested_bill_amount: billAmt,
    amount_paid: paid,
    projected_outstanding: projected,
    credit_limit_snapshot: farmer.credit_limit,
    reason: String(req.body?.reason || ''),
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'REQUEST_CREDIT_OVERRIDE', 'credit_override_requests', data.id, data);
  res.status(201).json({ ...data, farmer_name: farmer.full_name, farmer_code: farmer.farmer_code });
});

app.patch('/api/admin/credit-overrides/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const status = req.body?.status === 'approved' ? 'approved' : 'rejected';
  const { data, error } = await supabase.from('credit_override_requests').update({
    status, reviewed_by: req.user.staff_id, reviewed_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, `CREDIT_OVERRIDE_${status.toUpperCase()}`, 'credit_override_requests', req.params.id, { status });
  res.json(data);
});

app.get('/api/admin/overdue-bills', requireAuth, requireRoles('master_admin', 'billing_staff', 'collection_staff'), async (req, res) => {
  let query = supabase
    .from('bills')
    .select('*, farmers(full_name, farmer_code, mobile_number, village, assigned_collector_id, credit_due_period_days)')
    .gt('balance_due', 0)
    .order('bill_date', { ascending: true });
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });

  const items = (data || [])
    .filter((b) => req.user.role !== 'collection_staff' || b.farmers?.assigned_collector_id === req.user.staff_id)
    .map((b) => {
      const dueDate = b.due_date || new Date(new Date(b.bill_date).getTime() + Number(b.farmers?.credit_due_period_days || 30) * 86400000).toISOString().slice(0, 10);
      const days = daysBetween(dueDate);
      return {
        bill_id: b.id,
        bill_number: b.bill_number,
        bill_date: b.bill_date,
        due_date: dueDate,
        days_overdue: days,
        category: overdueCategory(days),
        farmer_id: b.farmer_id,
        farmer_name: b.farmers?.full_name || '',
        farmer_code: b.farmers?.farmer_code || '',
        mobile_number: b.farmers?.mobile_number || '',
        village: b.farmers?.village || '',
        bill_amount: Number(b.total_amount),
        amount_paid: Number(b.amount_paid),
        outstanding_amount: Number(b.balance_due),
      };
    });
  res.json({ items });
});

app.post('/api/admin/payments', requireAuth, requireRoles('master_admin', 'billing_staff', 'collection_staff'), async (req, res) => {
  if (req.user.role === 'collection_staff') {
    const { data: farmer } = await supabase.from('farmers').select('assigned_collector_id').eq('id', req.body?.farmer_id).single();
    if (!farmer || farmer.assigned_collector_id !== req.user.staff_id) {
      return res.status(403).json({ error: 'Collection staff can only collect payments from assigned farmers.' });
    }
  }
  const { data, error } = await supabase.rpc('record_payment_atomic', {
    p_farmer_id: req.body.farmer_id,
    p_staff_id: req.user.staff_id,
    p_bill_ids: req.body.bill_ids?.length ? req.body.bill_ids : null,
    p_amount_paid: Number(req.body.amount_paid || 0),
    p_payment_mode: req.body.payment_mode || 'cash',
    p_reference_note: req.body.reference_note || '',
    p_idempotency_key: req.body.idempotency_key || '',
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.get('/api/collector/dashboard', requireAuth, requireRoles('collection_staff', 'master_admin'), async (req, res) => {
  const collectorId = req.user.staff_id;
  const { data: staff } = await supabase.from('staff_users').select('monthly_collection_target').eq('id', collectorId).maybeSingle();
  const { data: farmers } = await supabase.from('farmers').select('*').eq('assigned_collector_id', collectorId);
  const { data: payments } = await supabase.from('payments').select('*').eq('confirmed_by', collectorId).order('payment_date', { ascending: false }).limit(50);

  const todayPrefix = new Date().toISOString().slice(0, 10);
  const monthPrefix = todayPrefix.slice(0, 7);
  const todaysCollections = (payments || []).filter((p) => String(p.payment_date).startsWith(todayPrefix)).reduce((s, p) => s + Number(p.amount_paid), 0);
  const monthlyCollections = (payments || []).filter((p) => String(p.payment_date).startsWith(monthPrefix)).reduce((s, p) => s + Number(p.amount_paid), 0);

  res.json({
    assigned_farmers_count: (farmers || []).length,
    outstanding_accounts_count: (farmers || []).filter((f) => Number(f.outstanding_balance) > 0).length,
    collection_target: Number(staff?.monthly_collection_target || 0),
    todays_collections: todaysCollections,
    monthly_collections: monthlyCollections,
    assigned_farmers: farmers || [],
    recent_collections: payments || [],
  });
});

app.get('/api/admin/reports/business', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const from = req.query.from ? `${req.query.from}T00:00:00Z` : null;
  const to = req.query.to ? `${req.query.to}T23:59:59Z` : null;
  const [{ data: farmers }, { data: bills }, { data: payments }, { data: billItems }] = await Promise.all([
    supabase.from('farmers').select('*'),
    supabase.from('bills').select('*').order('bill_date', { ascending: true }),
    supabase.from('payments').select('*').order('payment_date', { ascending: true }),
    supabase.from('bill_items').select('*'),
  ]);
  const inRange = (d) => (!from || d >= from) && (!to || d <= to);
  const filteredBills = (bills || []).filter((b) => inRange(b.bill_date));
  const filteredPayments = (payments || []).filter((p) => inRange(p.payment_date));
  const todayStr = new Date().toISOString().slice(0, 10);
  const monthStr = todayStr.slice(0, 7);

  const todaysSales = (bills || []).filter((b) => String(b.bill_date).startsWith(todayStr)).reduce((s, b) => s + Number(b.total_amount), 0);
  const monthlySales = (bills || []).filter((b) => String(b.bill_date).startsWith(monthStr)).reduce((s, b) => s + Number(b.total_amount), 0);
  const totalSales = filteredBills.reduce((s, b) => s + Number(b.total_amount), 0);
  const totalCollections = filteredPayments.reduce((s, p) => s + Number(p.amount_paid), 0);
  const totalOutstanding = (farmers || []).reduce((s, f) => s + Number(f.outstanding_balance), 0);
  const overdueOutstanding = (bills || []).filter((b) => Number(b.balance_due) > 0 && daysBetween(b.due_date || b.bill_date) > 0).reduce((s, b) => s + Number(b.balance_due), 0);

  const salesByDay = {};
  for (const b of filteredBills) {
    const key = String(b.bill_date).slice(0, 10);
    salesByDay[key] = (salesByDay[key] || 0) + Number(b.total_amount);
  }
  const collectionsByDay = {};
  for (const p of filteredPayments) {
    const key = String(p.payment_date).slice(0, 10);
    collectionsByDay[key] = (collectionsByDay[key] || 0) + Number(p.amount_paid);
  }
  const productTotals = {};
  for (const it of (billItems || [])) {
    productTotals[it.product_name] = (productTotals[it.product_name] || 0) + Number(it.line_total);
  }
  const topProducts = Object.entries(productTotals).sort((a, b) => b[1] - a[1]).slice(0, 6).map(([name, revenue]) => ({ name, value: revenue }));
  const topOutstanding = [...(farmers || [])].sort((a, b) => Number(b.outstanding_balance) - Number(a.outstanding_balance)).slice(0, 6).map((f) => ({ name: f.full_name, value: Number(f.outstanding_balance) }));

  res.json({
    todays_sales: todaysSales,
    monthly_sales: monthlySales,
    total_purchases: totalSales,
    total_payments_received: totalCollections,
    total_outstanding: totalOutstanding,
    overdue_outstanding: overdueOutstanding,
    total_farmer_accounts: (farmers || []).length,
    active_credit_accounts: (farmers || []).filter((f) => Number(f.credit_limit) > 0 && f.credit_status !== 'disabled').length,
    sales_trend: Object.entries(salesByDay).slice(-14).map(([label, value]) => ({ label: label.slice(5), value })),
    collection_trend: Object.entries(collectionsByDay).slice(-14).map(([label, value]) => ({ label: label.slice(5), value })),
    top_products: topProducts,
    highest_outstanding_farmers: topOutstanding,
  });
});

app.get('/api/admin/reports/profit', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const [{ data: products }, { data: billItems }, { data: bills }, { data: payments }] = await Promise.all([
    supabase.from('products').select('*'),
    supabase.from('bill_items').select('*'),
    supabase.from('bills').select('total_amount, balance_due'),
    supabase.from('payments').select('amount_paid'),
  ]);
  const costMap = new Map((products || []).map((p) => [p.id, p.purchase_cost]));
  const salesRevenue = (bills || []).reduce((s, b) => s + Number(b.total_amount), 0);
  const outstandingReceivables = (bills || []).reduce((s, b) => s + Number(b.balance_due), 0);
  const paymentsReceived = (payments || []).reduce((s, p) => s + Number(p.amount_paid), 0);

  let totalCogs = 0;
  let revenueWithCost = 0;
  let missingCostCount = 0;
  const byProduct = {};

  for (const it of (billItems || [])) {
    const unitCost = it.product_id ? costMap.get(it.product_id) : null;
    const rev = Number(it.line_total);
    const qty = Number(it.quantity);
    if (unitCost === null || unitCost === undefined) {
      missingCostCount += 1;
      byProduct[it.product_name] = byProduct[it.product_name] || { product_name: it.product_name, quantity: 0, revenue: 0, cogs: null, gross_profit: null, has_cost: false };
      byProduct[it.product_name].quantity += qty;
      byProduct[it.product_name].revenue += rev;
    } else {
      const cogs = Number(unitCost) * qty;
      totalCogs += cogs;
      revenueWithCost += rev;
      byProduct[it.product_name] = byProduct[it.product_name] || { product_name: it.product_name, quantity: 0, revenue: 0, cogs: 0, gross_profit: 0, has_cost: true };
      byProduct[it.product_name].quantity += qty;
      byProduct[it.product_name].revenue += rev;
      byProduct[it.product_name].cogs += cogs;
      byProduct[it.product_name].gross_profit = byProduct[it.product_name].revenue - byProduct[it.product_name].cogs;
    }
  }

  const profitComplete = missingCostCount === 0 && (billItems || []).length > 0;
  const grossProfit = revenueWithCost - totalCogs;
  const margin = revenueWithCost > 0 ? (grossProfit / revenueWithCost) * 100 : 0;

  res.json({
    sales_revenue: salesRevenue,
    cost_of_goods_sold: missingCostCount > 0 && revenueWithCost === 0 ? null : totalCogs,
    gross_profit: missingCostCount > 0 && revenueWithCost === 0 ? null : grossProfit,
    gross_profit_margin: missingCostCount > 0 && revenueWithCost === 0 ? null : margin,
    outstanding_receivables: outstandingReceivables,
    payments_received: paymentsReceived,
    missing_cost_items_count: missingCostCount,
    is_profit_complete: profitComplete,
    product_breakdown: Object.values(byProduct),
  });
});

app.get('/api/admin/reports/credit', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const [{ data: farmers }, { data: bills }, { data: payments }] = await Promise.all([
    supabase.from('farmers').select('*').order('outstanding_balance', { ascending: false }),
    supabase.from('bills').select('farmer_id, bill_date, balance_due, due_date'),
    supabase.from('payments').select('farmer_id, payment_date'),
  ]);

  const items = (farmers || []).map((f) => {
    const fBills = (bills || []).filter((b) => b.farmer_id === f.id);
    const fPays = (payments || []).filter((p) => p.farmer_id === f.id);
    const overdueAmt = fBills.filter((b) => Number(b.balance_due) > 0 && daysBetween(b.due_date || b.bill_date) > 0).reduce((s, b) => s + Number(b.balance_due), 0);
    const lastPay = fPays.map((p) => p.payment_date).sort().pop() || null;
    const lastBuy = fBills.map((b) => b.bill_date).sort().pop() || null;
    return {
      farmer_id: f.id,
      farmer_name: f.full_name,
      farmer_code: f.farmer_code,
      village: f.village,
      credit_limit: Number(f.credit_limit),
      outstanding_balance: Number(f.outstanding_balance),
      available_credit: Math.max(0, Number(f.credit_limit) - Number(f.outstanding_balance)),
      overdue_amount: overdueAmt,
      last_payment_date: lastPay,
      last_purchase_date: lastBuy,
      credit_status: computeCreditStatus(f),
    };
  });
  res.json({ items });
});

// ─── PHASE 4: Inventory, Batches, Expiry, Purchases & Supplier Accounts ──────
function daysUntil(dateStr) {
  if (!dateStr) return null;
  const target = new Date(`${String(dateStr).slice(0, 10)}T00:00:00Z`).getTime();
  const today = new Date();
  const todayUtc = Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate());
  return Math.floor((target - todayUtc) / 86400000);
}

function batchExpiryStatus(batch) {
  if (batch.is_recalled) return 'recalled';
  const days = daysUntil(batch.expiry_date);
  if (days === null) return 'no_expiry';
  if (days < 0) return 'expired';
  if (days <= 30) return 'expiring_30';
  if (days <= 60) return 'expiring_60';
  if (days <= 90) return 'expiring_90';
  return 'valid';
}

function productStockStatus(p) {
  const cur = Number(p.current_stock || 0);
  const min = Number(p.min_stock_alert_level || 0);
  if (cur <= 0) return 'out_of_stock';
  if (min > 0 && cur <= min * 0.5) return 'critical';
  if (min > 0 && cur <= min) return 'low_stock';
  return 'in_stock';
}

app.get('/api/inventory/dashboard', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  const todayStr = new Date().toISOString().slice(0, 10);
  const [{ data: products }, { data: batches }, { data: purchases }, { data: settings }] = await Promise.all([
    supabase.from('products').select('*').eq('is_active', true),
    supabase.from('product_batches').select('*'),
    supabase.from('purchase_entries').select('total_amount, purchase_date, status'),
    supabase.from('shop_inventory_settings').select('allow_negative_stock').eq('id', 1).maybeSingle(),
  ]);

  const prodList = products || [];
  const batchList = batches || [];
  const totalStockQty = prodList.reduce((s, p) => s + Number(p.current_stock || 0), 0);
  const totalPurchaseValue = prodList.reduce((s, p) => s + Math.max(0, Number(p.current_stock || 0)) * Number(p.purchase_cost || 0), 0);
  const todaysPurchases = (purchases || [])
    .filter((pe) => pe.status === 'confirmed' && String(pe.purchase_date).slice(0, 10) === todayStr)
    .reduce((s, pe) => s + Number(pe.total_amount || 0), 0);
  const lowStockCount = prodList.filter((p) => ['low_stock', 'critical'].includes(productStockStatus(p))).length;
  const outOfStockCount = prodList.filter((p) => productStockStatus(p) === 'out_of_stock').length;
  const nearExpiryCount = batchList.filter((b) => Number(b.available_quantity) > 0 && ['expiring_30', 'expiring_60', 'expiring_90'].includes(batchExpiryStatus(b))).length;
  const expiredCount = batchList.filter((b) => Number(b.available_quantity) > 0 && batchExpiryStatus(b) === 'expired').length;

  res.json({
    total_products: prodList.length,
    total_stock_quantity: totalStockQty,
    total_stock_purchase_value: totalPurchaseValue,
    todays_stock_purchases: todaysPurchases,
    low_stock_products: lowStockCount,
    out_of_stock_products: outOfStockCount,
    near_expiry_products: nearExpiryCount,
    expired_products: expiredCount,
    allow_negative_stock: Boolean(settings?.allow_negative_stock),
  });
});

app.patch('/api/inventory/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const allowNeg = Boolean(req.body?.allow_negative_stock);
  const { data, error } = await supabase.from('shop_inventory_settings')
    .update({ allow_negative_stock: allowNeg, updated_by: req.user.staff_id, updated_at: new Date().toISOString() })
    .eq('id', 1).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_INVENTORY_SETTINGS', 'shop_inventory_settings', null, { allow_negative_stock: allowNeg });
  res.json(data);
});

app.get('/api/inventory/products', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  const { data, error } = await supabase
    .from('products')
    .select('*, suppliers:preferred_supplier_id(supplier_name)')
    .order('name', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  const q = String(req.query.q || '').trim().toLowerCase();
  const statusFilter = String(req.query.status || '').trim();
  const categoryFilter = String(req.query.category || '').trim().toLowerCase();
  const supplierFilter = String(req.query.supplier_id || '').trim();

  const items = (data || []).map((p) => ({
    ...p,
    preferred_supplier_name: p.suppliers?.supplier_name || '',
    stock_status: productStockStatus(p),
  })).filter((p) => {
    const matchQ = !q || [p.name, p.brand, p.sku, p.barcode, p.category].some((v) => String(v || '').toLowerCase().includes(q));
    const matchStatus = !statusFilter || p.stock_status === statusFilter;
    const matchCat = !categoryFilter || String(p.category || '').toLowerCase() === categoryFilter;
    const matchSup = !supplierFilter || p.preferred_supplier_id === supplierFilter;
    return matchQ && matchStatus && matchCat && matchSup;
  });
  res.json({ items });
});

app.patch('/api/inventory/products/:id', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const allowed = ['name', 'brand', 'category', 'pack_size', 'sku', 'barcode', 'hsn_code', 'selling_price', 'purchase_cost', 'gst_percent', 'tax_inclusive', 'is_gst_exempt', 'min_stock_alert_level', 'preferred_supplier_id', 'storage_location', 'is_active'];
  const updates = { updated_at: new Date().toISOString() };
  for (const k of allowed) {
    if (req.body?.[k] !== undefined) {
      updates[k] = req.body[k] === '' && ['sku', 'barcode', 'hsn_code', 'preferred_supplier_id'].includes(k) ? null : req.body[k];
    }
  }
  const { data, error } = await supabase.from('products').update(updates).eq('id', req.params.id).select().single();
  if (error) {
    if (String(error.message || '').toLowerCase().includes('barcode')) {
      return res.status(409).json({ error: 'This barcode is already assigned to another product.' });
    }
    return res.status(400).json({ error: error.message });
  }
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_PRODUCT', 'product', req.params.id, updates);
  res.json({ ...data, stock_status: productStockStatus(data) });
});

app.get('/api/inventory/batches', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  let query = supabase
    .from('product_batches')
    .select('*, products(name, brand, pack_size, category), suppliers(supplier_name)')
    .order('expiry_date', { ascending: true, nullsFirst: false });
  if (req.query.product_id) query = query.eq('product_id', req.query.product_id);
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  const expiryFilter = String(req.query.expiry_status || '');
  const items = (data || []).map((b) => ({
    ...b,
    product_name: b.products?.name || '',
    brand: b.products?.brand || '',
    supplier_name: b.suppliers?.supplier_name || '',
    days_to_expiry: daysUntil(b.expiry_date),
    expiry_status: batchExpiryStatus(b),
  })).filter((b) => !expiryFilter || b.expiry_status === expiryFilter);
  res.json({ items });
});

app.patch('/api/inventory/batches/:id/recall', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const recalled = Boolean(req.body?.is_recalled);
  const reason = String(req.body?.reason || '').trim();
  const { data, error } = await supabase.from('product_batches').update({
    is_recalled: recalled, recall_reason: reason, updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await supabase.from('stock_audit_logs').insert({
    product_id: data.product_id, batch_id: data.id, action: recalled ? 'BATCH_RECALLED' : 'BATCH_UNRECALLED',
    reason: reason || 'Recall status updated', actor_id: req.user.staff_id, actor_role: req.user.role,
  });
  res.json({ ...data, expiry_status: batchExpiryStatus(data) });
});

app.get('/api/inventory/movements', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  let query = supabase
    .from('stock_movements')
    .select('*, products(name), staff_users:authorized_by(full_name)')
    .order('created_at', { ascending: false })
    .limit(200);
  if (req.query.product_id) query = query.eq('product_id', req.query.product_id);
  const { data, error } = await query;
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    items: (data || []).map((m) => ({
      ...m,
      product_name: m.products?.name || '',
      authorized_by_name: m.staff_users?.full_name || '',
    })),
  });
});

app.post('/api/inventory/adjust', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const allowNeg = req.user.role === 'master_admin' && Boolean(req.body?.allow_negative);
  const { data, error } = await supabase.rpc('adjust_stock_atomic', {
    p_product_id: req.body?.product_id,
    p_batch_id: req.body?.batch_id || null,
    p_quantity_delta: Number(req.body?.quantity_delta || 0),
    p_reason: String(req.body?.reason || '').trim(),
    p_staff_id: req.user.staff_id,
    p_actor_role: req.user.role,
    p_allow_negative: allowNeg,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.post('/api/inventory/transfer', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await supabase.rpc('transfer_stock_atomic', {
    p_product_id: req.body?.product_id,
    p_batch_id: req.body?.batch_id || null,
    p_quantity: Number(req.body?.quantity || 0),
    p_from_location: req.body?.from_location || null,
    p_to_location: String(req.body?.to_location || '').trim(),
    p_reason: String(req.body?.reason || '').trim(),
    p_staff_id: req.user.staff_id,
    p_actor_role: req.user.role,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.get('/api/inventory/low-stock', requireAuth, requireRoles('master_admin', 'stock_manager', 'billing_staff'), async (req, res) => {
  const [{ data: products }, { data: movements }, { data: purchases }] = await Promise.all([
    supabase.from('products').select('*, suppliers:preferred_supplier_id(supplier_name)').eq('is_active', true),
    supabase.from('stock_movements').select('product_id, quantity_delta, created_at').eq('movement_type', 'sale_out'),
    supabase.from('purchase_entry_items').select('product_id, purchase_entries(purchase_date, status)'),
  ]);

  const items = (products || [])
    .map((p) => {
      const status = productStockStatus(p);
      const salesQty = (movements || []).filter((m) => m.product_id === p.id).reduce((s, m) => s + Math.abs(Number(m.quantity_delta)), 0);
      const avgMonthly = Number((salesQty / 3).toFixed(2));
      const lastPurchase = (purchases || [])
        .filter((pi) => pi.product_id === p.id && pi.purchase_entries?.status === 'confirmed')
        .map((pi) => pi.purchase_entries.purchase_date)
        .sort()
        .pop() || null;
      const target = Math.max(Number(p.min_stock_alert_level) * 2, avgMonthly);
      const suggested = Math.max(0, Math.ceil(target - Number(p.current_stock)));
      return {
        product_id: p.id,
        product_name: p.name,
        brand: p.brand,
        pack_size: p.pack_size,
        current_stock: Number(p.current_stock),
        min_stock_alert_level: Number(p.min_stock_alert_level),
        stock_status: status,
        avg_sales_quantity: avgMonthly,
        suggested_reorder_qty: suggested,
        last_purchase_date: lastPurchase,
        preferred_supplier_id: p.preferred_supplier_id,
        preferred_supplier_name: p.suppliers?.supplier_name || '',
      };
    })
    .filter((it) => ['out_of_stock', 'critical', 'low_stock'].includes(it.stock_status));
  res.json({ items });
});

// Suppliers & Supplier Accounts
app.get('/api/inventory/suppliers', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await supabase.from('suppliers').select('*').order('supplier_name', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/inventory/suppliers', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const opening = Number(req.body?.opening_balance || 0);
  const { data, error } = await supabase.from('suppliers').insert({
    supplier_name: String(req.body?.supplier_name || '').trim(),
    company_name: String(req.body?.company_name || '').trim(),
    mobile_number: String(req.body?.mobile_number || '').trim(),
    email: String(req.body?.email || '').trim(),
    address: String(req.body?.address || '').trim(),
    gstin: String(req.body?.gstin || '').trim(),
    contact_person: String(req.body?.contact_person || '').trim(),
    opening_balance: opening,
    outstanding_payable: opening,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  if (opening !== 0) {
    await supabase.from('supplier_ledger').insert({
      supplier_id: data.id, entry_type: 'debit', reference_number: 'OPENING',
      description: 'Opening Payable Balance', debit_amount: Math.max(opening, 0),
      credit_amount: Math.max(-opening, 0), running_balance: opening, created_by: req.user.staff_id,
    });
  }
  res.status(201).json(data);
});

app.get('/api/inventory/suppliers/:id/ledger', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const [{ data: supplier }, { data: ledger }, { data: purchases }, { data: payments }] = await Promise.all([
    supabase.from('suppliers').select('*').eq('id', req.params.id).single(),
    supabase.from('supplier_ledger').select('*').eq('supplier_id', req.params.id).order('txn_date', { ascending: true }).order('created_at', { ascending: true }),
    supabase.from('purchase_entries').select('*, purchase_entry_items(*)').eq('supplier_id', req.params.id).order('purchase_date', { ascending: false }),
    supabase.from('supplier_payments').select('*').eq('supplier_id', req.params.id).order('payment_date', { ascending: false }),
  ]);
  if (!supplier) return res.status(404).json({ error: 'Supplier not found' });
  res.json({ supplier, ledger: ledger || [], purchases: purchases || [], payments: payments || [] });
});

app.post('/api/inventory/supplier-payments', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await supabase.rpc('record_supplier_payment_atomic', {
    p_supplier_id: req.body?.supplier_id,
    p_purchase_entry_id: req.body?.purchase_entry_id || null,
    p_amount_paid: Number(req.body?.amount_paid || 0),
    p_payment_mode: req.body?.payment_mode || 'bank_transfer',
    p_reference_note: req.body?.reference_note || '',
    p_idempotency_key: req.body?.idempotency_key || '',
    p_staff_id: req.user.staff_id,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

// Supplier Purchase Entries (draft & confirmed)
app.get('/api/inventory/purchases', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await supabase
    .from('purchase_entries')
    .select('*, suppliers(supplier_name, company_name), purchase_entry_items(*)')
    .order('created_at', { ascending: false })
    .limit(100);
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    items: (data || []).map((pe) => ({
      ...pe,
      supplier_name: pe.suppliers?.supplier_name || '',
      items: pe.purchase_entry_items || [],
    })),
  });
});

app.post('/api/inventory/purchases', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const items = Array.isArray(req.body?.items) ? req.body.items : [];
  if (!req.body?.supplier_id || !req.body?.supplier_invoice_number || !items.length) {
    return res.status(400).json({ error: 'Supplier, invoice number, and at least one product line are required.' });
  }
  let subtotal = 0; let totalDiscount = 0; let totalGst = 0;
  const computedLines = items.map((it) => {
    const qty = Number(it.quantity || 0);
    const price = Number(it.purchase_price || 0);
    const disc = Number(it.discount_amount || 0);
    const gstPct = Number(it.gst_percent || 0);
    const base = qty * price;
    const taxable = Math.max(0, base - disc);
    const gstAmt = Number(((taxable * gstPct) / 100).toFixed(2));
    subtotal += base; totalDiscount += disc; totalGst += gstAmt;
    return {
      product_id: it.product_id,
      product_name: it.product_name,
      batch_number: String(it.batch_number || '').trim(),
      pack_size: String(it.pack_size || ''),
      quantity: qty,
      free_quantity: Number(it.free_quantity || 0),
      purchase_price: price,
      discount_amount: disc,
      gst_percent: gstPct,
      gst_amount: gstAmt,
      line_total: Number((taxable + gstAmt).toFixed(2)),
      manufacturing_date: it.manufacturing_date || null,
      expiry_date: it.expiry_date || null,
      storage_location: it.storage_location || 'Main Store',
    };
  });
  const totalAmount = Number((Math.max(0, subtotal - totalDiscount) + totalGst).toFixed(2));
  const amountPaid = Math.min(Number(req.body?.amount_paid || 0), totalAmount);
  const purchaseCode = `SKAS-PO-${Date.now().toString().slice(-6)}`;

  const { data: entry, error } = await supabase.from('purchase_entries').insert({
    purchase_code: purchaseCode,
    supplier_id: req.body.supplier_id,
    supplier_invoice_number: String(req.body.supplier_invoice_number).trim(),
    purchase_date: req.body.purchase_date || new Date().toISOString().slice(0, 10),
    status: 'draft',
    payment_status: req.body.payment_status || (amountPaid >= totalAmount ? 'paid' : amountPaid > 0 ? 'partially_paid' : 'credit'),
    subtotal, total_discount: totalDiscount, total_gst: totalGst, total_amount: totalAmount, amount_paid: amountPaid,
    notes: String(req.body.notes || ''),
    idempotency_key: req.body.idempotency_key || null,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });

  await supabase.from('purchase_entry_items').insert(computedLines.map((l) => ({ ...l, purchase_entry_id: entry.id })));

  if (req.body.confirm_now) {
    const { data: confirmed, error: cErr } = await supabase.rpc('confirm_purchase_entry_atomic', {
      p_purchase_id: entry.id,
      p_staff_id: req.user.staff_id,
    });
    if (cErr) return res.status(400).json({ error: cErr.message });
    return res.status(201).json({ ...confirmed, items: computedLines });
  }
  res.status(201).json({ ...entry, items: computedLines });
});

app.post('/api/inventory/purchases/:id/confirm', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const { data, error } = await supabase.rpc('confirm_purchase_entry_atomic', {
    p_purchase_id: req.params.id,
    p_staff_id: req.user.staff_id,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

// Stock Reports (8 types with date, product & supplier filters)
app.get('/api/inventory/reports/:type', requireAuth, requireRoles('master_admin', 'stock_manager'), async (req, res) => {
  const reportType = req.params.type;
  const from = req.query.from ? String(req.query.from) : null;
  const to = req.query.to ? String(req.query.to) : null;
  const productId = req.query.product_id ? String(req.query.product_id) : null;
  const supplierId = req.query.supplier_id ? String(req.query.supplier_id) : null;

  const inRange = (d) => {
    const day = String(d || '').slice(0, 10);
    return (!from || day >= from) && (!to || day <= to);
  };

  if (reportType === 'current_stock' || reportType === 'valuation') {
    const { data } = await supabase.from('products').select('*, suppliers:preferred_supplier_id(supplier_name)').order('name');
    const rows = (data || [])
      .filter((p) => (!productId || p.id === productId) && (!supplierId || p.preferred_supplier_id === supplierId))
      .map((p) => ({
        title: p.name,
        subtitle: `${p.brand} • ${p.pack_size} • ${p.storage_location}`,
        metric1: `Qty: ${Number(p.current_stock)}`,
        metric2: `Cost: ₹${Number(p.purchase_cost || 0).toFixed(2)}`,
        value: Number(p.current_stock) * Number(reportType === 'valuation' ? (p.purchase_cost || 0) : p.selling_price),
        status: productStockStatus(p),
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'batch_wise' || reportType === 'expiry') {
    const { data } = await supabase.from('product_batches').select('*, products(name, brand), suppliers(supplier_name)').order('expiry_date', { ascending: true });
    const rows = (data || [])
      .filter((b) => (!productId || b.product_id === productId) && (!supplierId || b.supplier_id === supplierId))
      .filter((b) => reportType !== 'expiry' || ['expired', 'expiring_30', 'expiring_60', 'expiring_90', 'recalled'].includes(batchExpiryStatus(b)))
      .map((b) => ({
        title: `${b.products?.name || ''} — Batch ${b.batch_number}`,
        subtitle: `Exp: ${b.expiry_date || 'N/A'} • ${b.suppliers?.supplier_name || ''} • ${b.storage_location}`,
        metric1: `Qty: ${Number(b.available_quantity)}`,
        metric2: `Days: ${daysUntil(b.expiry_date) ?? '—'}`,
        value: Number(b.available_quantity) * Number(b.purchase_price || 0),
        status: batchExpiryStatus(b),
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'low_stock') {
    const { data } = await supabase.from('products').select('*, suppliers:preferred_supplier_id(supplier_name)');
    const rows = (data || [])
      .filter((p) => ['low_stock', 'critical', 'out_of_stock'].includes(productStockStatus(p)))
      .filter((p) => (!productId || p.id === productId) && (!supplierId || p.preferred_supplier_id === supplierId))
      .map((p) => ({
        title: p.name,
        subtitle: `${p.brand} • Pref: ${p.suppliers?.supplier_name || 'Unassigned'}`,
        metric1: `Cur: ${Number(p.current_stock)}`,
        metric2: `Min: ${Number(p.min_stock_alert_level)}`,
        value: Math.max(0, Number(p.min_stock_alert_level) * 2 - Number(p.current_stock)),
        status: productStockStatus(p),
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'purchases') {
    const { data } = await supabase.from('purchase_entries').select('*, suppliers(supplier_name)').order('purchase_date', { ascending: false });
    const rows = (data || [])
      .filter((pe) => inRange(pe.purchase_date) && (!supplierId || pe.supplier_id === supplierId))
      .map((pe) => ({
        title: `${pe.purchase_code} • ${pe.suppliers?.supplier_name || ''}`,
        subtitle: `Inv: ${pe.supplier_invoice_number} • ${pe.purchase_date}`,
        metric1: pe.status,
        metric2: pe.payment_status,
        value: Number(pe.total_amount),
        status: pe.status,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'movements') {
    const { data } = await supabase.from('stock_movements').select('*, products(name)').order('created_at', { ascending: false }).limit(200);
    const rows = (data || [])
      .filter((m) => inRange(m.created_at) && (!productId || m.product_id === productId))
      .map((m) => ({
        title: `${m.products?.name || ''} (${m.movement_type})`,
        subtitle: `${m.reference_number} • ${m.batch_number || '—'} • ${m.reason}`,
        metric1: `Delta: ${Number(m.quantity_delta) > 0 ? '+' : ''}${Number(m.quantity_delta)}`,
        metric2: `Bal: ${Number(m.balance_after)}`,
        value: Number(m.quantity_delta),
        status: m.movement_type,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + Math.abs(r.value), 0) });
  }

  if (reportType === 'product_sales') {
    const { data } = await supabase.from('bill_items').select('*, bills(bill_date, is_cancelled)');
    const map = {};
    for (const bi of (data || [])) {
      if (bi.bills?.is_cancelled) continue;
      if (!inRange(bi.bills?.bill_date)) continue;
      if (productId && bi.product_id !== productId) continue;
      map[bi.product_name] = map[bi.product_name] || { qty: 0, revenue: 0 };
      map[bi.product_name].qty += Number(bi.quantity);
      map[bi.product_name].revenue += Number(bi.line_total);
    }
    const rows = Object.entries(map).sort((a, b) => b[1].revenue - a[1].revenue).map(([name, st]) => ({
      title: name,
      subtitle: 'Confirmed Farmer Sales',
      metric1: `Qty: ${st.qty}`,
      metric2: '',
      value: st.revenue,
      status: 'sold',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  res.status(400).json({ error: `Unknown report type: ${reportType}` });
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 5: POS BILLING, GST SETTINGS, BARCODE, CASH BOOK & SHOP CLOSING
// ═══════════════════════════════════════════════════════════════════════════

app.get('/api/pos/settings', requireAuth, requireRoles('master_admin', 'billing_staff', 'stock_manager'), async (_req, res) => {
  const { data, error } = await supabase.from('business_settings').select('*').eq('id', 1).maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  res.json(data || {
    business_name: 'SRI KUMARAN AGRO SERVICE',
    address: '', phone: '', email: '', gstin: null, state_code: '',
    gst_enabled: false, invoice_terms: '', custom_payment_modes: [],
  });
});

app.put('/api/pos/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const payload = {
    id: 1,
    business_name: String(req.body?.business_name || 'SRI KUMARAN AGRO SERVICE').trim() || 'SRI KUMARAN AGRO SERVICE',
    address: String(req.body?.address || '').trim(),
    phone: String(req.body?.phone || '').trim(),
    email: String(req.body?.email || '').trim(),
    gstin: req.body?.gstin ? String(req.body.gstin).trim().toUpperCase() : null,
    state_code: String(req.body?.state_code || '').trim(),
    gst_enabled: Boolean(req.body?.gst_enabled),
    invoice_terms: String(req.body?.invoice_terms || '').trim(),
    custom_payment_modes: Array.isArray(req.body?.custom_payment_modes)
      ? req.body.custom_payment_modes.map((m) => String(m).trim()).filter(Boolean)
      : [],
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('business_settings').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_BUSINESS_GST_SETTINGS', 'business_settings', null, payload);
  res.json(data);
});

app.get('/api/pos/barcode/:code', requireAuth, requireRoles('master_admin', 'billing_staff', 'stock_manager'), async (req, res) => {
  const code = String(req.params.code || '').trim();
  if (!code) return res.status(400).json({ error: 'Barcode is required.' });
  const { data: product, error } = await supabase
    .from('products')
    .select('*')
    .eq('barcode', code)
    .maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  if (!product) return res.status(404).json({ error: `No product found for barcode ${code}` });

  const { data: batches } = await supabase
    .from('product_batches')
    .select('*')
    .eq('product_id', product.id)
    .order('expiry_date', { ascending: true, nullsFirst: false });

  const enrichedBatches = (batches || []).map((b) => ({
    ...b,
    days_to_expiry: daysUntil(b.expiry_date),
    expiry_status: batchExpiryStatus(b),
  }));
  const sellableBatches = enrichedBatches.filter(
    (b) => Number(b.available_quantity) > 0 && !b.is_recalled && b.expiry_status !== 'expired',
  );
  const warnings = [];
  if (!product.is_active) warnings.push('Product is inactive');
  if (Number(product.current_stock) <= 0) warnings.push('Out of stock');
  if (enrichedBatches.length > 0 && sellableBatches.length === 0) {
    warnings.push('No non-expired, non-recalled batches available');
  }
  res.json({
    product: { ...product, stock_status: productStockStatus(product) },
    sellable_batches: sellableBatches,
    warnings,
  });
});

app.post('/api/pos/bills', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data: farmer } = await supabase.from('farmers').select('*').eq('id', req.body?.farmer_id).maybeSingle();
  if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });

  const { data: biz } = await supabase.from('business_settings').select('*').eq('id', 1).maybeSingle();
  const gstEnabled = Boolean(biz?.gst_enabled);
  const items = Array.isArray(req.body?.items) ? req.body.items : [];
  if (!items.length) return res.status(400).json({ error: 'Add at least one product to the bill.' });

  const billTotal = items.reduce((sum, it) => {
    const qty = Number(it.quantity || 0);
    const rate = Number(it.unit_price || 0);
    const disc = Number(it.discount_amount || 0);
    const net = Math.max(0, qty * rate - disc);
    const gstPct = !gstEnabled || it.is_exempt ? 0 : Number(it.gst_percent || 0);
    if (it.is_tax_inclusive && gstPct > 0) return sum + net;
    return sum + net + (net * gstPct) / 100;
  }, 0);

  const amountPaid = Math.max(0, Number(req.body?.amount_paid || 0));
  const projectedDue = Number(farmer.outstanding_balance) + Math.max(0, billTotal - amountPaid);

  const creditBlocked =
    farmer.credit_status === 'disabled' ||
    farmer.credit_status === 'on_hold' ||
    projectedDue > Number(farmer.credit_limit || 0);

  if (creditBlocked && req.user.role !== 'master_admin') {
    const overrideId = req.body?.credit_override_id;
    let approved = false;
    if (overrideId) {
      const { data: ov } = await supabase
        .from('credit_override_requests')
        .select('id, status, farmer_id')
        .eq('id', overrideId)
        .eq('farmer_id', farmer.id)
        .eq('status', 'approved')
        .maybeSingle();
      approved = Boolean(ov);
    }
    if (!approved) {
      return res.status(409).json({
        error: 'Farmer Credit Limit Exceeded. Collect more payment or request Admin approval.',
        code: 'CREDIT_LIMIT_EXCEEDED',
        projected_outstanding: projectedDue,
        credit_limit: Number(farmer.credit_limit || 0),
      });
    }
  }

  const allowNegative = req.user.role === 'master_admin' && Boolean(req.body?.allow_negative_stock);
  const { data, error } = await supabase.rpc('create_pos_bill_atomic', {
    p_farmer_id: req.body.farmer_id,
    p_staff_id: req.user.staff_id,
    p_items: items,
    p_amount_paid: amountPaid,
    p_payment_mode: String(req.body?.payment_mode || 'cash').toLowerCase(),
    p_notes: String(req.body?.notes || ''),
    p_is_inter_state: Boolean(req.body?.is_inter_state),
    p_idempotency_key: req.body?.idempotency_key || null,
    p_allow_negative: allowNegative,
  });
  if (error) return res.status(400).json({ error: error.message });

  // Phase 6: Award eligible loyalty points atomically (non-blocking if disabled)
  let loyaltyAward = null;
  if (data?.bill_id && !data?.duplicate) {
    try {
      const { data: lData } = await supabase.rpc('award_bill_loyalty_points_atomic', {
        p_bill_id: data.bill_id,
        p_staff_id: req.user.staff_id,
      });
      loyaltyAward = lData || null;
    } catch (_e) { /* keep billing resilient */ }
  }

  // Fetch full bill with items for PDF/print/receipt display
  const { data: fullBill } = await supabase
    .from('bills')
    .select('*, bill_items(*)')
    .eq('id', data.bill_id)
    .maybeSingle();

  // Phase 9: Auto-issue opaque bill verification QR token (non-blocking)
  let billVerifyCode = null;
  if (data?.bill_id) {
    try {
      const code = `SKB-${crypto.randomBytes(6).toString('hex').toUpperCase()}`;
      const hash = crypto.createHash('sha256').update(code).digest('hex');
      const { data: existingTk } = await supabase.from('bill_verification_tokens').select('verification_code').eq('bill_id', data.bill_id).maybeSingle();
      if (existingTk?.verification_code) {
        billVerifyCode = existingTk.verification_code;
      } else {
        await supabase.from('bill_verification_tokens').insert({ bill_id: data.bill_id, verification_code: code, token_hash: hash });
        billVerifyCode = code;
      }
    } catch (_e) { /* keep billing resilient */ }
  }

  res.status(201).json({ ...data, loyalty_award: loyaltyAward, verification_code: billVerifyCode, bill: fullBill || null });
});

app.post('/api/pos/credit-notes', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const billId = req.body?.bill_id;
  const amount = Number(req.body?.amount || 0);
  const reason = String(req.body?.reason || '').trim();
  if (!billId || amount <= 0 || reason.length < 3) {
    return res.status(400).json({ error: 'Valid bill ID, positive amount, and reason are required.' });
  }
  const { data: bill } = await supabase.from('bills').select('*').eq('id', billId).maybeSingle();
  if (!bill) return res.status(404).json({ error: 'Bill not found.' });
  if (amount > Number(bill.total_amount)) {
    return res.status(400).json({ error: 'Credit note amount cannot exceed the invoice total.' });
  }
  const cnNo = `CN-${Date.now().toString().slice(-6)}`;
  const { data, error } = await supabase.from('credit_notes').insert({
    credit_note_number: cnNo,
    bill_id: bill.id,
    farmer_id: bill.farmer_id,
    amount,
    reason,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'CREATE_CREDIT_NOTE', 'credit_note', data.id, { cnNo, billId, amount, reason });
  res.status(201).json(data);
});

async function computeDailyAccountingSummary(dateStr) {
  const target = /^\d{4}-\d{2}-\d{2}$/.test(String(dateStr || ''))
    ? String(dateStr)
    : new Date().toISOString().slice(0, 10);

  const [{ data: entries }, { data: bills }, { data: payments }, { data: closing }] = await Promise.all([
    supabase.from('cash_book_entries').select('*, staff_users:created_by(full_name)').eq('entry_date', target).order('created_at', { ascending: true }),
    supabase.from('bills').select('*').gte('bill_date', `${target}T00:00:00Z`).lte('bill_date', `${target}T23:59:59Z`),
    supabase.from('payments').select('*').gte('payment_date', `${target}T00:00:00Z`).lte('payment_date', `${target}T23:59:59Z`).eq('status', 'confirmed'),
    supabase.from('daily_shop_closings').select('*, closed_staff:closed_by(full_name)').eq('closing_date', target).maybeSingle(),
  ]);

  const cbList = (entries || []).map((e) => ({ ...e, created_by_name: e.staff_users?.full_name || '' }));
  const activeBills = (bills || []).filter((b) => !b.is_cancelled);
  const payList = payments || [];

  const openingCash = cbList.filter((e) => e.direction === 'in' && e.category === 'opening').reduce((s, e) => s + Number(e.amount), 0);
  const cashIn = cbList.filter((e) => e.direction === 'in' && e.category !== 'opening').reduce((s, e) => s + Number(e.amount), 0);
  const cashOut = cbList.filter((e) => e.direction === 'out').reduce((s, e) => s + Number(e.amount), 0);
  const supplierPayments = cbList.filter((e) => e.direction === 'out' && e.category === 'supplier_payment').reduce((s, e) => s + Number(e.amount), 0);
  const totalExpenses = cbList.filter((e) => e.direction === 'out' && e.category !== 'supplier_payment').reduce((s, e) => s + Number(e.amount), 0);
  const expectedClosing = Number((openingCash + cashIn - cashOut).toFixed(2));

  const totalSales = activeBills.reduce((s, b) => s + Number(b.total_amount), 0);
  const cashSales = activeBills.filter((b) => String(b.payment_mode || '').toLowerCase() === 'cash').reduce((s, b) => s + Number(b.amount_paid), 0);
  const creditSales = activeBills.reduce((s, b) => s + Number(b.balance_due), 0);
  const totalCollections = payList.reduce((s, p) => s + Number(p.amount_paid), 0);
  const upiCollections = payList.filter((p) => String(p.payment_mode || '').toLowerCase() === 'upi').reduce((s, p) => s + Number(p.amount_paid), 0);
  const bankCollections = payList.filter((p) => ['bank_transfer', 'bank', 'neft', 'rtgs'].includes(String(p.payment_mode || '').toLowerCase())).reduce((s, p) => s + Number(p.amount_paid), 0);

  return {
    date: target,
    opening_cash: openingCash,
    cash_in: cashIn,
    cash_out: cashOut,
    expected_closing_cash: expectedClosing,
    supplier_payments: supplierPayments,
    total_expenses: totalExpenses,
    cash_sales: cashSales,
    upi_collections: upiCollections,
    bank_collections: bankCollections,
    credit_sales: creditSales,
    total_sales: totalSales,
    total_collections: totalCollections,
    entries: cbList,
    closing: closing ? { ...closing, closed_by_name: closing.closed_staff?.full_name || '' } : null,
  };
}

app.get('/api/accounting/cash-book', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  try {
    const summary = await computeDailyAccountingSummary(req.query.date);
    res.json(summary);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/accounting/cash-book', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const { data, error } = await supabase.rpc('record_cash_book_entry_atomic', {
    p_entry_date: req.body?.entry_date || new Date().toISOString().slice(0, 10),
    p_direction: req.body?.direction || 'in',
    p_category: req.body?.category || 'other_receipt',
    p_amount: Number(req.body?.amount || 0),
    p_description: String(req.body?.description || '').trim(),
    p_staff_id: req.user.staff_id,
    p_idempotency_key: req.body?.idempotency_key || null,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.get('/api/accounting/closing', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  try {
    const summary = await computeDailyAccountingSummary(req.query.date);
    res.json(summary);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/accounting/closing', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const dateStr = req.body?.closing_date || new Date().toISOString().slice(0, 10);
  const { data, error } = await supabase.rpc('close_day_atomic', {
    p_closing_date: dateStr,
    p_actual_physical_cash: Number(req.body?.actual_physical_cash || 0),
    p_difference_reason: String(req.body?.difference_reason || '').trim(),
    p_staff_id: req.user.staff_id,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.post('/api/accounting/closing/:date/reopen', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const reason = String(req.body?.reason || '').trim();
  if (reason.length < 3) return res.status(400).json({ error: 'A reopen reason is required.' });
  const { data, error } = await supabase
    .from('daily_shop_closings')
    .update({
      is_closed: false,
      reopen_reason: reason,
      reopened_by: req.user.staff_id,
      reopened_at: new Date().toISOString(),
      updated_at: new Date().toISOString(),
    })
    .eq('closing_date', req.params.date)
    .select()
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'REOPEN_DAY', 'daily_shop_closing', data.id, { date: req.params.date, reason });
  res.json(data);
});

app.get('/api/accounting/reports/:type', requireAuth, requireRoles('master_admin', 'billing_staff'), async (req, res) => {
  const reportType = String(req.params.type || '');
  const from = String(req.query.from || '');
  const to = String(req.query.to || '');
  const q = String(req.query.q || '').trim().toLowerCase();
  const inRange = (d) => {
    const s = String(d || '').slice(0, 10);
    if (from && s < from) return false;
    if (to && s > to) return false;
    return true;
  };
  const matchQ = (...vals) => !q || vals.some((v) => String(v || '').toLowerCase().includes(q));

  if (reportType === 'daily_sales') {
    const { data } = await supabase.from('bills').select('*, farmers(full_name, farmer_code)').order('bill_date', { ascending: false });
    const rows = (data || []).filter((b) => !b.is_cancelled && inRange(b.bill_date) && matchQ(b.bill_number, b.farmers?.full_name, b.payment_mode))
      .map((b) => ({
        title: `${b.bill_number} — ${b.farmers?.full_name || ''}`,
        subtitle: `${String(b.bill_date).slice(0, 10)} • Mode: ${String(b.payment_mode || '').toUpperCase()}`,
        metric1: `Paid: ₹${Number(b.amount_paid).toFixed(2)}`,
        metric2: `Due: ₹${Number(b.balance_due).toFixed(2)}`,
        value: Number(b.total_amount),
        status: b.status,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'gst_sales') {
    const { data } = await supabase.from('bills').select('*, farmers(full_name, gstin)').order('bill_date', { ascending: false });
    const rows = (data || []).filter((b) => !b.is_cancelled && inRange(b.bill_date) && matchQ(b.bill_number, b.farmers?.full_name, b.customer_gstin_snapshot))
      .map((b) => ({
        title: `${b.bill_number} — ${b.farmers?.full_name || ''}`,
        subtitle: `${String(b.bill_date).slice(0, 10)} • GSTIN: ${b.customer_gstin_snapshot || 'Unregistered'} • ${b.is_inter_state ? 'Inter-State' : 'Intra-State'}`,
        metric1: `Taxable: ₹${Number(b.taxable_value || 0).toFixed(2)}`,
        metric2: `GST: ₹${Number(b.total_gst || 0).toFixed(2)} (C:${Number(b.cgst_amount || 0).toFixed(2)} S:${Number(b.sgst_amount || 0).toFixed(2)} I:${Number(b.igst_amount || 0).toFixed(2)})`,
        value: Number(b.total_amount),
        status: Number(b.total_gst || 0) > 0 ? 'gst' : 'exempt',
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'credit_sales') {
    const { data } = await supabase.from('bills').select('*, farmers(full_name, farmer_code)').gt('balance_due', 0).order('bill_date', { ascending: false });
    const rows = (data || []).filter((b) => !b.is_cancelled && inRange(b.bill_date) && matchQ(b.bill_number, b.farmers?.full_name))
      .map((b) => ({
        title: `${b.bill_number} — ${b.farmers?.full_name || ''}`,
        subtitle: `${String(b.bill_date).slice(0, 10)} • ${b.farmers?.farmer_code || ''}`,
        metric1: `Bill: ₹${Number(b.total_amount).toFixed(2)}`,
        metric2: `Paid: ₹${Number(b.amount_paid).toFixed(2)}`,
        value: Number(b.balance_due),
        status: b.status,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'cash_collection' || reportType === 'upi_collection') {
    const modeTarget = reportType === 'cash_collection' ? 'cash' : 'upi';
    const { data } = await supabase.from('payments').select('*, farmers(full_name)').eq('status', 'confirmed').order('payment_date', { ascending: false });
    const rows = (data || []).filter((p) => String(p.payment_mode || '').toLowerCase() === modeTarget && inRange(p.payment_date) && matchQ(p.receipt_number, p.farmers?.full_name))
      .map((p) => ({
        title: `${p.receipt_number} — ${p.farmers?.full_name || ''}`,
        subtitle: `${String(p.payment_date).slice(0, 10)} • ${p.reference_note || ''}`,
        metric1: modeTarget.toUpperCase(),
        metric2: `Bal After: ₹${Number(p.balance_after).toFixed(2)}`,
        value: Number(p.amount_paid),
        status: 'confirmed',
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'payment_modes') {
    const { data } = await supabase.from('payments').select('*').eq('status', 'confirmed');
    const grouped = {};
    for (const p of (data || [])) {
      if (!inRange(p.payment_date)) continue;
      const mode = String(p.payment_mode || 'other').toUpperCase();
      grouped[mode] = grouped[mode] || { count: 0, total: 0 };
      grouped[mode].count += 1;
      grouped[mode].total += Number(p.amount_paid);
    }
    const rows = Object.entries(grouped).map(([mode, st]) => ({
      title: mode,
      subtitle: `${st.count} confirmed receipt(s)`,
      metric1: `Txns: ${st.count}`,
      metric2: '',
      value: st.total,
      status: 'confirmed',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'cash_book') {
    const { data } = await supabase.from('cash_book_entries').select('*, staff_users:created_by(full_name)').order('entry_date', { ascending: false }).order('created_at', { ascending: false });
    const rows = (data || []).filter((e) => inRange(e.entry_date) && matchQ(e.txn_number, e.description, e.category))
      .map((e) => ({
        title: `${e.txn_number} — ${e.description}`,
        subtitle: `${e.entry_date} • ${e.category} • ${e.staff_users?.full_name || ''}`,
        metric1: e.direction === 'in' ? 'CASH IN' : 'CASH OUT',
        metric2: '',
        value: e.direction === 'in' ? Number(e.amount) : -Number(e.amount),
        status: e.direction,
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'shop_closing') {
    const { data } = await supabase.from('daily_shop_closings').select('*, staff_users:closed_by(full_name)').order('closing_date', { ascending: false });
    const rows = (data || []).filter((c) => inRange(c.closing_date))
      .map((c) => ({
        title: `Closing ${c.closing_date} (${c.is_closed ? 'Closed' : 'Reopened'})`,
        subtitle: `By: ${c.staff_users?.full_name || ''} • Diff Reason: ${c.difference_reason || 'None'}`,
        metric1: `Exp: ₹${Number(c.expected_closing_cash).toFixed(2)} / Act: ₹${Number(c.actual_physical_cash).toFixed(2)}`,
        metric2: `Diff: ₹${Number(c.cash_difference).toFixed(2)}`,
        value: Number(c.total_sales),
        status: c.is_closed ? 'closed' : 'open',
      }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'product_sales') {
    const { data } = await supabase.from('bill_items').select('*, bills(bill_date, is_cancelled)');
    const map = {};
    for (const bi of (data || [])) {
      if (bi.bills?.is_cancelled || !inRange(bi.bills?.bill_date)) continue;
      if (!matchQ(bi.product_name, bi.brand, bi.hsn_code)) continue;
      map[bi.product_name] = map[bi.product_name] || { qty: 0, rev: 0, gst: 0 };
      map[bi.product_name].qty += Number(bi.quantity);
      map[bi.product_name].rev += Number(bi.line_total);
      map[bi.product_name].gst += Number(bi.gst_amount || 0);
    }
    const rows = Object.entries(map).sort((a, b) => b[1].rev - a[1].rev).map(([name, st]) => ({
      title: name,
      subtitle: `GST: ₹${st.gst.toFixed(2)}`,
      metric1: `Qty: ${st.qty}`,
      metric2: '',
      value: st.rev,
      status: 'sold',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  if (reportType === 'staff_billing') {
    const { data } = await supabase.from('bills').select('*, staff_users:created_by(full_name)');
    const map = {};
    for (const b of (data || [])) {
      if (b.is_cancelled || !inRange(b.bill_date)) continue;
      const staffName = b.created_by_name_snapshot || b.staff_users?.full_name || 'Staff';
      if (!matchQ(staffName)) continue;
      map[staffName] = map[staffName] || { count: 0, sales: 0, collected: 0 };
      map[staffName].count += 1;
      map[staffName].sales += Number(b.total_amount);
      map[staffName].collected += Number(b.amount_paid);
    }
    const rows = Object.entries(map).sort((a, b) => b[1].sales - a[1].sales).map(([name, st]) => ({
      title: name,
      subtitle: `${st.count} invoice(s) generated`,
      metric1: `Collected: ₹${st.collected.toFixed(2)}`,
      metric2: '',
      value: st.sales,
      status: 'active',
    }));
    return res.json({ report_type: reportType, rows, total_value: rows.reduce((s, r) => s + r.value, 0) });
  }

  res.status(400).json({ error: `Unknown accounting report type: ${reportType}` });
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 6: SRI KUMARAN FARMER REWARDS (LOYALTY, REFERRALS, OFFERS & CRM)
// ═══════════════════════════════════════════════════════════════════════════

app.get('/api/farmer/rewards', requireAuth, requireRoles('farmer'), async (req, res) => {
  const farmerId = req.user.farmer_id;
  const today = new Date().toISOString().slice(0, 10);
  const [
    { data: farmer },
    { data: settings },
    { data: ledger },
    { data: catalog },
    { data: redemptions },
    { data: referrals },
    { data: offers },
  ] = await Promise.all([
    supabase.from('farmers').select('*').eq('id', farmerId).single(),
    supabase.from('loyalty_settings').select('*').eq('id', 1).maybeSingle(),
    supabase.from('loyalty_ledger').select('*').eq('farmer_id', farmerId).order('created_at', { ascending: false }).limit(100),
    supabase.from('reward_catalog').select('*').eq('is_active', true).order('points_required', { ascending: true }),
    supabase.from('reward_redemptions').select('*').eq('farmer_id', farmerId).order('created_at', { ascending: false }),
    supabase.from('farmer_referrals').select('*').eq('referrer_farmer_id', farmerId).order('created_at', { ascending: false }),
    supabase.from('farmer_offers').select('*').eq('is_active', true).lte('valid_from', today).order('created_at', { ascending: false }),
  ]);

  const activeOffers = (offers || []).filter((o) => {
    if (o.valid_to && o.valid_to < today) return false;
    if (Number(o.usage_limit) > 0 && Number(o.used_count) >= Number(o.usage_limit)) return false;
    if (Array.isArray(o.eligible_tiers) && o.eligible_tiers.length > 0 && !o.eligible_tiers.includes(farmer?.membership_level || 'silver')) {
      return false;
    }
    return true;
  });

  res.json({
    enabled: Boolean(settings?.enabled),
    program_name: settings?.program_name || 'Sri Kumaran Farmer Rewards',
    referral_code: farmer?.referral_code || '',
    membership_level: farmer?.membership_level || 'silver',
    loyalty_status: farmer?.loyalty_status || 'active',
    points_balance: Number(farmer?.points_balance || 0),
    total_points_earned: Number(farmer?.total_points_earned || 0),
    total_points_redeemed: Number(farmer?.total_points_redeemed || 0),
    min_redeem_points: Number(settings?.min_redeem_points || 100),
    earn_spend_unit: Number(settings?.earn_spend_unit || 1000),
    earn_points_per_unit: Number(settings?.earn_points_per_unit || 10),
    referral_enabled: Boolean(settings?.referral_enabled),
    referral_reward_points: Number(settings?.referral_reward_points || 0),
    history: ledger || [],
    available_rewards: catalog || [],
    redemptions: redemptions || [],
    referrals: referrals || [],
    offers: activeOffers,
  });
});

app.post('/api/farmer/rewards/redeem', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await supabase.rpc('redeem_reward_points_atomic', {
    p_farmer_id: req.user.farmer_id,
    p_reward_id: req.body?.reward_id,
    p_staff_id: null,
    p_idempotency_key: req.body?.idempotency_key || null,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.post('/api/farmer/referrals', requireAuth, requireRoles('farmer'), async (req, res) => {
  const referrerId = req.user.farmer_id;
  const mobile = String(req.body?.referred_mobile || '').replace(/\D/g, '').slice(-10);
  const name = String(req.body?.referred_name || '').trim();
  if (mobile.length !== 10 || name.length < 2) {
    return res.status(400).json({ error: 'Enter a valid 10-digit mobile number and farmer name.' });
  }

  const [{ data: cfg }, { data: referrer }, { data: existingFarmer }, { count: refCount }] = await Promise.all([
    supabase.from('loyalty_settings').select('*').eq('id', 1).maybeSingle(),
    supabase.from('farmers').select('*').eq('id', referrerId).single(),
    supabase.from('farmers').select('id').eq('mobile_number', mobile).maybeSingle(),
    supabase.from('farmer_referrals').select('id', { count: 'exact', head: true }).eq('referrer_farmer_id', referrerId),
  ]);

  if (!cfg?.referral_enabled) {
    return res.status(400).json({ error: 'Referral program is currently disabled by Admin.' });
  }
  const today = new Date().toISOString().slice(0, 10);
  if (cfg.referral_start_date && today < cfg.referral_start_date) {
    return res.status(400).json({ error: 'Referral campaign has not started yet.' });
  }
  if (cfg.referral_end_date && today > cfg.referral_end_date) {
    return res.status(400).json({ error: 'Referral campaign has ended.' });
  }
  if (referrer.mobile_number.replace(/\D/g, '').slice(-10) === mobile) {
    return res.status(400).json({ error: 'Self-referrals are not allowed.' });
  }
  if (existingFarmer) {
    return res.status(409).json({ error: 'This mobile number is already registered as a farmer.' });
  }
  if (Number(cfg.referral_max_per_farmer) > 0 && Number(refCount || 0) >= Number(cfg.referral_max_per_farmer)) {
    return res.status(400).json({ error: `Referral limit reached (${cfg.referral_max_per_farmer} max).` });
  }

  const { data, error } = await supabase.from('farmer_referrals').insert({
    referrer_farmer_id: referrerId,
    referral_code: referrer.referral_code || '',
    referred_name: name,
    referred_mobile: mobile,
    status: 'invited',
    reward_points: Number(cfg.referral_reward_points || 0),
  }).select().single();

  if (error) {
    if (String(error.message || '').toLowerCase().includes('referred_mobile')) {
      return res.status(409).json({ error: 'This mobile number has already been referred.' });
    }
    return res.status(400).json({ error: error.message });
  }
  res.status(201).json(data);
});

app.post('/api/farmer/notifications/:id/read', requireAuth, requireRoles('farmer'), async (req, res) => {
  await supabase.from('notifications').update({ is_read: true })
    .eq('id', req.params.id).eq('farmer_id', req.user.farmer_id);
  res.json({ success: true });
});

app.get('/api/loyalty/dashboard', requireAuth, requireRoles('master_admin', 'billing_staff'), async (_req, res) => {
  const [
    { data: settings },
    { data: farmers },
    { data: catalog },
    { data: referrals },
    { data: offers },
    { data: offerRedemptions },
    { data: ledger },
  ] = await Promise.all([
    supabase.from('loyalty_settings').select('*').eq('id', 1).maybeSingle(),
    supabase.from('farmers').select('id, farmer_code, full_name, mobile_number, village, membership_level, loyalty_status, points_balance, total_points_earned, total_points_redeemed, total_purchase, whatsapp_consent').order('points_balance', { ascending: false }),
    supabase.from('reward_catalog').select('*').order('points_required', { ascending: true }),
    supabase.from('farmer_referrals').select('*, referrer:referrer_farmer_id(full_name, farmer_code)').order('created_at', { ascending: false }),
    supabase.from('farmer_offers').select('*').order('created_at', { ascending: false }),
    supabase.from('offer_redemptions').select('*').order('created_at', { ascending: false }).limit(100),
    supabase.from('loyalty_ledger').select('*, farmers(full_name, farmer_code)').order('created_at', { ascending: false }).limit(150),
  ]);

  const fList = farmers || [];
  const totalIssued = fList.reduce((s, f) => s + Number(f.total_points_earned || 0), 0);
  const totalRedeemed = fList.reduce((s, f) => s + Number(f.total_points_redeemed || 0), 0);
  const totalOutstanding = fList.reduce((s, f) => s + Number(f.points_balance || 0), 0);
  const unitPts = Math.max(1, Number(settings?.redemption_points_unit || 500));
  const unitVal = Number(settings?.redemption_value_inr || 50);
  const liabilityInr = Number(((totalOutstanding / unitPts) * unitVal).toFixed(2));

  res.json({
    settings: settings || {},
    total_loyalty_farmers: fList.filter((f) => f.loyalty_status === 'active').length,
    total_points_issued: totalIssued,
    total_points_redeemed: totalRedeemed,
    outstanding_points: totalOutstanding,
    points_liability_inr: liabilityInr,
    top_farmers: fList.slice(0, 20),
    catalog: catalog || [],
    referrals: (referrals || []).map((r) => ({ ...r, referrer_name: r.referrer?.full_name || '', referrer_code: r.referrer?.farmer_code || '' })),
    offers: offers || [],
    offer_redemptions_count: (offerRedemptions || []).length,
    recent_ledger: (ledger || []).map((l) => ({ ...l, farmer_name: l.farmers?.full_name || '', farmer_code: l.farmers?.farmer_code || '' })),
  });
});

app.put('/api/loyalty/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const payload = {
    id: 1,
    enabled: Boolean(b.enabled),
    program_name: String(b.program_name || 'Sri Kumaran Farmer Rewards').trim(),
    earn_spend_unit: Math.max(1, Number(b.earn_spend_unit || 1000)),
    earn_points_per_unit: Math.max(0, Math.round(Number(b.earn_points_per_unit || 0))),
    max_points_per_bill: Math.max(0, Math.round(Number(b.max_points_per_bill || 0))),
    award_on_unpaid_credit: Boolean(b.award_on_unpaid_credit),
    redemption_points_unit: Math.max(1, Math.round(Number(b.redemption_points_unit || 500))),
    redemption_value_inr: Math.max(0, Number(b.redemption_value_inr || 0)),
    min_redeem_points: Math.max(0, Math.round(Number(b.min_redeem_points || 0))),
    max_discount_per_bill: Math.max(0, Number(b.max_discount_per_bill || 0)),
    gold_threshold: Math.max(0, Number(b.gold_threshold || 25000)),
    platinum_threshold: Math.max(0, Number(b.platinum_threshold || 75000)),
    gold_bonus_percent: Math.max(0, Number(b.gold_bonus_percent || 0)),
    platinum_bonus_percent: Math.max(0, Number(b.platinum_bonus_percent || 0)),
    referral_enabled: Boolean(b.referral_enabled),
    referral_reward_points: Math.max(0, Math.round(Number(b.referral_reward_points || 0))),
    referral_min_purchase: Math.max(0, Number(b.referral_min_purchase || 0)),
    referral_max_per_farmer: Math.max(0, Math.round(Number(b.referral_max_per_farmer || 0))),
    referral_start_date: b.referral_start_date || null,
    referral_end_date: b.referral_end_date || null,
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('loyalty_settings').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'UPDATE_LOYALTY_SETTINGS', 'loyalty_settings', null, payload);
  res.json(data);
});

app.post('/api/loyalty/rewards', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  if (!String(b.title || '').trim() || Number(b.points_required || 0) <= 0) {
    return res.status(400).json({ error: 'Title and positive points required are mandatory.' });
  }
  const { data, error } = await supabase.from('reward_catalog').insert({
    title: String(b.title).trim(),
    reward_type: b.reward_type || 'purchase_discount',
    description: String(b.description || '').trim(),
    points_required: Math.round(Number(b.points_required)),
    benefit_value_inr: Math.max(0, Number(b.benefit_value_inr || 0)),
    is_active: true,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.status(201).json(data);
});

app.post('/api/loyalty/adjust', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data, error } = await supabase.rpc('adjust_loyalty_points_atomic', {
    p_farmer_id: req.body?.farmer_id,
    p_points_delta: Math.round(Number(req.body?.points_delta || 0)),
    p_reason: String(req.body?.reason || '').trim(),
    p_staff_id: req.user.staff_id,
    p_idempotency_key: req.body?.idempotency_key || null,
  });
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.patch('/api/loyalty/farmers/:id/membership', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const level = String(req.body?.membership_level || '').toLowerCase();
  const reason = String(req.body?.reason || '').trim();
  if (!['silver', 'gold', 'platinum'].includes(level) || reason.length < 3) {
    return res.status(400).json({ error: 'Valid membership level and reason (min 3 chars) are required.' });
  }
  const { data, error } = await supabase.from('farmers').update({
    membership_level: level,
    membership_manual_override: true,
    membership_override_reason: reason,
    updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req.user.role, req.user.staff_id, 'MANUAL_MEMBERSHIP_CHANGE', 'farmer', req.params.id, { level, reason });
  await supabase.from('notifications').insert({
    farmer_id: req.params.id,
    title: 'Loyalty Level Updated',
    message: `Your membership tier has been updated to ${level.toUpperCase()}.`,
    category: 'loyalty',
  });
  res.json(data);
});

app.patch('/api/loyalty/referrals/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const action = String(req.body?.status || '').toLowerCase();
  const notes = String(req.body?.admin_notes || '').trim();
  if (!['approved', 'credited', 'flagged', 'rejected'].includes(action)) {
    return res.status(400).json({ error: 'Invalid referral review status.' });
  }
  const { data: ref } = await supabase.from('farmer_referrals').select('*').eq('id', req.params.id).maybeSingle();
  if (!ref) return res.status(404).json({ error: 'Referral not found.' });
  if (ref.status === 'credited') return res.status(409).json({ error: 'Referral reward has already been credited.' });

  const { data: updated, error } = await supabase.from('farmer_referrals').update({
    status: action,
    suspicious_flag: action === 'flagged',
    flag_reason: action === 'flagged' ? notes : ref.flag_reason,
    admin_notes: notes,
    reviewed_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });

  if (action === 'credited' && Number(ref.reward_points) > 0) {
    await supabase.rpc('adjust_loyalty_points_atomic', {
      p_farmer_id: ref.referrer_farmer_id,
      p_points_delta: Number(ref.reward_points),
      p_reason: `Approved Referral Reward (${ref.referred_mobile})`,
      p_staff_id: req.user.staff_id,
      p_idempotency_key: `referral-credit-${ref.id}`,
    });
  }
  await logAudit(req.user.role, req.user.staff_id, 'REVIEW_REFERRAL', 'farmer_referral', ref.id, { action, notes });
  res.json(updated);
});

app.post('/api/loyalty/offers', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  if (!String(b.offer_name || '').trim()) return res.status(400).json({ error: 'Offer name is required.' });
  const { data, error } = await supabase.from('farmer_offers').insert({
    offer_name: String(b.offer_name).trim(),
    offer_type: b.offer_type || 'seasonal',
    description: String(b.description || '').trim(),
    eligible_tiers: Array.isArray(b.eligible_tiers) ? b.eligible_tiers : [],
    min_purchase_amount: Math.max(0, Number(b.min_purchase_amount || 0)),
    discount_type: b.discount_type === 'percent' ? 'percent' : 'flat',
    discount_value: Math.max(0, Number(b.discount_value || 0)),
    valid_from: b.valid_from || new Date().toISOString().slice(0, 10),
    valid_to: b.valid_to || null,
    usage_limit: Math.max(0, Math.round(Number(b.usage_limit || 0))),
    image_url: b.image_url || null,
    is_active: true,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });

  // Notify active farmers in-app (WhatsApp optional via Admin WA Center respecting consent)
  const { data: activeFarmers } = await supabase.from('farmers').select('id').eq('is_active', true).limit(200);
  if (activeFarmers && activeFarmers.length > 0) {
    await supabase.from('notifications').insert(
      activeFarmers.map((f) => ({
        farmer_id: f.id,
        title: `New Offer: ${data.offer_name}`,
        message: data.description || `Check your Rewards tab for the latest ${data.offer_type} offer.`,
        category: 'offer',
      })),
    );
  }
  res.status(201).json(data);
});

app.patch('/api/loyalty/offers/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const { data, error } = await supabase.from('farmer_offers').update({
    is_active: Boolean(req.body?.is_active),
    updated_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 8: MASTER ADMIN CONTROL, STAFF, BRANCHES, REPORTS, AUDIT & BACKUPS
// ═══════════════════════════════════════════════════════════════════════════

const ALL_STAFF_ROLES = ['master_admin', 'branch_manager', 'billing_staff', 'stock_manager', 'collection_staff', 'field_officer'];

function resolveDateRange(rangeKey, customFrom, customTo) {
  const now = new Date();
  const fmt = (d) => d.toISOString().slice(0, 10);
  const startOfMonth = (y, m) => new Date(Date.UTC(y, m, 1));
  const endOfMonth = (y, m) => new Date(Date.UTC(y, m + 1, 0));
  switch (String(rangeKey || 'last_30_days').toLowerCase()) {
    case 'today': return { from: fmt(now), to: fmt(now) };
    case 'yesterday': {
      const y = new Date(now.getTime() - 86400000);
      return { from: fmt(y), to: fmt(y) };
    }
    case 'last_7_days': {
      const s = new Date(now.getTime() - 6 * 86400000);
      return { from: fmt(s), to: fmt(now) };
    }
    case 'current_month': {
      return { from: fmt(startOfMonth(now.getUTCFullYear(), now.getUTCMonth())), to: fmt(now) };
    }
    case 'previous_month': {
      const y = now.getUTCMonth() === 0 ? now.getUTCFullYear() - 1 : now.getUTCFullYear();
      const m = now.getUTCMonth() === 0 ? 11 : now.getUTCMonth() - 1;
      return { from: fmt(startOfMonth(y, m)), to: fmt(endOfMonth(y, m)) };
    }
    case 'custom': {
      if (/^\d{4}-\d{2}-\d{2}$/.test(customFrom || '') && /^\d{4}-\d{2}-\d{2}$/.test(customTo || '')) {
        return { from: customFrom, to: customTo };
      }
      const s = new Date(now.getTime() - 29 * 86400000);
      return { from: fmt(s), to: fmt(now) };
    }
    case 'last_30_days':
    default: {
      const s = new Date(now.getTime() - 29 * 86400000);
      return { from: fmt(s), to: fmt(now) };
    }
  }
}

function enforceBranchScope(req, requestedBranchId) {
  if (req.user.role === 'master_admin') return requestedBranchId || null;
  return req.user.branch_id || null;
}

// 1. Master Admin Executive Dashboard (KPIs + 6 Real-DB Chart Series)
app.get('/api/master/dashboard', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    const rangeKey = String(req.query.range || 'last_30_days');
    const { from, to } = resolveDateRange(rangeKey, req.query.from, req.query.to);
    const branchId = enforceBranchScope(req, req.query.branch_id ? String(req.query.branch_id) : null);
    const todayStr = new Date().toISOString().slice(0, 10);
    const monthStart = `${todayStr.slice(0, 7)}-01`;
    const sixMonthsAgo = new Date();
    sixMonthsAgo.setUTCMonth(sixMonthsAgo.getUTCMonth() - 5);
    const sixMonthStart = `${sixMonthsAgo.toISOString().slice(0, 7)}-01`;

    let billsQ = supabase.from('bills').select('id, bill_date, total_amount, amount_paid, balance_due, is_cancelled, branch_id, farmer_id, due_date, created_by');
    let payQ = supabase.from('payments').select('id, payment_date, amount_paid, payment_mode, status, branch_id, confirmed_by');
    let visitsQ = supabase.from('field_visit_requests').select('id, status, preferred_visit_date, created_at, assigned_officer_id, branch_id');
    let batchQ = supabase.from('product_batches').select('id, product_id, available_quantity, purchase_price, branch_id');
    if (branchId) {
      billsQ = billsQ.eq('branch_id', branchId);
      payQ = payQ.eq('branch_id', branchId);
      visitsQ = visitsQ.eq('branch_id', branchId);
      batchQ = batchQ.eq('branch_id', branchId);
    }

    const [
      { data: farmers },
      { data: bills },
      { data: billItems },
      { data: payments },
      { data: products },
      { data: batches },
      { data: visits },
      { data: auditRows },
    ] = await Promise.all([
      supabase.from('farmers').select('id, is_active, is_approved, outstanding_balance, created_at'),
      billsQ.gte('bill_date', sixMonthStart).order('bill_date', { ascending: true }),
      supabase.from('bill_items').select('product_name, quantity, line_total, bills!inner(bill_date, is_cancelled, branch_id)').gte('bills.bill_date', from).lte('bills.bill_date', to),
      payQ.gte('payment_date', sixMonthStart).eq('status', 'confirmed'),
      supabase.from('products').select('id, name, current_stock, purchase_cost, min_stock_alert_level, is_active'),
      batchQ,
      visitsQ,
      supabase.from('audit_logs').select('id, action, actor_role, entity_type, created_at').order('created_at', { ascending: false }).limit(25),
    ]);

    const activeBills = (bills || []).filter((b) => !b.is_cancelled);
    const filteredBills = activeBills.filter((b) => String(b.bill_date).slice(0, 10) >= from && String(b.bill_date).slice(0, 10) <= to);
    const filteredPays = (payments || []).filter((p) => String(p.payment_date).slice(0, 10) >= from && String(p.payment_date).slice(0, 10) <= to);

    const todaySales = activeBills.filter((b) => String(b.bill_date).slice(0, 10) === todayStr).reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const monthlySales = activeBills.filter((b) => String(b.bill_date).slice(0, 10) >= monthStart).reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const rangeSales = filteredBills.reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const todayCollections = (payments || []).filter((p) => String(p.payment_date).slice(0, 10) === todayStr).reduce((s, p) => s + Number(p.amount_paid || 0), 0);
    const totalFarmers = (farmers || []).length;
    const activeFarmers = (farmers || []).filter((f) => f.is_active && f.is_approved).length;
    const pendingFarmerRequests = (farmers || []).filter((f) => !f.is_approved).length;
    const totalOutstanding = (farmers || []).reduce((s, f) => s + Math.max(0, Number(f.outstanding_balance || 0)), 0);

    const overdueFarmerIds = new Set(
      activeBills
        .filter((b) => Number(b.balance_due || 0) > 0 && b.due_date && String(b.due_date).slice(0, 10) < todayStr)
        .map((b) => b.farmer_id),
    );
    const totalStockValue = (batches && batches.length > 0)
      ? batches.reduce((s, b) => s + (Number(b.available_quantity || 0) * Number(b.purchase_price || 0)), 0)
      : (products || []).reduce((s, p) => s + (Number(p.current_stock || 0) * Number(p.purchase_cost || 0)), 0);
    const lowStockProducts = (products || []).filter((p) => p.is_active && Number(p.current_stock || 0) <= Number(p.min_stock_alert_level || 0)).length;
    const todayFieldVisits = (visits || []).filter((v) => String(v.preferred_visit_date || '').slice(0, 10) === todayStr || String(v.created_at || '').slice(0, 10) === todayStr).length;
    const pendingVisits = (visits || []).filter((v) => ['requested', 'approved', 'assigned', 'visit_scheduled'].includes(v.status)).length;
    const staffActivityCount = (auditRows || []).filter((a) => String(a.created_at || '').slice(0, 10) === todayStr).length;

    // Chart 1: Daily Sales
    const dailySalesMap = new Map();
    filteredBills.forEach((b) => {
      const k = String(b.bill_date).slice(0, 10);
      dailySalesMap.set(k, (dailySalesMap.get(k) || 0) + Number(b.total_amount || 0));
    });
    const dailySalesChart = Array.from(dailySalesMap.entries()).sort().slice(-14).map(([label, value]) => ({ label: label.slice(5), value }));

    // Chart 2: Monthly Revenue (6 months)
    const monthlyMap = new Map();
    activeBills.forEach((b) => {
      const k = String(b.bill_date).slice(0, 7);
      monthlyMap.set(k, (monthlyMap.get(k) || 0) + Number(b.total_amount || 0));
    });
    const monthlyRevenueChart = Array.from(monthlyMap.entries()).sort().slice(-6).map(([label, value]) => ({ label: label.slice(2), value }));

    // Chart 3: Payment Collections (by day in range)
    const payMap = new Map();
    filteredPays.forEach((p) => {
      const k = String(p.payment_date).slice(0, 10);
      payMap.set(k, (payMap.get(k) || 0) + Number(p.amount_paid || 0));
    });
    const collectionChart = Array.from(payMap.entries()).sort().slice(-14).map(([label, value]) => ({ label: label.slice(5), value }));

    // Chart 4: Outstanding Balance by Aging Bucket
    const ageBuckets = { 'Current': 0, '1-30d': 0, '31-60d': 0, '61-90d': 0, '>90d': 0 };
    const nowMs = Date.now();
    activeBills.filter((b) => Number(b.balance_due || 0) > 0).forEach((b) => {
      const dueMs = b.due_date ? new Date(b.due_date).getTime() : nowMs;
      const days = Math.floor((nowMs - dueMs) / 86400000);
      const amt = Number(b.balance_due || 0);
      if (days <= 0) ageBuckets['Current'] += amt;
      else if (days <= 30) ageBuckets['1-30d'] += amt;
      else if (days <= 60) ageBuckets['31-60d'] += amt;
      else if (days <= 90) ageBuckets['61-90d'] += amt;
      else ageBuckets['>90d'] += amt;
    });
    const outstandingChart = Object.entries(ageBuckets).map(([label, value]) => ({ label, value }));

    // Chart 5: Top Product Sales
    const prodMap = new Map();
    (billItems || []).filter((bi) => !bi.bills?.is_cancelled && (!branchId || bi.bills?.branch_id === branchId)).forEach((bi) => {
      const name = String(bi.product_name || 'Item').slice(0, 14);
      prodMap.set(name, (prodMap.get(name) || 0) + Number(bi.line_total || 0));
    });
    const productSalesChart = Array.from(prodMap.entries()).sort((a, b) => b[1] - a[1]).slice(0, 6).map(([label, value]) => ({ label, value }));

    // Chart 6: Farmer Growth (cumulative by month, last 6 months)
    const growthMap = new Map();
    (farmers || []).forEach((f) => {
      const k = String(f.created_at || '').slice(0, 7);
      if (k) growthMap.set(k, (growthMap.get(k) || 0) + 1);
    });
    const growthKeys = Array.from(growthMap.keys()).sort().slice(-6);
    let cumulative = (farmers || []).filter((f) => growthKeys.length > 0 && String(f.created_at || '').slice(0, 7) < growthKeys[0]).length;
    const farmerGrowthChart = growthKeys.map((k) => {
      cumulative += growthMap.get(k) || 0;
      return { label: k.slice(2), value: cumulative };
    });

    res.json({
      range: rangeKey,
      from,
      to,
      branch_id: branchId,
      today_sales: todaySales,
      monthly_sales: monthlySales,
      range_sales: rangeSales,
      total_farmers: totalFarmers,
      active_farmers: activeFarmers,
      total_outstanding: totalOutstanding,
      overdue_farmer_accounts: overdueFarmerIds.size,
      total_stock_value: totalStockValue,
      low_stock_products: lowStockProducts,
      today_collections: todayCollections,
      today_field_visits: todayFieldVisits,
      pending_visits: pendingVisits,
      pending_farmer_requests: pendingFarmerRequests,
      staff_activity_today: staffActivityCount,
      daily_sales_chart: dailySalesChart,
      monthly_revenue_chart: monthlyRevenueChart,
      collection_chart: collectionChart,
      outstanding_chart: outstandingChart,
      product_sales_chart: productSalesChart,
      farmer_growth_chart: farmerGrowthChart,
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 2. Farmer Profile Edit (Admin Control) + Audit
app.patch('/api/admin/farmers/:id/profile', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const b = req.body || {};
  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.full_name === 'string' && b.full_name.trim()) updates.full_name = b.full_name.trim();
  if (typeof b.village === 'string') updates.village = b.village.trim();
  if (typeof b.district === 'string') updates.district = b.district.trim();
  if (typeof b.address === 'string') updates.address = b.address.trim();
  if (typeof b.gstin === 'string') updates.gstin = b.gstin.trim() || null;
  if (typeof b.state_code === 'string') updates.state_code = b.state_code.trim();
  if (typeof b.is_approved === 'boolean') updates.is_approved = b.is_approved;
  if (typeof b.is_active === 'boolean') updates.is_active = b.is_active;

  const { data, error } = await supabase.from('farmers').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'FARMER_PROFILE_UPDATED', 'farmer', data.id, { fields: Object.keys(updates) }, b.reason || '');
  res.json(data);
});

// 3. Complete Staff Management & RBAC
app.get('/api/master/staff', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  let q = supabase.from('staff_users')
    .select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, password_reset_at, created_at')
    .order('created_at', { ascending: false });
  if (req.user.role !== 'master_admin' && req.user.branch_id) q = q.eq('branch_id', req.user.branch_id);
  const { data, error } = await q;
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/master/staff', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const email = String(b.email || '').trim().toLowerCase();
  const password = String(b.password || '');
  const role = String(b.role || 'field_officer').toLowerCase();
  if (!String(b.full_name || '').trim() || !email || !email.includes('@')) {
    return res.status(400).json({ error: 'Valid name and email are required.' });
  }
  if (!ALL_STAFF_ROLES.includes(role)) return res.status(400).json({ error: 'Invalid staff role.' });
  if (password.length < 8) return res.status(400).json({ error: 'Individual password must be at least 8 characters.' });

  const { data, error } = await supabase.from('staff_users').insert({
    full_name: String(b.full_name).trim(),
    email,
    mobile_number: String(b.mobile_number || '').replace(/\D/g, '').slice(0, 10) || null,
    role,
    password_hash: hashPassword(password),
    branch_id: b.branch_id || null,
    permissions: (b.permissions && typeof b.permissions === 'object') ? b.permissions : {},
    monthly_collection_target: Math.max(0, Number(b.monthly_collection_target || 0)),
    is_active: true,
    token_version: 1,
  }).select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, created_at').single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'STAFF_CREATED', 'staff', data.id, { role: data.role, branch_id: data.branch_id }, 'Individual staff account created');
  res.status(201).json(data);
});

app.patch('/api/master/staff/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const { data: existing } = await supabase.from('staff_users').select('id, role, is_active, branch_id, token_version').eq('id', req.params.id).maybeSingle();
  if (!existing) return res.status(404).json({ error: 'Staff member not found.' });

  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.full_name === 'string' && b.full_name.trim()) updates.full_name = b.full_name.trim();
  if (typeof b.role === 'string' && ALL_STAFF_ROLES.includes(b.role)) {
    updates.role = b.role;
    updates.token_version = Number(existing.token_version || 1) + 1;
  }
  if (b.branch_id !== undefined) updates.branch_id = b.branch_id || null;
  if (b.permissions && typeof b.permissions === 'object') updates.permissions = b.permissions;
  if (typeof b.is_active === 'boolean') {
    updates.is_active = b.is_active;
    if (!b.is_active) {
      updates.suspended_reason = String(b.reason || 'Suspended by Master Admin').trim();
      updates.token_version = Number(existing.token_version || 1) + 1;
    } else {
      updates.suspended_reason = '';
    }
  }
  if (typeof b.new_password === 'string' && b.new_password.length > 0) {
    if (b.new_password.length < 8) return res.status(400).json({ error: 'New password must be at least 8 characters.' });
    updates.password_hash = hashPassword(b.new_password);
    updates.password_reset_at = new Date().toISOString();
    updates.token_version = Number(existing.token_version || 1) + 1;
  }

  const { data, error } = await supabase.from('staff_users')
    .update(updates)
    .eq('id', req.params.id)
    .select('id, full_name, email, mobile_number, role, is_active, monthly_collection_target, branch_id, permissions, last_login_at, suspended_reason, password_reset_at')
    .single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, b.new_password ? 'STAFF_PASSWORD_RESET' : 'STAFF_PERMISSIONS_UPDATED', 'staff', data.id, { role: data.role, is_active: data.is_active, branch_id: data.branch_id }, b.reason || '');
  res.json(data);
});

// 4. Staff Performance Dashboard (100% real recorded activities)
app.get('/api/master/staff/performance', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const { from, to } = resolveDateRange(req.query.range || 'last_30_days', req.query.from, req.query.to);
  const branchId = enforceBranchScope(req, req.query.branch_id ? String(req.query.branch_id) : null);

  let staffQ = supabase.from('staff_users').select('id, full_name, role, branch_id, is_active, last_login_at');
  if (branchId) staffQ = staffQ.eq('branch_id', branchId);

  const [
    { data: staffList },
    { data: bills },
    { data: payments },
    { data: purchases },
    { data: movements },
    { data: visits },
    { data: products },
  ] = await Promise.all([
    staffQ,
    supabase.from('bills').select('id, created_by, total_amount, is_cancelled, bill_date').gte('bill_date', from).lte('bill_date', to),
    supabase.from('payments').select('id, confirmed_by, farmer_id, amount_paid, status, payment_date').gte('payment_date', from).lte('payment_date', to).eq('status', 'confirmed'),
    supabase.from('purchase_entries').select('id, created_by, purchase_date').gte('purchase_date', from).lte('purchase_date', to),
    supabase.from('stock_movements').select('id, authorized_by, movement_type, created_at').gte('created_at', `${from}T00:00:00Z`).lte('created_at', `${to}T23:59:59Z`),
    supabase.from('field_visit_requests').select('id, assigned_officer_id, status, created_at'),
    supabase.from('products').select('id, current_stock, min_stock_alert_level, is_active'),
  ]);

  const lowStockCount = (products || []).filter((p) => p.is_active && Number(p.current_stock || 0) <= Number(p.min_stock_alert_level || 0)).length;

  const metrics = (staffList || []).map((st) => {
    const myBills = (bills || []).filter((b) => b.created_by === st.id);
    const activeMyBills = myBills.filter((b) => !b.is_cancelled);
    const cancelledMyBills = myBills.filter((b) => b.is_cancelled);
    const totalSales = activeMyBills.reduce((s, b) => s + Number(b.total_amount || 0), 0);
    const myPays = (payments || []).filter((p) => p.confirmed_by === st.id);
    const totalCollections = myPays.reduce((s, p) => s + Number(p.amount_paid || 0), 0);
    const farmersServed = new Set(myPays.map((p) => p.farmer_id)).size;
    const myPurchases = (purchases || []).filter((p) => p.created_by === st.id).length;
    const myAdjustments = (movements || []).filter((m) => m.authorized_by === st.id && String(m.movement_type || '').includes('adjust')).length;
    const myVisits = (visits || []).filter((v) => v.assigned_officer_id === st.id);
    return {
      staff_id: st.id,
      full_name: st.full_name,
      role: st.role,
      branch_id: st.branch_id || null,
      is_active: st.is_active,
      last_login_at: st.last_login_at,
      bills_created: activeMyBills.length,
      cancelled_bills: cancelledMyBills.length,
      total_sales: totalSales,
      avg_bill_value: activeMyBills.length > 0 ? totalSales / activeMyBills.length : 0,
      total_collections: totalCollections,
      farmers_served: farmersServed,
      purchase_entries: myPurchases,
      stock_adjustments: myAdjustments,
      low_stock_products: st.role === 'stock_manager' ? lowStockCount : 0,
      assigned_visits: myVisits.length,
      completed_visits: myVisits.filter((v) => v.status === 'completed').length,
      pending_visits: myVisits.filter((v) => ['requested', 'approved', 'assigned', 'visit_scheduled'].includes(v.status)).length,
    };
  });

  res.json({ from, to, items: metrics });
});

// 5. Optional Multi-Branch Shop Management & Performance Comparison
app.get('/api/master/branches', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'stock_manager'), async (req, res) => {
  const { data: branches, error } = await supabase.from('branches').select('*').order('created_at', { ascending: true });
  if (error) return res.status(500).json({ error: error.message });

  const [{ data: bills }, { data: payments }, { data: batches }, { data: staff }] = await Promise.all([
    supabase.from('bills').select('branch_id, total_amount, balance_due, is_cancelled'),
    supabase.from('payments').select('branch_id, amount_paid, status').eq('status', 'confirmed'),
    supabase.from('product_batches').select('branch_id, available_quantity, purchase_price'),
    supabase.from('staff_users').select('id, branch_id, full_name, is_active'),
  ]);

  const enriched = (branches || []).map((br) => {
    const bBills = (bills || []).filter((b) => b.branch_id === br.id && !b.is_cancelled);
    const bPays = (payments || []).filter((p) => p.branch_id === br.id);
    const bBatches = (batches || []).filter((b) => b.branch_id === br.id);
    const bStaff = (staff || []).filter((s) => s.branch_id === br.id);
    const mgr = (staff || []).find((s) => s.id === br.manager_id);
    return {
      ...br,
      manager_name: mgr?.full_name || '',
      staff_count: bStaff.length,
      total_sales: bBills.reduce((s, b) => s + Number(b.total_amount || 0), 0),
      total_collections: bPays.reduce((s, p) => s + Number(p.amount_paid || 0), 0),
      total_outstanding: bBills.reduce((s, b) => s + Number(b.balance_due || 0), 0),
      stock_value: bBatches.reduce((s, b) => s + (Number(b.available_quantity || 0) * Number(b.purchase_price || 0)), 0),
    };
  });
  res.json({ items: enriched });
});

app.post('/api/master/branches', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const code = String(b.branch_code || '').trim().toUpperCase();
  const name = String(b.branch_name || '').trim();
  if (!code || !name) return res.status(400).json({ error: 'Branch code and branch name are required.' });
  const { data, error } = await supabase.from('branches').insert({
    branch_code: code,
    branch_name: name,
    address: String(b.address || '').trim(),
    mobile_number: String(b.mobile_number || '').trim(),
    district: String(b.district || '').trim(),
    gstin: b.gstin ? String(b.gstin).trim().toUpperCase() : null,
    state_code: String(b.state_code || '').trim(),
    manager_id: b.manager_id || null,
    is_active: true,
    created_by: req.user.staff_id,
  }).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'BRANCH_CREATED', 'branch', data.id, { branch_code: code, branch_name: name });
  res.status(201).json(data);
});

app.patch('/api/master/branches/:id', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const updates = { updated_at: new Date().toISOString() };
  if (typeof b.branch_name === 'string' && b.branch_name.trim()) updates.branch_name = b.branch_name.trim();
  if (typeof b.address === 'string') updates.address = b.address.trim();
  if (typeof b.mobile_number === 'string') updates.mobile_number = b.mobile_number.trim();
  if (typeof b.district === 'string') updates.district = b.district.trim();
  if (b.gstin !== undefined) updates.gstin = b.gstin ? String(b.gstin).trim().toUpperCase() : null;
  if (typeof b.state_code === 'string') updates.state_code = b.state_code.trim();
  if (b.manager_id !== undefined) updates.manager_id = b.manager_id || null;
  if (typeof b.is_active === 'boolean') updates.is_active = b.is_active;

  const { data, error } = await supabase.from('branches').update(updates).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'BRANCH_UPDATED', 'branch', data.id, updates, b.reason || '');
  res.json(data);
});

// 6. Consolidated Business Reports (11 reports, indexed date range + optional branch filter)
app.get('/api/master/reports/:type', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const type = String(req.params.type || 'sales');
  const { from, to } = resolveDateRange(req.query.range || 'last_30_days', req.query.from, req.query.to);
  const branchId = enforceBranchScope(req, req.query.branch_id ? String(req.query.branch_id) : null);

  try {
    let title = 'Consolidated Report';
    let columns = [];
    let rows = [];
    let totalAmount = 0;

    if (type === 'sales' || type === 'branch_sales') {
      let q = supabase.from('bills').select('bill_number, bill_date, total_amount, amount_paid, balance_due, branch_id, is_cancelled, farmers(full_name)').gte('bill_date', from).lte('bill_date', to).order('bill_date', { ascending: false }).limit(500);
      if (branchId) q = q.eq('branch_id', branchId);
      const { data } = await q;
      const active = (data || []).filter((r) => !r.is_cancelled);
      if (type === 'sales') {
        title = 'Total Sales Report';
        columns = ['Bill #', 'Date', 'Farmer', 'Total', 'Paid', 'Due'];
        rows = active.map((b) => [b.bill_number, String(b.bill_date).slice(0, 10), b.farmers?.full_name || '—', Number(b.total_amount).toFixed(2), Number(b.amount_paid).toFixed(2), Number(b.balance_due).toFixed(2)]);
        totalAmount = active.reduce((s, b) => s + Number(b.total_amount || 0), 0);
      } else {
        title = 'Branch-Wise Sales Report';
        const { data: brs } = await supabase.from('branches').select('id, branch_name');
        const brMap = new Map((brs || []).map((b) => [b.id, b.branch_name]));
        const agg = new Map();
        active.forEach((b) => {
          const label = brMap.get(b.branch_id) || 'Main Shop (Single Branch)';
          const cur = agg.get(label) || { bills: 0, total: 0, paid: 0, due: 0 };
          cur.bills += 1; cur.total += Number(b.total_amount || 0); cur.paid += Number(b.amount_paid || 0); cur.due += Number(b.balance_due || 0);
          agg.set(label, cur);
        });
        columns = ['Branch', 'Bills', 'Sales', 'Collected', 'Due'];
        rows = Array.from(agg.entries()).map(([k, v]) => [k, String(v.bills), v.total.toFixed(2), v.paid.toFixed(2), v.due.toFixed(2)]);
        totalAmount = active.reduce((s, b) => s + Number(b.total_amount || 0), 0);
      }
    } else if (type === 'collections') {
      title = 'Total Collections Report';
      let q = supabase.from('payments').select('receipt_number, payment_date, amount_paid, payment_mode, farmers(full_name)').gte('payment_date', from).lte('payment_date', to).eq('status', 'confirmed').order('payment_date', { ascending: false }).limit(500);
      if (branchId) q = q.eq('branch_id', branchId);
      const { data } = await q;
      columns = ['Receipt', 'Date', 'Farmer', 'Mode', 'Amount'];
      rows = (data || []).map((p) => [p.receipt_number || '—', String(p.payment_date).slice(0, 10), p.farmers?.full_name || '—', p.payment_mode, Number(p.amount_paid).toFixed(2)]);
      totalAmount = (data || []).reduce((s, p) => s + Number(p.amount_paid || 0), 0);
    } else if (type === 'credit_outstanding') {
      title = 'Outstanding Farmer Credit';
      const { data } = await supabase.from('farmers').select('farmer_code, full_name, mobile_number, credit_limit, outstanding_balance, credit_status').gt('outstanding_balance', 0).order('outstanding_balance', { ascending: false }).limit(500);
      columns = ['Code', 'Farmer', 'Mobile', 'Limit', 'Outstanding', 'Status'];
      rows = (data || []).map((f) => [f.farmer_code, f.full_name, f.mobile_number, Number(f.credit_limit).toFixed(2), Number(f.outstanding_balance).toFixed(2), f.credit_status]);
      totalAmount = (data || []).reduce((s, f) => s + Number(f.outstanding_balance || 0), 0);
    } else if (type === 'supplier_outstanding') {
      title = 'Supplier Outstanding Payables';
      const { data } = await supabase.from('suppliers').select('supplier_name, mobile_number, total_purchases, total_payments, outstanding_payable').order('outstanding_payable', { ascending: false }).limit(500);
      columns = ['Supplier', 'Mobile', 'Purchased', 'Paid', 'Payable'];
      rows = (data || []).map((s) => [s.supplier_name, s.mobile_number || '—', Number(s.total_purchases || 0).toFixed(2), Number(s.total_payments || 0).toFixed(2), Number(s.outstanding_payable || 0).toFixed(2)]);
      totalAmount = (data || []).reduce((s, x) => s + Number(x.outstanding_payable || 0), 0);
    } else if (type === 'inventory_valuation') {
      title = 'Inventory Valuation Report';
      const { data } = await supabase.from('products').select('name, brand, current_stock, purchase_cost, selling_price').eq('is_active', true).order('name').limit(500);
      columns = ['Product', 'Brand', 'Qty', 'Cost Value', 'Retail Value'];
      rows = (data || []).map((p) => {
        const cv = Number(p.current_stock || 0) * Number(p.purchase_cost || 0);
        const rv = Number(p.current_stock || 0) * Number(p.selling_price || 0);
        totalAmount += cv;
        return [p.name, p.brand, String(p.current_stock || 0), cv.toFixed(2), rv.toFixed(2)];
      });
    } else if (type === 'gross_profit') {
      title = 'Gross Profit Summary';
      const { data: items } = await supabase.from('bill_items').select('product_name, quantity, line_total, products(purchase_cost), bills!inner(bill_date, is_cancelled)').gte('bills.bill_date', from).lte('bills.bill_date', to).limit(1000);
      const agg = new Map();
      (items || []).filter((i) => !i.bills?.is_cancelled).forEach((i) => {
        const cur = agg.get(i.product_name) || { qty: 0, sales: 0, cost: 0 };
        const q = Number(i.quantity || 0);
        cur.qty += q;
        cur.sales += Number(i.line_total || 0);
        cur.cost += q * Number(i.products?.purchase_cost || 0);
        agg.set(i.product_name, cur);
      });
      columns = ['Product', 'Qty', 'Sales', 'Est Cost', 'Gross Profit'];
      rows = Array.from(agg.entries()).map(([k, v]) => {
        const gp = v.sales - v.cost;
        totalAmount += gp;
        return [k, v.qty.toFixed(2), v.sales.toFixed(2), v.cost.toFixed(2), gp.toFixed(2)];
      });
    } else if (type === 'product_sales') {
      title = 'Product-Wise Sales Report';
      const { data: items } = await supabase.from('bill_items').select('product_name, quantity, line_total, bills!inner(bill_date, is_cancelled)').gte('bills.bill_date', from).lte('bills.bill_date', to).limit(1000);
      const agg = new Map();
      (items || []).filter((i) => !i.bills?.is_cancelled).forEach((i) => {
        const cur = agg.get(i.product_name) || { qty: 0, sales: 0 };
        cur.qty += Number(i.quantity || 0);
        cur.sales += Number(i.line_total || 0);
        agg.set(i.product_name, cur);
      });
      columns = ['Product', 'Qty Sold', 'Revenue'];
      rows = Array.from(agg.entries()).sort((a, b) => b[1].sales - a[1].sales).map(([k, v]) => {
        totalAmount += v.sales;
        return [k, v.qty.toFixed(2), v.sales.toFixed(2)];
      });
    } else if (type === 'farmer_purchases') {
      title = 'Farmer Purchase Report';
      const { data } = await supabase.from('bills').select('total_amount, amount_paid, balance_due, is_cancelled, farmers(farmer_code, full_name)').gte('bill_date', from).lte('bill_date', to).limit(1000);
      const agg = new Map();
      (data || []).filter((b) => !b.is_cancelled).forEach((b) => {
        const key = `${b.farmers?.farmer_code || '—'}|${b.farmers?.full_name || '—'}`;
        const cur = agg.get(key) || { bills: 0, total: 0, paid: 0 };
        cur.bills += 1; cur.total += Number(b.total_amount || 0); cur.paid += Number(b.amount_paid || 0);
        agg.set(key, cur);
      });
      columns = ['Code', 'Farmer', 'Bills', 'Purchases', 'Paid'];
      rows = Array.from(agg.entries()).map(([k, v]) => {
        const [c, n] = k.split('|');
        totalAmount += v.total;
        return [c, n, String(v.bills), v.total.toFixed(2), v.paid.toFixed(2)];
      });
    } else if (type === 'field_visits') {
      title = 'Field Visit Performance';
      const { data } = await supabase.from('field_visit_requests').select('request_code, crop_name, status, preferred_visit_date, farmers(full_name)').gte('created_at', `${from}T00:00:00Z`).lte('created_at', `${to}T23:59:59Z`).limit(500);
      columns = ['Code', 'Farmer', 'Crop', 'Status', 'Pref Date'];
      rows = (data || []).map((v) => [v.request_code, v.farmers?.full_name || '—', v.crop_name || '—', v.status, v.preferred_visit_date || '—']);
      totalAmount = rows.length;
    }

    res.json({ report_type: type, title, from, to, columns, rows, total_amount: totalAmount, generated_at: new Date().toISOString() });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 7. Secure Append-Only Audit Logs (Paginated & Filterable)
app.get('/api/master/audit-logs', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const page = Math.max(1, Number(req.query.page || 1));
  const limit = Math.min(100, Math.max(10, Number(req.query.limit || 40)));
  const actionFilter = String(req.query.action || '').trim();
  const offset = (page - 1) * limit;

  let q = supabase.from('audit_logs').select('*', { count: 'exact' }).order('created_at', { ascending: false }).range(offset, offset + limit - 1);
  if (actionFilter) q = q.ilike('action', `%${actionFilter}%`);
  const { data, error, count } = await q;
  if (error) return res.status(500).json({ error: error.message });
  res.json({ items: data || [], page, limit, total: count || 0 });
});

// 8. Secure Data Backup & Export (Master Admin ONLY, checksum + history logged)
app.get('/api/master/backups/history', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  const { data, error } = await supabase.from('backup_logs').select('*').order('created_at', { ascending: false }).limit(50);
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    items: data || [],
    automated_backups_configured: false,
    restore_procedure: 'Restore only into a verified staging Supabase PostgreSQL instance first using pg_restore / SQL review. Confirm row counts and checksums before any production migration.',
  });
});

app.post('/api/master/backups/export', requireAuth, requireRoles('master_admin'), async (req, res) => {
  res.setHeader('Cache-Control', 'no-store');
  const exportType = String(req.body?.export_type || 'full_backup');
  const format = req.body?.format === 'csv' && exportType !== 'full_backup' ? 'csv' : 'json';
  const notes = String(req.body?.notes || '').trim();
  const valid = ['full_backup', 'farmers', 'bills', 'payments', 'ledger', 'inventory', 'suppliers', 'field_visits', 'audit_logs'];
  if (!valid.includes(exportType)) return res.status(400).json({ error: 'Invalid export type.' });

  try {
    let payload = {};
    let recordCount = 0;
    let content = '';

    if (exportType === 'full_backup') {
      const [farmers, bills, billItems, payments, ledger, products, batches, suppliers, visits, audits] = await Promise.all([
        supabase.from('farmers').select('*').limit(5000),
        supabase.from('bills').select('*').limit(5000),
        supabase.from('bill_items').select('*').limit(10000),
        supabase.from('payments').select('*').limit(5000),
        supabase.from('account_ledger').select('*').limit(10000),
        supabase.from('products').select('*').limit(2000),
        supabase.from('product_batches').select('*').limit(5000),
        supabase.from('suppliers').select('*').limit(1000),
        supabase.from('field_visit_requests').select('*').limit(5000),
        supabase.from('audit_logs').select('*').order('created_at', { ascending: false }).limit(2000),
      ]);
      payload = {
        exported_at: new Date().toISOString(),
        schema_version: 'phase_8',
        farmers: farmers.data || [],
        bills: bills.data || [],
        bill_items: billItems.data || [],
        payments: payments.data || [],
        account_ledger: ledger.data || [],
        products: products.data || [],
        product_batches: batches.data || [],
        suppliers: suppliers.data || [],
        field_visit_requests: visits.data || [],
        audit_logs: audits.data || [],
      };
      recordCount = Object.values(payload).reduce((s, v) => s + (Array.isArray(v) ? v.length : 0), 0);
      content = JSON.stringify(payload);
    } else {
      const tableMap = {
        farmers: 'farmers',
        bills: 'bills',
        payments: 'payments',
        ledger: 'account_ledger',
        inventory: 'products',
        suppliers: 'suppliers',
        field_visits: 'field_visit_requests',
        audit_logs: 'audit_logs',
      };
      const { data, error } = await supabase.from(tableMap[exportType]).select('*').limit(5000);
      if (error) return res.status(500).json({ error: error.message });
      const rows = data || [];
      recordCount = rows.length;
      if (format === 'csv') {
        const cols = rows.length > 0 ? Object.keys(rows[0]) : ['id'];
        content = toCsv(rows, cols);
      } else {
        content = JSON.stringify({ exported_at: new Date().toISOString(), export_type: exportType, rows });
      }
    }

    const byteSize = Buffer.byteLength(content, 'utf8');
    const sha256 = crypto.createHash('sha256').update(content).digest('hex');

    await supabase.from('backup_logs').insert({
      export_type: exportType,
      format,
      record_count: recordCount,
      byte_size: byteSize,
      sha256_checksum: sha256,
      requested_by: req.user.staff_id,
      notes,
    });
    await logAudit(req, 'DATA_BACKUP_EXPORTED', 'backup', null, { export_type: exportType, format, record_count: recordCount, sha256 }, notes);

    res.json({
      export_type: exportType,
      format,
      filename: `skas_${exportType}_${new Date().toISOString().slice(0, 10)}.${format}`,
      record_count: recordCount,
      byte_size: byteSize,
      sha256_checksum: sha256,
      content,
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 9. Centralized Admin Settings (sensitive credentials stay strictly on backend)
app.get('/api/master/settings', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const { data, error } = await supabase.from('business_settings').select('*').eq('id', 1).maybeSingle();
  if (error) return res.status(500).json({ error: error.message });
  res.json({
    ...(data || {}),
    whatsapp_configured: Boolean(process.env.WHATSAPP_ACCESS_TOKEN && process.env.WHATSAPP_PHONE_NUMBER_ID),
    sms_provider: String(process.env.SMS_PROVIDER || 'minimoth').trim().toLowerCase(),
    minimoth_configured: isMiniMothConfigured(),
    sms_otp_configured:
      String(process.env.SMS_PROVIDER || 'minimoth').trim().toLowerCase() === 'minimoth'
        ? isMiniMothConfigured()
        : Boolean(process.env.SMS_PROVIDER === 'msg91' && process.env.MSG91_AUTH_KEY),
    automated_backups_configured: false,
  });
});

app.put('/api/master/settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const updates = {
    id: 1,
    business_name: String(b.business_name || 'SRI KUMARAN AGRO SERVICE').trim(),
    address: String(b.address || '').trim(),
    phone: String(b.phone || '').trim(),
    email: String(b.email || '').trim(),
    gstin: b.gstin ? String(b.gstin).trim().toUpperCase() : null,
    state_code: String(b.state_code || '').trim(),
    gst_enabled: Boolean(b.gst_enabled),
    invoice_terms: String(b.invoice_terms || '').trim(),
    logo_url: b.logo_url ? String(b.logo_url).trim() : null,
    default_language: b.default_language === 'ta' ? 'ta' : 'en',
    invoice_prefix: String(b.invoice_prefix || 'SKAS-INV-').trim(),
    receipt_prefix: String(b.receipt_prefix || 'SKAS-RCP-').trim(),
    farmer_id_prefix: String(b.farmer_id_prefix || 'SKAS-F').trim(),
    credit_default_limit: Math.max(0, Number(b.credit_default_limit || 0)),
    credit_default_due_days: Math.max(0, Math.round(Number(b.credit_default_due_days || 30))),
    notifications_enabled: b.notifications_enabled !== false,
    stock_alert_default: Math.max(0, Math.round(Number(b.stock_alert_default || 10))),
    multi_branch_enabled: Boolean(b.multi_branch_enabled),
    backup_retention_days: Math.max(1, Math.round(Number(b.backup_retention_days || 30))),
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };

  const { data, error } = await supabase.from('business_settings').upsert(updates).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'ADMIN_SETTINGS_UPDATED', 'settings', null, { multi_branch_enabled: updates.multi_branch_enabled, gst_enabled: updates.gst_enabled, default_language: updates.default_language }, b.reason || '');
  res.json({
    ...data,
    whatsapp_configured: Boolean(process.env.WHATSAPP_ACCESS_TOKEN && process.env.WHATSAPP_PHONE_NUMBER_ID),
    sms_provider: String(process.env.SMS_PROVIDER || 'minimoth').trim().toLowerCase(),
    minimoth_configured: isMiniMothConfigured(),
    sms_otp_configured:
      String(process.env.SMS_PROVIDER || 'minimoth').trim().toLowerCase() === 'minimoth'
        ? isMiniMothConfigured()
        : Boolean(process.env.SMS_PROVIDER === 'msg91' && process.env.MSG91_AUTH_KEY),
    automated_backups_configured: false,
  });
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 9: FARMER SELF-SERVICE (PASSBOOK, QR ID, BILL VERIFY, CERTS, WA)
// ═══════════════════════════════════════════════════════════════════════════

function sha256Hex(val) {
  return crypto.createHash('sha256').update(String(val)).digest('hex');
}

function maskMobile(mobile) {
  const digits = String(mobile || '').replace(/\D/g, '');
  if (digits.length < 4) return '••••';
  return `${'•'.repeat(Math.max(0, digits.length - 4))}${digits.slice(-4)}`;
}

async function logQrAudit(qrType, targetId, req, result, details = {}) {
  try {
    await supabase.from('qr_access_audit_logs').insert({
      qr_type: qrType,
      target_id: targetId || null,
      actor_role: req?.user?.role || 'public',
      actor_id: req?.user?.staff_id || req?.user?.farmer_id || null,
      result,
      details,
    });
  } catch (_e) { /* non-blocking */ }
}

async function getOrIssueFarmerQrToken(farmerId, staffId = null) {
  const { data: existing } = await supabase
    .from('farmer_qr_tokens')
    .select('*')
    .eq('farmer_id', farmerId)
    .eq('status', 'active')
    .order('created_at', { ascending: false })
    .limit(1)
    .maybeSingle();
  if (existing) return existing;

  const tokenValue = `SKF_${crypto.randomBytes(12).toString('base64url')}`;
  const { data, error } = await supabase.from('farmer_qr_tokens').insert({
    farmer_id: farmerId,
    token_value: tokenValue,
    token_hash: sha256Hex(tokenValue),
    status: 'active',
    issued_by: staffId,
  }).select().single();
  if (error) throw error;
  return data;
}

async function getOrIssueBillVerifyToken(billId) {
  const { data: existing } = await supabase
    .from('bill_verification_tokens')
    .select('*')
    .eq('bill_id', billId)
    .maybeSingle();
  if (existing) return existing;

  const code = `SKB-${crypto.randomBytes(6).toString('hex').toUpperCase()}`;
  const { data, error } = await supabase.from('bill_verification_tokens').insert({
    bill_id: billId,
    verification_code: code,
    token_hash: sha256Hex(code),
    is_active: true,
  }).select().single();
  if (error) throw error;
  return data;
}

// 1. Farmer Digital Passbook (real Supabase ledger, date filter, running balance)
app.get('/api/farmer/passbook', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const farmerId = req.user.farmer_id;
    const from = /^\d{4}-\d{2}-\d{2}$/.test(req.query.from || '') ? String(req.query.from) : null;
    const to = /^\d{4}-\d{2}-\d{2}$/.test(req.query.to || '') ? String(req.query.to) : null;

    const [{ data: farmer }, { data: allLedger }, { data: bills }, { data: payments }] = await Promise.all([
      supabase.from('farmers').select('id, farmer_code, full_name, mobile_number, village, district, opening_balance, total_purchase, total_paid, outstanding_balance, credit_limit, is_active').eq('id', farmerId).single(),
      supabase.from('account_ledger').select('*').eq('farmer_id', farmerId).order('txn_date', { ascending: true }).order('created_at', { ascending: true }),
      supabase.from('bills').select('id, bill_number, is_cancelled').eq('farmer_id', farmerId),
      supabase.from('payments').select('id, receipt_number, status').eq('farmer_id', farmerId),
    ]);
    if (!farmer) return res.status(404).json({ error: 'Farmer account not found.' });

    const cancelledBills = new Set((bills || []).filter((b) => b.is_cancelled).map((b) => b.bill_number));
    const payStatusMap = new Map((payments || []).map((p) => [p.receipt_number, p.status]));

    let openingForPeriod = Number(farmer.opening_balance || 0);
    let running = openingForPeriod;
    let totalPurchases = 0;
    let totalPayments = 0;
    const transactions = [];

    (allLedger || []).forEach((row) => {
      const txnDate = String(row.txn_date || row.created_at || '').slice(0, 10);
      const debit = Number(row.debit_amount || 0);
      const credit = Number(row.credit_amount || 0);
      running = Number((running + debit - credit).toFixed(2));

      if (from && txnDate < from) {
        openingForPeriod = running;
        return;
      }
      if (to && txnDate > to) return;

      const et = String(row.entry_type || '').toLowerCase();
      const desc = String(row.description || '').toLowerCase();
      let txnType = 'Debit Adjustment';
      if (et === 'debit' && (desc.includes('bill') || desc.includes('purchase') || String(row.reference_number || '').startsWith('SKAS-INV') || String(row.reference_number || '').startsWith('B'))) {
        txnType = 'Purchase';
        totalPurchases += debit;
      } else if (et === 'credit' && (desc.includes('pay') || desc.includes('receipt') || credit > 0)) {
        txnType = desc.includes('return') || desc.includes('credit note') ? 'Return' : 'Payment';
        if (txnType === 'Payment') totalPayments += credit;
      } else if (et === 'reversal' || desc.includes('return')) {
        txnType = 'Return';
      } else if (credit > 0) {
        txnType = 'Credit Adjustment';
      }

      const ref = row.reference_number || '';
      const status = cancelledBills.has(ref)
        ? 'Cancelled'
        : (payStatusMap.get(ref) || 'Posted');

      transactions.push({
        id: row.id,
        txn_date: txnDate,
        reference_number: ref,
        txn_type: txnType,
        description: row.description || txnType,
        debit_amount: debit,
        credit_amount: credit,
        running_balance: row.running_balance != null ? Number(row.running_balance) : running,
        status,
      });
    });

    const lastTxnDate = transactions.length > 0 ? transactions[transactions.length - 1].txn_date : null;
    await logQrAudit('passbook', farmerId, req, 'success', { from, to, count: transactions.length });

    res.json({
      farmer_id: farmer.id,
      farmer_code: farmer.farmer_code,
      full_name: farmer.full_name,
      opening_balance: openingForPeriod,
      total_purchases: from || to ? totalPurchases : Number(farmer.total_purchase || totalPurchases),
      total_payments: from || to ? totalPayments : Number(farmer.total_paid || totalPayments),
      outstanding_balance: Number(farmer.outstanding_balance || 0),
      available_credit: Math.max(0, Number(farmer.credit_limit || 0) - Number(farmer.outstanding_balance || 0)),
      credit_limit: Number(farmer.credit_limit || 0),
      closing_balance: transactions.length > 0 ? transactions[transactions.length - 1].running_balance : Number(farmer.outstanding_balance || 0),
      last_transaction_date: lastTxnDate,
      period_from: from,
      period_to: to,
      transactions: transactions.reverse(),
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 2. Farmer QR Digital ID (opaque token only, masked mobile)
app.get('/api/farmer/qr-id', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const { data: farmer } = await supabase.from('farmers').select('id, farmer_code, full_name, mobile_number, village, district, is_active').eq('id', req.user.farmer_id).single();
    if (!farmer) return res.status(404).json({ error: 'Farmer not found.' });
    const tk = await getOrIssueFarmerQrToken(farmer.id);
    res.json({
      farmer_id: farmer.id,
      farmer_code: farmer.farmer_code,
      full_name: farmer.full_name,
      masked_mobile: maskMobile(farmer.mobile_number),
      village: farmer.village || '',
      district: farmer.district || '',
      is_active: farmer.is_active,
      qr_token: tk.token_value,
      qr_status: tk.status,
      issued_at: tk.created_at,
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

app.post('/api/farmer/qr-id/regenerate', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const farmerId = req.user.farmer_id;
    await supabase.from('farmer_qr_tokens').update({ status: 'revoked', revoked_at: new Date().toISOString(), revoke_reason: 'Regenerated by farmer' }).eq('farmer_id', farmerId).eq('status', 'active');
    const tk = await getOrIssueFarmerQrToken(farmerId);
    await logQrAudit('farmer_id', farmerId, req, 'regenerated');
    await logAudit(req, 'FARMER_QR_REGENERATED', 'farmer', farmerId, { token_id: tk.id });
    res.json({ qr_token: tk.token_value, qr_status: tk.status, issued_at: tk.created_at });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 3. Authenticated Staff QR Scanner (strict role-based payload filtering!)
app.post('/api/staff/qr/scan-farmer', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff', 'collection_staff', 'field_officer'), async (req, res) => {
  try {
    const raw = String(req.body?.qr_token_or_code || '').trim();
    if (!raw) return res.status(400).json({ error: 'Scan a QR code or enter a Farmer ID.' });

    let farmer = null;
    if (raw.startsWith('SKF_')) {
      const { data: tk } = await supabase.from('farmer_qr_tokens').select('*').eq('token_hash', sha256Hex(raw)).maybeSingle();
      if (!tk) {
        await logQrAudit('farmer_id', null, req, 'not_found', { mode: 'qr' });
        return res.status(404).json({ error: 'Invalid Farmer QR code.' });
      }
      if (tk.status !== 'active') {
        await logQrAudit('farmer_id', tk.farmer_id, req, 'revoked', { mode: 'qr' });
        return res.status(403).json({ error: 'This Farmer QR ID has been revoked. Please ask the farmer to regenerate their ID.' });
      }
      const { data: f } = await supabase.from('farmers').select('*').eq('id', tk.farmer_id).maybeSingle();
      farmer = f;
    } else {
      const { data: f } = await supabase.from('farmers').select('*').ilike('farmer_code', raw).maybeSingle();
      farmer = f;
    }

    if (!farmer) {
      await logQrAudit('farmer_id', null, req, 'not_found', { mode: 'manual' });
      return res.status(404).json({ error: 'No farmer account matched.' });
    }

    await logQrAudit('farmer_id', farmer.id, req, 'success', { role: req.user.role });
    const role = req.user.role;
    const canViewCredit = ['master_admin', 'branch_manager', 'billing_staff'].includes(role);
    const canViewBalance = ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'].includes(role);

    res.json({
      farmer_id: farmer.id,
      farmer_code: farmer.farmer_code,
      full_name: farmer.full_name,
      masked_mobile: maskMobile(farmer.mobile_number),
      village: farmer.village || '',
      district: farmer.district || '',
      is_active: farmer.is_active,
      outstanding_balance: canViewBalance ? Number(farmer.outstanding_balance || 0) : null,
      credit_limit: canViewCredit ? Number(farmer.credit_limit || 0) : null,
      available_credit: canViewCredit ? Math.max(0, Number(farmer.credit_limit || 0) - Number(farmer.outstanding_balance || 0)) : null,
      credit_status: canViewCredit ? farmer.credit_status : null,
      can_create_bill: ['master_admin', 'branch_manager', 'billing_staff'].includes(role),
      can_record_payment: ['master_admin', 'branch_manager', 'billing_staff', 'collection_staff'].includes(role),
      can_view_visits: ['master_admin', 'branch_manager', 'field_officer'].includes(role),
    });
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 4. Bill QR Verification (strictly limited public validity check — ZERO PII exposed!)
app.get('/api/farmer/bills/:id/verify-token', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data: bill } = await supabase.from('bills').select('id, farmer_id').eq('id', req.params.id).maybeSingle();
  if (!bill || bill.farmer_id !== req.user.farmer_id) return res.status(404).json({ error: 'Bill not found.' });
  const tk = await getOrIssueBillVerifyToken(bill.id);
  res.json({ verification_code: tk.verification_code, is_active: tk.is_active });
});

app.get('/api/admin/bills/:id/verify-token', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const { data: bill } = await supabase.from('bills').select('id').eq('id', req.params.id).maybeSingle();
  if (!bill) return res.status(404).json({ error: 'Bill not found.' });
  const tk = await getOrIssueBillVerifyToken(bill.id);
  res.json({ verification_code: tk.verification_code, is_active: tk.is_active });
});

app.get('/api/public/verify-bill/:code', async (req, res) => {
  try {
    const code = String(req.params.code || '').trim().toUpperCase();
    if (!code) return res.status(400).json({ verification_status: 'INVOICE_NOT_FOUND', message: 'Missing verification code' });

    const { data: tk, error } = await supabase.from('bill_verification_tokens').select('*').eq('verification_code', code).maybeSingle();
    if (error) return res.status(503).json({ verification_status: 'VERIFICATION_UNAVAILABLE', message: 'Unable to verify invoice right now' });
    if (!tk || !tk.is_active) {
      await logQrAudit('bill_verify', null, req, 'not_found', { code });
      return res.json({ verification_status: 'INVOICE_NOT_FOUND', business_name: 'SRI KUMARAN AGRO SERVICE', bill_number: '—', bill_date: '', bill_total: null, payment_status: '' });
    }

    const { data: bill } = await supabase.from('bills').select('id, bill_number, bill_date, total_amount, status, is_cancelled').eq('id', tk.bill_id).maybeSingle();
    if (!bill) {
      await logQrAudit('bill_verify', tk.bill_id, req, 'not_found', { code });
      return res.json({ verification_status: 'INVOICE_NOT_FOUND', business_name: 'SRI KUMARAN AGRO SERVICE', bill_number: '—', bill_date: '', bill_total: null, payment_status: '' });
    }

    await supabase.from('bill_verification_tokens').update({ scan_count: Number(tk.scan_count || 0) + 1, last_scanned_at: new Date().toISOString() }).eq('id', tk.id);
    await logQrAudit('bill_verify', bill.id, req, 'success', { bill_number: bill.bill_number });

    const { data: biz } = await supabase.from('business_settings').select('business_name').eq('id', 1).maybeSingle();
    res.json({
      verification_status: bill.is_cancelled ? 'CANCELLED_INVOICE' : 'VALID_INVOICE',
      business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
      bill_number: bill.bill_number,
      bill_date: String(bill.bill_date || '').slice(0, 10),
      bill_total: Number(bill.total_amount || 0),
      payment_status: bill.is_cancelled ? 'cancelled' : (bill.status || 'recorded'),
    });
  } catch (_err) {
    res.status(503).json({ verification_status: 'VERIFICATION_UNAVAILABLE', message: 'Verification service temporarily unavailable.' });
  }
});

// 5. Account Balance Certificates (actual Supabase records, optional approval workflow)
app.get('/api/farmer/certificates', requireAuth, requireRoles('farmer'), async (req, res) => {
  const [{ data: items }, { data: biz }] = await Promise.all([
    supabase.from('account_certificates').select('*').eq('farmer_id', req.user.farmer_id).order('created_at', { ascending: false }),
    supabase.from('business_settings').select('business_name, address, phone, certificate_signatory_name, certificate_signatory_title').eq('id', 1).maybeSingle(),
  ]);
  res.json({
    items: items || [],
    business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
    business_address: biz?.address || '',
    business_phone: biz?.phone || '',
    signatory_name: biz?.certificate_signatory_name || 'Authorized Signatory',
    signatory_title: biz?.certificate_signatory_title || 'Sri Kumaran Agro Service',
  });
});

app.post('/api/farmer/certificates', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    const farmerId = req.user.farmer_id;
    const asOfDate = /^\d{4}-\d{2}-\d{2}$/.test(req.body?.as_of_date || '') ? req.body.as_of_date : new Date().toISOString().slice(0, 10);
    const periodFrom = /^\d{4}-\d{2}-\d{2}$/.test(req.body?.period_from || '') ? req.body.period_from : null;

    const [{ data: farmer }, { data: ledger }, { data: biz }] = await Promise.all([
      supabase.from('farmers').select('id, farmer_code, full_name, opening_balance, outstanding_balance').eq('id', farmerId).single(),
      supabase.from('account_ledger').select('txn_date, debit_amount, credit_amount, entry_type').eq('farmer_id', farmerId).lte('txn_date', asOfDate).order('txn_date', { ascending: true }),
      supabase.from('business_settings').select('certificate_require_approval').eq('id', 1).maybeSingle(),
    ]);
    if (!farmer) return res.status(404).json({ error: 'Farmer account not found.' });

    let opening = Number(farmer.opening_balance || 0);
    let purchases = 0;
    let payments = 0;
    let closing = opening;
    (ledger || []).forEach((r) => {
      const d = String(r.txn_date || '').slice(0, 10);
      const deb = Number(r.debit_amount || 0);
      const cr = Number(r.credit_amount || 0);
      if (periodFrom && d < periodFrom) {
        opening += deb - cr;
      } else {
        purchases += deb;
        payments += cr;
      }
      closing += deb - cr;
    });

    const ref = `SKAS-CERT-${Date.now().toString().slice(-6)}`;
    const status = biz?.certificate_require_approval === false ? 'approved' : 'pending';
    const { data: cert, error } = await supabase.from('account_certificates').insert({
      certificate_ref: ref,
      farmer_id: farmerId,
      period_from: periodFrom,
      period_to: asOfDate,
      as_of_date: asOfDate,
      opening_balance: Number(opening.toFixed(2)),
      total_purchases: Number(purchases.toFixed(2)),
      total_payments: Number(payments.toFixed(2)),
      closing_balance: Number(closing.toFixed(2)),
      status,
      requested_by_role: 'farmer',
      approved_at: status === 'approved' ? new Date().toISOString() : null,
    }).select().single();
    if (error) return res.status(400).json({ error: error.message });

    await supabase.from('certificate_approval_history').insert({
      certificate_id: cert.id,
      action: status === 'approved' ? 'approved' : 'requested',
      actor_role: 'farmer',
      actor_id: farmerId,
      notes: `Balance as of ${asOfDate}`,
    });
    await logQrAudit('certificate', cert.id, req, 'success', { ref, status });
    res.status(201).json(cert);
  } catch (err) {
    res.status(500).json({ error: err.message });
  }
});

// 6. One-Tap WhatsApp Support Config (safe subset only — NO API tokens!)
app.get('/api/farmer/support-config', requireAuth, requireRoles('farmer'), async (_req, res) => {
  const { data: biz } = await supabase.from('business_settings')
    .select('business_name, whatsapp_support_number, phone, whatsapp_support_message, whatsapp_support_hours, whatsapp_include_farmer_id')
    .eq('id', 1)
    .maybeSingle();
  res.json({
    business_name: biz?.business_name || 'SRI KUMARAN AGRO SERVICE',
    whatsapp_support_number: biz?.whatsapp_support_number || biz?.phone || '',
    whatsapp_support_message: biz?.whatsapp_support_message || 'Hello Sri Kumaran Agro Service, I need assistance with my farmer account. My Farmer ID is {FARMER_ID}.',
    whatsapp_support_hours: biz?.whatsapp_support_hours || 'Mon–Sat, 8:00 AM – 8:00 PM',
    whatsapp_include_farmer_id: biz?.whatsapp_include_farmer_id !== false,
  });
});

// 7. Admin Phase 9 Controls (QR management, Bill Verify Logs, Cert Approvals, Support Config, Audit)
app.get('/api/admin/phase9/overview', requireAuth, requireRoles('master_admin', 'branch_manager'), async (_req, res) => {
  const [
    { data: qrTokens },
    { data: billTokens },
    { data: certs },
    { data: qrLogs },
    { data: biz },
  ] = await Promise.all([
    supabase.from('farmer_qr_tokens').select('id, farmer_id, status, revoke_reason, created_at, revoked_at, farmers(farmer_code, full_name)').order('created_at', { ascending: false }).limit(100),
    supabase.from('bill_verification_tokens').select('id, bill_id, verification_code, scan_count, last_scanned_at, bills(bill_number, bill_date, is_cancelled)').order('created_at', { ascending: false }).limit(100),
    supabase.from('account_certificates').select('*, farmers(farmer_code, full_name)').order('created_at', { ascending: false }).limit(100),
    supabase.from('qr_access_audit_logs').select('*').order('created_at', { ascending: false }).limit(100),
    supabase.from('business_settings').select('whatsapp_support_number, whatsapp_support_message, whatsapp_support_hours, whatsapp_include_farmer_id, certificate_signatory_name, certificate_signatory_title, certificate_require_approval').eq('id', 1).maybeSingle(),
  ]);

  res.json({
    qr_tokens: (qrTokens || []).map((t) => ({
      id: t.id, farmer_id: t.farmer_id, farmer_code: t.farmers?.farmer_code || '', farmer_name: t.farmers?.full_name || '',
      status: t.status, revoke_reason: t.revoke_reason || '', created_at: t.created_at,
    })),
    bill_verifications: (billTokens || []).map((b) => ({
      id: b.id, bill_id: b.bill_id, verification_code: b.verification_code,
      bill_number: b.bills?.bill_number || '', bill_date: b.bills?.bill_date || '',
      is_cancelled: Boolean(b.bills?.is_cancelled), scan_count: Number(b.scan_count || 0), last_scanned_at: b.last_scanned_at,
    })),
    certificates: (certs || []).map((c) => ({ ...c, farmer_code: c.farmers?.farmer_code || '', farmer_name: c.farmers?.full_name || '' })),
    audit_logs: qrLogs || [],
    support_config: biz || {},
  });
});

app.post('/api/admin/farmers/:id/qr/revoke', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const reason = String(req.body?.reason || 'Revoked by Admin').trim();
  await supabase.from('farmer_qr_tokens').update({ status: 'revoked', revoked_by: req.user.staff_id, revoke_reason: reason, revoked_at: new Date().toISOString() }).eq('farmer_id', req.params.id).eq('status', 'active');
  await logQrAudit('farmer_id', req.params.id, req, 'revoked', { reason });
  await logAudit(req, 'FARMER_QR_REVOKED', 'farmer', req.params.id, {}, reason);
  res.json({ success: true });
});

app.post('/api/admin/farmers/:id/qr/regenerate', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  await supabase.from('farmer_qr_tokens').update({ status: 'revoked', revoked_by: req.user.staff_id, revoke_reason: 'Regenerated by Admin', revoked_at: new Date().toISOString() }).eq('farmer_id', req.params.id).eq('status', 'active');
  const tk = await getOrIssueFarmerQrToken(req.params.id, req.user.staff_id);
  await logQrAudit('farmer_id', req.params.id, req, 'regenerated');
  await logAudit(req, 'FARMER_QR_REGENERATED', 'farmer', req.params.id, { token_id: tk.id });
  res.json({ success: true, status: tk.status });
});

app.patch('/api/admin/certificates/:id', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  const status = req.body?.status === 'approved' ? 'approved' : 'rejected';
  const notes = String(req.body?.notes || '').trim();
  const { data, error } = await supabase.from('account_certificates').update({
    status, approved_by: req.user.staff_id, approval_notes: notes, approved_at: new Date().toISOString(),
  }).eq('id', req.params.id).select().single();
  if (error) return res.status(400).json({ error: error.message });

  await supabase.from('certificate_approval_history').insert({
    certificate_id: data.id, action: status, actor_role: req.user.role, actor_id: req.user.staff_id, notes,
  });
  await logAudit(req, `CERTIFICATE_${status.toUpperCase()}`, 'certificate', data.id, { ref: data.certificate_ref }, notes);
  await supabase.from('notifications').insert({
    farmer_id: data.farmer_id,
    title: `Balance Certificate ${status === 'approved' ? 'Approved' : 'Rejected'}`,
    message: `Certificate ${data.certificate_ref} is now ${status}. ${notes}`,
    category: 'certificate',
  });
  res.json(data);
});

app.put('/api/admin/support-settings', requireAuth, requireRoles('master_admin'), async (req, res) => {
  const b = req.body || {};
  const updates = {
    id: 1,
    whatsapp_support_number: String(b.whatsapp_support_number || '').trim(),
    whatsapp_support_message: String(b.whatsapp_support_message || '').trim(),
    whatsapp_support_hours: String(b.whatsapp_support_hours || '').trim(),
    whatsapp_include_farmer_id: b.whatsapp_include_farmer_id !== false,
    certificate_signatory_name: String(b.certificate_signatory_name || 'Authorized Signatory').trim(),
    certificate_signatory_title: String(b.certificate_signatory_title || 'Sri Kumaran Agro Service').trim(),
    certificate_require_approval: b.certificate_require_approval !== false,
    updated_by: req.user.staff_id,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('business_settings').upsert(updates).select().single();
  if (error) return res.status(400).json({ error: error.message });
  await logAudit(req, 'SUPPORT_SETTINGS_UPDATED', 'settings', null, { whatsapp_include_farmer_id: updates.whatsapp_include_farmer_id, certificate_require_approval: updates.certificate_require_approval });
  res.json(data);
});

// ═══════════════════════════════════════════════════════════════════════════
// PHASE 11: PUSH NOTIFICATIONS, OFFLINE BILL SYNC, PAYMENT INTENTS & PWA META
// ═══════════════════════════════════════════════════════════════════════════

async function createNotificationDeduped({ farmerId, title, message, category = 'general', eventType = 'general', dedupKey = null }) {
  try {
    if (!farmerId || !title) return null;
    if (dedupKey) {
      const { data: existing } = await supabase.from('notifications').select('id').eq('dedup_key', dedupKey).maybeSingle();
      if (existing) return null;
    }
    const promoTypes = new Set(['new_offer', 'promotional']);
    const advisoryTypes = new Set(['new_advisory']);
    const { data: prefs } = await supabase.from('farmer_notification_preferences').select('*').eq('farmer_id', farmerId).maybeSingle();
    if (prefs) {
      if (promoTypes.has(eventType) && !prefs.promotional_enabled) return null;
      if (eventType === 'new_offer' && !prefs.offers_enabled) return null;
      if (advisoryTypes.has(eventType) && !prefs.advisory_enabled) return null;
      if (eventType === 'statement_available' && !prefs.statement_alerts_enabled) return null;
    }
    const { data } = await supabase.from('notifications').insert({
      farmer_id: farmerId,
      title: String(title).slice(0, 140),
      message: String(message || '').slice(0, 500),
      category,
      event_type: eventType,
      dedup_key: dedupKey || null,
    }).select().single();
    return data;
  } catch (_err) {
    return null;
  }
}

// 1. PWA / App Update metadata (no secrets exposed)
app.get('/api/pwa/version', (_req, res) => {
  res.json({
    app_name: 'Sri Kumaran Agro Service',
    short_name: 'Sri Kumaran Agro',
    version: process.env.PWA_APP_VERSION || '1.1.0',
    web_push_public_key: process.env.VAPID_PUBLIC_KEY || '',
    push_provider: process.env.VAPID_PUBLIC_KEY ? 'web_push_vapid' : 'in_app_polling',
  });
});

// 2. Paginated Notification History & Preferences
app.get('/api/farmer/notifications/paged', requireAuth, requireRoles('farmer'), async (req, res) => {
  const page = Math.max(1, Number(req.query.page || 1));
  const limit = Math.min(50, Math.max(1, Number(req.query.limit || 20)));
  const from = (page - 1) * limit;
  const to = from + limit - 1;
  const { data, error, count } = await supabase
    .from('notifications')
    .select('*', { count: 'exact' })
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false })
    .range(from, to);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: data || [], page, limit, total: count || 0, has_more: (to + 1) < (count || 0) });
});

app.get('/api/farmer/notification-prefs', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data } = await supabase.from('farmer_notification_preferences').select('*').eq('farmer_id', req.user.farmer_id).maybeSingle();
  res.json(data || {
    farmer_id: req.user.farmer_id,
    promotional_enabled: true,
    advisory_enabled: true,
    offers_enabled: true,
    statement_alerts_enabled: true,
  });
});

app.put('/api/farmer/notification-prefs', requireAuth, requireRoles('farmer'), async (req, res) => {
  const b = req.body || {};
  const payload = {
    farmer_id: req.user.farmer_id,
    promotional_enabled: b.promotional_enabled !== false,
    advisory_enabled: b.advisory_enabled !== false,
    offers_enabled: b.offers_enabled !== false,
    statement_alerts_enabled: b.statement_alerts_enabled !== false,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('farmer_notification_preferences').upsert(payload).select().single();
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

// 3. Push Subscription Registration (Web Push VAPID or Android local sync — NO Firebase)
app.post('/api/push/subscribe', requireAuth, async (req, res) => {
  const b = req.body || {};
  const endpoint = String(b.endpoint || '').trim();
  if (!endpoint) return res.status(400).json({ error: 'Subscription endpoint is required.' });
  const channel = b.channel === 'android_local_sync' ? 'android_local_sync' : 'web_push';
  const row = {
    farmer_id: req.user.role === 'farmer' ? req.user.farmer_id : null,
    staff_id: req.user.role !== 'farmer' ? req.user.staff_id : null,
    channel,
    endpoint,
    p256dh: String(b.p256dh || ''),
    auth_key: String(b.auth_key || ''),
    device_label: String(b.device_label || '').slice(0, 100),
    is_active: true,
    updated_at: new Date().toISOString(),
  };
  const { data, error } = await supabase.from('push_subscriptions').upsert(row, { onConflict: 'endpoint' }).select('id, channel, is_active').single();
  if (error) return res.status(400).json({ error: error.message });
  res.json(data);
});

app.post('/api/push/unsubscribe', requireAuth, async (req, res) => {
  const endpoint = String(req.body?.endpoint || '').trim();
  if (!endpoint) return res.status(400).json({ error: 'endpoint is required.' });
  let q = supabase.from('push_subscriptions').update({ is_active: false, updated_at: new Date().toISOString() }).eq('endpoint', endpoint);
  if (req.user.role === 'farmer') q = q.eq('farmer_id', req.user.farmer_id);
  else q = q.eq('staff_id', req.user.staff_id);
  await q;
  res.json({ success: true });
});

// 4. Honest Farmer Payment Intents (NO fake payment verification!)
app.get('/api/farmer/payment-intents', requireAuth, requireRoles('farmer'), async (req, res) => {
  const { data, error } = await supabase
    .from('payment_intents')
    .select('id, intent_ref, amount, payment_mode, utr_reference, status, notes, created_at, verified_at')
    .eq('farmer_id', req.user.farmer_id)
    .order('created_at', { ascending: false })
    .limit(50);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: data || [] });
});

app.post('/api/farmer/payment-intents', requireAuth, requireRoles('farmer'), async (req, res) => {
  const amount = Number(req.body?.amount || 0);
  const mode = String(req.body?.payment_mode || 'upi').toLowerCase();
  const utr = String(req.body?.utr_reference || '').trim().slice(0, 64);
  const notes = String(req.body?.notes || '').trim().slice(0, 240);
  if (!(amount > 0)) return res.status(400).json({ error: 'Enter a valid payment amount greater than ₹0.' });
  if (!['upi', 'bank_transfer', 'shop_cash', 'gateway'].includes(mode)) {
    return res.status(400).json({ error: 'Unsupported payment mode.' });
  }
  const refSuffix = `${Date.now().toString(36).toUpperCase()}-${crypto.randomBytes(3).toString('hex').toUpperCase()}`;
  const intentRef = `SKAS-PAY-${refSuffix}`;
  const { data, error } = await supabase.from('payment_intents').insert({
    intent_ref: intentRef,
    farmer_id: req.user.farmer_id,
    amount: Math.round(amount * 100) / 100,
    payment_mode: mode,
    utr_reference: utr,
    status: 'pending_verification',
    notes,
  }).select('id, intent_ref, amount, payment_mode, utr_reference, status, notes, created_at, verified_at').single();
  if (error) return res.status(400).json({ error: error.message });

  await createNotificationDeduped({
    farmerId: req.user.farmer_id,
    title: 'Payment Request Submitted',
    message: `Reference ${intentRef} for ₹${data.amount.toFixed(2)} is pending shop/bank verification. Balance updates only after verification.`,
    category: 'payment',
    eventType: 'payment_intent_submitted',
    dedupKey: `pay_intent_${intentRef}`,
  });
  await logAudit(req, 'PAYMENT_INTENT_SUBMITTED', 'payment_intent', data.id, { intent_ref: intentRef, amount: data.amount, mode });
  res.status(201).json(data);
});

// 5. Offline Catalog Snapshot for Authorized Staff
app.get('/api/staff/offline-catalog', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (_req, res) => {
  const { data: products, error } = await supabase
    .from('products')
    .select('id, name, brand, pack_size, selling_price, gst_percent, current_stock, hsn_code, tax_inclusive, is_gst_exempt, is_active')
    .eq('is_active', true)
    .order('name', { ascending: true })
    .limit(500);
  if (error) return res.status(400).json({ error: error.message });
  res.json({ items: products || [], snapshot_at: new Date().toISOString() });
});

// 6. Controlled Offline Bill Draft Synchronization (strict idempotency & server-side authority)
app.post('/api/staff/offline-bills/sync', requireAuth, requireRoles('master_admin', 'branch_manager', 'billing_staff'), async (req, res) => {
  const drafts = Array.isArray(req.body?.drafts) ? req.body.drafts : [];
  if (drafts.length === 0) return res.json({ results: [] });
  if (drafts.length > 25) return res.status(400).json({ error: 'Sync at most 25 drafts per batch.' });

  const results = [];
  const todayIso = new Date().toISOString().slice(0, 10);

  for (const draft of drafts) {
    const idemKey = String(draft?.idempotency_key || '').trim();
    if (!idemKey) {
      results.push({ idempotency_key: '', status: 'rejected', error: 'Missing idempotency key.' });
      continue;
    }

    // 6a. Idempotency check (never create duplicate invoices)
    const { data: existingSync } = await supabase.from('offline_bill_sync_queue').select('*').eq('idempotency_key', idemKey).maybeSingle();
    if (existingSync && existingSync.sync_status === 'synced') {
      results.push({
        idempotency_key: idemKey,
        status: 'duplicate',
        bill_id: existingSync.bill_id || '',
        bill_number: existingSync.bill_number || '',
        error: '',
      });
      continue;
    }

    try {
      const farmerIdRaw = String(draft.farmer_id || '').trim();
      const lines = Array.isArray(draft.items) ? draft.items : [];
      if (!farmerIdRaw || lines.length === 0) {
        throw new Error('Farmer and at least one product line are required.');
      }

      // Resolve farmer by UUID or code
      let farmer = null;
      const isUuid = /^[0-9a-f-]{36}$/i.test(farmerIdRaw);
      if (isUuid) {
        const { data } = await supabase.from('farmers').select('*').eq('id', farmerIdRaw).maybeSingle();
        farmer = data;
      } else {
        const { data } = await supabase.from('farmers').select('*').ilike('farmer_code', farmerIdRaw).maybeSingle();
        farmer = data;
      }
      if (!farmer || !farmer.is_active) throw new Error('Farmer account not found or inactive.');

      // Authoritative product, price, stock, and expiry validation from Supabase
      const validatedLines = [];
      let subtotal = 0;
      let totalGst = 0;
      let totalDiscount = 0;

      for (const line of lines) {
        const qty = Number(line.quantity || 0);
        if (!(qty > 0)) throw new Error(`Invalid quantity for ${line.product_name || 'item'}.`);
        if (!line.product_id) throw new Error('Offline sync requires catalog product selection.');

        const { data: prod } = await supabase.from('products').select('*').eq('id', line.product_id).maybeSingle();
        if (!prod || !prod.is_active) throw new Error(`Product "${line.product_name || line.product_id}" is inactive or missing.`);
        if (Number(prod.current_stock || 0) < qty) {
          throw new Error(`Insufficient stock for "${prod.name}" (available: ${prod.current_stock}, requested: ${qty}).`);
        }

        // Block selling expired or recalled batches
        const { data: batches } = await supabase
          .from('product_batches')
          .select('id, available_quantity, expiry_date, is_recalled')
          .eq('product_id', prod.id)
          .gt('available_quantity', 0);
        if (batches && batches.length > 0) {
          const validBatches = batches.filter((bt) => !bt.is_recalled && (!bt.expiry_date || String(bt.expiry_date).slice(0, 10) >= todayIso));
          const sellableQty = validBatches.reduce((sum, bt) => sum + Number(bt.available_quantity || 0), 0);
          if (sellableQty < qty) {
            throw new Error(`Sellable non-expired stock insufficient for "${prod.name}" (available: ${sellableQty}).`);
          }
        }

        const authPrice = Number(prod.selling_price || 0);
        const gstRate = prod.is_gst_exempt ? 0 : Number(prod.gst_percent || 0);
        const disc = Math.max(0, Number(line.discount_amount || 0));
        const base = qty * authPrice;
        const taxable = Math.max(0, base - disc);
        const gstAmt = Math.round(taxable * (gstRate / 100) * 100) / 100;
        const lineTotal = Math.round((taxable + gstAmt) * 100) / 100;

        subtotal += base;
        totalDiscount += disc;
        totalGst += gstAmt;
        validatedLines.push({
          product_id: prod.id,
          product_name: prod.name,
          brand: prod.brand || '',
          pack_size: prod.pack_size || '',
          quantity: qty,
          unit_price: authPrice,
          discount_amount: disc,
          gst_percent: gstRate,
          gst_amount: gstAmt,
          taxable_value: taxable,
          line_total: lineTotal,
        });
      }

      const grandTotal = Math.round((subtotal - totalDiscount + totalGst) * 100) / 100;
      const amountPaid = Math.max(0, Math.min(grandTotal, Number(draft.amount_paid || 0)));
      const balanceDue = Math.round((grandTotal - amountPaid) * 100) / 100;

      // Credit control enforcement (no unauthorized credit from offline drafts!)
      if (balanceDue > 0) {
        if (['on_hold', 'disabled'].includes(farmer.credit_status)) {
          throw new Error(`Farmer credit is ${farmer.credit_status}. Full payment required.`);
        }
        const projected = Number(farmer.outstanding_balance || 0) + balanceDue;
        if (projected > Number(farmer.credit_limit || 0)) {
          throw new Error(`Credit limit exceeded (limit: ₹${farmer.credit_limit}, projected due: ₹${projected.toFixed(2)}).`);
        }
      }

      const billNumber = `SKAS-OFF-${Date.now().toString(36).toUpperCase()}-${crypto.randomBytes(2).toString('hex').toUpperCase()}`;
      const status = balanceDue <= 0 ? 'paid' : (amountPaid > 0 ? 'partially_paid' : 'credit_outstanding');
      const { data: bill, error: billErr } = await supabase.from('bills').insert({
        bill_number: billNumber,
        farmer_id: farmer.id,
        bill_date: new Date().toISOString(),
        subtotal,
        total_discount: totalDiscount,
        taxable_value: Math.max(0, subtotal - totalDiscount),
        total_gst: totalGst,
        total_amount: grandTotal,
        amount_paid: amountPaid,
        balance_due: balanceDue,
        status,
        payment_mode: String(draft.payment_mode || (balanceDue > 0 ? 'credit' : 'cash')),
        notes: `${draft.notes ? `${draft.notes} ` : ''}[Synced Offline Draft ${idemKey.slice(0, 8)}]`,
        created_by: req.user.staff_id,
      }).select().single();
      if (billErr) throw new Error(billErr.message);

      // Insert bill items & deduct stock strictly after bill confirmation
      await supabase.from('bill_items').insert(validatedLines.map((vl) => ({ ...vl, bill_id: bill.id })));
      for (const vl of validatedLines) {
        const { data: curP } = await supabase.from('products').select('current_stock').eq('id', vl.product_id).single();
        const nextStock = Math.max(0, Number(curP?.current_stock || 0) - vl.quantity);
        await supabase.from('products').update({ current_stock: nextStock }).eq('id', vl.product_id);
        await supabase.from('stock_movements').insert({
          product_id: vl.product_id,
          movement_type: 'sale_out',
          reference_type: 'bill',
          reference_number: billNumber,
          bill_id: bill.id,
          quantity_delta: -vl.quantity,
          balance_after: nextStock,
          reason: `Offline sync sale ${billNumber}`,
          authorized_by: req.user.staff_id,
        }).catch(() => {});
      }

      // Post ledger entry & update farmer totals
      const newPurchase = Math.round((Number(farmer.total_purchase || 0) + grandTotal) * 100) / 100;
      const newPaid = Math.round((Number(farmer.total_paid || 0) + amountPaid) * 100) / 100;
      const newOutstanding = Math.round((Number(farmer.outstanding_balance || 0) + balanceDue) * 100) / 100;
      await supabase.from('account_ledger').insert({
        farmer_id: farmer.id,
        txn_date: new Date().toISOString(),
        entry_type: 'debit',
        reference_number: billNumber,
        bill_id: bill.id,
        description: `Offline synced invoice ${billNumber}`,
        debit_amount: grandTotal,
        credit_amount: 0,
        running_balance: Math.round((Number(farmer.outstanding_balance || 0) + grandTotal) * 100) / 100,
        created_by: req.user.staff_id,
      });
      if (amountPaid > 0) {
        await supabase.from('account_ledger').insert({
          farmer_id: farmer.id,
          txn_date: new Date().toISOString(),
          entry_type: 'credit',
          reference_number: billNumber,
          bill_id: bill.id,
          description: `Upfront payment on offline invoice ${billNumber}`,
          debit_amount: 0,
          credit_amount: amountPaid,
          running_balance: newOutstanding,
          created_by: req.user.staff_id,
        });
      }
      await supabase.from('farmers').update({
        total_purchase: newPurchase,
        total_paid: newPaid,
        outstanding_balance: newOutstanding,
      }).eq('id', farmer.id);

      // Issue Bill Verification QR token
      await getOrIssueBillVerifyToken(bill.id).catch(() => {});

      // Record sync completion (idempotency guard)
      await supabase.from('offline_bill_sync_queue').upsert({
        idempotency_key: idemKey,
        staff_id: req.user.staff_id,
        farmer_id: farmer.id,
        sync_status: 'synced',
        bill_id: bill.id,
        bill_number: billNumber,
        payload: draft,
        error_message: '',
        created_offline_at: draft.created_offline_at || null,
        synced_at: new Date().toISOString(),
      }, { onConflict: 'idempotency_key' });

      await createNotificationDeduped({
        farmerId: farmer.id,
        title: `New Bill ${billNumber}`,
        message: `Bill for ₹${grandTotal.toFixed(2)} created (Paid ₹${amountPaid.toFixed(2)}, Due ₹${balanceDue.toFixed(2)}).`,
        category: 'bill',
        eventType: 'bill_created',
        dedupKey: `bill_created_${bill.id}`,
      });
      await logAudit(req, 'OFFLINE_BILL_SYNCED', 'bill', bill.id, { bill_number: billNumber, idempotency_key: idemKey, total: grandTotal });

      results.push({ idempotency_key: idemKey, status: 'synced', bill_id: bill.id, bill_number: billNumber, error: '' });
    } catch (err) {
      const msg = err?.message || 'Validation failed during offline sync.';
      results.push({ idempotency_key: idemKey, status: 'rejected', bill_id: '', bill_number: '', error: msg });
    }
  }

  res.json({ results });
});

// ─── Authoritative Ledger Balance, Historical Statement, Reconciliation & Reversal ──
app.get('/api/farmer/balance', requireAuth, requireRoles('farmer'), async (req, res) => {
  try {
    if (!supabase) return res.status(503).json({ error: 'Database not configured' });
    const { data, error } = await supabase.rpc('calculate_farmer_balance', {
      p_farmer_id: req.user.farmer_id,
    });
    if (error) return res.status(500).json({ error: error.message });
    res.json({ balance: (data && data[0]) || null });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Unable to compute balance' });
  }
});

app.get('/api/admin/auth-logs', requireAuth, requireRoles('master_admin', 'branch_manager'), async (req, res) => {
  try {
    if (!supabase) return res.status(503).json({ error: 'Database not configured' });
    const limit = Math.min(Math.max(Number(req.query.limit) || 50, 1), 200);
    const { data, error } = await supabase
      .from('audit_logs')
      .select('id, actor_role, actor_id, action, entity_type, entity_id, details, created_at')
      .in('action', [
        'farmer_otp_sent',
        'farmer_otp_send_error',
        'farmer_otp_failed',
        'farmer_otp_verified',
        'farmer_registered_via_otp',
        'farmer_registration_requested',
        'STAFF_LOGIN_FAILED',
        'STAFF_LOGIN_SUCCESS',
        'USER_LOGOUT',
      ])
      .order('created_at', { ascending: false })
      .limit(limit);
    if (error) return res.status(500).json({ error: error.message });

    // Strip any unexpected sensitive keys before returning to Admin dashboard
    const sanitized = (data || []).map((row) => {
      const d = row.details && typeof row.details === 'object' ? { ...row.details } : {};
      delete d.otp;
      delete d.otp_hash;
      delete d.salt;
      delete d.password;
      delete d.access_token;
      delete d.refresh_token;
      return { ...row, details: d };
    });
    res.json({ items: sanitized });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Unable to load auth logs' });
  }
});

app.get('/api/admin/reconcile-balances', requireAuth, requireRoles('master_admin'), async (_req, res) => {
  try {
    if (!supabase) return res.status(503).json({ error: 'Database not configured' });
    const { data, error } = await supabase.rpc('reconcile_farmer_balances');
    if (error) return res.status(500).json({ error: error.message });
    const items = data || [];
    const drifted = items.filter((r) => Number(r.drift || 0) !== 0);
    res.json({ total_farmers: items.length, drift_count: drifted.length, items });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Reconciliation failed' });
  }
});

app.post('/api/admin/ledger/reverse', requireAuth, requireRoles('master_admin'), async (req, res) => {
  try {
    if (!supabase) return res.status(503).json({ error: 'Database not configured' });
    const entryId = String(req.body?.entry_id || '').trim();
    const reason = String(req.body?.reason || '').trim();
    if (!entryId || reason.length < 5) {
      return res.status(400).json({ error: 'entry_id and a reversal reason (min 5 chars) are required.' });
    }
    const { data, error } = await supabase.rpc('reverse_ledger_entry_atomic', {
      p_entry_id: entryId,
      p_staff_id: req.user.staff_id,
      p_reason: reason,
    });
    if (error) return res.status(400).json({ error: error.message });
    res.json({ success: true, reversal: data });
  } catch (err) {
    res.status(500).json({ error: err.message || 'Ledger reversal failed' });
  }
});

// ─── JSON 404 & Production Error Handlers ────────────────────────────────────
app.use('/api', (_req, res) => {
  res.status(404).json({ error: 'API endpoint not found.' });
});

app.use((err, _req, res, _next) => {
  if (err && err.type === 'entity.parse.failed') {
    return res.status(400).json({ error: 'Invalid JSON request body.' });
  }
  console.error('[SKAS API Error]', err?.message || err);
  res.status(err?.status && err.status >= 400 && err.status < 600 ? err.status : 500).json({
    error: process.env.NODE_ENV === 'production'
      ? 'Internal server error.'
      : (err?.message || 'Internal server error.'),
  });
});

const port = Number(process.env.PORT || 3000);
const server = app.listen(port, '0.0.0.0', () => {
  console.log(
    `[SKAS] Sri Kumaran Agro Service API listening on 0.0.0.0:${port} (env=${process.env.NODE_ENV || 'development'}, db=${Boolean(supabase)}, minimoth=${isMiniMothConfigured()})`,
  );
});

function handleShutdown(signal) {
  console.log(`[SKAS] Received ${signal}, shutting down gracefully...`);
  server.close(() => process.exit(0));
  setTimeout(() => process.exit(1), 10_000).unref();
}
process.on('SIGTERM', () => handleShutdown('SIGTERM'));
process.on('SIGINT', () => handleShutdown('SIGINT'));

