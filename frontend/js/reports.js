// js/reports.js — Sales Analytics & GST Tax Summary / CA Filing Preparation

let currentGstData = null;
let currentSalesData = null;
let currentAgingData = null;
let selectedQuarter = 'Q1';
let selectedMode = 'QUARTER'; // 'QUARTER', 'MONTH', 'FY'

function fmtReportCurr(inrVal) {
  return typeof formatDisplayCurrency === 'function'
    ? formatDisplayCurrency(inrVal)
    : formatCurrency(inrVal);
}

document.addEventListener('DOMContentLoaded', async () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      if (currentGstData) renderGstReport(currentGstData);
      if (currentSalesData) renderSalesReport(currentSalesData);
      if (currentAgingData) renderArAging(currentAgingData);
    }, '.invoza-page-header > div:last-child');
  }
  setupTabs();
  setupFilterModes();
  setupQuarterButtons();

  document.getElementById('gst-year-select')?.addEventListener('change', loadGstReport);
  document.getElementById('gst-month-select')?.addEventListener('change', loadGstReport);
  document.getElementById('export-gst-csv-btn')?.addEventListener('click', () => {
    exportGstCsv();
  });

  document.getElementById('print-report-btn')?.addEventListener('click', () => {
    window.print();
  });

  document.getElementById('generate-report-btn')?.addEventListener('click', loadSalesReport);

  await loadCustomersForFilter();

  // Load GST report by default
  loadGstReport();
});

function setupTabs() {
  const tabGst    = document.getElementById('tab-btn-gst');
  const tabSales  = document.getElementById('tab-btn-sales');
  const tabAging  = document.getElementById('tab-btn-aging');
  const tabExport = document.getElementById('tab-btn-export');

  const contentGst    = document.getElementById('tab-content-gst');
  const contentSales  = document.getElementById('tab-content-sales');
  const contentAging  = document.getElementById('tab-content-aging');
  const contentExport = document.getElementById('tab-content-export');

  const allTabs     = [tabGst, tabSales, tabAging, tabExport];
  const allContents = [contentGst, contentSales, contentAging, contentExport];

  function activateTab(activeTab, activeContent) {
    allTabs.forEach(t => t && t.classList.remove('active'));
    allContents.forEach(c => c && (c.style.display = 'none'));
    if (activeTab) activeTab.classList.add('active');
    if (activeContent) activeContent.style.display = 'block';
  }

  if (tabGst) {
    tabGst.addEventListener('click', () => {
      activateTab(tabGst, contentGst);
    });
  }

  if (tabSales) {
    tabSales.addEventListener('click', () => {
      activateTab(tabSales, contentSales);
      loadSalesReport();
    });
  }

  if (tabAging) {
    tabAging.addEventListener('click', () => {
      activateTab(tabAging, contentAging);
      loadArAging();
    });
  }

  if (tabExport) {
    tabExport.addEventListener('click', () => {
      activateTab(tabExport, contentExport);
    });
  }
}

function setupFilterModes() {
  const btnQuarter = document.getElementById('mode-btn-quarter');
  const btnMonth = document.getElementById('mode-btn-month');
  const btnFy = document.getElementById('mode-btn-fy');

  const controlQuarter = document.getElementById('period-control-quarter');
  const controlMonth = document.getElementById('period-control-month');

  function setMode(mode) {
    selectedMode = mode;
    [btnQuarter, btnMonth, btnFy].forEach(b => {
      if (b) {
        b.style.background = 'transparent';
        b.style.color = '#64748b';
        b.classList.remove('active');
      }
    });

    let activeBtn = btnQuarter;
    if (mode === 'MONTH') activeBtn = btnMonth;
    if (mode === 'FY') activeBtn = btnFy;

    if (activeBtn) {
      activeBtn.style.background = '#205646';
      activeBtn.style.color = '#ffffff';
      activeBtn.classList.add('active');
    }

    if (controlQuarter) controlQuarter.style.display = mode === 'QUARTER' ? 'block' : 'none';
    if (controlMonth) controlMonth.style.display = mode === 'MONTH' ? 'block' : 'none';

    loadGstReport();
  }

  btnQuarter?.addEventListener('click', () => setMode('QUARTER'));
  btnMonth?.addEventListener('click', () => setMode('MONTH'));
  btnFy?.addEventListener('click', () => setMode('FY'));
}

function setupQuarterButtons() {
  const buttons = document.querySelectorAll('.quarter-btn');
  buttons.forEach(btn => {
    btn.addEventListener('click', () => {
      buttons.forEach(b => b.classList.remove('active'));
      btn.classList.add('active');
      selectedQuarter = btn.getAttribute('data-quarter') || 'Q1';
      loadGstReport();
    });
  });
}

