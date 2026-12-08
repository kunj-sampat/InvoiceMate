// js/estimates.js
// Estimates page — lists invoices with isEstimate=true using server-side Pageable

let currentEstPage = 0;
let estPageSize = 10;
let lastEstimatesPaged = null;

function fmtEstCurrency(inrVal) {
  return typeof formatDisplayCurrency === 'function'
    ? formatDisplayCurrency(inrVal)
    : formatCurrency(inrVal);
}

document.addEventListener('DOMContentLoaded', () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      if (lastEstimatesPaged) renderEstimatesView(lastEstimatesPaged);
    }, '.invoza-page-header .invoza-toolbar-actions');
  }
  loadEstimates();

  const searchInput = document.getElementById('estimate-search');
  if (searchInput) {
    let timer;
    searchInput.addEventListener('input', () => {
      clearTimeout(timer);
      timer = setTimeout(() => {
        currentEstPage = 0;
        loadEstimates();
      }, 300);
    });
  }

  document.getElementById('estimate-status-filter')?.addEventListener('change', () => {
    currentEstPage = 0;
    loadEstimates();
  });

  const applyBtn = document.getElementById('apply-estimate-filters');
  if (applyBtn) applyBtn.addEventListener('click', () => {
    currentEstPage = 0;
    loadEstimates();
  });
});

async function loadEstimates() {
  const search = document.getElementById('estimate-search')?.value.trim() || '';
  const status = document.getElementById('estimate-status-filter')?.value || '';

  const params = new URLSearchParams({
    isEstimate: 'true',
    page: String(currentEstPage),
    size: String(estPageSize)
  });
  if (search) params.append('search', search);
  if (status) params.append('status', status);

  try {
    const paged = await apiRequest('GET', `/api/invoices/paged?${params.toString()}`);
    lastEstimatesPaged = paged;
    renderEstimatesView(paged);
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load estimates', 'error');
  }
}

function renderEstimatesView(paged) {
    const data = paged?.content || [];
    const tbody = document.getElementById('estimates-body');
    if (!tbody) return;

    tbody.innerHTML = '';

    if (paged?.summary) {
      updateSummaryFromServer(paged.summary);
    } else {
      updateSummary(data);
    }

    if (data.length === 0) {
      tbody.innerHTML = `
        <tr><td colspan="7" style="text-align:center; padding:48px; color:var(--color-text-tertiary);">
          No estimates found. Create your first estimate.
        </td></tr>`;
      if (typeof renderPaginationBar === 'function') renderPaginationBar('estimates-pagination', paged);
      return;
    }

    const esc = window.escapeHtml || ((s) => String(s ?? ''));
    data.forEach(est => {
      const tr = document.createElement('tr');
      const convertAction = est.convertedInvoiceId
        ? `<a href="invoice-detail.html?id=${Number(est.convertedInvoiceId)}" style="color:#059669;font-size:13px;font-weight:600;">View Invoice &rarr;</a>`
        : `<button onclick="convertToInvoice('${Number(est.id)}')" style="color:#059669; background:none; border:none; font-size:13px; cursor:pointer; font-weight:600;">Convert to Invoice</button>`;

      const estCurr = est.currency || 'INR';
      const amtMeta = typeof formatInvoiceDisplayMeta === 'function'
        ? formatInvoiceDisplayMeta(est)
        : {
            primary: formatCurrency(est.grandTotal, estCurr),
            secondary: estCurr !== 'INR'
              ? formatCurrency(est.inrGrandTotal || ((est.grandTotal || 0) * (est.exchangeRate || 1)), 'INR')
              : ''
          };

      tr.innerHTML = `
        <td><a href="invoice-detail.html?id=${Number(est.id)}" style="font-weight:600;">${esc(est.invoiceNumber)}</a></td>
        <td>${typeof renderClientNameHtml === 'function' ? renderClientNameHtml(est) : esc(est.customerName || 'Customer Deleted')}</td>
        <td>${formatDate(est.invoiceDate)}</td>
        <td>${formatDate(est.dueDate)}</td>
        <td style="text-align:right;font-weight:600;">
          <div>${amtMeta.primary}</div>
          ${amtMeta.secondary ? `<div style="font-size:11px;font-weight:500;color:#64748b;">&approx; ${amtMeta.secondary}</div>` : ''}
        </td>
        <td style="text-align:center;"><span class="badge ${getEstimateBadgeClass(est.status)}">${esc(est.status || 'DRAFT')}</span></td>
        <td>
          <div class="action-links" style="justify-content:center;">
            <a href="invoice-detail.html?id=${Number(est.id)}">View</a>
            ${convertAction}
            <button onclick="deleteEstimate('${Number(est.id)}')" style="color:var(--color-danger); background:none; border:none; font-size:13px; cursor:pointer; font-weight:500;">Delete</button>
          </div>
        </td>
      `;
      tbody.appendChild(tr);
    });

    if (typeof renderPaginationBar === 'function') {
      renderPaginationBar(
        'estimates-pagination',
        paged,
        (nextPage) => { currentEstPage = nextPage; loadEstimates(); },
        (newSize) => { estPageSize = newSize; currentEstPage = 0; loadEstimates(); }
      );
    }
}

