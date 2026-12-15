// js/api.js

function _safeEscapeHtml(str) {
  if (str === null || str === undefined) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;');
}

function _sanitizeLogoUrl(raw) {
  if (!raw || typeof raw !== 'string') return '';
  const trimmed = raw.trim();
  const lower = trimmed.toLowerCase();
  if ((lower.startsWith('/uploads/logos/') || lower.startsWith('/uploads/signatures/'))
      && !lower.includes('..') && /\.(png|jpg|jpeg|webp)$/i.test(lower)) {
    return trimmed;
  }
  if (/^assets\/[a-z0-9._-]+\.(png|jpg|jpeg|webp|svg)$/i.test(lower)) {
    return trimmed;
  }
  if (/^data:image\/(png|jpeg|jpg|webp|gif);base64,[a-z0-9+/=]+$/i.test(lower)) {
    return trimmed;
  }
  return '';
}

if (typeof window !== 'undefined') {
  if (typeof window.escapeHtml !== 'function') window.escapeHtml = _safeEscapeHtml;
  window.sanitizeLogoUrl = _sanitizeLogoUrl;
  window.sanitizeSignatureUrl = _sanitizeLogoUrl;

  // Reset any legacy theme/accent/tier overrides so InvoiceMate's core palette and features stay open
  try {
    ['invoza_theme', 'invoza_accent', 'invoza_user_tier', 'invoza_tier_owner', 'invoza_pro_expiry', 'invoza_tier_last_sync']
      .forEach(k => localStorage.removeItem(k));
    if (typeof document !== 'undefined') {
      document.documentElement.removeAttribute('data-theme');
      document.documentElement.style.removeProperty('--color-primary');
      document.addEventListener('DOMContentLoaded', () => {
        document.body?.classList.remove('dark');
      });
    }
  } catch (e) { }
}

// Automatically point to Spring Boot backend if frontend is opened via Live Server (port 5500), file://, or other local dev port
const API_BASE_URL = (() => {
  if (typeof window === 'undefined') return '';
  const host = window.location.hostname;
  const port = window.location.port;
  const isLocalHost = host === 'localhost' || host === '127.0.0.1';
  if (window.location.protocol === 'file:' || (isLocalHost && port && port !== '8080')) {
    return 'http://localhost:8080';
  }
  return '';
})();

// ==========================================================================
// SMART API CACHE — Prevents redundant re-fetches on page navigation
// In-memory (fast) + sessionStorage (survives page reload within session)
// ==========================================================================
const _apiCache = {
  store: new Map(), // { key: { data, expiresAt } }

  // TTL in ms per URL pattern
  getTtl(url) {
    if (url.includes('/api/dashboard')) return 60000;      // 60s
    if (url.includes('/api/settings')) return 300000;     // 5min
    if (url.includes('/api/invoices')) {
      if (url.includes('search=') || url.includes('status=') || url.includes('from=') || url.includes('to=')) {
        return 0; // Never cache search / filtered queries
      }
      return 60000; // 60s for base listing
    }
    if (url.includes('/api/customers')) return 60000;      // 60s
    if (url.includes('/api/products')) return 60000;      // 60s
    if (url.includes('/api/expenses')) return 60000;      // 60s
    if (url.includes('/api/estimates')) return 60000;      // 60s
    if (url.includes('/api/payments')) return 60000;      // 60s
    if (url.includes('/api/reports')) return 120000;     // 2min
    return 0; // No cache for everything else
  },

  getKey(url) {
    const token = localStorage.getItem('token') || '';
    return 'apicache_' + token.slice(-8) + '_' + url;
  },

  get(url) {
    const key = this.getKey(url);
    // Check in-memory first (fastest)
    if (this.store.has(key)) {
      const entry = this.store.get(key);
      if (Date.now() < entry.expiresAt) return entry.data;
      this.store.delete(key);
    }
    // Fallback to sessionStorage
    try {
      const raw = sessionStorage.getItem(key);
      if (raw) {
        const entry = JSON.parse(raw);
        if (Date.now() < entry.expiresAt) {
          this.store.set(key, entry); // Promote back to memory
          return entry.data;
        }
        sessionStorage.removeItem(key);
      }
    } catch (e) { /* sessionStorage unavailable */ }
    return null;
  },

  set(url, data) {
    const ttl = this.getTtl(url);
    if (ttl <= 0) return;
    const key = this.getKey(url);
    const entry = { data, expiresAt: Date.now() + ttl };
    this.store.set(key, entry);
    try { sessionStorage.setItem(key, JSON.stringify(entry)); } catch (e) { /* quota exceeded */ }
  },

  // Invalidate all cache entries (call on mutations)
  invalidateAll() {
    this.store.clear();
    try {
      const keys = Object.keys(sessionStorage).filter(k => k.startsWith('apicache_'));
      keys.forEach(k => sessionStorage.removeItem(k));
    } catch (e) { }
  },

  // Invalidate cache entries matching a URL pattern
  invalidatePattern(pattern) {
    const token = localStorage.getItem('token') || '';
    const prefix = 'apicache_' + token.slice(-8) + '_';
    for (const [key] of this.store) {
      if (key.includes(pattern)) this.store.delete(key);
    }
    try {
      const keys = Object.keys(sessionStorage).filter(k => k.startsWith(prefix) && k.includes(pattern));
      keys.forEach(k => sessionStorage.removeItem(k));
    } catch (e) { }
  }
};

window._apiCache = _apiCache;
window.apiCacheInvalidate = () => _apiCache.invalidateAll();
window.apiCacheInvalidatePattern = (pattern) => _apiCache.invalidatePattern(pattern);

// Global MateAI rate-limit lock state synchronized across pages
const AI_LOCK_STORAGE_KEY = 'invoza_ai_rate_lock';

window.getAiRateLock = function () {
  try {
    const raw = localStorage.getItem(AI_LOCK_STORAGE_KEY);
    if (!raw) return null;
    const lock = JSON.parse(raw);
    if (!lock || !lock.resetAtMs || Date.now() >= lock.resetAtMs) {
      localStorage.removeItem(AI_LOCK_STORAGE_KEY);
      return null;
    }
    return lock;
  } catch (e) {
    return null;
  }
};

window.setAiRateLock = function (data) {
  if (!data) return;
  let resetAtMs = 0;
  if (data.resetAtIso) {
    const parsed = Date.parse(data.resetAtIso);
    if (!Number.isNaN(parsed)) resetAtMs = parsed;
  }
  if (!resetAtMs && data.retryAfterSeconds) {
    resetAtMs = Date.now() + Number(data.retryAfterSeconds) * 1000;
  }
  if (!resetAtMs) {
    resetAtMs = Date.now() + 60000;
  }
  const resetAtDisplay = data.resetAtDisplay || new Date(resetAtMs).toLocaleTimeString('en-IN', {
    hour: '2-digit', minute: '2-digit', second: '2-digit'
  });
  const payload = {
    resetAtMs,
    resetAtIso: data.resetAtIso || new Date(resetAtMs).toISOString(),
    resetAtDisplay,
    message: data.lockMessage || data.message || data.error || `MateAI limit reached. Locked until ${resetAtDisplay}.`
  };
  try { localStorage.setItem(AI_LOCK_STORAGE_KEY, JSON.stringify(payload)); } catch (e) { }
  window.dispatchEvent(new CustomEvent('invoza:ai-lock-changed', { detail: payload }));
};

window.clearAiRateLock = function () {
  try { localStorage.removeItem(AI_LOCK_STORAGE_KEY); } catch (e) { }
  window.dispatchEvent(new CustomEvent('invoza:ai-lock-changed', { detail: null }));
};

window.formatAiCountdown = function (resetAtMs) {
  const sec = Math.max(0, Math.ceil((resetAtMs - Date.now()) / 1000));
  if (sec < 60) return `${sec}s`;
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  if (m < 60) return s > 0 ? `${m}m ${s}s` : `${m}m`;
  const h = Math.floor(m / 60);
  const rm = m % 60;
  return rm > 0 ? `${h}h ${rm}m` : `${h}h`;
};

async function apiRequest(method, url, body = null) {
  const token = localStorage.getItem('token');
  const headers = {};

  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }

  // ---- CACHE: Return cached data immediately for GET requests ----
  const isGet = method === 'GET' || method === 'get';
  if (isGet && !body) {
    const cached = _apiCache.get(url);
    if (cached !== null) return cached;
  }

  const options = {
    method: method,
    headers: headers
  };

  if (body) {
    if (body instanceof FormData) {
      options.body = body;
    } else {
      headers['Content-Type'] = 'application/json';
      options.body = JSON.stringify(body);
    }
  }

  try {
    const response = await fetch(API_BASE_URL + url, options);

    // For auth endpoints (login, register, social), don't treat 401/403 as token expiration
    if (url.includes('/api/auth/')) {
      if (!response.ok) {
        const errorData = await response.json().catch(() => ({}));
        let msg = errorData.message || errorData.error;
        if (!msg || msg === 'Invalid credentials') {
          msg = 'Invalid email or password. If you deleted your account, please click "Create one" below.';
        }
        throw new Error(msg);
      }
    } else if (response.status === 401 || response.status === 403) {
      // If unauthorized or forbidden on protected APIs (token missing, invalid, or expired)
      clearAuthSessionStorage();
      if (!_isPublicUnauthenticatedPage()) {
        window.location.href = 'login.html';
      }
      return null;
    }

    if (!response.ok) {
      const errorData = await response.json().catch(() => ({}));
      if (response.status === 429 || errorData.aiLocked) {
        if (typeof window.setAiRateLock === 'function') {
          window.setAiRateLock(errorData);
        }
      }
      const err = new Error(errorData.message || errorData.error || `HTTP error! status: ${response.status}`);
      err.status = response.status;
      err.data = errorData;
      throw err;
    }

    let result;
    const contentType = response.headers.get("content-type");
    if (contentType && contentType.indexOf("application/json") !== -1) {
      result = await response.json();
    } else {
      result = await response.text();
    }

    if (url.includes('/api/ai/status') && result && typeof result === 'object') {
      if (result.aiLocked && typeof window.setAiRateLock === 'function') {
        window.setAiRateLock(result);
      } else if (result.aiLocked === false && typeof window.clearAiRateLock === 'function') {
        window.clearAiRateLock();
      }
    }

    // Cache successful GET responses
    if (isGet && result !== null && result !== undefined) {
      _apiCache.set(url, result);
    }

    // Invalidate relevant cache entries on mutations
    if (!isGet) {
      // Invalidate the whole collection (e.g. /api/products, /api/customers, /api/invoices)
      const cleanUrl = url.split('?')[0];
      const segments = cleanUrl.split('/').filter(Boolean);
      if (segments.length >= 2) {
        const collectionBase = '/' + segments[0] + '/' + segments[1];
        _apiCache.invalidatePattern(collectionBase);
      }
      _apiCache.invalidatePattern(cleanUrl);
      // Always clear dashboard & reports cache on any mutation
      _apiCache.invalidatePattern('/api/dashboard');
      _apiCache.invalidatePattern('/api/invoices');
      _apiCache.invalidatePattern('/api/reports');
      _apiCache.invalidatePattern('/api/customers');
      _apiCache.invalidatePattern('/api/products');
      _apiCache.invalidatePattern('/api/expenses');
      _apiCache.invalidatePattern('/api/credit-notes');
      if (cleanUrl.includes('/api/settings') || cleanUrl.includes('/api/invoices')) {
        _apiCache.invalidatePattern('/api/settings');
      }
    }

    _trackApiSuccessEvent(method, url, body, result);

    return result;
  } catch (error) {
    console.error('API Request Error:', error);
    if (error instanceof TypeError && (error.message.includes('fetch') || error.message.includes('Failed to fetch') || error.message.includes('NetworkError'))) {
      throw new Error('Backend server is unreachable. Please ensure the Spring Boot server is running on port 8080.');
    }
    throw error;
  }
}