// ==========================================================================
// 1. GST REPORT (MONTH / QUARTER / FY)
// ==========================================================================
async function loadGstReport() {
  const year = document.getElementById('gst-year-select')?.value || 2026;
  const month = document.getElementById('gst-month-select')?.value || 10;

  const params = new URLSearchParams();
  params.append('periodType', selectedMode);
  params.append('year', year);
  if (selectedMode === 'QUARTER') {
    params.append('quarter', selectedQuarter);
  } else if (selectedMode === 'MONTH') {
    params.append('month', month);
  } else {
    params.append('quarter', 'ALL');
  }

  const url = `/api/reports/gst-report?${params.toString()}`;

  const invBody = document.getElementById('gst-invoices-body');
  if (invBody) {
    invBody.innerHTML = `
      <tr>
        <td colspan="11" style="text-align: center; padding: 36px;">
          <div style="display:inline-flex; align-items:center; gap:10px; color:#64748b; font-weight:600; font-size:13px;">
            <div class="invoza-bar-loader">
              <span></span><span></span><span></span><span></span>
            </div>
            <span>Calculating GST filing summary...</span>
          </div>
        </td>
      </tr>
    `;
  }

  try {
    const data = await apiRequest('GET', url);
    if (!data) return;
    currentGstData = data;
    renderGstReport(data);
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load GST tax report', 'error');
  }
}

function renderGstReport(data) {
    // Period label
    const labelEl = document.getElementById('gst-period-label');
    if (labelEl) labelEl.textContent = `Showing filing data for ${data.dateRangeLabel || ''}`;

    // Summary cards
    const setEl = (id, val) => {
      const el = document.getElementById(id);
      if (el) el.textContent = val;
    };

    setEl('gst-taxable-val', fmtReportCurr(data.totalTaxableAmount || 0));
    setEl('gst-total-tax', fmtReportCurr(data.totalGstAmount || 0));
    setEl('gst-cgst-val', fmtReportCurr(data.totalCgstAmount || 0));
    setEl('gst-sgst-val', fmtReportCurr(data.totalSgstAmount || 0));
    setEl('gst-igst-val', fmtReportCurr(data.totalIgstAmount || 0));
    setEl('gst-invoice-count', `${data.totalInvoiceCount || 0} filed invoices`);

    // Slabs table
    const slabsBody = document.getElementById('gst-slabs-body');
    if (slabsBody) {
      slabsBody.innerHTML = '';
      if (data.slabBreakdowns && data.slabBreakdowns.length > 0) {
        data.slabBreakdowns.forEach(s => {
          const tr = document.createElement('tr');
          tr.innerHTML = `
            <td><strong>${s.rate}% GST Slab</strong></td>
            <td>${s.invoiceCount || 0}</td>
            <td style="text-align: right;">${fmtReportCurr(s.taxableAmount || 0)}</td>
            <td style="text-align: right; color: var(--color-text-secondary);">${fmtReportCurr(s.cgstAmount || 0)}</td>
            <td style="text-align: right; color: var(--color-text-secondary);">${fmtReportCurr(s.sgstAmount || 0)}</td>
            <td style="text-align: right; color: var(--color-text-secondary);">${fmtReportCurr(s.igstAmount || 0)}</td>
            <td style="text-align: right; font-weight: 700; color: #205646;">${fmtReportCurr(s.totalTaxAmount || 0)}</td>
          `;
          slabsBody.appendChild(tr);
        });
      } else {
        slabsBody.innerHTML = '<tr><td colspan="7" class="text-center">No tax data for this period.</td></tr>';
      }
    }

    // Invoices list
    const invBody = document.getElementById('gst-invoices-body');
    const tableCountEl = document.getElementById('gst-invoice-table-count');
    if (tableCountEl) {
      tableCountEl.textContent = `${(data.invoices || []).length} invoices`;
    }

    if (invBody) {
      invBody.innerHTML = '';
      if (data.invoices && data.invoices.length > 0) {
        const esc = window.escapeHtml || ((s) => String(s ?? ''));
        data.invoices.forEach(inv => {
          const tr = document.createElement('tr');
          const gstinDisplay = (inv.customerGstin && inv.customerGstin !== 'N/A')
            ? `<span style="font-family: monospace; font-size: 12px; background: #f8fafc; padding: 2px 6px; border-radius: 4px; border: 1px solid #e2e8f0;">${esc(inv.customerGstin)}</span>`
            : '<span style="color: #94a3b8; font-size: 12px;">N/A</span>';

          const isForeignGst = inv.currency && inv.currency !== 'INR' && Number(inv.foreignGrandTotal) > 0;
          const foreignGstSub = isForeignGst
            ? `<div style="font-size:11px;font-weight:500;color:#64748b;">Billed: ${formatCurrency(inv.foreignGrandTotal, inv.currency)}</div>`
            : '';

          tr.innerHTML = `
            <td><a href="invoice-detail.html?id=${Number(inv.id)}" style="font-weight:700; color:#205646; text-decoration: none;">${esc(inv.invoiceNumber)}</a></td>
            <td style="color: #64748b;">${formatDate(inv.invoiceDate)}</td>
            <td><strong>${typeof renderClientNameHtml === 'function' ? renderClientNameHtml(inv) : esc(inv.customerName || 'Customer Deleted')}</strong></td>
            <td>${gstinDisplay}</td>
            <td style="text-align: right;">${fmtReportCurr(inv.taxableAmount)}</td>
            <td style="text-align: center;"><span class="badge badge-info" style="font-size: 11px;">${Number(inv.gstPercent || 0)}%</span></td>
            <td style="text-align: right; color: #64748b;">${fmtReportCurr(inv.cgstAmount)}</td>
            <td style="text-align: right; color: #64748b;">${fmtReportCurr(inv.sgstAmount)}</td>
            <td style="text-align: right; color: #64748b;">${fmtReportCurr(inv.igstAmount || 0)}</td>
            <td style="text-align: right; font-weight: 700; color: #0f172a;"><div>${fmtReportCurr(inv.grandTotal)}</div>${foreignGstSub}</td>
            <td style="text-align: center;"><span class="badge ${getStatusBadgeClass(inv.status)}">${esc(inv.status)}</span></td>
          `;
          invBody.appendChild(tr);
        });
      } else {
        invBody.innerHTML = '<tr><td colspan="11" class="text-center" style="padding: 36px; color: var(--color-text-tertiary);">No outward supplies in this selected filing period.</td></tr>';
      }
    }
}

