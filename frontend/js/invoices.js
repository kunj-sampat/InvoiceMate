// js/invoices.js

let debounceTimer;
let cnDebounceTimer;
let currentInvPage = 0;
let invPageSize = 10;
let currentCnPage = 0;
let cnPageSize = 10;
let currentLoadedInvoices = [];
let lastInvoicesPaged = null;
const selectedInvoices = new Map();

document.addEventListener('DOMContentLoaded', () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      if (lastInvoicesPaged) renderInvoicesTable(lastInvoicesPaged);
      updateBulkBarUI();
    }, '.invoza-page-header > div:last-child');
  }
  const urlParams = new URLSearchParams(window.location.search);
  const initialSearch = urlParams.get('search');
  const searchInput = document.getElementById('invoice-search');
  if (initialSearch && searchInput) {
    searchInput.value = initialSearch;
  }

  loadInvoices();
  setupSubTabs();
  setupBulkActions();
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
    const headers = ['Invoice #', 'Customer', 'Date', 'Due Date', 'Currency', 'Billed Amount', 'INR Equivalent', 'Credited', 'Status'];
    const rows = list.map(inv => {
      const fx = (inv.currency && inv.currency !== 'INR' && Number(inv.exchangeRate) > 0) ? Number(inv.exchangeRate) : 1.0;
      const inrEq = inv.inrGrandTotal || ((inv.grandTotal || 0) * fx);
      return [
        `"${inv.invoiceNumber || inv.id}"`,
        `"${(typeof getClientDisplayName === 'function' ? getClientDisplayName(inv) : (inv.customerName || 'Customer Deleted')).replace(/"/g, '""')}"`,
        `"${inv.invoiceDate || ''}"`,
        `"${inv.dueDate || ''}"`,
        `"${inv.currency || 'INR'}"`,
        (inv.grandTotal || 0).toFixed(2),
        Number(inrEq).toFixed(2),
        (inv.creditedAmount || 0).toFixed(2),
        `"${inv.status || 'PENDING'}"`
      ];
    });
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
        <td style="text-align:center"><span class="skeleton skeleton-text" style="width:16px;margin:0 auto;display:block"></span></td>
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
    lastInvoicesPaged = paged;
    renderInvoicesTable(paged);
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load invoices', 'error');
    if (tbody) tbody.innerHTML = '<tr><td colspan="8" class="text-center" style="padding:32px;color:#94a3b8;">Failed to load invoices. Please check your connection.</td></tr>';
  }
}

