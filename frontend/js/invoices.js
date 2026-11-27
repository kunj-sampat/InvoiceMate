// js/invoices.js

let debounceTimer;
let cnDebounceTimer;
let currentInvPage = 0;
let invPageSize = 10;
let currentCnPage = 0;
let cnPageSize = 10;
let currentLoadedInvoices = [];

document.addEventListener('DOMContentLoaded', () => {
  loadInvoices();
  setupSubTabs();

  const searchInput = document.getElementById('invoice-search');
  if (searchInput) {
    searchInput.addEventListener('input', () => {
      clearTimeout(debounceTimer);
      debounceTimer = setTimeout(() => {
        currentInvPage = 0;
        loadInvoices();
      }, 300);
    });
    searchInput.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') {
        clearTimeout(debounceTimer);
        currentInvPage = 0;
        loadInvoices();
      }
    });
  }

  const statusFilter = document.getElementById('status-filter');
  if (statusFilter) statusFilter.addEventListener('change', () => { currentInvPage = 0; loadInvoices(); });

  const dateFrom = document.getElementById('date-from');
  if (dateFrom) dateFrom.addEventListener('change', () => { currentInvPage = 0; loadInvoices(); });

  const dateTo = document.getElementById('date-to');
  if (dateTo) dateTo.addEventListener('change', () => { currentInvPage = 0; loadInvoices(); });

  const applyFiltersBtn = document.getElementById('apply-filters');
  if (applyFiltersBtn) {
    applyFiltersBtn.addEventListener('click', (e) => {
      e.preventDefault();
      currentInvPage = 0;
      loadInvoices();
    });
  }

  const resetFiltersBtn = document.getElementById('reset-filters');
  if (resetFiltersBtn) {
    resetFiltersBtn.addEventListener('click', (e) => {
      e.preventDefault();
      if (searchInput) searchInput.value = '';
      if (statusFilter) statusFilter.value = '';
      if (dateFrom) dateFrom.value = '';
      if (dateTo) dateTo.value = '';
      currentInvPage = 0;
      loadInvoices();
    });
  }

  // Credit note filters
  const cnSearch = document.getElementById('cn-search');
  if (cnSearch) {
    cnSearch.addEventListener('input', () => {
      clearTimeout(cnDebounceTimer);
      cnDebounceTimer = setTimeout(() => {
        currentCnPage = 0;
        loadCreditNotes();
      }, 300);
    });
  }
  document.getElementById('cn-apply-filters')?.addEventListener('click', () => {
    currentCnPage = 0;
    loadCreditNotes();
  });
  document.getElementById('cn-reset-filters')?.addEventListener('click', () => {
    if (cnSearch) cnSearch.value = '';
    const f = document.getElementById('cn-from');
    const t = document.getElementById('cn-to');
    if (f) f.value = '';
    if (t) t.value = '';
    currentCnPage = 0;
    loadCreditNotes();
  });

  const exportBtn = document.getElementById('export-csv-btn');
  if (exportBtn) {
    exportBtn.addEventListener('click', exportInvoicesToCSV);
  }
});

function setupSubTabs() {
  const tabInv = document.getElementById('subtab-invoices');
  const tabCn = document.getElementById('subtab-credit-notes');
  const panelInv = document.getElementById('invoices-panel');
  const panelCn = document.getElementById('credit-notes-panel');
  if (!tabInv || !tabCn) return;

  tabInv.addEventListener('click', () => {
    tabInv.classList.add('active');
    tabCn.classList.remove('active');
    if (panelInv) panelInv.style.display = 'block';
    if (panelCn) panelCn.style.display = 'none';
  });

  tabCn.addEventListener('click', () => {
    tabCn.classList.add('active');
    tabInv.classList.remove('active');
    if (panelInv) panelInv.style.display = 'none';
    if (panelCn) panelCn.style.display = 'block';
    loadCreditNotes();
  });
}

async function exportInvoicesToCSV() {
  try {
    const search = document.getElementById('invoice-search')?.value.trim() || '';
    const status = document.getElementById('status-filter')?.value || '';
    const dateFrom = document.getElementById('date-from')?.value || '';
    const dateTo = document.getElementById('date-to')?.value || '';
    const params = new URLSearchParams({ isEstimate: 'false' });
    if (search) params.append('search', search);
    if (status) params.append('status', status);
    if (dateFrom) params.append('from', dateFrom);
    if (dateTo) params.append('to', dateTo);

    const allData = await apiRequest('GET', `/api/invoices?${params.toString()}`);
    const list = Array.isArray(allData) && allData.length > 0 ? allData : currentLoadedInvoices;
    if (!list || list.length === 0) {
      if (typeof showToast === 'function') showToast('No invoices to export', 'warning');
      return;
    }
    const headers = ['Invoice #', 'Customer', 'Date', 'Due Date', 'Amount (INR)', 'Credited (INR)', 'Status'];
    const rows = list.map(inv => [
      `"${inv.invoiceNumber || inv.id}"`,
      `"${(inv.customerName || '').replace(/"/g, '""')}"`,
      `"${inv.invoiceDate || ''}"`,
      `"${inv.dueDate || ''}"`,
      (inv.grandTotal || 0).toFixed(2),
      (inv.creditedAmount || 0).toFixed(2),
      `"${inv.status || 'PENDING'}"`
    ]);
    const csvContent = 'data:text/csv;charset=utf-8,' + [headers.join(','), ...rows.map(e => e.join(','))].join('\n');
    const encodedUri = encodeURI(csvContent);
    const link = document.createElement('a');
    link.setAttribute('href', encodedUri);
    link.setAttribute('download', `InvoiceMate_Invoices_${new Date().toISOString().split('T')[0]}.csv`);
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    if (typeof showToast === 'function') showToast('Invoices exported successfully!', 'success');
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to export invoices', 'error');
  }
}

