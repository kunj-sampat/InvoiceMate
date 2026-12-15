// js/analytics.js — Privacy-First Google Analytics 4 (GA4) Integration for InvoiceMate

(function (root) {
  'use strict';

  const FALLBACK_MEASUREMENT_ID = 'G-Z37X9CDN3R';
  const CONFIG_CACHE_KEY = 'invoicemate_ga_cfg_v1';
  const OPT_OUT_STORAGE_KEY = 'invoicemate_ga_optout';
  const CONFIG_CACHE_TTL_MS = 15 * 60 * 1000;
  const EVENT_DEDUP_TTL_MS = 1500;
  const GA_ID_PATTERN = /^G-[A-Z0-9]{4,20}$/;

  const ALLOWED_PARAM_KEYS = new Set([
    'method',
    'module',
    'search_module',
    'search_length_bucket',
    'filter_module',
    'filter_type',
    'filter_value',
    'template',
    'currency',
    'target_currency',
    'is_draft',
    'item_count',
    'export_type',
    'channel',
    'share_type',
    'feature',
    'action',
    'tab_name',
    'cta_label',
    'cta_location',
    'payment_method',
    'category',
    'restock_items',
    'bulk',
    'page_name',
    'page_title',
    'page_location',
    'page_path'
  ]);

  const recentEvents = new Map();
  const sentPageViews = new Set();
  const pendingQueue = [];

  let activeMeasurementId = null;
  let initialized = false;
  let initPromise = null;

  function safeStorageGet(store, key) {
    try {
      return store && store.getItem(key);
    } catch (e) {
      return null;
    }
  }

  function safeStorageSet(store, key, val) {
    try {
      if (store) store.setItem(key, val);
    } catch (e) {}
  }

  function resolveApiBaseUrl() {
    if (typeof root.API_BASE_URL === 'string') return root.API_BASE_URL;
    if (typeof root.location === 'undefined') return '';
    const host = root.location.hostname || '';
    const port = root.location.port || '';
    const isLocalHost = host === 'localhost' || host === '127.0.0.1';
    if (root.location.protocol === 'file:' || (isLocalHost && port && port !== '8080')) {
      return 'http://localhost:8080';
    }
    return '';
  }

  function isValidGaId(raw) {
    return typeof raw === 'string' && GA_ID_PATTERN.test(raw.trim());
  }

  function isOptedOut() {
    const dnt = (typeof navigator !== 'undefined' && (navigator.doNotTrack === '1' || navigator.doNotTrack === 'yes'))
      || (typeof root.doNotTrack !== 'undefined' && root.doNotTrack === '1');
    const localOptOut = safeStorageGet(root.localStorage, OPT_OUT_STORAGE_KEY) === '1';
    return Boolean(dnt || localOptOut);
  }

  function looksLikeSensitiveText(val) {
    if (typeof val !== 'string') return false;
    const s = val.trim();
    if (!s) return false;
    if (s.includes('@') || /eyJ[A-Za-z0-9_-]{8,}/.test(s)) return true;
    if (/\d{7,}/.test(s) && !/^G-/.test(s)) return true;
    if (/[?&](token|code|secret|password|email|phone)=/i.test(s)) return true;
    return false;
  }

  function getSanitizedPageMeta(virtualPathOverride, virtualTitleOverride) {
    const origin = (root.location && root.location.origin && root.location.origin !== 'null')
      ? root.location.origin
      : 'https://invoicemate-v8y4.onrender.com';

    let pathname = (root.location && root.location.pathname) ? root.location.pathname : '/';
    if (!pathname.startsWith('/')) pathname = '/' + pathname;
    if (pathname === '/') pathname = '/index.html';

    let cleanPath = pathname;
    if (virtualPathOverride && typeof virtualPathOverride === 'string') {
      cleanPath = virtualPathOverride.split('?')[0];
      if (!cleanPath.startsWith('/')) cleanPath = '/' + cleanPath;
    } else {
      // Strip all query parameters (tokens, OAuth codes, customer/invoice IDs, search filters)
      cleanPath = pathname;
    }

    const fileName = (cleanPath.split('/').pop() || 'index.html').split('#')[0];
    const titleByPage = {
      'index.html': 'Home | InvoiceMate',
      'login.html': 'Sign In | InvoiceMate',
      'register.html': 'Create Account | InvoiceMate',
      'oauth-callback.html': 'OAuth Sign-In | InvoiceMate',
      'pay.html': 'Client Invoice Portal | InvoiceMate',
      'privacy.html': 'Privacy Policy | InvoiceMate',
      'terms.html': 'Terms of Service | InvoiceMate',
      'dashboard.html': 'Dashboard | InvoiceMate',
      'invoices.html': 'Invoices | InvoiceMate',
      'create-invoice.html': 'Invoice Editor | InvoiceMate',
      'invoice-detail.html': 'Invoice Detail | InvoiceMate',
      'estimates.html': 'Estimates | InvoiceMate',
      'create-estimate.html': 'Estimate Editor | InvoiceMate',
      'payments.html': 'Payments | InvoiceMate',
      'expenses.html': 'Expenses & Profit | InvoiceMate',
      'customers.html': 'Clients | InvoiceMate',
      'customer-statement.html': 'Customer Statement | InvoiceMate',
      'products.html': 'Product Catalog | InvoiceMate',
      'stocks.html': 'Low Stock Radar | InvoiceMate',
      'recurring.html': 'Recurring Invoices | InvoiceMate',
      'reports.html': 'GST & Financial Reports | InvoiceMate',
      'settings.html': 'Workspace Settings | InvoiceMate'
    };

    const hasDocNum = typeof virtualTitleOverride === 'string' && /#[A-Za-z0-9-]+/.test(virtualTitleOverride);
    const safeTitle = (virtualPathOverride && virtualTitleOverride && !hasDocNum && !looksLikeSensitiveText(virtualTitleOverride))
      ? virtualTitleOverride.slice(0, 80)
      : (titleByPage[fileName] || 'Workspace | InvoiceMate');

    return {
      page_path: cleanPath,
      page_location: origin + cleanPath,
      page_title: safeTitle
    };
  }

  function sanitizeParams(rawParams) {
    const clean = {};
    if (!rawParams || typeof rawParams !== 'object') return clean;
    let count = 0;
    for (const [key, val] of Object.entries(rawParams)) {
      if (count >= 10) break;
      if (!ALLOWED_PARAM_KEYS.has(key)) continue;
      if (val === undefined || val === null || val === '') continue;

      if (typeof val === 'boolean' || typeof val === 'number') {
        if (typeof val === 'number' && !Number.isFinite(val)) continue;
        clean[key] = val;
        count++;
      } else if (typeof val === 'string') {
        const trimmed = val.trim();
        if (!trimmed) continue;
        if (key !== 'page_location' && key !== 'page_path' && looksLikeSensitiveText(trimmed)) continue;
        clean[key] = trimmed.slice(0, 120);
        count++;
      }
    }
    return clean;
  }

  function isDuplicateEvent(eventName, sanitizedParams) {
    const now = Date.now();
    for (const [k, ts] of recentEvents.entries()) {
      if (now - ts > EVENT_DEDUP_TTL_MS) recentEvents.delete(k);
    }
    const orderedKeys = Object.keys(sanitizedParams).sort();
    const sig = eventName + '|' + orderedKeys.map(k => `${k}=${sanitizedParams[k]}`).join('&');
    const prevTs = recentEvents.get(sig);
    if (prevTs && (now - prevTs) < EVENT_DEDUP_TTL_MS) {
      return true;
    }
    recentEvents.set(sig, now);
    return false;
  }

  function ensureGtagStub(measurementId) {
    root.dataLayer = root.dataLayer || [];
    if (typeof root.gtag !== 'function') {
      root.gtag = function () {
        root.dataLayer.push(arguments);
      };
    }

    const optedOut = isOptedOut();
    if (measurementId) {
      root['ga-disable-' + measurementId] = optedOut;
    }

    if (!root.__imGaConsentSet) {
      root.__imGaConsentSet = true;
      root.gtag('consent', 'default', {
        analytics_storage: optedOut ? 'denied' : 'granted',
        ad_storage: 'denied',
        ad_user_data: 'denied',
        ad_personalization: 'denied',
        functionality_storage: 'granted',
        security_storage: 'granted'
      });
    }
  }

  function injectGtagScript(measurementId) {
    if (typeof document === 'undefined' || root.__imGaScriptLoaded) return;
    const existing = document.querySelector(`script[src*="googletagmanager.com/gtag/js?id="]`);
    if (existing) {
      root.__imGaScriptLoaded = true;
      return;
    }
    root.__imGaScriptLoaded = true;
    const script = document.createElement('script');
    script.async = true;
    script.src = `https://www.googletagmanager.com/gtag/js?id=${encodeURIComponent(measurementId)}`;
    (document.head || document.documentElement).appendChild(script);
  }

  async function resolveMeasurementId() {
    if (typeof root.INVOICEMATE_GA_MEASUREMENT_ID === 'string') {
      const explicit = root.INVOICEMATE_GA_MEASUREMENT_ID.trim();
      return isValidGaId(explicit) ? explicit : '';
    }

    if (typeof document !== 'undefined') {
      const meta = document.querySelector('meta[name="ga-measurement-id"]');
      if (meta && isValidGaId(meta.getAttribute('content') || '')) {
        return meta.getAttribute('content').trim();
      }
    }

    const cachedRaw = safeStorageGet(root.sessionStorage, CONFIG_CACHE_KEY);
    if (cachedRaw) {
      try {
        const cached = JSON.parse(cachedRaw);
        if (cached && typeof cached.id === 'string' && (Date.now() - cached.ts) < CONFIG_CACHE_TTL_MS) {
          return isValidGaId(cached.id) ? cached.id : '';
        }
      } catch (e) {}
    }

    const fallbackId = isValidGaId(FALLBACK_MEASUREMENT_ID) ? FALLBACK_MEASUREMENT_ID : '';
    if (typeof fetch !== 'function' || (root.location && root.location.protocol === 'file:')) {
      return fallbackId;
    }

    try {
      const base = resolveApiBaseUrl();
      const fetchPromise = fetch(`${base}/api/public/analytics-config`, { cache: 'no-store' })
        .then(r => (r && r.ok ? r.json() : null))
        .then(data => {
          if (data && typeof data.measurementId === 'string') {
            const id = isValidGaId(data.measurementId) ? data.measurementId.trim() : '';
            safeStorageSet(root.sessionStorage, CONFIG_CACHE_KEY, JSON.stringify({ id, ts: Date.now() }));
            return id;
          }
          return fallbackId;
        })
        .catch(() => fallbackId);

      // Do not stall landing attribution if container is cold-starting (>1.2s)
      const timeoutPromise = new Promise(resolve => setTimeout(() => resolve(fallbackId), 1200));
      return await Promise.race([fetchPromise, timeoutPromise]);
    } catch (e) {
      return fallbackId;
    }
  }

  async function init() {
    if (initPromise) return initPromise;
    initPromise = (async () => {
      const measurementId = await resolveMeasurementId();
      if (!measurementId) {
        activeMeasurementId = '';
        pendingQueue.length = 0;
        return false;
      }

      activeMeasurementId = measurementId;
      ensureGtagStub(measurementId);

      if (isOptedOut()) {
        initialized = false;
        pendingQueue.length = 0;
        return false;
      }

      if (!root.__imGaConfigured) {
        root.__imGaConfigured = true;
        const isHttps = root.location && root.location.protocol === 'https:';
        const host = root.location ? root.location.hostname : '';
        const isLocal = host === 'localhost' || host === '127.0.0.1';

        injectGtagScript(measurementId);
        root.gtag('js', new Date());
        root.gtag('config', measurementId, {
          send_page_view: false,
          anonymize_ip: true,
          allow_google_signals: false,
          allow_ad_personalization_signals: false,
          cookie_flags: isHttps ? 'SameSite=Lax;Secure' : 'SameSite=Lax',
          ...(isLocal ? { debug_mode: true } : {})
        });
      }

      initialized = true;
      trackPageView();

      while (pendingQueue.length > 0) {
        const queued = pendingQueue.shift();
        if (queued) {
          dispatchEvent(queued.name, queued.params);
        }
      }
      return true;
    })();
    return initPromise;
  }

  function dispatchEvent(eventName, rawParams) {
    if (!eventName || typeof eventName !== 'string') return false;
    if (isOptedOut()) return false;

    const cleanName = eventName.trim().toLowerCase().replace(/[^a-z0-9_]/g, '_').slice(0, 40);
    if (!cleanName) return false;

    const safeParams = sanitizeParams(rawParams);
    if (isDuplicateEvent(cleanName, safeParams)) return false;

    if (!initialized || !activeMeasurementId) {
      if (activeMeasurementId === '') return false;
      if (pendingQueue.length < 30) {
        pendingQueue.push({ name: cleanName, params: safeParams });
      }
      return false;
    }

    try {
      root.gtag('event', cleanName, safeParams);
      return true;
    } catch (e) {
      return false;
    }
  }

  function trackPageView(virtualPath, virtualTitle) {
    if (isOptedOut() || !initialized || !activeMeasurementId) return false;
    const meta = getSanitizedPageMeta(virtualPath, virtualTitle);
    const viewKey = meta.page_path;
    if (sentPageViews.has(viewKey)) return false;
    sentPageViews.add(viewKey);

    try {
      root.gtag('event', 'page_view', meta);
      return true;
    } catch (e) {
      return false;
    }
  }

  function bucketLength(str) {
    const len = typeof str === 'string' ? str.trim().length : 0;
    if (len === 0) return 'empty';
    if (len <= 3) return 'short';
    if (len <= 10) return 'medium';
    return 'long';
  }

  function bindAutoInteractions() {
    if (typeof document === 'undefined' || document.__imGaAutoBound) return;
    document.__imGaAutoBound = true;

    const pageName = ((root.location && root.location.pathname) || '/index.html').split('/').pop() || 'index.html';

    // 1. Debounced non-PII search tracking across workspace search fields
    const searchMap = {
      'invoice-search': 'invoices',
      'expense-search': 'expenses',
      'customer-search': 'customers',
      'product-search': 'products',
      'payment-search': 'payments',
      'estimate-search': 'estimates',
      'radar-search': 'stocks',
      'cmd-palette-input': 'command_palette'
    };
    const searchTimers = new Map();
    document.addEventListener('input', (e) => {
      const target = e.target;
      if (!target || !target.id || !searchMap[target.id]) return;
      const val = String(target.value || '').trim();
      clearTimeout(searchTimers.get(target.id));
      if (!val) return;
      searchTimers.set(target.id, setTimeout(() => {
        dispatchEvent('search', {
          search_module: searchMap[target.id],
          search_length_bucket: bucketLength(val)
        });
      }, 900));
    }, true);

    // 2. Filter changes across lists & reports
    const changeFilterMap = {
      'status-filter': { module: 'invoices', type: 'status' },
      'expense-category-filter': { module: 'expenses', type: 'category' },
      'product-category-filter': { module: 'products', type: 'category' },
      'stock-filter': { module: 'products', type: 'stock_status' },
      'gst-year-select': { module: 'gst_report', type: 'financial_year' },
      'gst-month-select': { module: 'gst_report', type: 'month' }
    };
    document.addEventListener('change', (e) => {
      const target = e.target;
      if (!target || !target.id || !changeFilterMap[target.id]) return;
      const cfg = changeFilterMap[target.id];
      const rawVal = String(target.value || 'all').trim() || 'all';
      dispatchEvent('filter_applied', {
        filter_module: cfg.module,
        filter_type: cfg.type,
        filter_value: rawVal
      });
    }, true);

    // 3. Button-based filters, report sub-tabs, invoice/portal actions, and landing CTAs
    document.addEventListener('click', (e) => {
      const el = e.target && e.target.closest ? e.target.closest('button, a') : null;
      if (!el) return;
      const id = el.id || '';

      if (id === 'apply-filters' || id === 'reset-filters') {
        dispatchEvent('filter_applied', {
          filter_module: pageName.replace('.html', ''),
          filter_type: id === 'reset-filters' ? 'reset' : 'date_range'
        });
        return;
      }
      if (id === 'apply-expense-filters' || id === 'clear-expense-filters') {
        dispatchEvent('filter_applied', {
          filter_module: 'expenses',
          filter_type: id === 'clear-expense-filters' ? 'reset' : 'date_range'
        });
        return;
      }
      if (id === 'mode-btn-quarter' || id === 'mode-btn-month' || id === 'mode-btn-fy') {
        dispatchEvent('filter_applied', {
          filter_module: 'gst_report',
          filter_type: 'period_mode',
          filter_value: id.replace('mode-btn-', '')
        });
        return;
      }
      if (el.classList && el.classList.contains('quarter-btn')) {
        dispatchEvent('filter_applied', {
          filter_module: 'gst_report',
          filter_type: 'quarter',
          filter_value: el.getAttribute('data-quarter') || 'Q1'
        });
        return;
      }
      if (id === 'card-filter-critical' || id === 'card-filter-warning' || id === 'card-filter-healthy') {
        dispatchEvent('filter_applied', {
          filter_module: 'stocks',
          filter_type: 'severity_card',
          filter_value: id.replace('card-filter-', '')
        });
        return;
      }

      if (id === 'tab-btn-gst' || id === 'tab-btn-sales' || id === 'tab-btn-aging' || id === 'tab-btn-export') {
        const tabName = id.replace('tab-btn-', '');
        dispatchEvent('report_tab_viewed', { tab_name: tabName });
        trackPageView(`/reports.html#${tabName}`, `Reports - ${tabName.toUpperCase()} | InvoiceMate`);
        return;
      }

      if (id === 'download-pdf-btn') {
        dispatchEvent('document_exported', { export_type: 'pdf', module: 'invoice_detail' });
        return;
      }
      if (id === 'print-btn' || id === 'print-invoice-btn' || id === 'print-report-btn') {
        dispatchEvent('document_exported', { export_type: 'print', module: pageName.replace('.html', '') });
        return;
      }
      if (id === 'btn-copy-client-link' || id === 'btn-open-client-portal') {
        dispatchEvent('invoice_shared', {
          channel: id === 'btn-copy-client-link' ? 'copy_link' : 'client_portal_preview'
        });
        return;
      }
      if (pageName === 'pay.html') {
        if (id === 'btn-download-pdf') {
          dispatchEvent('client_portal_action', { action: 'pdf_download' });
          dispatchEvent('document_exported', { export_type: 'pdf', module: 'client_portal' });
          return;
        }
        if (id === 'btn-copy-upi') {
          dispatchEvent('client_portal_action', { action: 'copy_upi' });
          return;
        }
        if (id === 'btn-paid-confirm') {
          dispatchEvent('client_portal_action', { action: 'payment_notice_clicked' });
          return;
        }
      }

      if (pageName === 'index.html' || pageName === '') {
        const href = el.getAttribute('href') || '';
        if (href === 'register.html' || href === 'login.html' || href.startsWith('#')) {
          const label = (el.textContent || '').trim().replace(/\s+/g, ' ').slice(0, 40) || 'cta';
          dispatchEvent('cta_click', {
            cta_label: label,
            cta_location: el.closest('header, nav') ? 'navbar' : (el.closest('footer') ? 'footer' : 'landing_body')
          });
        }
      }
    }, true);
  }

  function optOut() {
    safeStorageSet(root.localStorage, OPT_OUT_STORAGE_KEY, '1');
    if (activeMeasurementId) {
      root['ga-disable-' + activeMeasurementId] = true;
    }
    initialized = false;
    pendingQueue.length = 0;
    if (typeof root.gtag === 'function') {
      root.gtag('consent', 'update', { analytics_storage: 'denied' });
    }
  }

  function optIn() {
    try {
      root.localStorage.removeItem(OPT_OUT_STORAGE_KEY);
    } catch (e) {}
    if (activeMeasurementId) {
      root['ga-disable-' + activeMeasurementId] = false;
    }
    if (typeof root.gtag === 'function') {
      root.gtag('consent', 'update', { analytics_storage: 'granted' });
    }
    initPromise = null;
    init();
  }

  const api = {
    init,
    track: dispatchEvent,
    trackPageView,
    getSanitizedPageMeta,
    sanitizeParams,
    optOut,
    optIn,
    isOptedOut,
    getMeasurementId: () => activeMeasurementId
  };

  root.InvoiceMateAnalytics = api;

  if (typeof document !== 'undefined') {
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', bindAutoInteractions);
    } else {
      bindAutoInteractions();
    }
    init();
  }

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
