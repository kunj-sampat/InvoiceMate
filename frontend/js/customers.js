// js/customers.js — Clients & Customers Management

function escapeHtml(str) {
  if (!str) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;');
}

function formatCurrency(amount) {
  if (typeof window.formatCurrency === 'function' && window.formatCurrency !== formatCurrency) {
    return window.formatCurrency(amount);
  }
  return '₹' + Number(amount || 0).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function getStatusBadgeClass(status) {
  switch ((status || '').toUpperCase()) {
    case 'PAID': return 'badge-success';
    case 'OVERDUE': return 'badge-danger';
    case 'PARTIALLY_PAID': return 'badge-warning';
    case 'DRAFT': return 'badge-secondary';
    default: return 'badge-info';
  }
}

let debounceTimer;
let editingCustomerId = null;
let currentCustPage = 0;
let custPageSize = 10;
let lastCustomersPaged = null;
let lastViewedCustomer = null;
let lastViewedCustomerInvoices = null;
const customerRiskMap = new Map();

function fmtCustCurrency(inrVal) {
  return typeof formatDisplayCurrency === 'function'
    ? formatDisplayCurrency(inrVal)
    : formatCurrency(inrVal);
}

document.addEventListener('DOMContentLoaded', () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      if (lastCustomersPaged) renderCustomersTable(lastCustomersPaged, document.getElementById('customer-search')?.value || '');
      if (lastViewedCustomer) renderCustomerDetailCard(lastViewedCustomer, lastViewedCustomerInvoices);
    }, '.invoza-page-header .invoza-toolbar-actions');
  }
  loadCustomers();
  loadPortfolioRiskMap();

  const searchInput = document.getElementById('customer-search');
  if (searchInput) {
    searchInput.addEventListener('input', () => {
      clearTimeout(debounceTimer);
      debounceTimer = setTimeout(() => {
        currentCustPage = 0;
        loadCustomers(searchInput.value);
      }, 300);
    });
  }

  const addBtn = document.getElementById('add-customer-btn');
  if (addBtn) addBtn.addEventListener('click', () => openCustomerModal(null));

  const saveBtn = document.getElementById('save-customer-btn');
  if (saveBtn) saveBtn.addEventListener('click', saveCustomer);

  const closeBtn = document.getElementById('close-customer-modal');
  if (closeBtn) closeBtn.addEventListener('click', closeCustomerModal);

  const cancelBtn = document.getElementById('cancel-customer-btn');
  if (cancelBtn) cancelBtn.addEventListener('click', closeCustomerModal);

  const backBtn = document.getElementById('back-to-customers-btn');
  if (backBtn) {
    backBtn.addEventListener('click', () => {
      const detail = document.getElementById('customer-detail');
      const list = document.getElementById('customers-list-view');
      if (detail) detail.style.display = 'none';
      if (list) list.style.display = 'block';
    });
  }

  const modal = document.getElementById('customer-modal');
  if (modal) {
    modal.addEventListener('click', (e) => {
      if (e.target === modal) closeCustomerModal();
    });
  }

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') closeCustomerModal();
  });
});

function closeCustomerModal() {
  const modal = document.getElementById('customer-modal');
  if (modal) {
    modal.style.display = 'none';
    modal.classList.remove('active');
  }
  editingCustomerId = null;
}
window.closeCustomerModal = closeCustomerModal;
window.openCustomerModal = openCustomerModal;

async function loadCustomers(search) {
  const q = search !== undefined ? search : (document.getElementById('customer-search')?.value || '');
  try {
    const params = new URLSearchParams({
      page: String(currentCustPage),
      size: String(custPageSize)
    });
    if (q && q.trim()) params.append('search', q.trim());

    const paged = await apiRequest('GET', `/api/customers/paged?${params.toString()}`);
    lastCustomersPaged = paged;
    renderCustomersTable(paged, q);
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load customers', 'error');
  }
}