async function loadInvoices() {
  const search = document.getElementById('invoice-search')?.value.trim() || '';
  const status = document.getElementById('status-filter')?.value || '';
  const dateFrom = document.getElementById('date-from')?.value || '';
  const dateTo = document.getElementById('date-to')?.value || '';

  const params = new URLSearchParams({
    isEstimate: 'false',
    page: String(currentInvPage),
    size: String(invPageSize)
  });
  if (search) params.append('search', search);
  if (status) params.append('status', status);
  if (dateFrom) params.append('from', dateFrom);
  if (dateTo) params.append('to', dateTo);

  const tbody = document.getElementById('invoices-body');
  if (tbody && !search && !status && !dateFrom && !dateTo) {
    tbody.innerHTML = Array(5).fill(0).map(() => `
      <tr>
        <td><span class="skeleton skeleton-text" style="width:70px"></span></td>
        <td><span class="skeleton skeleton-text" style="width:110px"></span></td>
        <td><span class="skeleton skeleton-text" style="width:70px"></span></td>
        <td><span class="skeleton skeleton-text" style="width:70px"></span></td>
        <td><span class="skeleton skeleton-text" style="width:60px;float:right"></span></td>
        <td style="text-align:center"><span class="skeleton skeleton-text" style="width:60px;margin:0 auto;display:block"></span></td>
        <td></td>
      </tr>
    `).join('');
  }

  try {
    const paged = await apiRequest('GET', `/api/invoices/paged?${params.toString()}`);
    const data = paged?.content || [];
    currentLoadedInvoices = data;
    if (!tbody) return;

    tbody.innerHTML = '';

    if (data.length === 0) {
      tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:32px;color:#94a3b8;">No invoices found.</td></tr>';
      if (typeof renderPaginationBar === 'function') renderPaginationBar('invoices-pagination', paged);
      return;
    }

    data.forEach(inv => {
      const tr = document.createElement('tr');
      const creditedNote = inv.creditedAmount > 0
        ? `<div style="font-size:11px;color:#7c3aed;font-weight:600;">Credited: -${formatCurrency(inv.creditedAmount)}</div>`
        : '';
      tr.innerHTML = `
        <td><a href="invoice-detail.html?id=${inv.id}">${inv.invoiceNumber}</a></td>
        <td>${inv.customerName || 'N/A'}</td>
        <td>${formatDate(inv.invoiceDate)}</td>
        <td>${formatDate(inv.dueDate)}</td>
        <td style="text-align:right">
          <div>${formatCurrency(inv.grandTotal)}</div>
          ${creditedNote}
        </td>
        <td style="text-align:center"><span class="badge ${getStatusBadgeClass(inv.status)}">${inv.status}</span></td>
        <td>
          <a href="invoice-detail.html?id=${inv.id}" class="btn btn-sm btn-secondary">View</a>
          <button onclick="copyPublicLink('${inv.shareToken || inv.id}')" class="btn btn-sm btn-secondary" title="Copy client share link">Link</button>
          <button onclick="quickWhatsApp('${inv.id}')" class="btn btn-sm" style="background:#25d366;color:#ffffff;border:none;" title="Send on WhatsApp">WhatsApp</button>
          <button onclick="duplicateInvoice('${inv.id}')" class="btn btn-sm btn-secondary">Duplicate</button>
          <button onclick="deleteInvoice('${inv.id}')" class="btn btn-sm btn-danger">Delete</button>
        </td>
      `;
      tbody.appendChild(tr);
    });

    if (typeof renderPaginationBar === 'function') {
      renderPaginationBar(
        'invoices-pagination',
        paged,
        (nextPage) => { currentInvPage = nextPage; loadInvoices(); },
        (newSize) => { invPageSize = newSize; currentInvPage = 0; loadInvoices(); }
      );
    }
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load invoices', 'error');
    if (tbody) tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:32px;color:#94a3b8;">Failed to load invoices. Please check your connection.</td></tr>';
  }
}

