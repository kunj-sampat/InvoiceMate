// js/layout.js
// Global Invoza layout script: User state, avatar initials, navigation, and shortcuts

document.addEventListener('DOMContentLoaded', () => {
  const userName = localStorage.getItem('userName') || 'User';

  // Set sidebar username
  const sidebarUserName = document.getElementById('sidebar-user-name');
  if (sidebarUserName) sidebarUserName.textContent = userName;

  // Set sidebar user avatar initials (top-right header slot hosts MateAI logo)
  const initials = getInitials(userName);
  const sidebarAvatar = document.getElementById('sidebar-user-avatar');
  if (sidebarAvatar) sidebarAvatar.textContent = initials;

  // Active navigation link highlighting
  const currentPath = window.location.pathname.split('/').pop() || 'index.html';
  const navLinks = document.querySelectorAll('.invoza-nav-item a, .sidebar-nav a');
  navLinks.forEach(link => {
    const href = link.getAttribute('href');
    const parentLi = link.closest('.invoza-nav-item');
    if (href && (href === currentPath || window.location.pathname.endsWith(href))) {
      if (parentLi) parentLi.classList.add('active');
      link.classList.add('active');
    } else {
      if (parentLi) parentLi.classList.remove('active');
      link.classList.remove('active');
    }
  });

  // Logout button handler
  const logoutBtn = document.getElementById('logout-link');
  if (logoutBtn) {
    logoutBtn.addEventListener('click', (e) => {
      e.preventDefault();
      if (typeof logout === 'function') {
        logout();
      } else {
        if (typeof window.clearAuthSessionStorage === 'function') {
          window.clearAuthSessionStorage();
        } else {
          ['token', 'userName', 'userEmail', 'businessName', 'userLogo', 'userSignature', 'userUpiId', 'bizSettings', 'invoza_session_uid', 'invoza_cmd_recent_v1']
            .forEach(k => localStorage.removeItem(k));
        }
        sessionStorage.clear();
        window.location.href = 'login.html';
      }
    });
  }

  // Global Command Palette (Ctrl+K / Cmd+K / '/')
  initCommandPalette();
  // Global AI Financial Copilot Drawer (Ctrl+J / Cmd+J)
  initAiCopilotDrawer();

  // Active-tab keepalive: keeps cloud container & DB pool warm only while user actively views the app
  if (!window.__invozaKeepaliveInit) {
    window.__invozaKeepaliveInit = true;
    const base = typeof API_BASE_URL !== 'undefined' ? API_BASE_URL : '';
    setInterval(() => {
      if (document.visibilityState === 'visible') {
        fetch(`${base}/api/public/health`, { method: 'GET', cache: 'no-store' }).catch(() => {});
      }
    }, 240000);
  }

  // Notification Bell Popover Handler
  const bellBtns = document.querySelectorAll('.invoza-circle-btn[title="Notifications"], button[title="Notifications"]');
  bellBtns.forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.stopPropagation();
      let popover = document.getElementById('invoza-notif-popover');
      if (!popover) {
        popover = document.createElement('div');
        popover.id = 'invoza-notif-popover';
        popover.className = 'invoza-notifications-popover';
        const container = btn.closest('.invoza-header-tools') || btn.parentElement;
        container.appendChild(popover);
      }

      const isOpen = popover.classList.contains('active');
      if (isOpen) {
        popover.classList.remove('active');
      } else {
        renderNotificationsPopover(popover);
        popover.classList.add('active');
        const dot = btn.querySelector('.invoza-notification-dot');
        if (dot) dot.style.display = 'none';
      }
    });
  });

  // Close notifications on click outside
  document.addEventListener('click', (e) => {
    const popover = document.getElementById('invoza-notif-popover');
    if (popover && popover.classList.contains('active') && !popover.contains(e.target)) {
      popover.classList.remove('active');
    }
  });

  // -------------------------------------------------------
  // MOBILE SIDEBAR TOGGLE — Inject hamburger & overlay
  // -------------------------------------------------------
  initMobileSidebarToggle();
});

function renderNotificationsPopover(popover) {
  popover.innerHTML = `
    <div class="invoza-notif-header">
      <h4>Notifications</h4>
      <button class="invoza-notif-mark-read" id="notif-mark-read-btn">Mark all read</button>
    </div>
    <div class="invoza-notif-list">
      <a href="invoices.html" class="invoza-notif-item">
        <div class="invoza-notif-icon alert">
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><circle cx="12" cy="12" r="10"></circle><line x1="12" y1="8" x2="12" y2="12"></line><line x1="12" y1="16" x2="12.01" y2="16"></line></svg>
        </div>
        <div class="invoza-notif-body">
          <div class="invoza-notif-title">Invoice reminders &amp; receivables</div>
          <div class="invoza-notif-time">Follow up with clients via WhatsApp</div>
        </div>
      </a>
      <a href="reports.html" class="invoza-notif-item">
        <div class="invoza-notif-icon success">
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"></path><polyline points="14 2 14 8 20 8"></polyline><line x1="16" y1="13" x2="8" y2="13"></line><line x1="16" y1="17" x2="8" y2="17"></line></svg>
        </div>
        <div class="invoza-notif-body">
          <div class="invoza-notif-title">Quarterly GSTR-1 ready</div>
          <div class="invoza-notif-time">Ready for Chartered Accountant CSV export</div>
        </div>
      </a>
      <a href="settings.html" class="invoza-notif-item">
        <div class="invoza-notif-icon info">
          <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5"><rect x="3" y="3" width="7" height="7"></rect><rect x="14" y="3" width="7" height="7"></rect><rect x="14" y="14" width="7" height="7"></rect><rect x="3" y="14" width="7" height="7"></rect></svg>
        </div>
        <div class="invoza-notif-body">
          <div class="invoza-notif-title">Dynamic UPI QR Code active</div>
          <div class="invoza-notif-time">Scan-to-pay enabled on all invoices</div>
        </div>
      </a>
    </div>
  `;

  const markBtn = popover.querySelector('#notif-mark-read-btn');
  if (markBtn) {
    markBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      const list = popover.querySelector('.invoza-notif-list');
      if (list) {
        list.innerHTML = `
          <div style="text-align:center; padding:24px 10px; color:#64748b; font-size:13px;">
            <div style="font-size:22px; color:#10b981; margin-bottom:6px;">&#10003;</div>
            All caught up! No unread notifications.
          </div>
        `;
      }
    });
  }
}

function getInitials(name) {
  if (!name) return 'U';
  const parts = name.trim().split(' ');
  if (parts.length >= 2) {
    return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
  }
  return name.substring(0, 2).toUpperCase();
}