function renderCustomersTable(paged, q = '') {
    const data = paged?.content || [];
    const tbody = document.getElementById('customers-body');
    if (!tbody) return;

    tbody.innerHTML = '';
    if (data.length === 0) {
      tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:40px;color:var(--color-text-tertiary);">No clients found.</td></tr>';
      if (typeof renderPaginationBar === 'function') renderPaginationBar('customers-pagination', paged);
      return;
    }

    data.forEach(c => {
      const tr = document.createElement('tr');
      tr.style.cursor = 'pointer';
      const billed = Number(c.totalBilled || 0);
      const out = Number(c.outstanding != null ? c.outstanding : (c.totalOutstanding || 0));
      const riskInfo = customerRiskMap.get(Number(c.id));
      const riskBadge = riskInfo
        ? `<span class="risk-pill ${String(riskInfo.riskLevel || 'MEDIUM').toLowerCase()}" title="${escapeHtml(riskInfo.recommendation || '')}">${escapeHtml(riskInfo.riskLevel)} · ${riskInfo.riskScore}</span>`
        : `<span class="risk-pill medium" data-risk-cell="${c.id}">...</span>`;

      tr.innerHTML = `
        <td onclick="viewCustomer('${c.id}')"><strong style="color:var(--color-text);">${escapeHtml(c.name)}</strong></td>
        <td onclick="viewCustomer('${c.id}')">${c.email ? escapeHtml(c.email) : '<span style="color:var(--color-text-tertiary);">—</span>'}</td>
        <td onclick="viewCustomer('${c.id}')">${c.phone ? escapeHtml(c.phone) : '<span style="color:var(--color-text-tertiary);">—</span>'}</td>
        <td onclick="analyzeCustomerRiskModal('${c.id}', '${escapeHtml(c.name).replace(/'/g, "\\'")}', event)" style="text-align:center;">${riskBadge}</td>
        <td onclick="viewCustomer('${c.id}')" style="text-align:right;font-weight:700;">${fmtCustCurrency(billed)}</td>
        <td onclick="viewCustomer('${c.id}')" style="text-align:right;font-weight:700;color:${out > 0 ? '#dc2626' : 'var(--color-text)'};">${fmtCustCurrency(out)}</td>
        <td style="text-align:center;white-space:nowrap;">
          <button class="btn btn-sm btn-secondary" onclick="analyzeCustomerRiskModal('${c.id}', '${escapeHtml(c.name).replace(/'/g, "\\'")}', event)" title="Run MateAI Payment-Risk Analysis">AI Risk</button>
          <button class="btn btn-sm btn-secondary" onclick="editCustomer('${c.id}', event)">Edit</button>
          <button class="btn btn-sm btn-danger" onclick="deleteCustomer('${c.id}', event)">Delete</button>
          <a href="customer-statement.html?customerId=${c.id}" class="btn btn-ghost btn-sm" title="View Statement">Statement</a>
        </td>
      `;
      tbody.appendChild(tr);
    });

    if (typeof renderPaginationBar === 'function') {
      renderPaginationBar(
        'customers-pagination',
        paged,
        (nextPage) => { currentCustPage = nextPage; loadCustomers(q); },
        (newSize) => { custPageSize = newSize; currentCustPage = 0; loadCustomers(q); }
      );
    }
}