async function loadCreditNotes() {
  const search = document.getElementById('cn-search')?.value.trim() || '';
  const from = document.getElementById('cn-from')?.value || '';
  const to = document.getElementById('cn-to')?.value || '';

  const params = new URLSearchParams({
    page: String(currentCnPage),
    size: String(cnPageSize)
  });
  if (search) params.append('search', search);
  if (from) params.append('from', from);
  if (to) params.append('to', to);

  const tbody = document.getElementById('credit-notes-body');
  if (!tbody) return;
  tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:32px;color:#94a3b8;">Loading credit notes...</td></tr>';

  try {
    const paged = await apiRequest('GET', `/api/credit-notes/paged?${params.toString()}`);
    const list = paged?.content || [];
    tbody.innerHTML = '';

    if (list.length === 0) {
      tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:36px;color:#94a3b8;">No credit notes issued yet. Open any invoice to issue a credit note or refund.</td></tr>';
      if (typeof renderPaginationBar === 'function') renderPaginationBar('credit-notes-pagination', paged);
      return;
    }

    list.forEach(cn => {
      const tr = document.createElement('tr');
      tr.innerHTML = `
        <td><strong style="color:#7c3aed;">${cn.creditNoteNumber}</strong></td>
        <td><a href="invoice-detail.html?id=${cn.invoiceId}" style="font-weight:600;">${cn.invoiceNumber}</a></td>
        <td>${cn.customerName || 'Client'}</td>
        <td>${formatDate(cn.issueDate)}</td>
        <td>
          <div style="font-weight:600;color:#0f172a;">${cn.reason}</div>
          <div style="font-size:11.5px;color:#64748b;">${cn.refundMethod || 'Credit Balance'}${cn.restockItems ? ' &bull; Restocked' : ''}</div>
        </td>
        <td style="text-align:right;font-weight:700;color:#7c3aed;">-${formatCurrency(cn.amount)}</td>
        <td style="text-align:center;">
          <a href="invoice-detail.html?id=${cn.invoiceId}" class="btn btn-sm btn-secondary">View Invoice</a>
          <button onclick="voidCreditNote(${cn.id})" class="btn btn-sm btn-danger">Void</button>
        </td>
      `;
      tbody.appendChild(tr);
    });

    if (typeof renderPaginationBar === 'function') {
      renderPaginationBar(
        'credit-notes-pagination',
        paged,
        (nextPage) => { currentCnPage = nextPage; loadCreditNotes(); },
        (newSize) => { cnPageSize = newSize; currentCnPage = 0; loadCreditNotes(); }
      );
    }
  } catch (e) {
    tbody.innerHTML = '<tr><td colspan="7" class="text-center" style="padding:32px;color:#ef4444;">Failed to load credit notes.</td></tr>';
  }
}

async function voidCreditNote(id) {
  const ok = await showConfirmDialog({
    title: 'Void Credit Note?',
    message: 'Voiding this credit note will restore the credited amount back to the invoice balance.',
    confirmText: 'Void Credit Note',
    isDanger: true
  });
  if (!ok) return;
  try {
    await apiRequest('DELETE', `/api/credit-notes/${id}`);
    if (typeof showToast === 'function') showToast('Credit note voided', 'success');
    loadCreditNotes();
    loadInvoices();
  } catch (e) {
    if (typeof showToast === 'function') showToast(e.message || 'Failed to void credit note', 'error');
  }
}
window.voidCreditNote = voidCreditNote;

async function quickWhatsApp(id) {
  try {
    const inv = await apiRequest('GET', `/api/invoices/${id}`);
    if (inv && typeof shareOnWhatsApp === 'function') {
      const type = (inv.status === 'PENDING' || inv.status === 'OVERDUE') ? 'reminder' : (inv.estimate ? 'estimate' : 'invoice');
      shareOnWhatsApp(inv, type);
    }
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to open WhatsApp', 'error');
  }
}
window.quickWhatsApp = quickWhatsApp;

async function duplicateInvoice(id) {
  try {
    await apiRequest('POST', `/api/invoices/${id}/duplicate`);
    if (typeof showToast === 'function') showToast('Invoice duplicated', 'success');
    loadInvoices();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message, 'error');
  }
}

async function deleteInvoice(id) {
  const ok = await showConfirmDialog({
    title: 'Delete Invoice?',
    message: 'Are you sure you want to permanently delete this invoice? This action cannot be undone.',
    confirmText: 'Delete Invoice',
    isDanger: true
  });
  if (!ok) return;
  try {
    await apiRequest('DELETE', `/api/invoices/${id}`);
    if (typeof showToast === 'function') showToast('Invoice deleted', 'success');
    loadInvoices();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message, 'error');
  }
}

window.copyPublicLink = function(token) {
  if (!token) return;
  const url = `${window.location.origin}/pay.html?token=${encodeURIComponent(token)}`;
  navigator.clipboard.writeText(url).then(() => {
    if (typeof showToast === 'function') showToast('Client link copied to clipboard!', 'success');
    else alert('Copied: ' + url);
  }).catch(() => {
    prompt('Copy client link:', url);
  });
};