// --- Global Command Palette (Ctrl+K / Cmd+K / '/') ---
function initCommandPalette() {
  const isMac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/i.test(navigator.platform || navigator.userAgent || '');
  const shortcutLabel = isMac ? '⌘K' : 'Ctrl K';

  // Update sidebar/dashboard search badge & wire triggers
  document.querySelectorAll('.invoza-search-kbd').forEach(el => {
    el.textContent = shortcutLabel;
    el.style.width = 'auto';
    el.style.padding = '2px 6px';
    el.style.fontSize = '10px';
  });

  const triggerInputs = [
    document.getElementById('sidebar-search-input'),
    document.getElementById('dash-search-input')
  ].filter(Boolean);

  // Inject Command Palette overlay once per page
  let overlay = document.getElementById('invoza-cmd-palette-overlay');
  if (!overlay) {
    overlay = document.createElement('div');
    overlay.id = 'invoza-cmd-palette-overlay';
    overlay.className = 'cmd-palette-overlay';
    overlay.setAttribute('role', 'dialog');
    overlay.setAttribute('aria-modal', 'true');
    overlay.setAttribute('aria-label', 'Global Command Palette');
    overlay.innerHTML = `
      <div class="cmd-palette-modal">
        <div class="cmd-palette-header">
          <span class="cmd-palette-search-icon">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"></circle><line x1="21" y1="21" x2="16.65" y2="16.65"></line></svg>
          </span>
          <input type="text" id="cmd-palette-input" class="cmd-palette-input" placeholder="Search invoices, clients, products, or type a command..." autocomplete="off" spellcheck="false">
          <button type="button" id="cmd-palette-clear" class="cmd-palette-clear" aria-label="Clear search">&times;</button>
          <span class="cmd-palette-kbd">ESC</span>
        </div>
        <div class="cmd-palette-body" id="cmd-palette-body"></div>
        <div class="cmd-palette-footer">
          <div class="cmd-palette-hints">
            <span><kbd class="cmd-palette-kbd">&uarr;&darr;</kbd> Navigate</span>
            <span><kbd class="cmd-palette-kbd">&crarr;</kbd> Open</span>
            <span><kbd class="cmd-palette-kbd">ESC</kbd> Close</span>
          </div>
          <div><kbd class="cmd-palette-kbd">${shortcutLabel}</kbd> or <kbd class="cmd-palette-kbd">/</kbd> anytime</div>
        </div>
      </div>
    `;
    document.body.appendChild(overlay);
  }

  const input = document.getElementById('cmd-palette-input');
  const body = document.getElementById('cmd-palette-body');
  const clearBtn = document.getElementById('cmd-palette-clear');

  const RECENT_KEY = 'invoza_cmd_recent_v1';
  const searchCache = new Map();
  let activeIndex = 0;
  let renderedItems = [];
  let searchDebounce = null;
  let currentRequestToken = 0;

  const quickActions = [
    { id: 'act-new-inv', title: 'Create New Invoice', sub: 'Draft a GST-compliant invoice with UPI QR', url: 'create-invoice.html', badge: 'Action', icon: 'plus', tags: 'add new invoice bill create' },
    { id: 'act-new-est', title: 'Create New Estimate', sub: 'Draft a quotation or proposal for a client', url: 'create-estimate.html', badge: 'Action', icon: 'file-plus', tags: 'quote proposal estimate new' },
    { id: 'act-pay', title: 'Record Payment', sub: 'Log a payment against an open invoice', url: 'payments.html', badge: 'Action', icon: 'card', tags: 'pay collection receive money' },
    { id: 'act-exp', title: 'Add Business Expense', sub: 'Record operational spending & ITC', url: 'expenses.html', badge: 'Action', icon: 'receipt', tags: 'expense cost spend' },
    { id: 'act-cust', title: 'Add New Client', sub: 'Save a customer profile & GSTIN', url: 'customers.html', badge: 'Action', icon: 'user-plus', tags: 'client buyer customer party' },
    { id: 'act-prod', title: 'Add Product / Service', sub: 'Add catalog item with HSN & stock tracking', url: 'products.html', badge: 'Action', icon: 'box', tags: 'product item inventory sku' },
    { id: 'act-export-csv', title: 'Export All Invoices (Excel)', sub: 'Download branded green & white Excel ledger', action: 'exportInvoicesCsv', badge: 'Export', icon: 'download', tags: 'export download excel xlsx csv backup invoices' }
  ];

  const navPages = [
    { id: 'nav-dash', title: 'Dashboard', sub: 'Overview, revenue trends & KPIs', url: 'dashboard.html', badge: 'Page', icon: 'grid', tags: 'home metrics stats overview' },
    { id: 'nav-inv', title: 'Invoices', sub: 'Manage, bulk-action & dispatch invoices', url: 'invoices.html', badge: 'Page', icon: 'doc', tags: 'bills receivables credit notes' },
    { id: 'nav-est', title: 'Estimates', sub: 'Manage quotations & convert to invoice', url: 'estimates.html', badge: 'Page', icon: 'check-doc', tags: 'quotes proposals' },
    { id: 'nav-pay', title: 'Payments', sub: 'Payment collections & transaction history', url: 'payments.html', badge: 'Page', icon: 'card', tags: 'collections upi cash bank' },
    { id: 'nav-exp', title: 'Expenses', sub: 'Expense tracker & net profit summary', url: 'expenses.html', badge: 'Page', icon: 'receipt', tags: 'outflows costs profit' },
    { id: 'nav-stmt', title: 'Customer Statements', sub: 'Generate party ledger & account statements', url: 'customer-statement.html', badge: 'Page', icon: 'list', tags: 'ledger account statement' },
    { id: 'nav-prod', title: 'Product Catalog', sub: 'Products, services, pricing & stock', url: 'products.html', badge: 'Page', icon: 'box', tags: 'items inventory catalog' },
    { id: 'nav-stock', title: 'Low Stock Radar', sub: 'Monitor low-stock alerts & movements', url: 'stocks.html', badge: 'Page', icon: 'alert', tags: 'inventory stock radar' },
    { id: 'nav-rec', title: 'Recurring Invoices', sub: 'Automated recurring billing schedules', url: 'recurring.html', badge: 'Page', icon: 'repeat', tags: 'subscriptions auto bill' },
    { id: 'nav-cust', title: 'Clients', sub: 'Customer directory & balances', url: 'customers.html', badge: 'Page', icon: 'users', tags: 'customers buyers contacts' },
    { id: 'nav-rep', title: 'GST & Reports', sub: 'AR aging, GSTR-1 & CA reports', url: 'reports.html', badge: 'Page', icon: 'chart', tags: 'tax gstr gst aging analytics' },
    { id: 'nav-ai', title: 'MateAI Financial Copilot', sub: 'Open live AI financial insights & assistant', action: 'openAiCopilot', badge: 'AI', icon: 'spark', tags: 'ai grok copilot assistant' },
    { id: 'nav-set', title: 'Settings & Branding', sub: 'Business profile, logo, bank & UPI QR', url: 'settings.html', badge: 'Page', icon: 'gear', tags: 'profile bank upi logo password' }
  ];

  function esc(str) {
    if (str === null || str === undefined) return '';
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function highlightMatch(text, q) {
    const safe = esc(text);
    if (!q) return safe;
    const escapedQ = q.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    try {
      return safe.replace(new RegExp(`(${escapedQ})`, 'ig'), '<mark>$1</mark>');
    } catch (e) {
      return safe;
    }
  }

  function iconSvg(kind) {
    const icons = {
      plus: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"><line x1="12" y1="5" x2="12" y2="19"></line><line x1="5" y1="12" x2="19" y2="12"></line></svg>',
      'file-plus': '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"></path><polyline points="14 2 14 8 20 8"></polyline><line x1="12" y1="18" x2="12" y2="12"></line><line x1="9" y1="15" x2="15" y2="15"></line></svg>',
      doc: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"></path><polyline points="14 2 14 8 20 8"></polyline><line x1="16" y1="13" x2="8" y2="13"></line><line x1="16" y1="17" x2="8" y2="17"></line></svg>',
      'check-doc': '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"></path><rect x="8" y="2" width="8" height="4" rx="1"></rect><path d="M9 14l2 2 4-4"></path></svg>',
      card: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="5" width="20" height="14" rx="2"></rect><line x1="2" y1="10" x2="22" y2="10"></line></svg>',
      receipt: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M4 2v20l2-1 2 1 2-1 2 1 2-1 2 1 2-1 2 1V2l-2 1-2-1-2 1-2-1-2 1-2-1-2 1-2-1z"></path><line x1="8" y1="9" x2="16" y2="9"></line><line x1="8" y1="13" x2="14" y2="13"></line></svg>',
      'user-plus': '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"></path><circle cx="8.5" cy="7" r="4"></circle><line x1="20" y1="8" x2="20" y2="14"></line><line x1="23" y1="11" x2="17" y2="11"></line></svg>',
      users: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"></path><circle cx="9" cy="7" r="4"></circle></svg>',
      box: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16z"></path></svg>',
      download: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"></path><polyline points="7 10 12 15 17 10"></polyline><line x1="12" y1="15" x2="12" y2="3"></line></svg>',
      grid: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="7" height="7"></rect><rect x="14" y="3" width="7" height="7"></rect><rect x="14" y="14" width="7" height="7"></rect><rect x="3" y="14" width="7" height="7"></rect></svg>',
      list: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><line x1="8" y1="6" x2="21" y2="6"></line><line x1="8" y1="12" x2="21" y2="12"></line><line x1="8" y1="18" x2="21" y2="18"></line><line x1="3" y1="6" x2="3.01" y2="6"></line><line x1="3" y1="12" x2="3.01" y2="12"></line><line x1="3" y1="18" x2="3.01" y2="18"></line></svg>',
      alert: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"></path></svg>',
      repeat: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polyline points="23 4 23 10 17 10"></polyline><polyline points="1 20 1 14 7 14"></polyline><path d="M3.51 9a9 9 0 0 1 14.85-3.36L23 10M1 14l4.64 4.36A9 9 0 0 0 20.49 15"></path></svg>',
      chart: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><line x1="18" y1="20" x2="18" y2="10"></line><line x1="12" y1="20" x2="12" y2="4"></line><line x1="6" y1="20" x2="6" y2="14"></line></svg>',
      spark: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2"></polygon></svg>',
      gear: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="3"></circle><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1 0 2.83 2 2 0 0 1-2.83 0l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-2 2 2 2 0 0 1-2-2v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83 0 2 2 0 0 1 0-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1-2-2 2 2 0 0 1 2-2h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 0-2.83 2 2 0 0 1 2.83 0l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 2-2 2 2 0 0 1 2 2v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 0 2 2 0 0 1 0 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 2 2 2 2 0 0 1-2 2h-.09a1.65 1.65 0 0 0-1.51 1z"></path></svg>',
      search: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="8"></circle><line x1="21" y1="21" x2="16.65" y2="16.65"></line></svg>'
    };
    return icons[kind] || icons.doc;
  }

  function getRecent() {
    try {
      const parsed = JSON.parse(localStorage.getItem(RECENT_KEY) || '[]');
      return Array.isArray(parsed) ? parsed : [];
    } catch (e) {
      return [];
    }
  }

  function saveRecent(item) {
    if (!item || !item.url) return;
    const list = getRecent().filter(r => r.url !== item.url);
    list.unshift({ title: item.title, sub: item.sub || '', url: item.url, icon: item.icon || 'doc', badge: item.badge || 'Recent' });
    try {
      localStorage.setItem(RECENT_KEY, JSON.stringify(list.slice(0, 4)));
    } catch (e) {}
  }

  async function runPaletteAction(actionName) {
    if (actionName === 'openAiCopilot') {
      if (typeof window.openAiCopilot === 'function') {
        window.openAiCopilot();
      }
      return;
    }
    if (actionName === 'exportInvoicesCsv') {
      const today = new Date().toISOString().split('T')[0];
      if (typeof downloadAuthenticatedFile === 'function') {
        await downloadAuthenticatedFile(
          '/api/export/invoices/xlsx',
          `InvoiceMate_Invoices_${today}.xlsx`,
          'Branded Invoices Excel downloaded!'
        );
      } else {
        try {
          const token = localStorage.getItem('token');
          const base = typeof API_BASE_URL !== 'undefined' ? API_BASE_URL : '';
          const res = await fetch(`${base}/api/export/invoices/xlsx`, {
            headers: token ? { Authorization: `Bearer ${token}` } : {}
          });
          if (!res.ok) throw new Error('Export failed');
          const blob = await res.blob();
          const url = URL.createObjectURL(blob);
          const a = document.createElement('a');
          a.href = url;
          a.download = `InvoiceMate_Invoices_${today}.xlsx`;
          document.body.appendChild(a);
          a.click();
          a.remove();
          URL.revokeObjectURL(url);
          if (typeof showToast === 'function') showToast('Invoices Excel exported!', 'success');
        } catch (err) {
          if (typeof showToast === 'function') showToast('Failed to export Excel', 'error');
        }
      }
    }
  }

  function executeItem(item) {
    closePalette();
    if (!item) return;
    if (item.action) {
      runPaletteAction(item.action);
      return;
    }
    if (item.url) {
      saveRecent(item);
      window.location.href = item.url;
    }
  }

  function formatAmt(val, currency = 'INR') {
    if (typeof formatCurrency === 'function') return formatCurrency(val || 0, currency);
    return '₹' + Number(val || 0).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  }

  function buildGroups(query, remoteData, isLoadingRemote) {
    const q = (query || '').trim().toLowerCase();
    const groups = [];

    if (!q) {
      const recents = getRecent();
      if (recents.length > 0) {
        groups.push({ title: 'Recent', items: recents });
      }
      groups.push({ title: 'Quick Actions', items: quickActions });

      if (remoteData && Array.isArray(remoteData.invoices) && remoteData.invoices.length > 0) {
        groups.push({
          title: 'Recent Invoices',
          items: remoteData.invoices.slice(0, 4).map(inv => ({
            title: inv.invoiceNumber || `INV-${inv.id}`,
            sub: `${inv.customerName || 'Client'} · ${inv.invoiceDate || ''}`,
            url: `invoice-detail.html?id=${inv.id}`,
            icon: 'doc',
            amount: formatAmt(inv.grandTotal, inv.currency || 'INR'),
            badge: inv.status || 'PENDING'
          }))
        });
      }

      groups.push({ title: 'Navigation', items: navPages.slice(0, 7) });
      return groups;
    }

    const matchLocal = (list) => list.filter(it =>
      it.title.toLowerCase().includes(q) ||
      (it.sub && it.sub.toLowerCase().includes(q)) ||
      (it.tags && it.tags.toLowerCase().includes(q))
    );

    const matchedActions = matchLocal(quickActions);
    const matchedNav = matchLocal(navPages);

    if (remoteData) {
      if (Array.isArray(remoteData.invoices) && remoteData.invoices.length > 0) {
        groups.push({
          title: 'Invoices',
          items: remoteData.invoices.map(inv => ({
            title: inv.invoiceNumber || `INV-${inv.id}`,
            sub: `${inv.customerName || 'Client'} · ${inv.invoiceDate || ''}`,
            url: `invoice-detail.html?id=${inv.id}`,
            icon: 'doc',
            amount: formatAmt(inv.grandTotal, inv.currency || 'INR'),
            badge: inv.status || 'PENDING'
          }))
        });
      }
      if (Array.isArray(remoteData.estimates) && remoteData.estimates.length > 0) {
        groups.push({
          title: 'Estimates',
          items: remoteData.estimates.map(est => ({
            title: est.invoiceNumber || `EST-${est.id}`,
            sub: `${est.customerName || 'Client'} · ${est.invoiceDate || ''}`,
            url: `invoice-detail.html?id=${est.id}`,
            icon: 'check-doc',
            amount: formatAmt(est.grandTotal, est.currency || 'INR'),
            badge: est.status || 'SENT'
          }))
        });
      }
      if (Array.isArray(remoteData.customers) && remoteData.customers.length > 0) {
        groups.push({
          title: 'Clients',
          items: remoteData.customers.map(c => ({
            title: c.name || 'Client',
            sub: [c.phone, c.email].filter(Boolean).join(' · ') || 'View statement & invoices',
            url: `customer-statement.html?customerId=${c.id}`,
            icon: 'users',
            badge: 'Statement'
          }))
        });
      }
      if (Array.isArray(remoteData.products) && remoteData.products.length > 0) {
        groups.push({
          title: 'Products & Services',
          items: remoteData.products.map(p => ({
            title: p.name || 'Product',
            sub: `${p.sku ? 'SKU: ' + p.sku + ' · ' : ''}${p.trackInventory ? 'Stock: ' + (p.stockQuantity ?? 0) : (p.category || 'Service')}`,
            url: `products.html?search=${encodeURIComponent(p.name || query)}`,
            icon: 'box',
            amount: formatAmt(p.price),
            badge: p.category || 'Product'
          }))
        });
      }
    }

    if (matchedActions.length > 0) groups.push({ title: 'Quick Actions', items: matchedActions });
    if (matchedNav.length > 0) groups.push({ title: 'Pages', items: matchedNav });

    if (q.length >= 2) {
      groups.push({
        title: isLoadingRemote ? 'Searching records...' : 'Filter Table',
        items: [{
          title: `Search invoices matching "${query.trim()}"`,
          sub: 'Open Invoices page filtered by this query',
          url: `invoices.html?search=${encodeURIComponent(query.trim())}`,
          icon: 'search',
          badge: 'Filter'
        }]
      });
    }

    return groups;
  }

  function renderPalette(query, remoteData = null, isLoadingRemote = false) {
    const q = (query || '').trim();
    clearBtn.classList.toggle('visible', q.length > 0);
    const groups = buildGroups(q, remoteData, isLoadingRemote);

    renderedItems = [];
    let html = '';

    groups.forEach(group => {
      if (!group.items || group.items.length === 0) return;
      html += `<div class="cmd-palette-group"><div class="cmd-palette-group-title"><span>${esc(group.title)}</span></div>`;
      group.items.forEach(item => {
        const idx = renderedItems.length;
        renderedItems.push(item);
        const badgeCls = typeof getStatusBadgeClass === 'function' && item.amount
          ? getStatusBadgeClass(item.badge)
          : '';
        html += `
          <div class="cmd-palette-item ${idx === activeIndex ? 'active' : ''}" data-cmd-idx="${idx}" role="option" aria-selected="${idx === activeIndex}">
            <div class="cmd-palette-item-icon">${iconSvg(item.icon)}</div>
            <div class="cmd-palette-item-meta">
              <div class="cmd-palette-item-title">${highlightMatch(item.title, q)}</div>
              <div class="cmd-palette-item-sub">${highlightMatch(item.sub || '', q)}</div>
            </div>
            <div class="cmd-palette-item-right">
              ${item.amount ? `<span class="cmd-palette-amount">${esc(item.amount)}</span>` : ''}
              ${item.badge ? `<span class="${badgeCls ? 'badge ' + badgeCls : 'cmd-palette-type-pill'}">${esc(item.badge)}</span>` : ''}
            </div>
          </div>
        `;
      });
      html += `</div>`;
    });

    if (renderedItems.length === 0) {
      html = `<div class="cmd-palette-empty">No results for "<strong>${esc(q)}</strong>"</div>`;
    }

    body.innerHTML = html;
    if (activeIndex >= renderedItems.length) activeIndex = 0;
    syncActiveHighlight();

    body.querySelectorAll('.cmd-palette-item').forEach(el => {
      el.addEventListener('mouseenter', () => {
        activeIndex = parseInt(el.dataset.cmdIdx, 10) || 0;
        syncActiveHighlight();
      });
      el.addEventListener('click', (e) => {
        e.preventDefault();
        const idx = parseInt(el.dataset.cmdIdx, 10);
        executeItem(renderedItems[idx]);
      });
    });
  }

  function syncActiveHighlight() {
    const els = body.querySelectorAll('.cmd-palette-item');
    els.forEach((el, idx) => {
      const isActive = idx === activeIndex;
      el.classList.toggle('active', isActive);
      el.setAttribute('aria-selected', isActive ? 'true' : 'false');
      if (isActive) el.scrollIntoView({ block: 'nearest' });
    });
  }

  async function fetchRemoteSearch(query) {
    const token = localStorage.getItem('token');
    if (!token || typeof apiRequest !== 'function') return null;
    const key = (query || '').trim().toLowerCase();
    const cached = searchCache.get(key);
    if (cached && (Date.now() - cached.ts) < 20000) {
      return cached.data;
    }
    const reqId = ++currentRequestToken;
    try {
      const data = await apiRequest('GET', `/api/search?q=${encodeURIComponent(query || '')}`);
      if (reqId === currentRequestToken && data) {
        searchCache.set(key, { ts: Date.now(), data });
        return data;
      }
    } catch (e) {
      return null;
    }
    return null;
  }

  async function triggerSearch(query) {
    const cached = searchCache.get((query || '').trim().toLowerCase());
    if (cached && (Date.now() - cached.ts) < 20000) {
      renderPalette(query, cached.data, false);
      return;
    }
    renderPalette(query, null, Boolean((query || '').trim()));
    const remote = await fetchRemoteSearch(query);
    if (overlay.classList.contains('open') && input.value === query) {
      renderPalette(query, remote, false);
    }
  }

  function openPalette(prefill = '') {
    activeIndex = 0;
    overlay.classList.add('open');
    document.body.style.overflow = 'hidden';
    if (prefill) input.value = prefill;
    setTimeout(() => {
      input.focus();
      input.setSelectionRange(input.value.length, input.value.length);
    }, 10);
    triggerSearch(input.value);
  }

  function closePalette() {
    overlay.classList.remove('open');
    document.body.style.overflow = '';
  }

  // Trigger from sidebar/dashboard search boxes
  triggerInputs.forEach(trig => {
    trig.addEventListener('click', (e) => {
      e.preventDefault();
      const val = trig.value || '';
      trig.value = '';
      trig.blur();
      openPalette(val);
    });
    trig.addEventListener('focus', () => {
      const val = trig.value || '';
      trig.value = '';
      trig.blur();
      openPalette(val);
    });
  });

  // Global keyboard shortcuts: Ctrl+K, Cmd+K, '/'
  document.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
      e.preventDefault();
      if (overlay.classList.contains('open')) closePalette();
      else openPalette();
      return;
    }
    if (e.key === '/' && !overlay.classList.contains('open')) {
      const ae = document.activeElement;
      const isTyping = ae && (ae.tagName === 'INPUT' || ae.tagName === 'TEXTAREA' || ae.tagName === 'SELECT' || ae.isContentEditable);
      if (!isTyping) {
        e.preventDefault();
        openPalette();
      }
      return;
    }
    if (e.key === 'Escape' && overlay.classList.contains('open')) {
      e.preventDefault();
      closePalette();
    }
  });

  overlay.addEventListener('click', (e) => {
    if (e.target === overlay) closePalette();
  });

  clearBtn.addEventListener('click', () => {
    input.value = '';
    activeIndex = 0;
    input.focus();
    triggerSearch('');
  });

  input.addEventListener('input', () => {
    activeIndex = 0;
    clearTimeout(searchDebounce);
    const val = input.value;
    // Immediately render local actions + cached remote, then refresh remote debounced
    const cached = searchCache.get(val.trim().toLowerCase());
    renderPalette(val, cached ? cached.data : null, Boolean(val.trim()));
    searchDebounce = setTimeout(() => {
      triggerSearch(val);
    }, 170);
  });

  input.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      if (renderedItems.length > 0) {
        activeIndex = (activeIndex + 1) % renderedItems.length;
        syncActiveHighlight();
      }
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      if (renderedItems.length > 0) {
        activeIndex = (activeIndex - 1 + renderedItems.length) % renderedItems.length;
        syncActiveHighlight();
      }
    } else if (e.key === 'Enter') {
      e.preventDefault();
      if (renderedItems[activeIndex]) {
        executeItem(renderedItems[activeIndex]);
      } else if (input.value.trim()) {
        closePalette();
        window.location.href = `invoices.html?search=${encodeURIComponent(input.value.trim())}`;
      }
    } else if (e.key === 'Escape') {
      e.preventDefault();
      closePalette();
    }
  });

  window.openCommandPalette = openPalette;
}