function renderCustomerDetailCard(c, custInvs) {
    const infoDiv = document.getElementById('cust-detail-info');
    if (infoDiv && c) {
      const billed = Number(c.totalBilled || 0);
      const out = Number(c.outstanding != null ? c.outstanding : (c.totalOutstanding || 0));
      infoDiv.innerHTML = `
        <h3 style="margin-top:0;font-size:18px;font-weight:800;color:var(--color-text);">${escapeHtml(c.name)}</h3>
        <div style="margin:16px 0;display:flex;flex-direction:column;gap:12px;font-size:13px;">
          <div><span style="color:var(--color-text-tertiary);display:block;font-size:11px;text-transform:uppercase;font-weight:700;">Email</span><strong>${c.email ? escapeHtml(c.email) : '—'}</strong></div>
          <div><span style="color:var(--color-text-tertiary);display:block;font-size:11px;text-transform:uppercase;font-weight:700;">Phone / WhatsApp</span><strong>${c.phone ? escapeHtml(c.phone) : '—'}</strong></div>
          ${c.address ? `<div><span style="color:var(--color-text-tertiary);display:block;font-size:11px;text-transform:uppercase;font-weight:700;">Billing Address</span><span>${escapeHtml(c.address)}</span></div>` : ''}
          ${c.gstin ? `<div><span style="color:var(--color-text-tertiary);display:block;font-size:11px;text-transform:uppercase;font-weight:700;">GSTIN</span><span style="font-family:monospace;background:var(--color-bg-secondary);padding:2px 6px;border-radius:4px;">${escapeHtml(c.gstin)}</span></div>` : ''}
        </div>
        <div style="border-top:1px solid var(--color-border);padding-top:14px;margin-top:14px;display:grid;grid-template-columns:1fr 1fr;gap:12px;">
          <div>
            <span style="font-size:11px;color:var(--color-text-tertiary);text-transform:uppercase;font-weight:700;">Total Billed</span>
            <div style="font-size:16px;font-weight:800;color:var(--color-text);">${fmtCustCurrency(billed)}</div>
          </div>
          <div>
            <span style="font-size:11px;color:var(--color-text-tertiary);text-transform:uppercase;font-weight:700;">Outstanding</span>
            <div style="font-size:16px;font-weight:800;color:${out > 0 ? '#dc2626' : 'var(--color-text)'};">${fmtCustCurrency(out)}</div>
          </div>
        </div>
        <div style="margin-top:20px;display:flex;gap:8px;flex-wrap:wrap;">
          <button class="btn btn-sm btn-secondary" onclick="editCustomer('${c.id}', event)">Edit Client</button>
          <a href="customer-statement.html?customerId=${c.id}" class="btn btn-sm btn-primary">Statement</a>
        </div>
      `;
    }

    const invTbody = document.getElementById('customer-invoices-body');
    if (invTbody && Array.isArray(custInvs)) {
      if (custInvs.length === 0) {
        invTbody.innerHTML = '<tr><td colspan="4" style="text-align:center;padding:24px;color:var(--color-text-tertiary);">No invoices created for this client yet.</td></tr>';
      } else {
        invTbody.innerHTML = custInvs.map(inv => {
          const amtMeta = typeof formatInvoiceDisplayMeta === 'function'
            ? formatInvoiceDisplayMeta(inv)
            : { primary: formatCurrency(inv.grandTotal || 0, inv.currency || 'INR'), secondary: '' };
          return `
            <tr>
              <td><a href="invoice-detail.html?id=${inv.id}" style="font-weight:700;color:var(--color-primary);text-decoration:none;">${escapeHtml(inv.invoiceNumber)}</a></td>
              <td>${inv.invoiceDate || '—'}</td>
              <td style="text-align:right;font-weight:700;"><div>${amtMeta.primary}</div>${amtMeta.secondary ? `<div style="font-size:11px;font-weight:500;color:#64748b;">&approx; ${amtMeta.secondary}</div>` : ''}</td>
              <td style="text-align:center;"><span class="badge ${getStatusBadgeClass(inv.status)}">${escapeHtml(inv.status || 'PENDING')}</span></td>
            </tr>
          `;
        }).join('');
      }
    }
}

async function viewCustomer(id) {
  try {
    const c = await apiRequest('GET', `/api/customers/${id}`);
    lastViewedCustomer = c;
    lastViewedCustomerInvoices = null;
    const listView = document.getElementById('customers-list-view');
    const detailView = document.getElementById('customer-detail');
    if (listView) listView.style.display = 'none';
    if (detailView) detailView.style.display = 'block';

    renderCustomerDetailCard(c, null);

    // Populate invoice history
    const invTbody = document.getElementById('customer-invoices-body');
    if (invTbody) {
      invTbody.innerHTML = '<tr><td colspan="4" style="text-align:center;padding:24px;color:var(--color-text-tertiary);">Loading invoices...</td></tr>';
      try {
        const invoices = await apiRequest('GET', '/api/invoices');
        const custInvs = (Array.isArray(invoices) ? invoices : []).filter(inv => Number(inv.customerId) === Number(id));
        lastViewedCustomerInvoices = custInvs;
        renderCustomerDetailCard(c, custInvs);
      } catch (err) {
        invTbody.innerHTML = '<tr><td colspan="4" style="text-align:center;padding:20px;color:#ef4444;">Failed to load invoices.</td></tr>';
      }
    }
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to load customer details', 'error');
  }
}