function renderInvoicesTable(paged) {
    const tbody = document.getElementById('invoices-body');
    const data = paged?.content || [];
    currentLoadedInvoices = data;
    if (!tbody) return;

    tbody.innerHTML = '';

    if (data.length === 0) {
      tbody.innerHTML = '<tr><td colspan="8" class="text-center" style="padding:32px;color:#94a3b8;">No invoices found.</td></tr>';
      if (typeof renderPaginationBar === 'function') renderPaginationBar('invoices-pagination', paged);
      syncSelectAllCheckbox();
      updateBulkBarUI();
      return;
    }

    data.forEach(inv => {
      const tr = document.createElement('tr');
      const isSelected = selectedInvoices.has(inv.id);
      if (isSelected) tr.classList.add('bulk-row-selected');

      const esc = window.escapeHtml || ((s) => String(s ?? ''));
      const invCurr = inv.currency || 'INR';
      const amtMeta = typeof formatInvoiceDisplayMeta === 'function'
        ? formatInvoiceDisplayMeta(inv)
        : {
            primary: formatCurrency(inv.grandTotal, invCurr),
            secondary: invCurr !== 'INR'
              ? formatCurrency(inv.inrGrandTotal || ((inv.grandTotal || 0) * (inv.exchangeRate || 1)), 'INR')
              : ''
          };
      const fxNote = amtMeta.secondary
        ? `<div style="font-size:11px;color:#64748b;">&approx; ${amtMeta.secondary}</div>`
        : '';
      const creditedNote = inv.creditedAmount > 0
        ? `<div style="font-size:11px;color:#7c3aed;font-weight:600;">Credited: -${formatCurrency(inv.creditedAmount, invCurr)}</div>`
        : '';
      tr.innerHTML = `
        <td style="text-align:center;">
          <input type="checkbox" class="inv-row-checkbox" data-inv-id="${Number(inv.id)}" ${isSelected ? 'checked' : ''} aria-label="Select invoice ${esc(inv.invoiceNumber)}">
        </td>
        <td><a href="invoice-detail.html?id=${Number(inv.id)}">${esc(inv.invoiceNumber)}</a></td>
        <td>${typeof renderClientNameHtml === 'function' ? renderClientNameHtml(inv) : esc(inv.customerName || 'Customer Deleted')}</td>
        <td>${formatDate(inv.invoiceDate)}</td>
        <td>${formatDate(inv.dueDate)}</td>
        <td style="text-align:right">
          <div>${amtMeta.primary}</div>
          ${fxNote}
          ${creditedNote}
        </td>
        <td style="text-align:center"><span class="badge ${getStatusBadgeClass(inv.status)}">${esc(inv.status)}</span></td>
        <td>
          <a href="invoice-detail.html?id=${Number(inv.id)}" class="btn btn-sm btn-secondary">View</a>
          <button onclick="copyPublicLink('${esc(inv.shareToken || '')}')" class="btn btn-sm btn-secondary" title="Copy client share link">Link</button>
          <button onclick="quickWhatsApp('${Number(inv.id)}')" class="btn btn-sm" style="background:#25d366;color:#ffffff;border:none;" title="Send on WhatsApp">WhatsApp</button>
          <button onclick="duplicateInvoice('${Number(inv.id)}')" class="btn btn-sm btn-secondary">Duplicate</button>
          <button onclick="deleteInvoice('${Number(inv.id)}')" class="btn btn-sm btn-danger">Delete</button>
        </td>
      `;

      const cb = tr.querySelector('.inv-row-checkbox');
      if (cb) {
        cb.addEventListener('change', () => {
          if (cb.checked) {
            selectedInvoices.set(inv.id, inv);
            tr.classList.add('bulk-row-selected');
          } else {
            selectedInvoices.delete(inv.id);
            tr.classList.remove('bulk-row-selected');
          }
          syncSelectAllCheckbox();
          updateBulkBarUI();
        });
      }

      tbody.appendChild(tr);
    });

    syncSelectAllCheckbox();
    updateBulkBarUI();

    if (typeof renderPaginationBar === 'function') {
      renderPaginationBar(
        'invoices-pagination',
        paged,
        (nextPage) => { currentInvPage = nextPage; loadInvoices(); },
        (newSize) => { invPageSize = newSize; currentInvPage = 0; loadInvoices(); }
      );
    }
}

function syncSelectAllCheckbox() {
  const selectAll = document.getElementById('select-all-invoices');
  if (!selectAll) return;
  if (!currentLoadedInvoices || currentLoadedInvoices.length === 0) {
    selectAll.checked = false;
    selectAll.indeterminate = false;
    return;
  }
  const checkedOnPage = currentLoadedInvoices.filter(inv => selectedInvoices.has(inv.id)).length;
  selectAll.checked = checkedOnPage === currentLoadedInvoices.length;
  selectAll.indeterminate = checkedOnPage > 0 && checkedOnPage < currentLoadedInvoices.length;
}

function updateBulkBarUI() {
  const bar = document.getElementById('bulk-action-bar');
  const countEl = document.getElementById('bulk-selected-count');
  const totalEl = document.getElementById('bulk-selected-total');
  if (!bar) return;

  const count = selectedInvoices.size;
  if (count === 0) {
    bar.classList.remove('active');
    return;
  }

  let totalSum = 0;
  selectedInvoices.forEach(inv => {
    const fx = (inv.currency && inv.currency !== 'INR' && Number(inv.exchangeRate) > 0) ? Number(inv.exchangeRate) : 1.0;
    totalSum += Number(inv.inrGrandTotal || (Number(inv.grandTotal || 0) * fx));
  });

  if (countEl) countEl.textContent = String(count);
  if (totalEl) {
    totalEl.textContent = typeof formatDisplayCurrency === 'function'
      ? formatDisplayCurrency(totalSum)
      : formatCurrency(totalSum);
  }
  bar.classList.add('active');
}