// ==========================================================================
// MOBILE SIDEBAR TOGGLE
// Automatically injects a hamburger button and overlay into every page
// ==========================================================================
function initMobileSidebarToggle() {
  const sidebar = document.querySelector('.invoza-sidebar');
  const topHeader = document.querySelector('.invoza-top-header');
  if (!sidebar || !topHeader) return;

  // Create overlay
  let overlay = document.getElementById('invoza-sidebar-overlay');
  if (!overlay) {
    overlay = document.createElement('div');
    overlay.id = 'invoza-sidebar-overlay';
    overlay.className = 'invoza-sidebar-overlay';
    document.body.appendChild(overlay);
  }

  // Create hamburger button
  let toggleBtn = document.getElementById('invoza-menu-toggle');
  if (!toggleBtn) {
    toggleBtn = document.createElement('button');
    toggleBtn.id = 'invoza-menu-toggle';
    toggleBtn.className = 'invoza-menu-toggle';
    toggleBtn.setAttribute('aria-label', 'Open navigation menu');
    toggleBtn.innerHTML = `
      <svg viewBox="0 0 24 24" fill="none">
        <line x1="3" y1="6" x2="21" y2="6"/>
        <line x1="3" y1="12" x2="21" y2="12"/>
        <line x1="3" y1="18" x2="21" y2="18"/>
      </svg>
    `;
    // Prepend to top header (before breadcrumb)
    topHeader.insertBefore(toggleBtn, topHeader.firstChild);
  }

  const openSidebar = () => {
    sidebar.classList.add('open');
    overlay.classList.add('active');
    document.body.style.overflow = 'hidden';
  };

  const closeSidebar = () => {
    sidebar.classList.remove('open');
    overlay.classList.remove('active');
    document.body.style.overflow = '';
  };

  toggleBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    if (sidebar.classList.contains('open')) {
      closeSidebar();
    } else {
      openSidebar();
    }
  });

  overlay.addEventListener('click', closeSidebar);

  // Close when a nav link is clicked on mobile
  sidebar.querySelectorAll('.invoza-nav-item a').forEach(link => {
    link.addEventListener('click', () => {
      if (window.innerWidth <= 768) closeSidebar();
    });
  });

  // Close on escape key
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && sidebar.classList.contains('open')) {
      closeSidebar();
    }
  });
}