function getEstimateBadgeClass(status) {
  const s = (status || '').toUpperCase();
  if (s === 'ACCEPTED' || s === 'CONVERTED') return 'badge-success';
  if (s === 'DECLINED') return 'badge-danger';
  if (s === 'SENT') return 'badge-info';
  return 'badge-secondary';
}

function updateSummaryFromServer(summary) {
  const el = id => document.getElementById(id);
  if (el('est-total-count')) el('est-total-count').textContent = summary.totalCount ?? 0;
  if (el('est-accepted-count')) el('est-accepted-count').textContent = summary.acceptedCount ?? 0;
  if (el('est-pending-count')) el('est-pending-count').textContent = summary.pendingCount ?? 0;
  if (el('est-total-value')) el('est-total-value').textContent = fmtEstCurrency(summary.totalValue || 0);
}

function updateSummary(estimates) {
  const total = estimates.length;
  const accepted = estimates.filter(e => ['ACCEPTED', 'CONVERTED'].includes((e.status || '').toUpperCase())).length;
  const pending = estimates.filter(e => !['ACCEPTED', 'DECLINED', 'CONVERTED'].includes((e.status || '').toUpperCase())).length;
  const totalValue = estimates.reduce((sum, e) => {
    const fx = (e.currency && e.currency !== 'INR' && Number(e.exchangeRate) > 0) ? Number(e.exchangeRate) : 1.0;
    return sum + (e.inrGrandTotal || ((e.grandTotal || 0) * fx));
  }, 0);
  updateSummaryFromServer({ totalCount: total, acceptedCount: accepted, pendingCount: pending, totalValue });
}

async function convertToInvoice(id) {
  const ok = await showConfirmDialog({
    title: 'Convert to Invoice?',
    message: 'Convert this estimate into a numbered tax invoice and deduct tracked inventory stock?',
    confirmText: 'Convert Now',
    cancelText: 'Keep as Estimate',
    isDanger: false
  });
  if (!ok) return;
  try {
    const newInvoice = await apiRequest('POST', `/api/invoices/${id}/convert`);
    if (newInvoice && newInvoice.id) {
      if (typeof showToast === 'function') {
        showToast(`Converted to ${newInvoice.invoiceNumber}!`, 'success');
      }
      setTimeout(() => { window.location.href = `invoice-detail.html?id=${newInvoice.id}`; }, 900);
    }
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message || 'Conversion failed', 'error');
  }
}

async function deleteEstimate(id) {
  const ok = await showConfirmDialog({
    title: 'Delete Estimate?',
    message: 'Are you sure you want to permanently delete this estimate quotation?',
    confirmText: 'Delete Estimate',
    isDanger: true
  });
  if (!ok) return;
  try {
    await apiRequest('DELETE', `/api/invoices/${id}`);
    if (typeof showToast === 'function') showToast('Estimate deleted', 'success');
    loadEstimates();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message, 'error');
  }
}