function openCustomerModal(customer) {
  editingCustomerId = customer ? customer.id : null;
  const title = document.getElementById('customer-modal-title');
  if (title) title.textContent = customer ? 'Edit Client' : 'Add Client';

  document.getElementById('modal-cust-name').value = customer ? customer.name : '';
  document.getElementById('modal-cust-email').value = customer ? (customer.email || '') : '';
  document.getElementById('modal-cust-phone').value = customer ? (customer.phone || '') : '';
  document.getElementById('modal-cust-address').value = customer ? (customer.address || '') : '';
  const gstinInput = document.getElementById('modal-cust-gstin');
  if (gstinInput) gstinInput.value = customer ? (customer.gstin || '') : '';

  const modal = document.getElementById('customer-modal');
  if (modal) {
    modal.style.display = 'flex';
    modal.classList.add('active');
  }
}

async function editCustomer(id, event) {
  if (event) event.stopPropagation();
  try {
    const c = await apiRequest('GET', `/api/customers/${id}`);
    openCustomerModal(c);
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to load customer', 'error');
  }
}

async function saveCustomer() {
  const name = document.getElementById('modal-cust-name').value.trim();
  const email = document.getElementById('modal-cust-email').value.trim();
  const phone = document.getElementById('modal-cust-phone').value.trim();
  const address = document.getElementById('modal-cust-address').value.trim();
  const gstin = document.getElementById('modal-cust-gstin')?.value.trim() || '';

  if (!name) {
    if (typeof showToast === 'function') showToast('Client name is required', 'error');
    return;
  }

  const payload = { name, email, phone, address, gstin };

  if (typeof _apiCache !== 'undefined' && _apiCache.invalidatePattern) {
    _apiCache.invalidatePattern('/api/customers');
  }

  try {
    if (editingCustomerId) {
      await apiRequest('PUT', `/api/customers/${editingCustomerId}`, payload);
      if (typeof showToast === 'function') showToast('Client updated successfully', 'success');
    } else {
      await apiRequest('POST', '/api/customers', payload);
      if (typeof showToast === 'function') showToast('Client added successfully', 'success');
    }
    closeCustomerModal();
    loadCustomers(document.getElementById('customer-search')?.value);
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message || 'Failed to save client', 'error');
  }
}

async function deleteCustomer(id, event) {
  if (event) event.stopPropagation();
  const ok = await showConfirmDialog({
    title: 'Delete Client?',
    message: 'Are you sure you want to delete this client? Their invoices and past records will remain accessible.',
    confirmText: 'Delete Client',
    isDanger: true
  });
  if (!ok) return;

  if (typeof _apiCache !== 'undefined' && _apiCache.invalidatePattern) {
    _apiCache.invalidatePattern('/api/customers');
  }

  try {
    await apiRequest('DELETE', `/api/customers/${id}`);
    if (typeof showToast === 'function') showToast('Client deleted', 'success');
    loadCustomers(document.getElementById('customer-search')?.value);
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message || 'Failed to delete client', 'error');
  }
}

window.viewCustomer = viewCustomer;
window.editCustomer = editCustomer;
window.deleteCustomer = deleteCustomer;
window.analyzeCustomerRiskModal = analyzeCustomerRiskModal;

async function loadPortfolioRiskMap() {
  try {
    const radar = await apiRequest('GET', '/api/ai/risk-radar');
    if (radar && Array.isArray(radar.customers)) {
      radar.customers.forEach(item => {
        customerRiskMap.set(Number(item.customerId), item);
        const cell = document.querySelector(`[data-risk-cell="${item.customerId}"]`);
        if (cell) {
          const lvl = String(item.riskLevel || 'MEDIUM');
          cell.className = `risk-pill ${lvl.toLowerCase()}`;
          cell.textContent = `${lvl} · ${item.riskScore}`;
          cell.title = item.recommendation || '';
        }
      });
    }
  } catch (e) {}
}