function clearBulkSelection() {
  selectedInvoices.clear();
  document.querySelectorAll('#invoices-body .inv-row-checkbox').forEach(cb => {
    cb.checked = false;
    cb.closest('tr')?.classList.remove('bulk-row-selected');
  });
  syncSelectAllCheckbox();
  updateBulkBarUI();
}

function setupBulkActions() {
  const selectAll = document.getElementById('select-all-invoices');
  if (selectAll) {
    selectAll.addEventListener('change', () => {
      const check = selectAll.checked;
      currentLoadedInvoices.forEach(inv => {
        if (check) selectedInvoices.set(inv.id, inv);
        else selectedInvoices.delete(inv.id);
      });
      document.querySelectorAll('#invoices-body .inv-row-checkbox').forEach(cb => {
        cb.checked = check;
        const tr = cb.closest('tr');
        if (tr) tr.classList.toggle('bulk-row-selected', check);
      });
      selectAll.indeterminate = false;
      updateBulkBarUI();
    });
  }

  document.getElementById('bulk-clear-btn')?.addEventListener('click', clearBulkSelection);
  document.getElementById('bulk-mark-paid-btn')?.addEventListener('click', bulkMarkInvoicesPaid);
  document.getElementById('bulk-zip-pdf-btn')?.addEventListener('click', bulkDownloadPdfZip);
  document.getElementById('bulk-csv-btn')?.addEventListener('click', bulkExportSelectedCsv);
  document.getElementById('bulk-delete-btn')?.addEventListener('click', bulkDeleteSelectedInvoices);
}

async function bulkMarkInvoicesPaid() {
  const ids = Array.from(selectedInvoices.keys());
  if (ids.length === 0) return;

  const method = document.getElementById('bulk-pay-method')?.value || 'Bank Transfer';
  const ok = await showConfirmDialog({
    title: `Mark ${ids.length} Invoice(s) as Paid?`,
    message: `Remaining balances on selected unpaid invoices will be recorded as paid via ${method}. Already-paid invoices will be skipped.`,
    confirmText: 'Mark Paid',
    isDanger: false
  });
  if (!ok) return;

  const btn = document.getElementById('bulk-mark-paid-btn');
  try {
    if (btn) btn.disabled = true;
    const res = await apiRequest('POST', '/api/invoices/bulk/mark-paid', {
      ids,
      paymentMethod: method
    });
    const updated = res?.updatedCount || 0;
    const skipped = res?.skippedCount || 0;
    const msg = skipped > 0
      ? `Marked ${updated} invoice(s) paid (${skipped} skipped)`
      : `Marked ${updated} invoice(s) paid (${formatCurrency(res?.totalAmountRecorded || 0)})`;
    if (typeof showToast === 'function') showToast(msg, updated > 0 ? 'success' : 'info');
    clearBulkSelection();
    loadInvoices();
  } catch (err) {
    if (typeof showToast === 'function') showToast(err.message || 'Bulk mark paid failed', 'error');
  } finally {
    if (btn) btn.disabled = false;
  }
}

async function downloadBinaryBulkEndpoint(url, ids, filename, buttonId, successMsg) {
  const btn = document.getElementById(buttonId);
  const origHtml = btn ? btn.innerHTML : '';
  try {
    if (btn) {
      btn.disabled = true;
      btn.textContent = 'Preparing...';
    }
    const token = localStorage.getItem('token');
    const base = typeof API_BASE_URL !== 'undefined' ? API_BASE_URL : '';
    const res = await fetch(`${base}${url}`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {})
      },
      body: JSON.stringify({ ids })
    });
    if (res.status === 401 || res.status === 403) {
      window.location.href = 'login.html';
      return;
    }
    if (!res.ok) {
      const errData = await res.json().catch(() => ({}));
      throw new Error(errData.message || errData.error || 'Download failed');
    }
    const blob = await res.blob();
    const objUrl = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = objUrl;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(objUrl);
    if (typeof showToast === 'function') showToast(successMsg, 'success');
  } catch (err) {
    if (typeof showToast === 'function') showToast(err.message || 'Download failed', 'error');
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.innerHTML = origHtml;
    }
  }
}