// Backward-compatible alias
window.loadGstQuarterly = loadGstReport;

// ==========================================================================
// 2. EXPORT GST REPORT CSV (FORMATTED FOR CHARTERED ACCOUNTANT)
// ==========================================================================
function exportGstCsv() {
  if (!currentGstData || !currentGstData.invoices || currentGstData.invoices.length === 0) {
    if (typeof showToast === 'function') showToast('No data to export for this period', 'warning');
    return;
  }

  const rows = [
    [
      'Invoice Number',
      'Invoice Date',
      'Customer Name',
      'Customer GSTIN',
      'Taxable Value (INR)',
      'GST Rate (%)',
      'CGST (INR)',
      'SGST (INR)',
      'IGST (INR)',
      'Total GST (INR)',
      'Grand Total (INR)',
      'Currency',
      'Foreign Total',
      'Filing Status'
    ]
  ];

  currentGstData.invoices.forEach(i => {
    rows.push([
      `"${i.invoiceNumber}"`,
      `"${i.invoiceDate}"`,
      `"${(i.customerName || '').replace(/"/g, '""')}"`,
      `"${i.customerGstin && i.customerGstin !== 'N/A' ? i.customerGstin : ''}"`,
      (i.taxableAmount || 0).toFixed(2),
      i.gstPercent,
      (i.cgstAmount || 0).toFixed(2),
      (i.sgstAmount || 0).toFixed(2),
      (i.igstAmount || 0).toFixed(2),
      (i.totalGst || 0).toFixed(2),
      (i.grandTotal || 0).toFixed(2),
      `"${i.currency || 'INR'}"`,
      (i.foreignGrandTotal || i.grandTotal || 0).toFixed(2),
      `"${i.status}"`
    ]);
  });

  const csvContent = 'data:text/csv;charset=utf-8,' + rows.map(e => e.join(',')).join('\n');
  const encodedUri = encodeURI(csvContent);
  const link = document.createElement('a');
  link.setAttribute('href', encodedUri);
  
  let filenamePeriod = `${currentGstData.year}_${currentGstData.periodType}`;
  if (currentGstData.periodType === 'QUARTER') filenamePeriod += `_${currentGstData.quarter}`;
  if (currentGstData.periodType === 'MONTH') filenamePeriod += `_Month${currentGstData.month}`;

  link.setAttribute('download', `InvoiceMate_GST_Report_${filenamePeriod}.csv`);
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);

  if (typeof showToast === 'function') showToast('GST Report CSV exported successfully for CA review', 'success');
}