window.initMobileSidebarToggle = initMobileSidebarToggle;

// ==========================================================================
// AI FINANCIAL COPILOT CHATBOT WIDGET (Ctrl+. / Cmd+. across all pages)
// ==========================================================================
function initAiCopilotDrawer() {
  const token = localStorage.getItem('token');
  if (!token) return; // Only active inside authenticated workspace

  const isMac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/i.test(navigator.platform || navigator.userAgent || '');
  const kbdText = isMac ? '⌘.' : 'Ctrl .';
  const userEmail = localStorage.getItem('userEmail') || 'default';
  const STORAGE_KEY = `invoza_chat_history_${userEmail}`;
  const DAY_MS = 24 * 60 * 60 * 1000;

  // Replace unused top-right user initials badge with the sticky MateAI logo button across all pages
  let headerLauncher = document.getElementById('invoza-ai-header-btn');
  if (!headerLauncher) {
    headerLauncher = document.createElement('button');
    headerLauncher.id = 'invoza-ai-header-btn';
    headerLauncher.className = 'mateai-header-launcher';
    headerLauncher.type = 'button';
    headerLauncher.title = `MateAI (${kbdText})`;
    headerLauncher.setAttribute('aria-label', 'Open MateAI');
    headerLauncher.innerHTML = `<img src="assets/mateai-logo.png?v=2" alt="MateAI">`;

    const headerAvatar = document.getElementById('header-user-avatar');
    if (headerAvatar && headerAvatar.parentNode) {
      headerAvatar.replaceWith(headerLauncher);
    } else {
      const tools = document.querySelector('.invoza-header-tools');
      if (tools) tools.appendChild(headerLauncher);
    }
  }

  // Floating Gemini-inspired MateAI popup widget
  let backdrop = document.getElementById('invoza-copilot-backdrop');
  if (!backdrop) {
    backdrop = document.createElement('div');
    backdrop.id = 'invoza-copilot-backdrop';
    backdrop.className = 'ai-copilot-backdrop';
    backdrop.innerHTML = `
      <aside class="ai-copilot-drawer" role="dialog" aria-modal="true" aria-label="MateAI Chatbot">
        <div class="ai-copilot-header">
          <div class="ai-copilot-brand-row">
            <div class="ai-copilot-bot-avatar">
              <img src="assets/mateai-logo.png?v=2" alt="MateAI" class="mateai-header-logo">
            </div>
            <div class="mateai-title-stack">
              <span class="mateai-title-name">MateAI</span>
              <span class="ai-copilot-status-line" id="mateai-status-pill">
                <span class="ai-online-dot"></span>
                <span id="mateai-status-text">Online</span>
              </span>
            </div>
          </div>
          <div class="gemini-header-actions">
            <button type="button" id="copilot-clear-btn" class="gemini-icon-btn" title="Start a new chat">
              <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 5v14M5 12h14"/></svg>
              <span>New chat</span>
            </button>
            <button type="button" id="copilot-close-btn" class="gemini-icon-btn round" aria-label="Close MateAI">&times;</button>
          </div>
        </div>
        <div class="ai-copilot-messages" id="copilot-messages"></div>
        <div class="ai-copilot-chips is-hidden" id="copilot-chips">
          <button type="button" class="ai-copilot-chip" data-q="Who owes me money right now?">Who owes me?</button>
          <button type="button" class="ai-copilot-chip" data-q="Summarize my revenue, expenses, and net profit.">Profit summary</button>
          <button type="button" class="ai-copilot-chip" data-q="Which invoices are overdue or pending action?">Overdue bills</button>
          <button type="button" class="ai-copilot-chip" data-q="Are any tracked products running low on stock?">Stock check</button>
        </div>
        <div class="ai-rate-lock-banner" id="mateai-lock-banner" style="display:none;" role="status"></div>
        <div class="ai-copilot-composer-wrap">
          <form class="ai-copilot-input-row" id="copilot-form">
            <input type="text" id="copilot-input" placeholder="Ask MateAI anything..." autocomplete="off">
            <button type="submit" id="copilot-send-btn" class="ai-copilot-send-btn" aria-label="Send message">
              <svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"><line x1="22" y1="2" x2="11" y2="13"></line><polygon points="22 2 15 22 11 13 2 9 22 2"></polygon></svg>
            </button>
          </form>
          <div class="gemini-composer-hint">Ctrl + . to toggle &bull; Financial insights from your live InvoiceMate data</div>
        </div>
      </aside>
    `;
    document.body.appendChild(backdrop);
  }

  const messagesEl = document.getElementById('copilot-messages');
  const chipsEl = document.getElementById('copilot-chips');
  const lockBannerEl = document.getElementById('mateai-lock-banner');
  const statusPillEl = document.getElementById('mateai-status-pill');
  const statusTextEl = document.getElementById('mateai-status-text');
  const inputEl = document.getElementById('copilot-input');
  const sendBtn = document.getElementById('copilot-send-btn');
  let lockTimerId = null;

  function syncLockUi() {
    const lock = typeof window.getAiRateLock === 'function' ? window.getAiRateLock() : null;
    if (!lock) {
      if (lockTimerId) { clearInterval(lockTimerId); lockTimerId = null; }
      headerLauncher?.classList.remove('is-locked');
      statusPillEl?.classList.remove('is-locked');
      if (statusTextEl) statusTextEl.textContent = 'Online';
      if (lockBannerEl) { lockBannerEl.style.display = 'none'; lockBannerEl.innerHTML = ''; }
      if (inputEl) {
        inputEl.disabled = false;
        inputEl.placeholder = 'Ask MateAI anything...';
      }
      if (sendBtn) sendBtn.disabled = false;
      document.querySelectorAll('.gemini-prompt-card, #copilot-chips .ai-copilot-chip').forEach(b => { b.disabled = false; });
      return false;
    }

    const countdown = typeof window.formatAiCountdown === 'function' ? window.formatAiCountdown(lock.resetAtMs) : 'soon';
    headerLauncher?.classList.add('is-locked');
    statusPillEl?.classList.add('is-locked');
    if (statusTextEl) statusTextEl.textContent = `Locked · ${countdown}`;
    if (lockBannerEl) {
      lockBannerEl.style.display = 'flex';
      lockBannerEl.innerHTML = `
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" style="flex-shrink:0;margin-top:2px;"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
        <div>
          <strong>MateAI Limit Reached — AI Features Locked</strong>
          <div>Will automatically unlock at <strong>${escHtml(lock.resetAtDisplay)}</strong> (resets in <strong>${escHtml(countdown)}</strong>).</div>
        </div>
      `;
    }
    if (inputEl) {
      inputEl.disabled = true;
      inputEl.placeholder = `Locked until ${lock.resetAtDisplay}...`;
    }
    if (sendBtn) sendBtn.disabled = true;
    document.querySelectorAll('.gemini-prompt-card, #copilot-chips .ai-copilot-chip').forEach(b => { b.disabled = true; });

    if (!lockTimerId) {
      lockTimerId = setInterval(() => {
        if (!syncLockUi()) {
          window.clearAiRateLock?.();
        }
      }, 1000);
    }
    return true;
  }

  window.addEventListener('invoza:ai-lock-changed', syncLockUi);

  function escHtml(s) {
    if (s === null || s === undefined) return '';
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  }

  function loadStoredMessages() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      const arr = raw ? JSON.parse(raw) : [];
      return Array.isArray(arr) ? arr : [];
    } catch (e) {
      return [];
    }
  }

  function saveStoredMessages(list) {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(list.slice(-40)));
    } catch (e) {}
  }

  function formatDateBadge(ts) {
    const d = new Date(ts);
    const today = new Date();
    const yesterday = new Date(Date.now() - DAY_MS);
    const sameDay = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
    if (sameDay(d, today)) return 'Today';
    if (sameDay(d, yesterday)) return 'Yesterday';
    return d.toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });
  }

  function formatTimeOnly(ts) {
    return new Date(ts).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit' });
  }

  function needsDateSeparator(prevTs, currTs) {
    if (!prevTs) return true;
    if (Math.abs(currTs - prevTs) >= DAY_MS) return true;
    const a = new Date(prevTs);
    const b = new Date(currTs);
    return a.getFullYear() !== b.getFullYear() || a.getMonth() !== b.getMonth() || a.getDate() !== b.getDate();
  }

  function renderBotInnerHtml(msg) {
    let html = `<div>${escHtml(msg.content).replace(/\n/g, '<br>')}</div>`;
    if (Array.isArray(msg.highlights) && msg.highlights.length > 0) {
      html += `<ul class="ai-msg-highlights">` + msg.highlights.map(h => `<li>${escHtml(h)}</li>`).join('') + `</ul>`;
    }
    if (Array.isArray(msg.actions) && msg.actions.length > 0) {
      html += `<div class="ai-msg-actions">` + msg.actions
        .filter(a => a && a.url && a.label)
        .map(a => `<a class="ai-msg-action-link" href="${escHtml(a.url)}">${escHtml(a.label)} &rarr;</a>`)
        .join('') + `</div>`;
    }
    html += `<span class="ai-msg-time">${formatTimeOnly(msg.ts || Date.now())}</span>`;
    return html;
  }

  function createBotRow(msg, animate) {
    const row = document.createElement('div');
    row.className = 'ai-msg-bot-row' + (animate ? ' animate-in' : '');
    row.innerHTML = `
      <div class="ai-msg-bot-avatar"><img src="assets/mateai-logo.png?v=2" alt="MateAI"></div>
      <div class="ai-msg-bot-content">${renderBotInnerHtml(msg)}</div>
    `;
    return row;
  }

  function renderWelcomeState() {
    const rawName = String(localStorage.getItem('userName') || 'there').trim();
    const firstName = escHtml(rawName.split(/\s+/)[0] || 'there');
    const welcome = document.createElement('div');
    welcome.className = 'gemini-welcome-wrap';
    welcome.id = 'gemini-welcome-state';
    welcome.innerHTML = `
      <div class="gemini-welcome-hero">
        <div class="gemini-welcome-emblem"><img src="assets/mateai-logo.png?v=2" alt="MateAI"></div>
        <h2 class="gemini-greeting-title">Hello, ${firstName}</h2>
        <p class="gemini-greeting-sub">How can I help with your business today?</p>
      </div>
      <div class="gemini-prompt-grid">
        <button type="button" class="gemini-prompt-card" data-q="Who owes me money right now?">
          <span class="gemini-prompt-icon"><svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M9 9h6M9 12h4.5a2 2 0 0 1 0 4H9l5 4"/></svg></span>
          <span class="gemini-prompt-label">Who owes me money right now?</span>
        </button>
        <button type="button" class="gemini-prompt-card" data-q="Summarize my revenue, expenses, and net profit.">
          <span class="gemini-prompt-icon"><svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><path d="M3 3v18h18"/><path d="M18 9l-5 5-4-4-3 3"/></svg></span>
          <span class="gemini-prompt-label">Summarize profit &amp; cashflow</span>
        </button>
        <button type="button" class="gemini-prompt-card" data-q="Which invoices are overdue or pending action?">
          <span class="gemini-prompt-icon"><svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg></span>
          <span class="gemini-prompt-label">Check overdue invoices</span>
        </button>
        <button type="button" class="gemini-prompt-card" data-q="Are any tracked products running low on stock?">
          <span class="gemini-prompt-icon"><svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><path d="M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16z"/></svg></span>
          <span class="gemini-prompt-label">Inspect low stock items</span>
        </button>
      </div>
    `;
    welcome.querySelectorAll('.gemini-prompt-card').forEach(card => {
      card.addEventListener('click', () => sendQuestion(card.dataset.q || ''));
    });
    return welcome;
  }

  function renderAllMessages() {
    if (!messagesEl) return;
    const list = loadStoredMessages();
    messagesEl.innerHTML = '';

    if (list.length === 0) {
      if (chipsEl) chipsEl.classList.add('is-hidden');
      messagesEl.appendChild(renderWelcomeState());
      syncLockUi();
      return;
    }

    if (chipsEl) chipsEl.classList.remove('is-hidden');
    let lastTs = null;
    list.forEach(msg => {
      const ts = Number(msg.ts || Date.now());
      if (needsDateSeparator(lastTs, ts)) {
        const div = document.createElement('div');
        div.className = 'ai-chat-date-divider';
        div.innerHTML = `<span>${formatDateBadge(ts)}</span>`;
        messagesEl.appendChild(div);
      }
      lastTs = ts;

      if (msg.role === 'user') {
        const el = document.createElement('div');
        el.className = 'ai-msg-user';
        el.innerHTML = `<div>${escHtml(msg.content).replace(/\n/g, '<br>')}</div><span class="ai-msg-time">${formatTimeOnly(ts)}</span>`;
        messagesEl.appendChild(el);
      } else {
        messagesEl.appendChild(createBotRow(msg, false));
      }
    });
    messagesEl.scrollTop = messagesEl.scrollHeight;
    syncLockUi();
  }

  async function refreshAiStatusLock() {
    if (typeof apiRequest !== 'function') return;
    try {
      await apiRequest('GET', '/api/ai/status');
    } catch (e) {}
    syncLockUi();
  }

  syncLockUi();

  function openCopilot() {
    backdrop.classList.add('open');
    headerLauncher?.classList.add('is-active');
    renderAllMessages();
    syncLockUi();
    refreshAiStatusLock();
    setTimeout(() => { if (!inputEl?.disabled) inputEl?.focus(); }, 60);
  }

  function closeCopilot() {
    backdrop.classList.remove('open');
    headerLauncher?.classList.remove('is-active');
  }

  headerLauncher?.addEventListener('click', () => {
    if (backdrop.classList.contains('open')) closeCopilot();
    else openCopilot();
  });
  document.getElementById('btn-open-copilot')?.addEventListener('click', openCopilot);
  document.getElementById('copilot-close-btn')?.addEventListener('click', closeCopilot);

  document.getElementById('copilot-clear-btn')?.addEventListener('click', () => {
    localStorage.removeItem(STORAGE_KEY);
    renderAllMessages();
    inputEl?.focus();
  });

  // Ergonomic Ctrl+. (Cmd+. on Mac) — avoids Chrome's Ctrl+J Downloads shortcut
  document.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === '.') {
      e.preventDefault();
      if (backdrop.classList.contains('open')) closeCopilot();
      else openCopilot();
    } else if (e.key === 'Escape' && backdrop.classList.contains('open')) {
      closeCopilot();
    }
  });

  async function sendQuestion(q) {
    if (syncLockUi()) return;
    const question = (q || '').trim();
    if (!question || typeof apiRequest !== 'function') return;

    const welcomeNode = document.getElementById('gemini-welcome-state');
    if (welcomeNode) welcomeNode.remove();
    if (chipsEl) chipsEl.classList.remove('is-hidden');

    const history = loadStoredMessages();
    const userTs = Date.now();
    const prevTs = history.length > 0 ? Number(history[history.length - 1].ts || 0) : null;
    if (needsDateSeparator(prevTs, userTs)) {
      const div = document.createElement('div');
      div.className = 'ai-chat-date-divider';
      div.innerHTML = `<span>${formatDateBadge(userTs)}</span>`;
      messagesEl.appendChild(div);
    }

    const userMsg = { role: 'user', content: question, ts: userTs };
    history.push(userMsg);
    saveStoredMessages(history);

    const userBubble = document.createElement('div');
    userBubble.className = 'ai-msg-user animate-in';
    userBubble.innerHTML = `<div>${escHtml(question).replace(/\n/g, '<br>')}</div><span class="ai-msg-time">${formatTimeOnly(userTs)}</span>`;
    messagesEl.appendChild(userBubble);

    const loadingRow = document.createElement('div');
    loadingRow.className = 'ai-msg-bot-row animate-in';
    loadingRow.innerHTML = `
      <div class="ai-msg-bot-avatar is-thinking"><img src="assets/mateai-logo.png?v=2" alt="MateAI"></div>
      <div class="ai-msg-bot-content">
        <div class="gemini-shimmer-stack" aria-label="MateAI is thinking">
          <div class="gemini-shimmer-bar"></div>
          <div class="gemini-shimmer-bar"></div>
          <div class="gemini-shimmer-bar"></div>
        </div>
      </div>
    `;
    messagesEl.appendChild(loadingRow);
    messagesEl.scrollTo({ top: messagesEl.scrollHeight, behavior: 'smooth' });

    if (sendBtn) sendBtn.disabled = true;

    try {
      const recentTurns = history.slice(-6).map(m => ({ role: m.role, content: m.content }));
      const res = await apiRequest('POST', '/api/ai/copilot', {
        question,
        history: recentTurns
      });

      const botMsg = {
        role: 'assistant',
        content: res?.answer || res?.error || 'Could not compute response.',
        highlights: Array.isArray(res?.highlights) ? res.highlights : [],
        actions: Array.isArray(res?.actions) ? res.actions : [],
        ts: Date.now()
      };

      const updated = loadStoredMessages();
      updated.push(botMsg);
      saveStoredMessages(updated);
      loadingRow.querySelector('.ai-msg-bot-avatar')?.classList.remove('is-thinking');
      const contentEl = loadingRow.querySelector('.ai-msg-bot-content');
      if (contentEl) {
        contentEl.style.animation = 'geminiFloatIn 0.26s cubic-bezier(0.16, 1, 0.3, 1)';
        contentEl.innerHTML = renderBotInnerHtml(botMsg);
      }
    } catch (err) {
      loadingRow.querySelector('.ai-msg-bot-avatar')?.classList.remove('is-thinking');
      const contentEl = loadingRow.querySelector('.ai-msg-bot-content');
      if (contentEl) {
        if (err?.status === 429 || err?.data?.aiLocked) {
          syncLockUi();
          contentEl.innerHTML = `<div class="ai-locked-msg-card"><strong>MateAI Limit Reached</strong><div style="margin-top:4px;">${escHtml(err.message)}</div></div>`;
        } else {
          contentEl.innerHTML = `<span style="color:#dc2626;">${escHtml(err.message || 'Assistant unavailable right now.')}</span>`;
        }
      }
    } finally {
      if (!syncLockUi() && sendBtn) sendBtn.disabled = false;
      messagesEl.scrollTo({ top: messagesEl.scrollHeight, behavior: 'smooth' });
    }
  }

  document.getElementById('copilot-form')?.addEventListener('submit', (e) => {
    e.preventDefault();
    const q = inputEl.value;
    inputEl.value = '';
    sendQuestion(q);
  });

  document.querySelectorAll('#copilot-chips .ai-copilot-chip').forEach(chip => {
    chip.addEventListener('click', () => {
      sendQuestion(chip.dataset.q || chip.textContent);
    });
  });

  window.openAiCopilot = openCopilot;
}