async function analyzeCustomerRiskModal(customerId, customerName, event) {
  if (event) event.stopPropagation();
  const modal = document.getElementById('ai-risk-modal');
  const titleEl = document.getElementById('risk-modal-title');
  const modelEl = document.getElementById('risk-modal-model');
  const bodyEl = document.getElementById('ai-risk-modal-body');
  if (!modal || !bodyEl) return;

  if (titleEl) titleEl.textContent = `AI Payment Risk — ${customerName || 'Client'}`;
  if (modelEl) modelEl.textContent = 'Analyzing invoice history with MateAI...';
  bodyEl.innerHTML = `<div style="padding:28px;text-align:center;color:#64748b;">Scoring payment history &amp; overdue behavior...</div>`;
  modal.style.display = 'flex';
  modal.classList.add('active');

  const closeRisk = () => { modal.style.display = 'none'; modal.classList.remove('active'); };
  document.getElementById('close-risk-modal').onclick = closeRisk;
  document.getElementById('risk-modal-close-btn').onclick = closeRisk;
  modal.onclick = (e) => { if (e.target === modal) closeRisk(); };

  const existingLock = typeof window.getAiRateLock === 'function' ? window.getAiRateLock() : null;
  if (existingLock) {
    if (modelEl) modelEl.textContent = 'AI Temporarily Locked';
    const rem = typeof window.formatAiCountdown === 'function' ? window.formatAiCountdown(existingLock.resetAtMs) : 'soon';
    bodyEl.innerHTML = `<div class="ai-locked-msg-card"><strong>MateAI Limit Reached</strong><div style="margin-top:4px;">${escapeHtml(existingLock.message)} (resets in <strong>${escapeHtml(rem)}</strong>)</div></div>`;
    return;
  }

  try {
    const res = await apiRequest('POST', '/api/ai/payment-risk', {
      customerId: Number(customerId),
      customerName: customerName || 'Client'
    });
    if (!res) throw new Error('No response from risk engine');

    const level = String(res.riskLevel || 'MEDIUM').toUpperCase();
    const score = Number(res.riskScore ?? 50);
    const cls = level.toLowerCase();
    if (modelEl) modelEl.textContent = 'MateAI Risk Analysis';

    const insights = Array.isArray(res.insights) ? res.insights : [];
    bodyEl.innerHTML = `
      <div style="display:flex;align-items:center;justify-content:space-between;background:#f8fafc;border:1px solid #e2e8f0;border-radius:14px;padding:16px 18px;margin-bottom:14px;">
        <div>
          <div style="font-size:11px;font-weight:700;text-transform:uppercase;color:#64748b;margin-bottom:4px;">Risk Score</div>
          <div style="font-size:30px;font-weight:900;color:#0f172a;">${score}<span style="font-size:14px;color:#94a3b8;font-weight:600;"> / 100</span></div>
        </div>
        <div style="text-align:right;">
          <span class="risk-pill ${cls}" style="font-size:13px;padding:5px 14px;">${escapeHtml(level)} RISK</span>
          <div style="font-size:12px;color:#64748b;margin-top:6px;">
            On-Time: <strong>${escapeHtml(String(res.onTimePaymentRate || 'N/A'))}</strong> &bull;
            Avg Delay: <strong>${escapeHtml(String(res.avgDaysToPayAfterDue ?? 0))}d</strong>
          </div>
        </div>
      </div>
      <p style="font-size:13.5px;line-height:1.6;color:#334155;margin:0 0 12px 0;">${escapeHtml(res.summary || '')}</p>
      ${insights.length ? `
        <div style="font-size:11.5px;font-weight:700;text-transform:uppercase;color:#64748b;margin-bottom:6px;">Key Findings</div>
        <ul style="margin:0 0 14px 0;padding-left:18px;font-size:13px;color:#334155;line-height:1.65;">
          ${insights.map(i => `<li>${escapeHtml(i)}</li>`).join('')}
        </ul>
      ` : ''}
      <div style="background:#f0fdf4;border:1px solid #bbf7d0;border-radius:12px;padding:12px 14px;">
        <div style="font-size:11px;font-weight:800;text-transform:uppercase;color:#205646;margin-bottom:4px;">Recommended Credit Action</div>
        <div style="font-size:13px;color:#14532d;font-weight:600;">${escapeHtml(res.recommendation || '')}</div>
      </div>
    `;
  } catch (err) {
    if (err?.status === 429 || err?.data?.aiLocked) {
      if (modelEl) modelEl.textContent = 'AI Temporarily Locked';
      bodyEl.innerHTML = `<div class="ai-locked-msg-card"><strong>MateAI Limit Reached</strong><div style="margin-top:4px;">${escapeHtml(err.message || 'AI features are temporarily locked until quota resets.')}</div></div>`;
    } else {
      bodyEl.innerHTML = `<div style="padding:20px;color:#dc2626;">${escapeHtml(err.message || 'Failed to compute AI risk profile.')}</div>`;
    }
  }
}