// ==========================================================================
// 3. SALES OVERVIEW & ANALYTICS TAB
// ==========================================================================
async function loadCustomersForFilter() {
  try {
    const customers = await apiRequest('GET', '/api/customers');
    const select = document.getElementById('report-customer');
    if (select && Array.isArray(customers)) {
      customers.forEach(c => {
        const opt = document.createElement('option');
        opt.value = c.id;
        opt.textContent = c.name;
        select.appendChild(opt);
      });
    }
  } catch(e) {}
}

async function loadSalesReport() {
  const from = document.getElementById('report-from')?.value;
  const to = document.getElementById('report-to')?.value;
  const custId = document.getElementById('report-customer')?.value;

  const params = new URLSearchParams();
  if (from) params.append('from', from);
  if (to) params.append('to', to);
  if (custId) params.append('customerId', custId);

  try {
    const summary = await apiRequest('GET', `/api/reports?${params.toString()}`);
    currentSalesData = summary;
    renderSalesReport(summary);
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to load sales report', 'error');
  }
}

function renderSalesReport(summary) {
    if (summary) {
      const setEl = (id, val) => {
        const el = document.getElementById(id);
        if (el) el.textContent = val;
      };
      setEl('report-invoices', summary.totalInvoices || 0);
      setEl('report-revenue', fmtReportCurr(summary.totalRevenue || 0));
      setEl('report-paid', fmtReportCurr(summary.totalPaid || 0));
      setEl('report-outstanding', fmtReportCurr(summary.outstanding || 0));
    }

    const invTbody = document.getElementById('report-invoices-body');
    if (invTbody && summary && summary.invoices) {
      invTbody.innerHTML = '';
      if (summary.invoices.length > 0) {
        const esc = window.escapeHtml || ((s) => String(s ?? ''));
        summary.invoices.forEach(inv => {
          const tr = document.createElement('tr');
          const amtMeta = typeof formatInvoiceDisplayMeta === 'function'
            ? formatInvoiceDisplayMeta(inv)
            : {
                primary: formatCurrency(inv.grandTotal, inv.currency || 'INR'),
                secondary: (inv.currency && inv.currency !== 'INR')
                  ? formatCurrency(inv.inrGrandTotal || ((inv.grandTotal || 0) * (inv.exchangeRate || 1)), 'INR')
                  : ''
              };
          tr.innerHTML = `
            <td><a href="invoice-detail.html?id=${Number(inv.id)}" style="font-weight:700; color:#205646; text-decoration:none;">${esc(inv.invoiceNumber)}</a></td>
            <td style="color:#64748b;">${formatDate(inv.invoiceDate)}</td>
            <td><strong>${typeof renderClientNameHtml === 'function' ? renderClientNameHtml(inv) : esc(inv.customerName || 'Customer Deleted')}</strong></td>
            <td><span class="badge ${getStatusBadgeClass(inv.status)}">${esc(inv.status)}</span></td>
            <td style="text-align: right; font-weight:700; color:#0f172a;"><div>${amtMeta.primary}</div>${amtMeta.secondary ? `<div style="font-size:11px;font-weight:500;color:#64748b;">&approx; ${amtMeta.secondary}</div>` : ''}</td>
          `;
          invTbody.appendChild(tr);
        });
      } else {
        invTbody.innerHTML = '<tr><td colspan="5" class="text-center" style="padding:32px; color:var(--color-text-tertiary);">No sales in this period.</td></tr>';
      }
    }
}

async function downloadBackup(type) {
  let endpoint = '/api/export/backup/json';
  let defaultFilename = `invoicemate_backup_${new Date().toISOString().split('T')[0]}.json`;

  if (type === 'invoices') {
    endpoint = '/api/export/invoices/csv';
    defaultFilename = `invoices_export_${new Date().toISOString().split('T')[0]}.csv`;
  } else if (type === 'customers') {
    endpoint = '/api/export/customers/csv';
    defaultFilename = `customers_export_${new Date().toISOString().split('T')[0]}.csv`;
  }

  try {
    if (typeof showToast === 'function') showToast('Preparing your export download...', 'info');
    const token = localStorage.getItem('token');
    const res = await fetch(endpoint, {
      headers: {
        'Authorization': `Bearer ${token}`
      }
    });

    if (!res.ok) throw new Error('Download failed: ' + res.status);

    const blob = await res.blob();
    const url = window.URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = defaultFilename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    window.URL.revokeObjectURL(url);

    if (typeof showToast === 'function') showToast('File downloaded successfully!', 'success');
  } catch (err) {
    console.error('Backup download error:', err);
    if (typeof showToast === 'function') showToast(err.message || 'Failed to download backup', 'error');
  }
}