function _trackApiSuccessEvent(method, url, body, result) {
  const analytics = typeof window !== 'undefined' ? window.InvoiceMateAnalytics : null;
  if (!analytics || typeof analytics.track !== 'function') return;

  const upperMethod = String(method || 'GET').toUpperCase();
  const cleanPath = String(url || '').split('?')[0];
  const reqBody = (body && typeof body === 'object' && !(body instanceof FormData)) ? body : null;

  if (cleanPath === '/api/auth/login' && upperMethod === 'POST') {
    analytics.track('login', { method: 'password' });
  } else if (cleanPath === '/api/auth/otp/verify' && upperMethod === 'POST') {
    analytics.track('login', { method: 'email_otp' });
  } else if (cleanPath === '/api/auth/google' && upperMethod === 'POST') {
    analytics.track(result && result.newUser ? 'sign_up' : 'login', { method: 'google' });
  } else if (cleanPath === '/api/auth/linkedin' && upperMethod === 'POST') {
    analytics.track(result && result.newUser ? 'sign_up' : 'login', { method: 'linkedin' });
  } else if ((cleanPath === '/api/auth/register' || cleanPath === '/api/auth/register/otp') && upperMethod === 'POST') {
    analytics.track('sign_up', { method: 'email' });
  } else if (cleanPath === '/api/invoices' && upperMethod === 'POST') {
    const isEst = Boolean(reqBody && (reqBody.isEstimate || reqBody.estimate));
    analytics.track(isEst ? 'estimate_created' : 'invoice_created', {
      template: (reqBody && reqBody.template) || 'modern',
      currency: (reqBody && reqBody.currency) || 'INR',
      is_draft: Boolean(reqBody && reqBody.isDraft),
      item_count: Array.isArray(reqBody && reqBody.items) ? reqBody.items.length : 1
    });
  } else if (/^\/api\/invoices\/\d+$/.test(cleanPath) && upperMethod === 'PUT') {
    analytics.track('invoice_updated', {
      template: (reqBody && reqBody.template) || 'modern',
      currency: (reqBody && reqBody.currency) || 'INR',
      is_draft: Boolean(reqBody && reqBody.isDraft)
    });
  } else if (/^\/api\/invoices\/\d+\/convert$/.test(cleanPath) && upperMethod === 'POST') {
    analytics.track('estimate_converted', { module: 'estimates' });
  } else if (/^\/api\/invoices\/\d+\/email$/.test(cleanPath) && upperMethod === 'POST') {
    analytics.track('invoice_shared', { channel: 'email' });
  } else if (cleanPath === '/api/expenses' && upperMethod === 'POST') {
    analytics.track('expense_logged', {
      category: (reqBody && reqBody.category) || 'Other',
      payment_method: (reqBody && reqBody.paymentMethod) || 'Bank Transfer'
    });
  } else if ((cleanPath === '/api/payments' || cleanPath === '/api/invoices/bulk/mark-paid') && upperMethod === 'POST') {
    analytics.track('payment_recorded', {
      payment_method: (reqBody && reqBody.paymentMethod) || 'Bank Transfer',
      bulk: cleanPath.includes('/bulk/')
    });
  } else if (cleanPath === '/api/customers' && upperMethod === 'POST') {
    analytics.track('customer_created', { module: 'customers' });
  } else if (cleanPath === '/api/products' && upperMethod === 'POST') {
    analytics.track('product_created', {
      category: (reqBody && reqBody.category) || 'PRODUCT'
    });
  } else if (cleanPath === '/api/credit-notes' && upperMethod === 'POST') {
    analytics.track('credit_note_issued', {
      restock_items: Boolean(reqBody && reqBody.restockItems)
    });
  } else if (cleanPath === '/api/ai/copilot' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'copilot_chat' });
  } else if (cleanPath === '/api/ai/scan-receipt' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'receipt_ocr' });
  } else if (cleanPath === '/api/ai/generate-draft' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'invoice_draft' });
  } else if (cleanPath === '/api/ai/payment-reminders' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'payment_reminder' });
  } else if (cleanPath === '/api/ai/business-insights' && upperMethod === 'GET') {
    analytics.track('ai_feature_used', { feature: 'business_insights' });
  } else if (cleanPath === '/api/ai/payment-risk' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'payment_risk' });
  } else if (cleanPath === '/api/ai/terms-generator' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'terms_generator' });
  } else if (cleanPath === '/api/ai/stock-intelligence' && upperMethod === 'POST') {
    analytics.track('ai_feature_used', { feature: 'stock_intelligence' });
  }
}

async function downloadAuthenticatedFile(endpoint, fallbackFilename, successMsg = 'Export downloaded successfully!', options = {}) {
  const btn = options?.button || null;
  const origHtml = btn ? btn.innerHTML : '';
  try {
    if (btn) {
      btn.disabled = true;
      btn.textContent = options?.loadingText || 'Preparing Excel...';
    } else if (typeof showToast === 'function' && options?.announce) {
      showToast(options.announce, 'info');
    }
    const token = localStorage.getItem('token');
    const base = typeof API_BASE_URL !== 'undefined' ? API_BASE_URL : '';
    const fetchOpts = {
      method: options?.method || 'GET',
      headers: {
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(options?.body ? { 'Content-Type': 'application/json' } : {})
      }
    };
    if (options?.body !== undefined) {
      fetchOpts.body = typeof options.body === 'string' ? options.body : JSON.stringify(options.body);
    }

    const res = await fetch(`${base}${endpoint}`, fetchOpts);
    if (res.status === 401 || res.status === 403) {
      clearAuthSessionStorage();
      if (!_isPublicUnauthenticatedPage()) {
        window.location.href = 'login.html';
      }
      return false;
    }
    if (!res.ok) {
      const errData = await res.json().catch(() => ({}));
      throw new Error(errData.message || errData.error || `Export failed (${res.status})`);
    }

    let filename = fallbackFilename;
    const cd = res.headers.get('content-disposition') || '';
    const match = cd.match(/filename\*?=(?:UTF-8''|")?([^";\n]+)/i);
    if (match && match[1]) {
      filename = decodeURIComponent(match[1].replace(/"/g, '').trim());
    }

    const blob = await res.blob();
    const objUrl = window.URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = objUrl;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.URL.revokeObjectURL(objUrl);

    if (typeof window !== 'undefined' && window.InvoiceMateAnalytics && typeof window.InvoiceMateAnalytics.track === 'function') {
      const cleanEp = String(endpoint || '').split('?')[0].toLowerCase();
      const ext = cleanEp.endsWith('/pdf') ? 'pdf' : (cleanEp.endsWith('/pdf-zip') ? 'zip' : (cleanEp.endsWith('/json') ? 'json' : 'xlsx'));
      const mod = cleanEp.includes('expense') ? 'expenses'
        : (cleanEp.includes('customer') ? 'customers'
          : (cleanEp.includes('product') ? 'products'
            : (cleanEp.includes('stock') ? 'stocks'
              : (cleanEp.includes('gst') ? 'gst_report' : 'invoices'))));
      window.InvoiceMateAnalytics.track('document_exported', { export_type: ext, module: mod });
    }

    if (typeof showToast === 'function' && successMsg) {
      showToast(successMsg, 'success');
    }
    return true;
  } catch (err) {
    console.error('Download error:', err);
    if (typeof showToast === 'function') {
      showToast(err.message || 'Failed to download file', 'error');
    }
    return false;
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.innerHTML = origHtml;
    }
  }
}

if (typeof window !== 'undefined') {
  window.downloadAuthenticatedFile = downloadAuthenticatedFile;
}

function _parseJwtPayload(token) {
  if (!token || typeof token !== 'string') return null;
  try {
    const parts = token.split('.');
    if (parts.length < 2) return null;
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64 + '==='.slice((base64.length + 3) % 4);
    return JSON.parse(atob(padded));
  } catch (e) {
    return null;
  }
}

function _purgeStaleProfileStorage() {
  const profileKeys = [
    'userName', 'userEmail', 'businessName', 'userLogo', 'userSignature',
    'userUpiId', 'bizSettings', 'invoza_session_uid', 'invoza_ai_rate_lock',
    'invoza_cmd_recent_v1', 'invoza_user_tier', 'invoza_tier_owner',
    'invoza_pro_expiry', 'invoza_theme', 'invoza_accent',
    'invoicemate_calendar_tasks', 'invoza_display_currency'
  ];
  profileKeys.forEach(k => localStorage.removeItem(k));
  if (typeof _apiCache !== 'undefined' && _apiCache.invalidateAll) {
    _apiCache.invalidateAll();
  }
}

/**
 * Ensures cached profile, branding, and UPI data belong strictly to the active JWT user.
 */
function ensureSessionOwnerConsistency() {
  if (typeof localStorage === 'undefined') return;
  const token = localStorage.getItem('token');
  if (!token) return;
  const claims = _parseJwtPayload(token);
  if (!claims) return;

  const tokenUid = claims.userId != null ? String(claims.userId) : '';
  const tokenEmail = (claims.sub || '').trim().toLowerCase();
  const storedUid = localStorage.getItem('invoza_session_uid') || '';
  const storedEmail = (localStorage.getItem('userEmail') || '').trim().toLowerCase();

  const uidMismatch = Boolean(storedUid && tokenUid && storedUid !== tokenUid);
  const emailMismatch = Boolean(storedEmail && tokenEmail && storedEmail !== tokenEmail);
  const legacyUntaggedCache = !storedUid && Boolean(
    localStorage.getItem('userUpiId') ||
    localStorage.getItem('bizSettings') ||
    localStorage.getItem('userLogo') ||
    localStorage.getItem('userSignature')
  );

  if (uidMismatch || emailMismatch || legacyUntaggedCache) {
    _purgeStaleProfileStorage();
    if (typeof sessionStorage !== 'undefined') sessionStorage.clear();
  }
  if (tokenUid) localStorage.setItem('invoza_session_uid', tokenUid);
  if (claims.sub && (!localStorage.getItem('userEmail') || uidMismatch || emailMismatch)) {
    localStorage.setItem('userEmail', claims.sub);
  }
}

function _isPublicUnauthenticatedPage(rawPath) {
  const p = String(rawPath || (typeof window !== 'undefined' ? window.location.pathname : '') || '').toLowerCase();
  if (p === '' || p === '/' || p.endsWith('/')) return true;
  return ['login.html', 'register.html', 'index.html', 'terms.html', 'privacy.html', 'pay.html', 'oauth-callback.html', 'ai-tools.html']
    .some(name => p.endsWith('/' + name) || p === name || p.includes(name));
}

function checkAuth() {
  ensureSessionOwnerConsistency();
  const token = localStorage.getItem('token');
  if (!token) {
    if (!_isPublicUnauthenticatedPage()) {
      window.location.href = 'login.html';
    }
    return null;
  }
  return token;
}

function clearAuthSessionStorage() {
  localStorage.removeItem('token');
  _purgeStaleProfileStorage();
  if (typeof document !== 'undefined') {
    document.documentElement.removeAttribute('data-theme');
    document.documentElement.style.removeProperty('--color-primary');
    document.body?.classList?.remove('dark');
  }
}

/**
 * Replaces any prior user session cleanly before persisting newly authenticated credentials.
 */
function applyAuthSession(res, fallback = {}) {
  if (!res || !res.token) return;
  clearAuthSessionStorage();
  if (typeof sessionStorage !== 'undefined') sessionStorage.clear();

  const claims = _parseJwtPayload(res.token) || {};
  const email = res.email || fallback.email || claims.sub || '';
  const name = res.fullName || res.name || fallback.name || (email ? email.split('@')[0] : 'User');
  const uid = claims.userId != null ? String(claims.userId) : '';

  localStorage.setItem('token', res.token);
  if (uid) localStorage.setItem('invoza_session_uid', uid);
  localStorage.setItem('userName', name);
  if (email) localStorage.setItem('userEmail', email);
  if (res.businessName || fallback.businessName) {
    localStorage.setItem('businessName', res.businessName || fallback.businessName);
  }
  if (res.upiId && String(res.upiId).trim()) {
    localStorage.setItem('userUpiId', String(res.upiId).trim());
  }
  if (res.logoPath) localStorage.setItem('userLogo', res.logoPath);
  if (res.signaturePath) localStorage.setItem('userSignature', res.signaturePath);
}