async function bulkDownloadPdfZip() {
  const ids = Array.from(selectedInvoices.keys());
  if (ids.length === 0) return;
  if (ids.length > 25) {
    if (typeof showToast === 'function') showToast('Please select up to 25 invoices per ZIP download', 'warning');
    return;
  }
  const today = new Date().toISOString().split('T')[0];
  await downloadBinaryBulkEndpoint(
    '/api/invoices/bulk/pdf-zip',
    ids,
    `invoices_batch_${today}.zip`,
    'bulk-zip-pdf-btn',
    `Downloaded ${ids.length} invoice PDF(s) as ZIP!`
  );
}

async function bulkExportSelectedCsv() {
  const ids = Array.from(selectedInvoices.keys());
  if (ids.length === 0) return;
  const today = new Date().toISOString().split('T')[0];
  await downloadBinaryBulkEndpoint(
    '/api/invoices/bulk/csv',
    ids,
    `selected_invoices_${today}.csv`,
    'bulk-csv-btn',
    `Exported ${ids.length} selected invoice(s) to CSV!`
  );
}

async function bulkDeleteSelectedInvoices() {
  const ids = Array.from(selectedInvoices.keys());
  if (ids.length === 0) return;

  const ok = await showConfirmDialog({
    title: `Delete ${ids.length} Selected Invoice(s)?`,
    message: `Are you sure you want to permanently delete ${ids.length} invoice(s)? This cannot be undone.`,
    confirmText: `Delete ${ids.length}`,
    isDanger: true
  });
  if (!ok) return;

  const btn = document.getElementById('bulk-delete-btn');
  try {
    if (btn) btn.disabled = true;
    const res = await apiRequest('POST', '/api/invoices/bulk/delete', { ids });
    if (typeof showToast === 'function') showToast(`Deleted ${res?.deletedCount || ids.length} invoice(s)`, 'success');
    const deletedOnPage = currentLoadedInvoices.filter(inv => selectedInvoices.has(inv.id)).length;
    clearBulkSelection();
    if (deletedOnPage >= currentLoadedInvoices.length && currentInvPage > 0) {
      currentInvPage -= 1;
    }
    loadInvoices();
  } catch (err) {
    if (typeof showToast === 'function') showToast(err.message || 'Bulk delete failed', 'error');
  } finally {
    if (btn) btn.disabled = false;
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

    const esc = window.escapeHtml || ((s) => String(s ?? ''));
    list.forEach(cn => {
      const tr = document.createElement('tr');
      tr.innerHTML = `
        <td><strong style="color:#7c3aed;">${esc(cn.creditNoteNumber)}</strong></td>
        <td><a href="invoice-detail.html?id=${Number(cn.invoiceId)}" style="font-weight:600;">${esc(cn.invoiceNumber)}</a></td>
        <td>${esc(cn.customerName || 'Client')}</td>
        <td>${formatDate(cn.issueDate)}</td>
        <td>
          <div style="font-weight:600;color:#0f172a;">${esc(cn.reason)}</div>
          <div style="font-size:11.5px;color:#64748b;">${esc(cn.refundMethod || 'Credit Balance')}${cn.restockItems ? ' &bull; Restocked' : ''}</div>
        </td>
        <td style="text-align:right;font-weight:700;color:#7c3aed;">-${formatCurrency(cn.amount, cn.currency || 'INR')}</td>
        <td style="text-align:center;">
          <a href="invoice-detail.html?id=${Number(cn.invoiceId)}" class="btn btn-sm btn-secondary">View Invoice</a>
          <button onclick="voidCreditNote(${Number(cn.id)})" class="btn btn-sm btn-danger">Void</button>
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
    selectedInvoices.delete(Number(id));
    selectedInvoices.delete(String(id));
    updateBulkBarUI();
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