window.downloadBackup = downloadBackup;
window.loadAiInsights = loadAiInsights;

// ================================================================
// AR AGING & RECEIVABLES
// ================================================================
async function loadArAging(forceRefresh = false) {
  const tbody = document.getElementById('aging-table-body');
  if (!tbody) return;
  tbody.innerHTML = '<tr><td colspan="6" style="text-align:center;color:#64748b;padding:32px;">Loading…</td></tr>';

  try {
    if (forceRefresh && typeof _apiCache !== 'undefined') {
      _apiCache.invalidateAll();
    }
    const data = await apiRequest('GET', '/api/reports/aging');
    if (!data) return;
    currentAgingData = data;
    renderArAging(data);
  } catch (err) {
    console.error('AR Aging error:', err);
    if (tbody) tbody.innerHTML = '<tr><td colspan="6" style="text-align:center;color:#ef4444;padding:32px;">Failed to load aging data. Please try again.</td></tr>';
  }
}

function renderArAging(data) {
    const tbody = document.getElementById('aging-table-body');
    if (!tbody || !data) return;

    const esc = s => String(s ?? '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    const fmt = v => fmtReportCurr(v || 0);
    const setEl = (id, val) => { const el = document.getElementById(id); if (el) el.textContent = val; };

    setEl('aging-current',       fmt(data.current));
    setEl('aging-0-30',          fmt(data.bucket0to30));
    setEl('aging-31-60',         fmt(data.bucket31to60));
    setEl('aging-61-90',         fmt(data.bucket61to90));
    setEl('aging-90plus',        fmt(data.bucket90plus));
    setEl('aging-current-count', (data.countCurrent  || 0) + ' invoice' + (data.countCurrent  === 1 ? '' : 's'));
    setEl('aging-0-30-count',    (data.count0to30    || 0) + ' invoice' + (data.count0to30    === 1 ? '' : 's'));
    setEl('aging-31-60-count',   (data.count31to60   || 0) + ' invoice' + (data.count31to60   === 1 ? '' : 's'));
    setEl('aging-61-90-count',   (data.count61to90   || 0) + ' invoice' + (data.count61to90   === 1 ? '' : 's'));
    setEl('aging-90plus-count',  (data.count90plus   || 0) + ' invoice' + (data.count90plus   === 1 ? '' : 's'));

    const invoices = data.invoices || [];
    if (invoices.length === 0) {
      tbody.innerHTML = '<tr><td colspan="6" style="text-align:center;color:#22c55e;padding:32px;font-weight:600;">No outstanding receivables — all invoices are current or paid!</td></tr>';
      return;
    }

    const bucketColors = {
      'CURRENT': { bg: '#f0fdf4', color: '#16a34a', label: 'Current' },
      '0-30':    { bg: '#fefce8', color: '#ca8a04', label: '1–30 days' },
      '31-60':   { bg: '#fff7ed', color: '#ea580c', label: '31–60 days' },
      '61-90':   { bg: '#fef2f2', color: '#dc2626', label: '61–90 days' },
      '90+':     { bg: '#fef2f2', color: '#7f1d1d', label: '90+ days' }
    };

    tbody.innerHTML = invoices.map(inv => {
      const bc = bucketColors[inv.bucket] || bucketColors['CURRENT'];
      const daysLabel = inv.daysOverdue > 0 ? `${inv.daysOverdue} days` : 'Not due';
      return `<tr>
        <td><a href="invoice-detail.html?id=${encodeURIComponent(inv.id)}" style="color:#205646;font-weight:600;">${esc(inv.invoiceNumber)}</a></td>
        <td>${esc(inv.customerName)}</td>
        <td style="color:#64748b;">${esc(inv.dueDate)}</td>
        <td style="text-align:center;font-weight:600;color:${bc.color};">${daysLabel}</td>
        <td style="text-align:center;">
          <span style="background:${bc.bg};color:${bc.color};padding:3px 10px;border-radius:12px;font-size:11.5px;font-weight:600;">${bc.label}</span>
        </td>
        <td style="text-align:right;font-weight:700;color:#1e293b;">
          <div>${fmt(inv.outstanding)}</div>
          ${(inv.currency && inv.currency !== 'INR' && Number(inv.foreignOutstanding) > 0) ? `<div style="font-size:11px;font-weight:500;color:#64748b;">Billed: ${formatCurrency(inv.foreignOutstanding, inv.currency)}</div>` : ''}
        </td>
      </tr>`;
    }).join('');
}

window.loadArAging = loadArAging;