/**
 * Syncs authoritative server /api/settings payload to localStorage, clearing absent fields.
 */
function syncUserSettingsToStorage(settings) {
  if (!settings || typeof settings !== 'object') return;
  if (settings.id != null) {
    localStorage.setItem('invoza_session_uid', String(settings.id));
  }
  if (settings.email) localStorage.setItem('userEmail', settings.email);
  if (settings.fullName) localStorage.setItem('userName', settings.fullName);

  localStorage.setItem('bizSettings', JSON.stringify(settings));
  if (settings.businessName && String(settings.businessName).trim()) {
    localStorage.setItem('businessName', String(settings.businessName).trim());
  } else {
    localStorage.removeItem('businessName');
  }
  if (settings.upiId && String(settings.upiId).trim()) {
    localStorage.setItem('userUpiId', String(settings.upiId).trim());
  } else {
    localStorage.removeItem('userUpiId');
  }
  if (settings.logoPath) {
    localStorage.setItem('userLogo', settings.logoPath);
  } else {
    localStorage.removeItem('userLogo');
  }
  if (settings.signaturePath) {
    localStorage.setItem('userSignature', settings.signaturePath);
  } else {
    localStorage.removeItem('userSignature');
  }
}

window.clearAuthSessionStorage = clearAuthSessionStorage;
window.ensureSessionOwnerConsistency = ensureSessionOwnerConsistency;
window.applyAuthSession = applyAuthSession;
window.syncUserSettingsToStorage = syncUserSettingsToStorage;

if (typeof window !== 'undefined' && typeof localStorage !== 'undefined') {
  ensureSessionOwnerConsistency();
}

function logout() {
  clearAuthSessionStorage();
  sessionStorage.clear();
  window.location.href = 'login.html';
}

/**
 * On-Site Modal Confirmation Dialog (Replaces native browser confirm/alert popups)
 */
/**
 * On-Site Modal Confirmation Dialog (Replaces native browser confirm/alert popups)
 * Supports both:
 * 1) await showConfirmDialog({ title, message, confirmText, cancelText, isDanger })
 * 2) showConfirmDialog('Title', 'Message', onConfirmCallback, onCancelCallback)
 */
function showConfirmDialog(arg1 = {}, arg2 = null, arg3 = null, arg4 = null) {
  let opts = {};
  let callback = null;
  let cancelCallback = null;

  if (typeof arg1 === 'string') {
    opts.title = arg1;
    opts.message = typeof arg2 === 'string' ? arg2 : 'Are you sure you want to proceed?';
    if (typeof arg3 === 'function') {
      callback = arg3;
      if (typeof arg4 === 'function') cancelCallback = arg4;
    }
  } else if (typeof arg1 === 'object' && arg1 !== null) {
    opts = { ...arg1 };
    if (typeof opts.onConfirm === 'function') callback = opts.onConfirm;
    if (typeof opts.onCancel === 'function') cancelCallback = opts.onCancel;
  }

  const {
    title = 'Confirm Action',
    message = 'Are you sure you want to proceed?',
    confirmText = 'Confirm',
    cancelText = 'Cancel',
    isDanger = true
  } = opts;

  return new Promise((resolve) => {
    let modal = document.getElementById('invoza-confirm-dialog');
    if (!modal) {
      modal = document.createElement('div');
      modal.id = 'invoza-confirm-dialog';
      modal.className = 'invoza-confirm-overlay';
      document.body.appendChild(modal);
    }

    modal.innerHTML = `
      <div class="invoza-confirm-box">
        <div class="invoza-confirm-icon-wrap ${isDanger ? 'danger' : 'info'}">
          ${isDanger
        ? '<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"></path><line x1="12" y1="9" x2="12" y2="13"></line><line x1="12" y1="17" x2="12.01" y2="17"></line></svg>'
        : '<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"></circle><line x1="12" y1="16" x2="12" y2="12"></line><line x1="12" y1="8" x2="12.01" y2="8"></line></svg>'
      }
        </div>
        <h3 class="invoza-confirm-title">${_safeEscapeHtml(title)}</h3>
        <p class="invoza-confirm-msg">${_safeEscapeHtml(message)}</p>
        <div class="invoza-confirm-actions">
          <button type="button" class="invoza-btn-cancel">${_safeEscapeHtml(cancelText)}</button>
          <button type="button" class="invoza-btn-confirm">${_safeEscapeHtml(confirmText)}</button>
        </div>
      </div>
    `;

    modal.classList.add('active');

    const handleAction = async (val) => {
      modal.classList.remove('active');
      if (val) {
        if (typeof callback === 'function') {
          try { await callback(); } catch (e) { console.error('Confirm callback error', e); }
        }
      } else {
        if (typeof cancelCallback === 'function') {
          try { await cancelCallback(); } catch (e) { console.error('Cancel callback error', e); }
        }
      }
      resolve(val);
    };

    modal.querySelector('.invoza-btn-cancel').onclick = () => handleAction(false);
    modal.querySelector('.invoza-btn-confirm').onclick = () => handleAction(true);
    modal.onclick = (e) => {
      if (e.target === modal) handleAction(false);
    };
  });
}
window.showConfirmDialog = showConfirmDialog;

function getUserId() {
  const token = localStorage.getItem('token');
  const parsed = _parseJwtPayload(token);
  return parsed ? (parsed.userId || parsed.sub) : null;
}

const INVOICEMATE_CURRENCIES = {
  INR: { code: 'INR', symbol: '₹', name: 'Indian Rupee', locale: 'en-IN' },
  USD: { code: 'USD', symbol: '$', name: 'US Dollar', locale: 'en-US' },
  EUR: { code: 'EUR', symbol: '€', name: 'Euro', locale: 'en-US' },
  GBP: { code: 'GBP', symbol: '£', name: 'British Pound', locale: 'en-GB' },
  SGD: { code: 'SGD', symbol: 'S$', name: 'Singapore Dollar', locale: 'en-US' },
  AUD: { code: 'AUD', symbol: 'A$', name: 'Australian Dollar', locale: 'en-US' },
  CAD: { code: 'CAD', symbol: 'C$', name: 'Canadian Dollar', locale: 'en-US' },
  JPY: { code: 'JPY', symbol: '¥', name: 'Japanese Yen', locale: 'en-US' },
  CHF: { code: 'CHF', symbol: 'CHF ', name: 'Swiss Franc', locale: 'en-US' }
};

function normalizeCurrencyCode(code) {
  const c = String(code || 'INR').trim().toUpperCase();
  return INVOICEMATE_CURRENCIES[c] ? c : 'INR';
}

function getCurrencyMeta(code) {
  return INVOICEMATE_CURRENCIES[normalizeCurrencyCode(code)];
}

function formatFxRate(rate) {
  const n = Number(rate || 1);
  if (!Number.isFinite(n) || n <= 0) return '1.00';
  const raw = n.toFixed(4).replace(/0+$/, '').replace(/\.$/, '');
  const parts = raw.split('.');
  if (parts.length === 1) return raw + '.00';
  if (parts[1].length === 1) return raw + '0';
  return raw;
}

async function fetchLiveForexRate(currency, dateStr) {
  const code = normalizeCurrencyCode(currency);
  if (code === 'INR') {
    return {
      currency: 'INR',
      targetCurrency: 'INR',
      rate: 1.0,
      date: dateStr || new Date().toISOString().split('T')[0],
      source: 'BASE_INR',
      live: true
    };
  }
  const params = new URLSearchParams({ from: code });
  if (dateStr) params.set('date', dateStr);
  return apiRequest('GET', `/api/forex/rate?${params.toString()}`);
}

function populateCurrencySelect(selectEl, selectedCode = 'INR') {
  if (!selectEl) return;
  const active = normalizeCurrencyCode(selectedCode);
  selectEl.innerHTML = Object.values(INVOICEMATE_CURRENCIES)
    .map(c => `<option value="${c.code}"${c.code === active ? ' selected' : ''}>${c.code} (${c.symbol.trim()}) \u2014 ${c.name}</option>`)
    .join('');
}

function formatCurrency(amount, currency = 'INR') {
  if (amount === null || amount === undefined) return '';
  const meta = getCurrencyMeta(currency);
  const num = Number(amount);
  const safeNum = Number.isFinite(num) ? num : 0;
  const absFormatted = Math.abs(safeNum).toLocaleString(meta.locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return (safeNum < 0 ? '-' : '') + meta.symbol + absFormatted;
}

function initCurrencyFxController(cfg) {
  const state = {
    currency: 'INR',
    exchangeRate: 1.0,
    exchangeRateDate: new Date().toISOString().split('T')[0],
    exchangeRateSource: 'BASE_INR',
    manualOverride: false
  };
  let requestSeq = 0;

  const currSelect = document.getElementById(cfg.currencySelectId);
  const rateGroup = document.getElementById(cfg.rateGroupId);
  const rateInput = document.getElementById(cfg.rateInputId);
  const fromCodeSpan = document.getElementById(cfg.fromCodeSpanId);
  const refreshBtn = document.getElementById(cfg.refreshBtnId);
  const statusEl = document.getElementById(cfg.statusElId);
  const dateInput = document.getElementById(cfg.dateInputId);
  const inrRow = document.getElementById(cfg.inrRowId);
  const inrLabel = document.getElementById(cfg.inrLabelId);
  const inrDisplay = document.getElementById(cfg.inrDisplayId);

  if (currSelect) populateCurrencySelect(currSelect, state.currency);

  function syncLabels() {
    const meta = getCurrencyMeta(state.currency);
    const sym = meta.symbol.trim();
    if (fromCodeSpan) fromCodeSpan.textContent = meta.code;
    (cfg.headerLabels || []).forEach(h => {
      const el = document.getElementById(h.id);
      if (el) el.innerHTML = h.template.replace('{sym}', sym).replace('{code}', meta.code);
    });
    const isForeign = state.currency !== 'INR';
    if (rateGroup) rateGroup.style.display = isForeign ? '' : 'none';
    if (inrRow && !isForeign) inrRow.style.display = 'none';
  }

  function updateStatusText(msg, isError = false) {
    if (!statusEl) return;
    statusEl.textContent = msg || '';
    statusEl.style.color = isError ? '#dc2626' : '#64748b';
  }

  async function refreshLive(force = false) {
    if (state.currency === 'INR') {
      state.exchangeRate = 1.0;
      state.exchangeRateSource = 'BASE_INR';
      state.exchangeRateDate = dateInput?.value || new Date().toISOString().split('T')[0];
      if (rateInput) rateInput.value = '1.0000';
      updateStatusText('');
      if (typeof cfg.onChange === 'function') cfg.onChange(state);
      return;
    }
    const seq = ++requestSeq;
    const reqCurr = state.currency;
    const dateVal = dateInput?.value || '';
    if (refreshBtn) refreshBtn.disabled = true;
    updateStatusText('Fetching ECB reference rate...');
    try {
      const quote = await fetchLiveForexRate(reqCurr, dateVal);
      if (seq !== requestSeq || state.currency !== reqCurr) return;
      if (quote && Number(quote.rate) > 0) {
        state.exchangeRate = Number(quote.rate);
        state.exchangeRateDate = quote.date || dateVal || state.exchangeRateDate;
        state.exchangeRateSource = quote.source || 'FRANKFURTER_ECB';
        if (force) state.manualOverride = false;
        if (rateInput) rateInput.value = Number(quote.rate).toFixed(4);
        const dtText = quote.date ? formatDate(quote.date) : 'latest';
        const modeTag = quote.live === false ? 'Cached ECB rate' : 'Live ECB rate';
        updateStatusText(`${modeTag} (${dtText}) • 1 ${reqCurr} = ₹${formatFxRate(quote.rate)}`);
      }
    } catch (err) {
      if (seq !== requestSeq) return;
      updateStatusText('Could not reach ECB API — enter FX rate manually.', true);
    } finally {
      if (refreshBtn) refreshBtn.disabled = false;
      if (typeof cfg.onChange === 'function') cfg.onChange(state);
    }
  }

  currSelect?.addEventListener('change', () => {
    state.currency = normalizeCurrencyCode(currSelect.value);
    state.manualOverride = false;
    if (state.currency !== 'INR') {
      state.exchangeRate = 0;
      state.exchangeRateSource = '';
    }
    syncLabels();
    refreshLive(true);
  });

  rateInput?.addEventListener('input', () => {
    const val = parseFloat(rateInput.value);
    if (Number.isFinite(val) && val > 0) {
      state.exchangeRate = val;
      state.exchangeRateSource = 'MANUAL';
      state.manualOverride = true;
      updateStatusText(`Custom locked rate: 1 ${state.currency} = ₹${formatFxRate(val)}`);
      if (typeof cfg.onChange === 'function') cfg.onChange(state);
    }
  });

  refreshBtn?.addEventListener('click', () => {
    state.manualOverride = false;
    refreshLive(true);
  });

  dateInput?.addEventListener('change', () => {
    if (state.currency !== 'INR' && !state.manualOverride) {
      refreshLive(false);
    }
  });

  syncLabels();

  return {
    getState: () => ({ ...state }),
    getCurrency: () => state.currency,
    getRate: () => state.exchangeRate,
    setState(doc = {}) {
      state.currency = normalizeCurrencyCode(doc.currency || 'INR');
      state.exchangeRate = Number(doc.exchangeRate) > 0 ? Number(doc.exchangeRate) : 1.0;
      state.exchangeRateDate = doc.exchangeRateDate ? String(doc.exchangeRateDate).substring(0, 10) : (dateInput?.value || '');
      state.exchangeRateSource = doc.exchangeRateSource || (state.currency === 'INR' ? 'BASE_INR' : 'LOCKED');
      state.manualOverride = state.exchangeRateSource === 'MANUAL';
      if (currSelect) populateCurrencySelect(currSelect, state.currency);
      if (rateInput) rateInput.value = Number(state.exchangeRate).toFixed(4);
      syncLabels();
      if (state.currency !== 'INR') {
        const dt = state.exchangeRateDate ? ` (${formatDate(state.exchangeRateDate)})` : '';
        updateStatusText(`Locked rate${dt} • 1 ${state.currency} = ₹${formatFxRate(state.exchangeRate)}`);
      } else {
        updateStatusText('');
      }
      if (typeof cfg.onChange === 'function') cfg.onChange(state);
    },
    updateInrDisplay(nativePayableAmount) {
      if (!inrRow || !inrDisplay) return;
      if (state.currency === 'INR') {
        inrRow.style.display = 'none';
        return;
      }
      inrRow.style.display = 'flex';
      if (inrLabel) inrLabel.textContent = `INR Equivalent (1 ${state.currency} = ₹${formatFxRate(state.exchangeRate)})`;
      const inrVal = Math.round(Math.max(0, Number(nativePayableAmount || 0)) * state.exchangeRate * 100) / 100;
      inrDisplay.textContent = formatCurrency(inrVal, 'INR');
    }
  };
}

window.INVOICEMATE_CURRENCIES = INVOICEMATE_CURRENCIES;
window.normalizeCurrencyCode = normalizeCurrencyCode;
window.getCurrencyMeta = getCurrencyMeta;
window.formatFxRate = formatFxRate;
window.fetchLiveForexRate = fetchLiveForexRate;
window.populateCurrencySelect = populateCurrencySelect;
window.formatCurrency = formatCurrency;
window.initCurrencyFxController = initCurrencyFxController;

// ==========================================================================
// DISPLAY CURRENCY SWITCHER (Dashboard, Reports, Expenses, Statements)
// Converts INR base accounting metrics to the selected display currency via live ECB FX
// ==========================================================================
const DISPLAY_CURRENCY_STORAGE_KEY = 'invoza_display_currency';
const _displayFxCache = new Map([
  ['INR', { code: 'INR', rate: 1.0, date: '', source: 'BASE_INR', live: true }]
]);
const _displayCurrencyState = {
  code: 'INR',
  rate: 1.0,
  date: '',
  source: 'BASE_INR',
  loading: false
};
const _displayCurrencyListeners = new Set();
let _displayCurrencySeq = 0;

function getDisplayCurrencyState() {
  const code = normalizeCurrencyCode(_displayCurrencyState.code);
  const meta = getCurrencyMeta(code);
  const rate = code === 'INR' ? 1.0 : (Number(_displayCurrencyState.rate) > 0 ? Number(_displayCurrencyState.rate) : 1.0);
  return {
    code,
    symbol: meta.symbol.trim(),
    rate,
    date: _displayCurrencyState.date || '',
    source: _displayCurrencyState.source || 'BASE_INR',
    isForeign: code !== 'INR',
    loading: Boolean(_displayCurrencyState.loading)
  };
}

function convertFromInr(amountInr, targetCode) {
  const val = Number(amountInr || 0);
  if (!Number.isFinite(val)) return 0;
  const code = normalizeCurrencyCode(targetCode || _displayCurrencyState.code);
  if (code === 'INR') return val;
  const cached = _displayFxCache.get(code);
  const rate = (code === _displayCurrencyState.code && Number(_displayCurrencyState.rate) > 0)
    ? Number(_displayCurrencyState.rate)
    : (cached && Number(cached.rate) > 0 ? Number(cached.rate) : 1.0);
  return rate > 0 ? (val / rate) : val;
}

function formatDisplayCurrency(amountInr) {
  if (amountInr === null || amountInr === undefined) return '';
  const st = getDisplayCurrencyState();
  return formatCurrency(convertFromInr(amountInr, st.code), st.code);
}

function formatAmountDisplayMeta(nativeAmount, nativeCurrency = 'INR', lockedFxToInr = 1.0, precomputedInr = null) {
  const st = getDisplayCurrencyState();
  const docCurr = normalizeCurrencyCode(nativeCurrency || 'INR');
  const nativeAmt = Number(nativeAmount || 0);
  const fxToInr = (docCurr !== 'INR' && Number(lockedFxToInr) > 0) ? Number(lockedFxToInr) : 1.0;
  const inrVal = (precomputedInr !== null && precomputedInr !== undefined && Number.isFinite(Number(precomputedInr)))
    ? Number(precomputedInr)
    : (nativeAmt * fxToInr);
  if (st.code === docCurr) {
    return { primary: formatCurrency(nativeAmt, docCurr), secondary: '' };
  }
  const converted = st.code === 'INR' ? inrVal : convertFromInr(inrVal, st.code);
  return {
    primary: formatCurrency(nativeAmt, docCurr),
    secondary: formatCurrency(converted, st.code)
  };
}

function formatInvoiceDisplayMeta(inv) {
  return formatAmountDisplayMeta(inv?.grandTotal || 0, inv?.currency || 'INR', inv?.exchangeRate || 1.0, inv?.inrGrandTotal);
}

function formatCompactDisplayAxis(amountInr) {
  const st = getDisplayCurrencyState();
  const val = convertFromInr(amountInr, st.code);
  const sym = st.symbol;
  if (!Number.isFinite(val) || Math.abs(val) < 0.005) return `${sym}0`;
  const sign = val < 0 ? '-' : '';
  const abs = Math.abs(val);
  if (st.code === 'INR') {
    if (abs >= 100000) return `${sign}${sym}${(abs / 100000).toFixed(1)}L`;
    if (abs >= 1000) return `${sign}${sym}${Math.round(abs / 1000)}k`;
    return `${sign}${sym}${Math.round(abs)}`;
  }
  if (abs >= 1000000) return `${sign}${sym}${(abs / 1000000).toFixed(1)}M`;
  if (abs >= 1000) return `${sign}${sym}${(abs / 1000).toFixed(abs >= 10000 ? 0 : 1)}k`;
  return `${sign}${sym}${abs >= 10 ? Math.round(abs) : abs.toFixed(1)}`;
}

function _syncDisplayCurrencyPills() {
  const st = getDisplayCurrencyState();
  const badge = document.getElementById('display-currency-symbol');
  const sel = document.getElementById('display-currency-select');
  const rateTag = document.getElementById('display-currency-rate-tag');

  if (badge) badge.textContent = st.symbol;
  if (sel && sel.value !== st.code) sel.value = st.code;
  if (rateTag) {
    if (st.loading) {
      rateTag.textContent = 'FX...';
      rateTag.style.display = 'inline-block';
    } else if (st.isForeign) {
      rateTag.textContent = `1 ${st.code} = ₹${formatFxRate(st.rate)}`;
      rateTag.style.display = 'inline-block';
    } else {
      rateTag.textContent = '';
      rateTag.style.display = 'none';
    }
  }
}

function _notifyDisplayCurrencyListeners() {
  const st = getDisplayCurrencyState();
  _displayCurrencyListeners.forEach(fn => {
    try { fn(st); } catch (e) { console.error('Display currency listener error', e); }
  });
}

async function setDisplayCurrency(rawCode) {
  const code = normalizeCurrencyCode(rawCode);
  const seq = ++_displayCurrencySeq;

  if (typeof localStorage !== 'undefined') {
    try { localStorage.setItem(DISPLAY_CURRENCY_STORAGE_KEY, code); } catch (e) {}
  }

  if (code === 'INR') {
    _displayCurrencyState.code = 'INR';
    _displayCurrencyState.rate = 1.0;
    _displayCurrencyState.date = '';
    _displayCurrencyState.source = 'BASE_INR';
    _displayCurrencyState.loading = false;
    _syncDisplayCurrencyPills();
    _notifyDisplayCurrencyListeners();
    return getDisplayCurrencyState();
  }

  const cached = _displayFxCache.get(code);
  if (cached && Number(cached.rate) > 0) {
    _displayCurrencyState.code = code;
    _displayCurrencyState.rate = Number(cached.rate);
    _displayCurrencyState.date = cached.date || '';
    _displayCurrencyState.source = cached.source || 'FRANKFURTER_ECB';
    _displayCurrencyState.loading = false;
    _syncDisplayCurrencyPills();
    _notifyDisplayCurrencyListeners();
    return getDisplayCurrencyState();
  }

  _displayCurrencyState.loading = true;
  _syncDisplayCurrencyPills();
  try {
    const quote = await fetchLiveForexRate(code);
    if (seq !== _displayCurrencySeq) return getDisplayCurrencyState();
    if (quote && Number(quote.rate) > 0) {
      _displayFxCache.set(code, quote);
      _displayCurrencyState.code = code;
      _displayCurrencyState.rate = Number(quote.rate);
      _displayCurrencyState.date = quote.date || '';
      _displayCurrencyState.source = quote.source || 'FRANKFURTER_ECB';
      _displayCurrencyState.loading = false;
      _syncDisplayCurrencyPills();
      _notifyDisplayCurrencyListeners();
      return getDisplayCurrencyState();
    }
    throw new Error('Invalid FX rate received');
  } catch (err) {
    if (seq !== _displayCurrencySeq) return getDisplayCurrencyState();
    _displayCurrencyState.code = 'INR';
    _displayCurrencyState.rate = 1.0;
    _displayCurrencyState.loading = false;
    try { localStorage.setItem(DISPLAY_CURRENCY_STORAGE_KEY, 'INR'); } catch (e) {}
    _syncDisplayCurrencyPills();
    _notifyDisplayCurrencyListeners();
    if (typeof showToast === 'function') {
      showToast(`Live ${code} rate unavailable right now — showing INR`, 'warning');
    }
    return getDisplayCurrencyState();
  }
}

function _buildDisplayCurrencyOptionsHtml(activeCode) {
  return Object.values(INVOICEMATE_CURRENCIES)
    .map(c => `<option value="${c.code}"${c.code === activeCode ? ' selected' : ''}>${c.code} (${c.symbol.trim()})</option>`)
    .join('');
}

function initDisplayCurrencySwitcher(onChangeCallback, mountSelector) {
  if (typeof onChangeCallback === 'function') {
    _displayCurrencyListeners.add(onChangeCallback);
  }

  let selectEl = document.getElementById('display-currency-select');
  if (!selectEl && mountSelector && typeof document !== 'undefined') {
    const container = typeof mountSelector === 'string' ? document.querySelector(mountSelector) : mountSelector;
    if (container) {
      const pill = document.createElement('div');
      pill.className = 'invoza-currency-pill';
      pill.title = 'Switch display currency across summaries';
      pill.innerHTML = `
        <span class="invoza-curr-badge" id="display-currency-symbol">&#8377;</span>
        <select id="display-currency-select" class="invoza-curr-select" aria-label="Display Currency"></select>
        <span class="invoza-curr-rate-tag" id="display-currency-rate-tag" style="display:none;"></span>
      `;
      container.insertBefore(pill, container.firstChild);
      selectEl = pill.querySelector('#display-currency-select');
    }
  }

  const savedCode = typeof localStorage !== 'undefined'
    ? normalizeCurrencyCode(localStorage.getItem(DISPLAY_CURRENCY_STORAGE_KEY) || 'INR')
    : 'INR';

  if (selectEl) {
    if (!selectEl.dataset.invozaBound) {
      selectEl.innerHTML = _buildDisplayCurrencyOptionsHtml(savedCode);
      selectEl.addEventListener('change', (e) => {
        setDisplayCurrency(e.target.value);
        if (typeof window !== 'undefined' && window.InvoiceMateAnalytics && typeof window.InvoiceMateAnalytics.track === 'function') {
          const pg = (window.location.pathname || '').split('/').pop().replace('.html', '') || 'workspace';
          window.InvoiceMateAnalytics.track('currency_switched', {
            target_currency: normalizeCurrencyCode(e.target.value),
            module: pg
          });
        }
      });
      selectEl.dataset.invozaBound = '1';
    }
  }

  if (savedCode !== 'INR' && _displayCurrencyState.code !== savedCode) {
    setDisplayCurrency(savedCode);
  } else {
    _syncDisplayCurrencyPills();
  }

  return {
    getState: getDisplayCurrencyState,
    setCurrency: setDisplayCurrency
  };
}

function getClientDisplayName(record, fallback = 'Customer Deleted') {
  const name = record && typeof record === 'object' ? record.customerName : record;
  const trimmed = name != null ? String(name).trim() : '';
  return trimmed || fallback;
}

function renderClientNameHtml(record, fallback = 'Customer Deleted') {
  const name = record && typeof record === 'object' ? record.customerName : record;
  const trimmed = name != null ? String(name).trim() : '';
  if (trimmed) return _safeEscapeHtml(trimmed);
  return `<span style="color:#64748b;font-style:italic;" title="This customer record was deleted">${_safeEscapeHtml(fallback)}</span>`;
}

window.getClientDisplayName = getClientDisplayName;
window.renderClientNameHtml = renderClientNameHtml;
window.getDisplayCurrencyState = getDisplayCurrencyState;
window.convertFromInr = convertFromInr;
window.formatDisplayCurrency = formatDisplayCurrency;
window.formatAmountDisplayMeta = formatAmountDisplayMeta;
window.formatInvoiceDisplayMeta = formatInvoiceDisplayMeta;
window.formatCompactDisplayAxis = formatCompactDisplayAxis;
window.setDisplayCurrency = setDisplayCurrency;
window.initDisplayCurrencySwitcher = initDisplayCurrencySwitcher;

function formatDate(dateStr) {
  if (!dateStr) return '';
  const date = new Date(dateStr);
  if (isNaN(date)) return dateStr;
  const options = { day: 'numeric', month: 'short', year: 'numeric' };
  return date.toLocaleDateString('en-GB', options);
}

function getStatusBadgeClass(status) {
  if (!status) return 'badge-secondary';
  const s = status.toUpperCase();
  if (s === 'PAID' || s === 'CONVERTED' || s === 'ACCEPTED') return 'badge-success';
  if (s === 'PARTIALLY_PAID') return 'badge-warning';
  if (s === 'PENDING' || s === 'SENT') return 'badge-info';
  if (s === 'CREDITED') return 'badge-purple';
  if (s === 'OVERDUE' || s === 'DECLINED') return 'badge-danger';
  return 'badge-secondary'; // DRAFT or other
}

function renderPaginationBar(containerId, pageData, onPageChange, onSizeChange) {
  const container = document.getElementById(containerId);
  if (!container) return;

  if (!pageData || pageData.totalElements === 0) {
    container.innerHTML = '';
    return;
  }

  const page = Number(pageData.page || 0);
  const size = Number(pageData.size || 10);
  const total = Number(pageData.totalElements || 0);
  const totalPages = Math.max(1, Number(pageData.totalPages || 1));

  const startItem = page * size + 1;
  const endItem = Math.min(total, (page + 1) * size);

  const pages = [];
  if (totalPages <= 7) {
    for (let i = 0; i < totalPages; i++) pages.push(i);
  } else {
    pages.push(0);
    if (page > 2) pages.push('...');
    for (let i = Math.max(1, page - 1); i <= Math.min(totalPages - 2, page + 1); i++) {
      pages.push(i);
    }
    if (page < totalPages - 3) pages.push('...');
    pages.push(totalPages - 1);
  }

  const pageButtonsHtml = pages.map(p => {
    if (p === '...') return '<span style="padding:0 4px;color:#94a3b8;">&hellip;</span>';
    return `<button type="button" class="invoza-page-btn ${p === page ? 'active' : ''}" data-page="${p}">${p + 1}</button>`;
  }).join('');

  container.innerHTML = `
    <div class="invoza-pagination-bar">
      <div class="invoza-pagination-left">
        <span>Showing <strong>${startItem}&ndash;${endItem}</strong> of <strong>${total}</strong></span>
        ${onSizeChange ? `
          <label style="display:inline-flex;align-items:center;gap:6px;margin:0;font-weight:500;">
            <span>Rows:</span>
            <select class="invoza-page-size-select">
              ${[10, 20, 50].map(opt => `<option value="${opt}" ${opt === size ? 'selected' : ''}>${opt}</option>`).join('')}
            </select>
          </label>
        ` : ''}
      </div>
      <div class="invoza-pagination-controls">
        <button type="button" class="invoza-page-btn" data-page="${page - 1}" ${page <= 0 ? 'disabled' : ''}>&lsaquo; Prev</button>
        ${pageButtonsHtml}
        <button type="button" class="invoza-page-btn" data-page="${page + 1}" ${page >= totalPages - 1 ? 'disabled' : ''}>Next &rsaquo;</button>
      </div>
    </div>
  `;

  container.querySelectorAll('.invoza-page-btn[data-page]').forEach(btn => {
    btn.addEventListener('click', () => {
      const target = Number(btn.getAttribute('data-page'));
      if (!isNaN(target) && target >= 0 && target < totalPages && target !== page) {
        onPageChange(target);
      }
    });
  });

  const sizeSelect = container.querySelector('.invoza-page-size-select');
  if (sizeSelect && onSizeChange) {
    sizeSelect.addEventListener('change', () => onSizeChange(Number(sizeSelect.value)));
  }
}
window.renderPaginationBar = renderPaginationBar;

// Check auth on load unless on public page
document.addEventListener('DOMContentLoaded', () => {
  if (!_isPublicUnauthenticatedPage()) {
    checkAuth();
  }
});

/**
 * Shared renderer for the 4 distinct invoice/estimate templates:
 * 'business' (Navy + Lime Green Ribbon — Ref 1)
 * 'modern'   (Royal Blue Curved Waves + Full-Bleed Bar — Ref 2)
 * 'minimal'  (Swiss Architectural Grid)
 * 'classic'  (Warm Parchment & Gold Executive Ledger)
 */
function renderInvoiceTemplate(previewEl, templateName, doc) {
  if (!previewEl) return;
  const tpl = (templateName || 'modern').toLowerCase();
  previewEl.className = `invoice-preview template-${tpl}`;

  const esc = _safeEscapeHtml;
  const isEstimateDoc = Boolean(
    doc.isEstimate ||
    doc.estimate ||
    String(doc.docTitle || '').toUpperCase().includes('ESTIMATE')
  );
  const docTitle = esc(doc.docTitle || (isEstimateDoc ? 'ESTIMATE' : 'INVOICE'));
  const docNum = esc(doc.docNumber || 'INV-0001');
  const docDate = esc(doc.docDate || '-');
  const dueDate = esc(doc.dueDate || '-');
  const dueLabel = esc(doc.dueLabel || (isEstimateDoc ? 'Valid Until' : 'Due Date'));

  // Prioritize Company / Business Name over user personal name without stamping fake address/phone across accounts
  const rawBizName = doc.businessName || doc.bizName || localStorage.getItem('businessName') || localStorage.getItem('userName') || 'Your Business';
  const bizName = esc(rawBizName);
  const bizInitial = esc((rawBizName || 'Y').trim().charAt(0).toUpperCase());
  const bizAddress = esc(doc.businessAddress || doc.bizAddress || '');
  const bizPhone = esc(doc.businessPhone || doc.bizPhone || '');
  const bizEmail = esc(doc.businessEmail || doc.bizEmail || localStorage.getItem('userEmail') || '');
  const bizContactLine = [bizAddress, bizPhone, bizEmail].filter(Boolean).join(' &bull; ');
  const clsContactLine = [bizAddress, bizPhone].filter(Boolean).join(' &bull; ');

  const custName = esc(doc.customerName || 'Client Name');
  const custEmail = esc(doc.customerEmail || '');
  const custPhone = esc(doc.customerPhone || '');
  const custAddress = esc(doc.customerAddress || '');
  const rawNotes = String(doc.notes || '').trim();
  const defaultNotesText = isEstimateDoc
    ? 'Thank you for your business.'
    : 'Thank you for your business. Please remit payment by the due date.';
  const notes = esc(rawNotes || defaultNotesText).replace(/\r?\n/g, '<br>');
  const notesHeading = isEstimateDoc ? 'Notes &amp; Terms' : 'Payment Instructions &amp; Notes';
  const summaryTotalLabel = isEstimateDoc ? 'Estimated Total:' : 'Total Due:';

  const items = Array.isArray(doc.items) && doc.items.length > 0
    ? doc.items
    : [{ name: 'Sample Service / Product', hsnSacCode: '9983', quantity: 1, price: 0, total: 0 }];

  const docCurrency = normalizeCurrencyCode(doc.currency);
  const fxRate = Number(doc.exchangeRate) > 0 ? Number(doc.exchangeRate) : 1.0;
  const isForeignCurrency = docCurrency !== 'INR';
  const currMeta = getCurrencyMeta(docCurrency);
  const fxDateText = doc.exchangeRateDate ? formatDate(doc.exchangeRateDate) : '';

  const subtotal = Number(doc.subtotal || 0);
  const discountAmount = Number(doc.discountAmount || 0);
  const gstAmount = Number(doc.gstAmount || 0);
  const grandTotal = Number(doc.grandTotal || 0);
  const amountPaid = isEstimateDoc ? 0 : Number(doc.amountPaid !== undefined ? doc.amountPaid : (doc.advancePaid || 0));
  const balanceDue = Math.max(0, grandTotal - amountPaid);
  const finalNativeAmount = amountPaid > 0 ? balanceDue : grandTotal;
  const inrFinalEquiv = Math.round(finalNativeAmount * fxRate * 100) / 100;

  const fxSummaryHtml = isForeignCurrency ? `
    <div class="inv-fx-summary" style="margin-top:8px;padding:7px 10px;border-radius:6px;background:rgba(37,99,235,0.06);border:1px solid rgba(37,99,235,0.18);font-size:11.5px;color:#334155;">
      <div style="display:flex;justify-content:space-between;gap:8px;">
        <span>Locked FX (ECB):</span>
        <strong>1 ${esc(docCurrency)} = &#8377;${esc(formatFxRate(fxRate))}</strong>
      </div>
      <div style="display:flex;justify-content:space-between;gap:8px;margin-top:3px;color:#1e3a8a;font-weight:700;">
        <span>INR Equivalent${fxDateText ? ` (${esc(fxDateText)})` : ''}:</span>
        <span>${esc(formatCurrency(inrFinalEquiv, 'INR'))}</span>
      </div>
    </div>
  ` : '';

  const subtotalText = esc(doc.subtotalText || formatCurrency(subtotal, docCurrency));
  const discountText = esc(doc.discountText || formatCurrency(discountAmount, docCurrency));
  const gstText = esc(doc.gstText || formatCurrency(gstAmount, docCurrency));
  const grandText = esc(doc.grandText || formatCurrency(grandTotal, docCurrency));
  const advanceText = esc(formatCurrency(amountPaid, docCurrency));
  const balanceText = esc(formatCurrency(balanceDue, docCurrency));
  const logoUrl = _sanitizeLogoUrl(doc.logoUrl !== undefined ? doc.logoUrl : (localStorage.getItem('userLogo') || ''));
  const signatureUrl = _sanitizeLogoUrl(doc.signatureUrl !== undefined ? doc.signatureUrl : (localStorage.getItem('userSignature') || ''));
  const watermarkHtml = `
    <div class="inv-watermark-badge">
      <span>Powered by <strong class="inv-watermark-brand">InvoiceMate</strong></span>
    </div>
  `;
  const signatureBoxHtml = `
    <div class="inv-signature-block">
      <div class="inv-signature-box${signatureUrl ? ' has-signature' : ''}">
        ${signatureUrl ? `<img src="${esc(signatureUrl)}" alt="Authorized Signature" class="inv-signature-img">` : ''}
      </div>
      <div class="inv-signature-for">For ${bizName}</div>
    </div>
  `;

  // Dynamic UPI QR Code Scan-to-Pay (only for Invoices — never shown on Estimates; INR-converted when foreign)
  let upiWidgetHtml = '';
  const upiId = isEstimateDoc ? '' : (doc.upiId !== undefined ? (doc.upiId || '') : (localStorage.getItem('userUpiId') || ''));
  if (!isEstimateDoc && upiId && typeof InvoiceMateUPI !== 'undefined') {
    const payableNative = amountPaid > 0 ? balanceDue : grandTotal;
    const payableInr = isForeignCurrency ? Math.round(payableNative * fxRate * 100) / 100 : payableNative;
    const foreignNote = isForeignCurrency
      ? `${formatCurrency(payableNative, docCurrency)} (${docCurrency} @ ₹${formatFxRate(fxRate)})`
      : '';
    upiWidgetHtml = InvoiceMateUPI.renderWidgetHTML({
      upiId: upiId,
      payeeName: rawBizName,
      amount: payableInr,
      foreignNote: foreignNote,
      invoiceNumber: doc.docNumber || 'INV-0001'
    });
  }

  // 1. BUSINESS TEMPLATE
  if (tpl === 'business') {
    const rowsHtml = items.map((it, idx) => {
      const lineTotal = it.total !== undefined ? it.total : (it.quantity * it.price);
      const hsn = esc(it.hsnSacCode || it.hsnCode || '-');
      return `
        <tr>
          <td class="col-num">${String(idx + 1).padStart(2, '0')}</td>
          <td class="col-desc">
            <strong>${esc(it.name || 'Item')}</strong>
            ${it.description ? `<div style="font-size:12px;color:#64748b;margin-top:2px;">${esc(it.description)}</div>` : ''}
          </td>
          <td class="col-hsn">${hsn}</td>
          <td class="col-rate">${formatCurrency(it.price || 0, docCurrency)}</td>
          <td class="col-qty">${Number(it.quantity || 1)}</td>
          <td class="col-total">${formatCurrency(lineTotal || 0, docCurrency)}</td>
        </tr>
      `;
    }).join('');

    const logoHtml = logoUrl
      ? `<img src="${esc(logoUrl)}" alt="${bizName}" class="inv-brand-logo" style="max-height:50px;max-width:160px;background:#fff;border-radius:6px;padding:3px;">`
      : `<div class="biz-logo-box">${bizInitial}</div>`;

    previewEl.innerHTML = `
      <div class="biz-top-accent"></div>
      <div class="biz-header-card">
        <div class="biz-brand-col">
          ${logoHtml}
          <div class="biz-company-title">
            <h2>${bizName}</h2>
            <p>Corporate Business &bull; GST Ready</p>
          </div>
        </div>
        <div class="biz-doc-col">
          <h1>${docTitle}</h1>
          <div class="biz-meta-pill"><span>${docTitle} No:</span> <strong>#${docNum}</strong></div>
          <div class="biz-meta-pill"><span>Date:</span> <strong>${docDate}</strong></div>
          <div class="biz-meta-pill"><span>${dueLabel}:</span> <strong>${dueDate}</strong></div>
        </div>
      </div>

      <div class="biz-body">
        <div class="biz-parties-grid">
          <div class="biz-party-box">
            <h4>${docTitle} To:</h4>
            <h3>${custName}</h3>
            ${custAddress ? `<p>${custAddress}</p>` : ''}
            ${custPhone ? `<p>Phone: ${custPhone}</p>` : ''}
            ${custEmail ? `<p>Email: ${custEmail}</p>` : ''}
          </div>
          <div class="biz-party-box" style="text-align:right;">
            <h4>${docTitle} From:</h4>
            <h3>${bizName}</h3>
            ${bizAddress ? `<p>${bizAddress}</p>` : ''}
            ${bizPhone ? `<p>Phone: ${bizPhone}</p>` : ''}
            ${bizEmail ? `<p>Email: ${bizEmail}</p>` : ''}
          </div>
        </div>

        <div class="biz-table-wrap">
          <table class="biz-table">
            <thead>
              <tr>
                <th class="col-num">No.</th>
                <th class="col-desc">Product / Service Description</th>
                <th class="col-hsn">HSN / SAC</th>
                <th class="col-rate">Price</th>
                <th class="col-qty">Qty</th>
                <th class="col-total">Total</th>
              </tr>
            </thead>
            <tbody>
              ${rowsHtml}
            </tbody>
          </table>
        </div>

        <div class="biz-summary-split">
          <div class="biz-terms-card">
            <h4>${notesHeading}:</h4>
            <p>${notes}</p>
            ${upiWidgetHtml}
          </div>
          <div class="inv-summary-right">
            <div class="biz-totals-card">
              <div class="biz-tot-row"><span>Subtotal:</span><strong>${subtotalText}</strong></div>
              ${discountAmount > 0 ? `<div class="biz-tot-row"><span>Discount:</span><strong>${discountText}</strong></div>` : ''}
              ${gstAmount > 0 ? `<div class="biz-tot-row"><span>GST / Tax:</span><strong>${gstText}</strong></div>` : ''}
              <div class="biz-tot-row" style="font-weight:700;"><span>Grand Total:</span><strong>${grandText}</strong></div>
              ${amountPaid > 0 ? `
                <div class="biz-tot-row" style="color:#059669;background:rgba(16,185,129,0.08);font-weight:700;">
                  <span>Less: Advance Paid:</span>
                  <span>-${advanceText}</span>
                </div>
                <div class="biz-tot-row grand">
                  <span>Balance Due:</span>
                  <span>${balanceText}</span>
                </div>
              ` : `
                <div class="biz-tot-row grand">
                  <span>${summaryTotalLabel}</span>
                  <span>${grandText}</span>
                </div>
              `}
            </div>
            ${fxSummaryHtml}
            ${signatureBoxHtml}
          </div>
        </div>
      </div>

      <div class="biz-footer">
        <div>${[bizPhone, bizEmail, bizAddress].filter(Boolean).map(p => `<span>${p}</span>`).join(' &bull; ')}</div>
        <strong>Thank You For Your Business</strong>
      </div>
      ${watermarkHtml}
    `;
    return;
  }

  // 2. MODERN TEMPLATE
  if (tpl === 'modern') {
    const rowsHtml = items.map((it, idx) => {
      const lineTotal = it.total !== undefined ? it.total : (it.quantity * it.price);
      const hsn = esc(it.hsnSacCode || it.hsnCode || '-');
      return `
        <tr>
          <td class="col-num">${String(idx + 1).padStart(2, '0')}</td>
          <td class="col-desc">
            <strong>${esc(it.name || 'Item')}</strong>
            ${it.description ? `<div style="font-size:12px;color:#64748b;margin-top:2px;">${esc(it.description)}</div>` : ''}
          </td>
          <td class="col-hsn">${hsn}</td>
          <td class="col-rate">${formatCurrency(it.price || 0, docCurrency)}</td>
          <td class="col-qty">${Number(it.quantity || 1)}</td>
          <td class="col-total">${formatCurrency(lineTotal || 0, docCurrency)}</td>
        </tr>
      `;
    }).join('');

    const logoHtml = logoUrl
      ? `<img src="${esc(logoUrl)}" alt="${bizName}" class="inv-brand-logo" style="max-height:48px;margin-bottom:8px;">`
      : '';

    previewEl.innerHTML = `
      <div class="mod-header">
        <div class="mod-brand">
          ${logoHtml}
          <h2>${bizName}</h2>
          ${bizContactLine ? `<p>${bizContactLine}</p>` : ''}
        </div>
        <div class="mod-title-col">
          <h1>${docTitle}</h1>
          <p><strong>#${docNum}</strong></p>
          <p>Issued: ${docDate}</p>
          <p>${dueLabel}: ${dueDate}</p>
        </div>
      </div>

      <div class="mod-meta-banner">
        <div class="mod-meta-cell">
          <h4>Billed To:</h4>
          <h3>${custName}</h3>
          ${custAddress ? `<p>${custAddress}</p>` : ''}
          ${custPhone ? `<p>Phone: ${custPhone}</p>` : ''}
          ${custEmail ? `<p>Email: ${custEmail}</p>` : ''}
        </div>
        <div class="mod-meta-cell" style="text-align:right;">
          <h4>Invoice Summary:</h4>
          <p>Payment Terms: Standard</p>
          <p>Currency: ${esc(docCurrency)} (${esc(currMeta.symbol.trim())})${isForeignCurrency ? ` &bull; 1 ${esc(docCurrency)} = &#8377;${esc(formatFxRate(fxRate))}` : ''}</p>
          <p>Total Balance: <strong style="color:#2563eb;font-size:15px;">${amountPaid > 0 ? balanceText : grandText}</strong></p>
        </div>
      </div>

      <table class="mod-table">
        <thead>
          <tr>
            <th class="col-num">No.</th>
            <th class="col-desc">Item &amp; Description</th>
            <th class="col-hsn">HSN / SAC</th>
            <th class="col-rate">Rate</th>
            <th class="col-qty">Qty</th>
            <th class="col-total">Total</th>
          </tr>
        </thead>
        <tbody>
          ${rowsHtml}
        </tbody>
      </table>

      <div class="mod-bottom-grid">
        <div class="mod-notes-card">
          <h4>${notesHeading}:</h4>
          <p>${notes}</p>
          ${upiWidgetHtml}
        </div>
        <div class="inv-summary-right">
          <div class="mod-totals-wrap">
            <div class="mod-tot-line"><span>Subtotal:</span><strong>${subtotalText}</strong></div>
            ${discountAmount > 0 ? `<div class="mod-tot-line"><span>Discount:</span><strong>${discountText}</strong></div>` : ''}
            ${gstAmount > 0 ? `<div class="mod-tot-line"><span>GST Amount:</span><strong>${gstText}</strong></div>` : ''}
            <div class="mod-tot-line" style="font-weight:700;"><span>Grand Total:</span><strong>${grandText}</strong></div>
            ${amountPaid > 0 ? `
              <div class="mod-tot-line" style="color:#059669;background:rgba(16,185,129,0.08);font-weight:700;">
                <span>Less: Advance Paid:</span>
                <span>-${advanceText}</span>
              </div>
              <div class="mod-tot-line grand">
                <span>Balance Due:</span>
                <span>${balanceText}</span>
              </div>
            ` : `
              <div class="mod-tot-line grand">
                <span>${summaryTotalLabel}</span>
                <span>${grandText}</span>
              </div>
            `}
          </div>
          ${fxSummaryHtml}
          ${signatureBoxHtml}
        </div>
      </div>

      <div class="mod-footer">
        ${isEstimateDoc ? 'Thank you for your business!' : 'Thank you for your business! Please remit payment by the due date.'}
      </div>
      ${watermarkHtml}
    `;
    return;
  }

  // 3. MINIMAL TEMPLATE
  if (tpl === 'minimal') {
    const rowsHtml = items.map((it, idx) => {
      const lineTotal = it.total !== undefined ? it.total : (it.quantity * it.price);
      const hsn = esc(it.hsnSacCode || it.hsnCode || '-');
      return `
        <tr>
          <td class="col-num">${String(idx + 1).padStart(2, '0')}</td>
          <td class="col-desc"><strong>${esc(it.name || 'Item')}</strong></td>
          <td class="col-hsn">${hsn}</td>
          <td class="col-rate">${formatCurrency(it.price || 0, docCurrency)}</td>
          <td class="col-qty">${Number(it.quantity || 1)}</td>
          <td class="col-total">${formatCurrency(lineTotal || 0, docCurrency)}</td>
        </tr>
      `;
    }).join('');

    const logoHtml = logoUrl
      ? `<img src="${esc(logoUrl)}" alt="${bizName}" class="inv-brand-logo" style="margin-left:auto;margin-bottom:8px;max-height:44px;">`
      : '';

    previewEl.innerHTML = `
      <div class="min-header">
        <h1 class="min-doc-title">${docTitle}</h1>
        <div class="min-biz" style="text-align:right;">
          ${logoHtml}
          <h2>${bizName}</h2>
          ${bizEmail ? `<p>${bizEmail}</p>` : ''}
          ${bizPhone ? `<p>${bizPhone}</p>` : ''}
        </div>
      </div>

      <div class="min-meta-grid">
        <div class="min-meta-item">
          <label>Invoice Number</label>
          <div>#${docNum}</div>
        </div>
        <div class="min-meta-item">
          <label>Date Issued</label>
          <div>${docDate}</div>
        </div>
        <div class="min-meta-item">
          <label>${dueLabel}</label>
          <div>${dueDate}</div>
        </div>
        <div class="min-meta-item">
          <label>Billed To</label>
          <div>${custName}</div>
        </div>
      </div>

      <table class="min-table">
        <thead>
          <tr>
            <th class="col-num">#</th>
            <th class="col-desc">Description</th>
            <th class="col-hsn">HSN / SAC</th>
            <th class="col-rate">Rate</th>
            <th class="col-qty">Qty</th>
            <th class="col-total">Amount</th>
          </tr>
        </thead>
        <tbody>
          ${rowsHtml}
        </tbody>
      </table>

      <div class="min-totals-split">
        <div class="min-notes">
          <strong style="display:block;color:#111;text-transform:uppercase;letter-spacing:1px;font-size:11px;margin-bottom:6px;">${notesHeading}</strong>
          ${notes}
          ${upiWidgetHtml}
        </div>
        <div class="inv-summary-right inv-summary-right-minimal">
          <div class="min-totals-table">
            <div class="min-tot-row"><span>Subtotal:</span><span>${subtotalText}</span></div>
            ${discountAmount > 0 ? `<div class="min-tot-row"><span>Discount:</span><span>${discountText}</span></div>` : ''}
            ${gstAmount > 0 ? `<div class="min-tot-row"><span>GST:</span><span>${gstText}</span></div>` : ''}
            <div class="min-tot-row" style="font-weight:600;"><span>Grand Total:</span><span>${grandText}</span></div>
            ${amountPaid > 0 ? `
              <div class="min-tot-row" style="color:#059669;font-weight:700;">
                <span>Less: Advance Paid:</span>
                <span>-${advanceText}</span>
              </div>
              <div class="min-tot-row grand">
                <span>Balance Due:</span>
                <span>${balanceText}</span>
              </div>
            ` : `
              <div class="min-tot-row grand">
                <span>Total:</span>
                <span>${grandText}</span>
              </div>
            `}
          </div>
          ${fxSummaryHtml}
          ${signatureBoxHtml}
        </div>
      </div>
      ${watermarkHtml}
    `;
    return;
  }

  // 4. CLASSIC TEMPLATE
  const rowsHtml = items.map((it, idx) => {
    const lineTotal = it.total !== undefined ? it.total : (it.quantity * it.price);
    const hsn = esc(it.hsnSacCode || it.hsnCode || '-');
    return `
      <tr>
        <td class="col-num">${idx + 1}</td>
        <td class="col-desc"><strong>${esc(it.name || 'Item')}</strong></td>
        <td class="col-hsn">${hsn}</td>
        <td class="col-rate">${formatCurrency(it.price || 0, docCurrency)}</td>
        <td class="col-qty">${Number(it.quantity || 1)}</td>
        <td class="col-total">${formatCurrency(lineTotal || 0, docCurrency)}</td>
      </tr>
    `;
  }).join('');

  const logoHtml = logoUrl
    ? `<img src="${esc(logoUrl)}" alt="${bizName}" class="inv-brand-logo" style="margin-bottom:8px;max-height:46px;">`
    : '';

  previewEl.innerHTML = `
    <div class="cls-header">
      <div>
        ${logoHtml}
        <h2>${bizName}</h2>
        ${clsContactLine ? `<p>${clsContactLine}</p>` : ''}
      </div>
      <div class="cls-stamp">${docTitle}</div>
    </div>

    <div class="cls-meta-grid">
      <div class="cls-meta-box">
        <h4>Billed To:</h4>
        <div style="font-size:15px;font-weight:700;">${custName}</div>
        ${custAddress ? `<div>${custAddress}</div>` : ''}
        ${custPhone ? `<div>${custPhone}</div>` : ''}
      </div>
      <div class="cls-meta-box" style="text-align:right;">
        <h4>Details:</h4>
        <div><strong>Number:</strong> #${docNum}</div>
        <div><strong>Date:</strong> ${docDate}</div>
        <div><strong>${dueLabel}:</strong> ${dueDate}</div>
      </div>
    </div>

    <table class="cls-table">
      <thead>
        <tr>
          <th class="col-num">S.No</th>
          <th class="col-desc">Particulars / Description</th>
          <th class="col-hsn">HSN / SAC</th>
          <th class="col-rate">Rate</th>
          <th class="col-qty">Qty</th>
          <th class="col-total">Amount</th>
        </tr>
      </thead>
      <tbody>
        ${rowsHtml}
      </tbody>
    </table>

    <div class="cls-bottom-split">
      <div class="cls-notes-box">
        <strong>${notesHeading}:</strong> ${notes}
        ${upiWidgetHtml}
      </div>
      <div class="inv-summary-right">
        <div class="cls-totals-box">
          <div class="cls-tot-line"><span>Subtotal:</span><span>${subtotalText}</span></div>
          ${discountAmount > 0 ? `<div class="cls-tot-line"><span>Discount:</span><span>${discountText}</span></div>` : ''}
          ${gstAmount > 0 ? `<div class="cls-tot-line"><span>GST:</span><span>${gstText}</span></div>` : ''}
          <div class="cls-tot-line" style="font-weight:700;"><span>Grand Total:</span><span>${grandText}</span></div>
          ${amountPaid > 0 ? `
            <div class="cls-tot-line" style="color:#059669;background:rgba(16,185,129,0.08);font-weight:700;">
              <span>Less: Advance Paid:</span>
              <span>-${advanceText}</span>
            </div>
            <div class="cls-tot-line grand">
              <span>Balance Due:</span>
              <span>${balanceText}</span>
            </div>
          ` : `
            <div class="cls-tot-line grand">
              <span>Grand Total:</span>
              <span>${grandText}</span>
            </div>
          `}
        </div>
        ${fxSummaryHtml}
        ${signatureBoxHtml}
      </div>
    </div>
    ${watermarkHtml}
  `;
}

/**
 * Ensures full-size 780px invoice sheet renders cleanly with horizontal scrolling
 * inside #invoice-preview-container instead of clipping or shrinking text.
 */
function fitInvoicePreview(previewEl) {
  if (!previewEl) return;
  previewEl.style.width = '';
  previewEl.style.transformOrigin = '';
  previewEl.style.transform = '';
  previewEl.style.marginBottom = '';
  previewEl.style.marginLeft = '';
}

window.renderInvoiceTemplate = renderInvoiceTemplate;
window.fitInvoicePreview = fitInvoicePreview;

/**
 * Generates formatted professional message text for WhatsApp, SMS, or copying
 * @param {Object} doc - invoice/estimate/statement object
 * @param {string} type - 'invoice' | 'reminder' | 'estimate' | 'statement'
 * @returns {string} Clean, professional formatted message
 */
function buildShareMessage(doc, type = 'invoice') {
  if (!doc) return '';

  const bizName = doc.businessName || doc.bizName || localStorage.getItem('businessName') || 'My Business';
  const custName = doc.customerName || 'Valued Client';
  const num = doc.invoiceNumber || doc.reference || 'INV';
  const date = formatDate(doc.invoiceDate || doc.date || new Date().toISOString().split('T')[0]);
  const dueDate = formatDate(doc.dueDate || doc.validUntil || '');
  const docCurrency = normalizeCurrencyCode(doc.currency);
  const fxRate = Number(doc.exchangeRate) > 0 ? Number(doc.exchangeRate) : 1.0;
  const isForeign = docCurrency !== 'INR';
  const rawAmt = Number(doc.grandTotal !== undefined ? doc.grandTotal : (doc.balanceDue !== undefined ? doc.balanceDue : (doc.total || 0)));
  const amount = formatCurrency(rawAmt, docCurrency);
  const inrLine = isForeign
    ? `- *INR Equivalent (1 ${docCurrency} = ₹${formatFxRate(fxRate)}):* ${formatCurrency(rawAmt * fxRate, 'INR')}\n`
    : '';

  const publicLink = doc.shareToken ? `${window.location.origin}/pay.html?token=${encodeURIComponent(doc.shareToken)}` : '';

  if (type === 'reminder') {
    return `*PAYMENT REMINDER*\n\n` +
      `Dear *${custName}*,\n\n` +
      `This is a courteous reminder that Invoice *#${num}* from *${bizName}*` + (dueDate ? ` was due on *${dueDate}*` : '') + `.\n\n` +
      `- *Invoice Number:* #${num}\n` +
      (date ? `- *Invoice Date:* ${date}\n` : '') +
      (dueDate ? `- *Due Date:* ${dueDate}\n` : '') +
      `- *Outstanding Balance:* ${amount}\n` +
      inrLine + `\n` +
      (publicLink ? `View or Pay Invoice Online:\n${publicLink}\n\n` : '') +
      `Kindly arrange for payment at your earliest convenience. If this payment has already been settled, please disregard this notice.\n\n` +
      `Thank you for your prompt attention.\n\n` +
      `Sincerely,\n*${bizName}*`;
  } else if (type === 'estimate') {
    return `*QUOTATION / ESTIMATE*\n\n` +
      `Dear *${custName}*,\n\n` +
      `Please find below the quotation details (*#${num}*) from *${bizName}*:\n\n` +
      `- *Estimate Number:* #${num}\n` +
      `- *Date:* ${date}\n` +
      (dueDate ? `- *Valid Until:* ${dueDate}\n` : '') +
      `- *Estimated Amount:* ${amount}\n` +
      inrLine + `\n` +
      (publicLink ? `Review Proposal Online:\n${publicLink}\n\n` : '') +
      `Please review the proposal and let us know if you approve to proceed or have any questions.\n\n` +
      `Sincerely,\n*${bizName}*`;
  } else if (type === 'statement') {
    const periodText = (doc.fromDate && doc.toDate)
      ? `- *Statement Period:* ${formatDate(doc.fromDate)} to ${formatDate(doc.toDate)}\n`
      : '';
    return `*ACCOUNT STATEMENT*\n\n` +
      `Dear *${custName}*,\n\n` +
      `Please find below the account statement summary for your records from *${bizName}*:\n\n` +
      periodText +
      `- *Total Invoiced:* ${formatCurrency(doc.totalInvoiced || 0)}\n` +
      `- *Total Paid:* ${formatCurrency(doc.totalPaid || 0)}\n` +
      `- *Current Balance Due:* ${formatCurrency(rawAmt, 'INR')}\n\n` +
      `If you have any questions or require a detailed statement of accounts, please feel free to reach out.\n\n` +
      `Thank you for your business.\n\n` +
      `Sincerely,\n*${bizName}*`;
  } else {
    // Standard Tax Invoice
    return `*TAX INVOICE*\n\n` +
      `Dear *${custName}*,\n\n` +
      `Thank you for your business. Please find below the invoice details from *${bizName}*:\n\n` +
      `- *Invoice Number:* #${num}\n` +
      `- *Invoice Date:* ${date}\n` +
      (dueDate ? `- *Due Date:* ${dueDate}\n` : '') +
      `- *Total Amount Due:* ${amount}\n` +
      inrLine + `\n` +
      (publicLink ? `View or Pay Invoice Online:\n${publicLink}\n\n` : '') +
      `Please let us know once payment has been initiated. If you have any questions or require an additional copy, please feel free to contact us.\n\n` +
      `Sincerely,\n*${bizName}*`;
  }
}

/**
 * 1-Click WhatsApp Invoice & Reminders
 * @param {Object} doc - invoice/estimate/statement object
 * @param {string} type - 'invoice' | 'reminder' | 'estimate' | 'statement'
 */
function shareOnWhatsApp(doc, type = 'invoice') {
  if (!doc) return;

  const msg = buildShareMessage(doc, type);
  const rawPhone = (doc.customerPhone || doc.phone || '').trim();

  let cleanPhone = rawPhone.replace(/\D/g, '');
  if (cleanPhone.length === 10) {
    cleanPhone = '91' + cleanPhone;
  }

  if (!cleanPhone) {
    if (typeof window !== 'undefined' && window.InvoiceMateAnalytics && typeof window.InvoiceMateAnalytics.track === 'function') {
      window.InvoiceMateAnalytics.track('invoice_shared', { channel: 'whatsapp_prompt', share_type: type || 'invoice' });
    }
    promptWhatsAppPhone(msg);
    return;
  }

  if (typeof window !== 'undefined' && window.InvoiceMateAnalytics && typeof window.InvoiceMateAnalytics.track === 'function') {
    window.InvoiceMateAnalytics.track('invoice_shared', { channel: 'whatsapp', share_type: type || 'invoice' });
  }
  const url = `https://wa.me/${cleanPhone}?text=${encodeURIComponent(msg)}`;
  window.open(url, '_blank');
}

function promptWhatsAppPhone(messageText) {
  let modal = document.getElementById('whatsapp-prompt-modal');
  if (!modal) {
    modal = document.createElement('div');
    modal.id = 'whatsapp-prompt-modal';
    modal.className = 'modal-overlay';
    modal.innerHTML = `
      <div class="modal" style="max-width:500px;">
        <div class="modal-header">
          <h3 style="margin:0;font-size:16px;font-weight:600;">Share via WhatsApp</h3>
          <button class="modal-close" onclick="document.getElementById('whatsapp-prompt-modal').classList.remove('active')">&times;</button>
        </div>
        <div class="form-group" style="margin-top:16px;">
          <label style="font-size:13px;font-weight:500;color:#334155;">Recipient WhatsApp Number (with country code):</label>
          <input type="text" id="wa-modal-phone" placeholder="e.g. 919876543210 or 9876543210" style="margin-top:6px;">
        </div>
        <div class="form-group" style="margin-top:12px;">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px;">
            <label style="font-size:13px;font-weight:500;color:#334155;margin:0;">Message Preview:</label>
            <span style="font-size:11px;color:#64748b;">Ready to copy &amp; paste</span>
          </div>
          <textarea id="wa-modal-msg" rows="9" style="font-size:12px;font-family:inherit;line-height:1.5;white-space:pre-wrap;resize:vertical;" readonly></textarea>
        </div>
        <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:18px;">
          <button type="button" class="btn btn-secondary" onclick="navigator.clipboard.writeText(document.getElementById('wa-modal-msg').value); if(typeof showToast==='function') showToast('Message copied to clipboard!','success');">Copy Message</button>
          <button type="button" class="btn btn-primary" style="background:#25d366;border-color:#25d366;color:#ffffff;" id="wa-modal-send-btn">Open in WhatsApp</button>
        </div>
      </div>
    `;
    document.body.appendChild(modal);
  }

  document.getElementById('wa-modal-msg').value = messageText;
  document.getElementById('wa-modal-phone').value = '';
  modal.classList.add('active');

  const sendBtn = document.getElementById('wa-modal-send-btn');
  sendBtn.onclick = () => {
    let p = document.getElementById('wa-modal-phone').value.replace(/\D/g, '');
    if (p.length === 10) p = '91' + p;
    if (!p) {
      if (typeof showToast === 'function') showToast('Please enter a valid phone number', 'warning');
      return;
    }
    modal.classList.remove('active');
    window.open(`https://wa.me/${p}?text=${encodeURIComponent(messageText)}`, '_blank');
  };
}

window.buildShareMessage = buildShareMessage;
window.shareOnWhatsApp = shareOnWhatsApp;

/**
 * Shared inline "+ Add new customer" controller for Invoice & Estimate builders.
 * Handles inline "Save Customer" creation as well as automatic customer creation on document save.
 */
function initInlineCustomerController(config = {}) {
  const select = document.getElementById(config.selectId || 'customer-select');
  const fieldsBox = document.getElementById(config.fieldsContainerId || 'customer-fields');
  const actionsBox = document.getElementById(config.actionsContainerId || 'new-customer-actions');
  const saveBtn = document.getElementById(config.saveBtnId || 'save-new-customer-btn');
  const nameInput = document.getElementById(config.nameInputId || 'cust-name');
  const emailInput = document.getElementById(config.emailInputId || 'cust-email');
  const phoneInput = document.getElementById(config.phoneInputId || 'cust-phone');
  const addressInput = document.getElementById(config.addressInputId || 'cust-address');
  const hideFieldsWhenNotNew = Boolean(config.hideFieldsWhenNotNew);
  const getCustomers = typeof config.getCustomers === 'function' ? config.getCustomers : () => [];
  const addCustomer = typeof config.addCustomer === 'function' ? config.addCustomer : () => {};
  const onChange = typeof config.onChange === 'function' ? config.onChange : () => {};

  const allInputs = [nameInput, emailInput, phoneInput, addressInput].filter(Boolean);
  let lastMode = 'empty';
  let inFlightPromise = null;

  function setFieldsReadOnly(readonly) {
    allInputs.forEach(inp => {
      inp.readOnly = readonly;
      inp.style.background = readonly ? '#f8fafc' : '';
      inp.style.color = readonly ? '#475569' : '';
      inp.title = readonly ? "Selected from saved clients. Choose '+ Add new customer' to add a new client." : '';
    });
  }

  function clearInputs() {
    allInputs.forEach(inp => { inp.value = ''; });
  }

  function syncFromSelect(options = {}) {
    if (!select) return;
    const val = select.value || '';

    if (val === 'new') {
      if (lastMode === 'existing') {
        clearInputs();
      }
      if (fieldsBox) fieldsBox.style.display = 'block';
      if (actionsBox) actionsBox.style.display = 'flex';
      setFieldsReadOnly(false);
      lastMode = 'new';
      if (options.focusOnNew && nameInput && !nameInput.value.trim()) {
        nameInput.focus();
      }
      return;
    }

    if (val) {
      const cust = getCustomers().find(c => String(c.id) === String(val));
      if (cust) {
        if (nameInput) nameInput.value = cust.name || '';
        if (emailInput) emailInput.value = cust.email || '';
        if (phoneInput) phoneInput.value = cust.phone || '';
        if (addressInput) addressInput.value = cust.address || '';
      }
      if (fieldsBox) fieldsBox.style.display = hideFieldsWhenNotNew ? 'none' : 'block';
      if (actionsBox) actionsBox.style.display = 'none';
      setFieldsReadOnly(true);
      lastMode = 'existing';
      return;
    }

    if (lastMode === 'existing') {
      clearInputs();
    }
    if (fieldsBox) fieldsBox.style.display = hideFieldsWhenNotNew ? 'none' : 'block';
    if (actionsBox) actionsBox.style.display = 'none';
    setFieldsReadOnly(false);
    lastMode = 'empty';
  }

  function getSelectedCustomerData() {
    const val = select ? select.value : '';
    if (val && val !== 'new') {
      const c = getCustomers().find(x => String(x.id) === String(val));
      if (c) {
        return {
          name: c.name || 'Client Name',
          email: c.email || '',
          phone: c.phone || '',
          address: c.address || ''
        };
      }
    }
    return {
      name: nameInput?.value?.trim() || 'Client Name',
      email: emailInput?.value?.trim() || '',
      phone: phoneInput?.value?.trim() || '',
      address: addressInput?.value?.trim() || ''
    };
  }

  async function createAndSelectCustomer(opts = {}) {
    if (inFlightPromise) return inFlightPromise;

    const name = nameInput?.value?.trim() || '';
    const email = emailInput?.value?.trim() || '';
    const phone = phoneInput?.value?.trim() || '';
    const address = addressInput?.value?.trim() || '';

    if (!name) {
      if (typeof showToast === 'function') {
        showToast('Please enter Customer Name', 'error');
      }
      if (nameInput) nameInput.focus();
      return null;
    }

    if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
      if (typeof showToast === 'function') {
        showToast('Please enter a valid customer email address', 'error');
      }
      if (emailInput) emailInput.focus();
      return null;
    }

    const origBtnHtml = saveBtn ? saveBtn.innerHTML : '';
    if (saveBtn) {
      saveBtn.disabled = true;
      saveBtn.textContent = 'Saving...';
    }

    inFlightPromise = (async () => {
      try {
        if (typeof _apiCache !== 'undefined' && _apiCache.invalidatePattern) {
          _apiCache.invalidatePattern('/api/customers');
        }
        const created = await apiRequest('POST', '/api/customers', {
          name: name,
          email: email || null,
          phone: phone || null,
          address: address || null
        });
        if (!created || !created.id) {
          throw new Error('Could not save customer record');
        }

        const existingList = getCustomers();
        if (!existingList.some(c => String(c.id) === String(created.id))) {
          addCustomer(created);
        }

        if (select) {
          let opt = Array.from(select.options).find(o => String(o.value) === String(created.id));
          if (!opt) {
            opt = document.createElement('option');
            opt.value = created.id;
            opt.textContent = created.name;
            select.appendChild(opt);
          }
          select.value = String(created.id);
        }

        syncFromSelect();
        onChange();

        if (!opts.quietSuccess && typeof showToast === 'function') {
          showToast(`Customer "${created.name}" saved & selected!`, 'success');
        }
        return String(created.id);
      } catch (err) {
        if (typeof showToast === 'function') {
          showToast(err?.message || 'Failed to save new customer', 'error');
        }
        return null;
      } finally {
        if (saveBtn) {
          saveBtn.disabled = false;
          saveBtn.innerHTML = origBtnHtml;
        }
        inFlightPromise = null;
      }
    })();

    return inFlightPromise;
  }

  async function ensureCustomerSelected(isAutoSave = false) {
    const val = select ? select.value : '';
    if (val && val !== 'new') return val;

    if (isAutoSave) return null;

    const typedName = nameInput?.value?.trim() || '';
    if (val === 'new' || typedName) {
      return await createAndSelectCustomer({ quietSuccess: false });
    }

    if (typeof showToast === 'function') {
      showToast('Please select or create a customer', 'error');
    }
    return null;
  }

  if (select) {
    select.addEventListener('change', () => {
      syncFromSelect({ focusOnNew: true });
      onChange();
    });
  }

  allInputs.forEach(inp => {
    inp.addEventListener('input', () => {
      if (inp.readOnly) return;
      if (select && !select.value && allInputs.some(x => x.value.trim())) {
        select.value = 'new';
        syncFromSelect();
      }
      onChange();
    });
  });

  if (saveBtn) {
    saveBtn.addEventListener('click', (e) => {
      e.preventDefault();
      createAndSelectCustomer({ quietSuccess: false });
    });
  }

  syncFromSelect();

  return {
    syncFromSelect,
    getSelectedCustomerData,
    createAndSelectCustomer,
    ensureCustomerSelected
  };
}

window.initInlineCustomerController = initInlineCustomerController;
