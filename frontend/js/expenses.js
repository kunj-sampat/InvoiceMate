// js/expenses.js — Expense & Profit Tracker Controller

let currentExpenses = [];
let currentProfitData = null;
let lastExpensesPaged = null;
let currentExpPage = 0;
let expPageSize = 10;
let expModalFxRate = 1.0;
let expModalFxSeq = 0;

function syncExpenseModalCurrencyUi(fetchRate = false) {
  const currSel = document.getElementById('expense-input-currency');
  const amtLbl = document.getElementById('expense-input-amount-label');
  const preview = document.getElementById('expense-fx-preview');
  const amtInput = document.getElementById('expense-input-amount');

  const code = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(currSel?.value || 'INR')
    : (currSel?.value || 'INR');
  const sym = typeof getCurrencyMeta === 'function' ? getCurrencyMeta(code).symbol.trim() : '₹';

  if (amtLbl) amtLbl.innerHTML = `Amount (${sym}) *`;

  if (code === 'INR') {
    expModalFxRate = 1.0;
    if (preview) {
      preview.style.display = 'none';
      preview.textContent = '';
    }
    return;
  }

  const updatePreviewText = (rate) => {
    if (!preview) return;
    const rawAmt = Number(amtInput?.value || 0);
    const rateTxt = typeof formatFxRate === 'function' ? formatFxRate(rate) : Number(rate).toFixed(2);
    const inrVal = Math.round(rawAmt * rate * 100) / 100;
    preview.style.display = 'block';
    preview.textContent = rawAmt > 0
      ? `1 ${code} = ₹${rateTxt} • Saved in INR as ${formatCurrency(inrVal, 'INR')}`
      : `1 ${code} = ₹${rateTxt} (Live ECB rate)`;
  };

  if (!fetchRate && expModalFxRate > 0 && expModalFxRate !== 1) {
    updatePreviewText(expModalFxRate);
    return;
  }

  const seq = ++expModalFxSeq;
  if (preview) {
    preview.style.display = 'block';
    preview.textContent = `Fetching live ${code} → INR ECB rate...`;
  }
  if (typeof fetchLiveForexRate === 'function') {
    fetchLiveForexRate(code)
      .then(quote => {
        if (seq !== expModalFxSeq || (currSel && currSel.value !== code)) return;
        const rate = Number(quote?.rate || 0);
        if (rate > 0) {
          expModalFxRate = rate;
          updatePreviewText(rate);
        }
      })
      .catch(() => {
        if (seq !== expModalFxSeq) return;
        if (preview) preview.textContent = 'Live ECB rate unavailable — switch back to INR or retry';
      });
  }
}

document.addEventListener('DOMContentLoaded', () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      if (currentProfitData) renderProfitSummary(currentProfitData);
      if (lastExpensesPaged) renderExpensesTable(lastExpensesPaged);
    }, '.invoza-page-header > div:last-child');
  }
  initExpensesPage();
  setupEventListeners();
  loadProfitSummary();
  loadExpenses();
});

function initExpensesPage() {
  // Set default expense date in modal to today
  const dateInput = document.getElementById('expense-input-date');
  if (dateInput) {
    dateInput.value = new Date().toISOString().split('T')[0];
  }
}

function setupEventListeners() {
  // Add Expense Button
  document.getElementById('add-expense-btn')?.addEventListener('click', () => openExpenseModal());
  document.getElementById('close-expense-modal')?.addEventListener('click', closeExpenseModal);
  document.getElementById('cancel-expense-btn')?.addEventListener('click', closeExpenseModal);

  // Form submission
  document.getElementById('expense-form')?.addEventListener('submit', handleExpenseSubmit);

  // Filters
  const searchInput = document.getElementById('expense-search');
  if (searchInput) {
    let debounce;
    searchInput.addEventListener('input', () => {
      clearTimeout(debounce);
      debounce = setTimeout(() => {
        currentExpPage = 0;
        loadExpenses();
      }, 300);
    });
  }

  document.getElementById('expense-category-filter')?.addEventListener('change', () => {
    currentExpPage = 0;
    loadExpenses();
  });
  document.getElementById('apply-expense-filters')?.addEventListener('click', () => {
    currentExpPage = 0;
    loadExpenses();
    const from = document.getElementById('expense-from')?.value;
    const to = document.getElementById('expense-to')?.value;
    loadProfitSummary(from, to);
  });

  document.getElementById('clear-expense-filters')?.addEventListener('click', () => {
    if (document.getElementById('expense-search')) document.getElementById('expense-search').value = '';
    if (document.getElementById('expense-category-filter')) document.getElementById('expense-category-filter').value = '';
    if (document.getElementById('expense-from')) document.getElementById('expense-from').value = '';
    if (document.getElementById('expense-to')) document.getElementById('expense-to').value = '';
    currentExpPage = 0;
    loadExpenses();
    loadProfitSummary();
  });

  // Export Excel & PDF
  document.getElementById('export-expenses-csv')?.addEventListener('click', exportExpensesCsv);
  document.getElementById('export-expenses-pdf')?.addEventListener('click', exportExpensesPdf);

  // Expense modal currency switcher
  const expCurrSel = document.getElementById('expense-input-currency');
  if (expCurrSel && typeof populateCurrencySelect === 'function') {
    populateCurrencySelect(expCurrSel, 'INR');
  }
  expCurrSel?.addEventListener('change', () => {
    expModalFxRate = 1.0;
    syncExpenseModalCurrencyUi(true);
  });
  document.getElementById('expense-input-amount')?.addEventListener('input', () => syncExpenseModalCurrencyUi(false));

  // AI Receipt Scanner Modal (#1)
  initReceiptScanner();
}

// ==========================================================================
// 1. PROFIT SUMMARY & ACTUAL COLLECTED NET PROFIT
// ==========================================================================
async function loadProfitSummary(from = null, to = null) {
  try {
    const params = new URLSearchParams();
    if (from) params.append('from', from);
    if (to) params.append('to', to);

    const summary = await apiRequest('GET', `/api/expenses/profit-summary?${params.toString()}`);
    if (!summary) return;

    currentProfitData = summary;
    renderProfitSummary(summary);
  } catch (error) {
    console.error('Failed to load profit summary', error);
  }
}

function fmtExpCurrency(inrVal) {
  return typeof formatDisplayCurrency === 'function'
    ? formatDisplayCurrency(inrVal)
    : formatCurrency(inrVal);
}

function renderProfitSummary(summary) {
    const setEl = (id, val) => {
      const el = document.getElementById(id);
      if (el) el.textContent = val;
    };

    setEl('kpi-total-invoiced', fmtExpCurrency(summary.totalInvoiced || 0));
    setEl('kpi-total-collected', fmtExpCurrency(summary.totalCollected || 0));
    setEl('kpi-total-expenses', fmtExpCurrency(summary.totalExpenses || 0));
    setEl('kpi-pending-amount', fmtExpCurrency(summary.pendingAmount || 0));
    setEl('kpi-net-profit', fmtExpCurrency(summary.netProfit || 0));

    setEl('kpi-invoice-count', `${summary.invoiceCount || 0} billed invoices`);
    setEl('kpi-expense-count', `${summary.expenseCount || 0} recorded items`);

    // Render 3-Stream Monthly Bar Chart: Collected vs Expenses vs Net Profit
    if (summary.monthlyBreakdown && summary.monthlyBreakdown.length > 0) {
      drawExpenseProfitBarChart('expense-profit-canvas', summary.monthlyBreakdown);
    }
}

// ==========================================================================
// 2. EXPENSES LIST & TABLE
// ==========================================================================
async function loadExpenses() {
  const search = document.getElementById('expense-search')?.value || '';
  const category = document.getElementById('expense-category-filter')?.value || '';
  const from = document.getElementById('expense-from')?.value || '';
  const to = document.getElementById('expense-to')?.value || '';

  const params = new URLSearchParams({
    page: String(currentExpPage),
    size: String(expPageSize)
  });
  if (search) params.append('search', search);
  if (category) params.append('category', category);
  if (from) params.append('from', from);
  if (to) params.append('to', to);

  const tbody = document.getElementById('expenses-tbody');
  if (tbody) {
    tbody.innerHTML = `
      <tr>
        <td colspan="7" style="text-align: center; padding: 36px;">
          <div style="display:inline-flex; align-items:center; gap:10px; color:#64748b; font-weight:600; font-size:13px;">
            <div class="invoza-bar-loader">
              <span></span><span></span><span></span><span></span>
            </div>
            <span>Loading expense records...</span>
          </div>
        </td>
      </tr>
    `;
  }

  try {
    const paged = await apiRequest('GET', `/api/expenses/paged?${params.toString()}`);
    lastExpensesPaged = paged;
    renderExpensesTable(paged);
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load expenses', 'error');
  }
}

function renderExpensesTable(paged) {
    const tbody = document.getElementById('expenses-tbody');
    currentExpenses = paged?.content || [];

    const summaryEl = document.getElementById('expense-table-summary');
    const totalCount = paged?.totalElements ?? currentExpenses.length;
    if (summaryEl) {
      summaryEl.textContent = `${totalCount} expense${totalCount !== 1 ? 's' : ''} listed`;
    }

    if (!tbody) return;
    tbody.innerHTML = '';

    if (currentExpenses.length === 0) {
      tbody.innerHTML = `
        <tr>
          <td colspan="7" style="text-align: center; padding: 48px 20px; color: var(--color-text-tertiary);">
            <div style="font-size: 28px; margin-bottom: 8px;">📋</div>
            <div style="font-size: 15px; font-weight: 600; color: var(--color-text); margin-bottom: 4px;">No expenses found</div>
            <p style="margin: 0; font-size: 13px;">No business expenditures match your current filters. Click "Add Expense" to record one.</p>
          </td>
        </tr>
      `;
      if (typeof renderPaginationBar === 'function') renderPaginationBar('expenses-pagination', paged);
      return;
    }

    const dispSt = typeof getDisplayCurrencyState === 'function' ? getDisplayCurrencyState() : { isForeign: false };
    currentExpenses.forEach(exp => {
      const tr = document.createElement('tr');
      const catClass = getCategoryClass(exp.category);
      const amtHtml = dispSt.isForeign
        ? `<div>${fmtExpCurrency(exp.amount || 0)}</div><div style="font-size:11px;font-weight:500;color:#64748b;">Base: ${formatCurrency(exp.amount || 0, 'INR')}</div>`
        : `${formatCurrency(exp.amount || 0)}`;

      tr.innerHTML = `
        <td style="color: #64748b; font-size: 13px;">${formatDate(exp.expenseDate)}</td>
        <td>
          <strong style="color: #0f172a; font-size: 14px;">${escapeHtml(exp.title)}</strong>
        </td>
        <td>
          <span class="category-pill ${catClass}">${escapeHtml(exp.category || 'Other')}</span>
        </td>
        <td>
          <span class="payment-method-badge">
            <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="1" y="4" width="22" height="16" rx="2" ry="2"></rect><line x1="1" y1="10" x2="23" y2="10"></line></svg>
            ${escapeHtml(exp.paymentMethod || 'Bank Transfer')}
          </span>
        </td>
        <td style="color: #64748b; font-size: 12.5px; max-width: 220px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">
          ${exp.notes ? escapeHtml(exp.notes) : '<span style="color:#cbd5e1;">-</span>'}
        </td>
        <td style="text-align: right; font-weight: 700; color: #dc2626; font-size: 14px;">
          ${amtHtml}
        </td>
        <td style="text-align: center;">
          <div style="display: inline-flex; align-items: center; gap: 8px;">
            <button onclick="editExpense(${exp.id})" class="btn btn-secondary btn-sm" style="padding: 4px 8px;" title="Edit Expense">
              <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7"></path><path d="M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z"></path></svg>
            </button>
            <button onclick="confirmDeleteExpense(${exp.id}, '${escapeHtml(exp.title).replace(/'/g, "\\'")}')" class="btn btn-secondary btn-sm" style="padding: 4px 8px; color: #dc2626;" title="Delete Expense">
              <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polyline points="3 6 5 6 21 6"></polyline><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"></path></svg>
            </button>
          </div>
        </td>
      `;
      tbody.appendChild(tr);
    });

    if (typeof renderPaginationBar === 'function') {
      renderPaginationBar(
        'expenses-pagination',
        paged,
        (nextPage) => { currentExpPage = nextPage; loadExpenses(); },
        (newSize) => { expPageSize = newSize; currentExpPage = 0; loadExpenses(); }
      );
    }
}

function getCategoryClass(cat) {
  const c = (cat || '').toLowerCase().trim();
  if (c.includes('office')) return 'cat-office';
  if (c.includes('software')) return 'cat-software';
  if (c.includes('travel')) return 'cat-travel';
  if (c.includes('market')) return 'cat-marketing';
  if (c.includes('equip')) return 'cat-equipment';
  if (c.includes('rent')) return 'cat-rent';
  if (c.includes('util')) return 'cat-utilities';
  if (c.includes('salary') || c.includes('free')) return 'cat-salary';
  return 'cat-other';
}

function escapeHtml(str) {
  if (!str) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

// ==========================================================================
// 3. ADD & EDIT EXPENSE MODAL
// ==========================================================================
function openExpenseModal(expense = null) {
  const modal = document.getElementById('expense-modal');
  const titleEl = document.getElementById('expense-modal-title');
  const editIdInput = document.getElementById('expense-edit-id');
  const expCurrSel = document.getElementById('expense-input-currency');

  if (expense) {
    if (titleEl) titleEl.textContent = 'Edit Business Expense';
    if (editIdInput) editIdInput.value = expense.id;
    document.getElementById('expense-input-title').value = expense.title || '';
    document.getElementById('expense-input-category').value = expense.category || 'Other';
    document.getElementById('expense-input-amount').value = expense.amount || '';
    document.getElementById('expense-input-date').value = expense.expenseDate || '';
    document.getElementById('expense-input-method').value = expense.paymentMethod || 'Bank Transfer';
    document.getElementById('expense-input-notes').value = expense.notes || '';
    if (expCurrSel) {
      if (typeof populateCurrencySelect === 'function') populateCurrencySelect(expCurrSel, 'INR');
      else expCurrSel.value = 'INR';
    }
    syncExpenseModalCurrencyUi(false);
  } else {
    if (titleEl) titleEl.textContent = 'Add Business Expense';
    if (editIdInput) editIdInput.value = '';
    document.getElementById('expense-form').reset();
    document.getElementById('expense-input-date').value = new Date().toISOString().split('T')[0];
    const activeCurr = typeof getDisplayCurrencyState === 'function' ? getDisplayCurrencyState().code : 'INR';
    if (expCurrSel) {
      if (typeof populateCurrencySelect === 'function') populateCurrencySelect(expCurrSel, activeCurr);
      else expCurrSel.value = activeCurr;
    }
    expModalFxRate = 1.0;
    syncExpenseModalCurrencyUi(activeCurr !== 'INR');
  }

  if (modal) modal.classList.add('active');
}

function closeExpenseModal() {
  const modal = document.getElementById('expense-modal');
  if (modal) modal.classList.remove('active');
}

async function handleExpenseSubmit(e) {
  e.preventDefault();

  const editId = document.getElementById('expense-edit-id')?.value;
  const title = document.getElementById('expense-input-title')?.value.trim();
  const category = document.getElementById('expense-input-category')?.value;
  const rawAmount = parseFloat(document.getElementById('expense-input-amount')?.value);
  const expenseDate = document.getElementById('expense-input-date')?.value;
  const paymentMethod = document.getElementById('expense-input-method')?.value;
  const rawNotes = document.getElementById('expense-input-notes')?.value.trim() || '';
  const expCurr = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(document.getElementById('expense-input-currency')?.value || 'INR')
    : (document.getElementById('expense-input-currency')?.value || 'INR');

  if (!title) {
    if (typeof showToast === 'function') showToast('Please enter an expense title', 'warning');
    return;
  }
  if (isNaN(rawAmount) || rawAmount <= 0) {
    if (typeof showToast === 'function') showToast('Please enter a valid expense amount', 'warning');
    return;
  }
  if (!expenseDate) {
    if (typeof showToast === 'function') showToast('Please select an expense date', 'warning');
    return;
  }

  let amount = rawAmount;
  let notes = rawNotes;
  if (expCurr !== 'INR') {
    let fxRate = expModalFxRate;
    if (!Number.isFinite(fxRate) || fxRate <= 0 || fxRate === 1) {
      if (typeof fetchLiveForexRate === 'function') {
        try {
          const q = await fetchLiveForexRate(expCurr);
          if (q && Number(q.rate) > 0) fxRate = Number(q.rate);
        } catch (err) {}
      }
    }
    if (!Number.isFinite(fxRate) || fxRate <= 0) {
      if (typeof showToast === 'function') showToast(`Unable to resolve ${expCurr} to INR exchange rate right now`, 'error');
      return;
    }
    amount = Math.round(rawAmount * fxRate * 100) / 100;
    const rateTxt = typeof formatFxRate === 'function' ? formatFxRate(fxRate) : fxRate.toFixed(2);
    const tag = `[${expCurr} ${formatCurrency(rawAmount, expCurr)} @ ₹${rateTxt}]`;
    notes = notes ? `${notes} ${tag}` : tag;
  }

  const payload = {
    title,
    category,
    amount,
    expenseDate,
    paymentMethod,
    notes
  };

  try {
    if (editId) {
      await apiRequest('PUT', `/api/expenses/${editId}`, payload);
      if (typeof showToast === 'function') showToast('Expense updated successfully!', 'success');
    } else {
      await apiRequest('POST', '/api/expenses', payload);
      if (typeof showToast === 'function') showToast('Expense added successfully!', 'success');
    }

    closeExpenseModal();
    loadExpenses();
    loadProfitSummary();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message || 'Failed to save expense', 'error');
  }
}

window.editExpense = async function(id) {
  const exp = currentExpenses.find(x => x.id === id);
  if (exp) {
    openExpenseModal(exp);
  } else {
    try {
      const fetched = await apiRequest('GET', `/api/expenses/${id}`);
      if (fetched) openExpenseModal(fetched);
    } catch (e) {
      if (typeof showToast === 'function') showToast('Failed to load expense details', 'error');
    }
  }
};

window.confirmDeleteExpense = async function(id, title) {
  if (typeof window.showConfirmDialog === 'function') {
    const ok = await window.showConfirmDialog({
      title: 'Delete Expense',
      message: `Are you sure you want to delete "${title}"? This will update your net profit calculations.`,
      confirmText: 'Delete Expense',
      cancelText: 'Cancel',
      isDanger: true
    });
    if (ok) {
      await performDeleteExpense(id);
    }
  } else {
    // Fallback in-app modal
    const overlay = document.getElementById('confirm-modal-overlay');
    const msgEl = document.getElementById('confirm-modal-message');
    const proceedBtn = document.getElementById('confirm-modal-proceed');
    const cancelBtn = document.getElementById('confirm-modal-cancel');

    if (overlay && proceedBtn) {
      if (msgEl) msgEl.textContent = `Are you sure you want to delete "${title}"?`;
      overlay.classList.add('active');

      const closeConfirm = () => overlay.classList.remove('active');
      cancelBtn.onclick = closeConfirm;
      proceedBtn.onclick = () => {
        closeConfirm();
        performDeleteExpense(id);
      };
    } else if (confirm(`Delete expense "${title}"?`)) {
      performDeleteExpense(id);
    }
  }
};

async function performDeleteExpense(id) {
  try {
    await apiRequest('DELETE', `/api/expenses/${id}`);
    if (typeof showToast === 'function') showToast('Expense deleted successfully', 'success');
    loadExpenses();
    loadProfitSummary();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message || 'Failed to delete expense', 'error');
  }
}

// ==========================================================================
// 4. MONTHLY REVENUE VS EXPENSES VS PROFIT VISUALIZATION CANVAS
// ==========================================================================
function drawExpenseProfitBarChart(canvasId, monthlyPoints = []) {
  const canvas = document.getElementById(canvasId);
  if (!canvas) return;
  const ctx = canvas.getContext('2d');

  const dpr = window.devicePixelRatio || 1;
  const rect = canvas.getBoundingClientRect();
  const width = rect.width || canvas.parentElement.clientWidth || 560;
  const height = 200;

  canvas.width = width * dpr;
  canvas.height = height * dpr;
  ctx.scale(dpr, dpr);

  ctx.clearRect(0, 0, width, height);

  const padLeft = 50;
  const padRight = 20;
  const padTop = 15;
  const padBottom = 28;
  const plotWidth = width - padLeft - padRight;
  const plotHeight = height - padTop - padBottom;

  if (!monthlyPoints || monthlyPoints.length === 0) {
    ctx.fillStyle = '#94a3b8';
    ctx.font = '13px -apple-system, BlinkMacSystemFont, sans-serif';
    ctx.textAlign = 'center';
    ctx.fillText('No financial activity recorded in this period', width / 2, height / 2);
    return;
  }

  // Find max value across streams for scaling (in INR, scaled cleanly to active display currency)
  const toDisp = v => typeof convertFromInr === 'function' ? convertFromInr(v) : Number(v || 0);
  let maxVal = 0;
  monthlyPoints.forEach(p => {
    if (p.collected > maxVal) maxVal = p.collected;
    if (p.expenses > maxVal) maxVal = p.expenses;
    if (Math.abs(p.profit) > maxVal) maxVal = Math.abs(p.profit);
  });

  if (maxVal === 0) maxVal = 10000;
  const maxDisp = Math.max(toDisp(maxVal), 1);
  const magnitude = Math.pow(10, Math.floor(Math.log10(maxDisp)));
  const niceMaxDisp = Math.ceil((maxDisp * 1.15) / magnitude) * magnitude;
  maxVal = niceMaxDisp * (maxVal / maxDisp);

  // Draw 4 dashed horizontal guide lines
  const steps = 4;
  ctx.strokeStyle = 'rgba(226, 232, 240, 0.85)';
  ctx.lineWidth = 1;
  ctx.setLineDash([3, 4]);

  for (let i = 0; i <= steps; i++) {
    const val = (maxVal / steps) * i;
    const y = padTop + plotHeight - (val / maxVal) * plotHeight;
    ctx.beginPath();
    ctx.moveTo(padLeft, y);
    ctx.lineTo(width - padRight, y);
    ctx.stroke();

    ctx.setLineDash([]);
    ctx.fillStyle = '#94a3b8';
    ctx.font = '10px -apple-system, BlinkMacSystemFont, sans-serif';
    ctx.textAlign = 'right';
    let label = '';
    if (typeof formatCompactDisplayAxis === 'function') {
      label = formatCompactDisplayAxis(val);
    } else {
      label = '₹0';
      if (val >= 100000) label = `₹${(val / 100000).toFixed(1)}L`;
      else if (val >= 1000) label = `₹${Math.round(val / 1000)}k`;
      else if (val > 0) label = `₹${Math.round(val)}`;
    }
    ctx.fillText(label, padLeft - 6, y + 3);
    ctx.setLineDash([3, 4]);
  }
  ctx.setLineDash([]);

  // Calculate 3 grouped bars per month (Collected, Expenses, Net Profit)
  const numGroups = monthlyPoints.length;
  const groupSlot = plotWidth / numGroups;
  const barWidth = Math.min(Math.max(groupSlot * 0.22, 10), 20);
  const barGap = 3;

  const barPositions = [];

  monthlyPoints.forEach((m, idx) => {
    const groupCenterX = padLeft + idx * groupSlot + groupSlot / 2;
    const xCollected = groupCenterX - barWidth - barGap;
    const xExpenses = groupCenterX;
    const xProfit = groupCenterX + barWidth + barGap;

    const hCollected = Math.max((m.collected / maxVal) * plotHeight, m.collected > 0 ? 3 : 0);
    const yCollected = padTop + plotHeight - hCollected;

    const hExpenses = Math.max((m.expenses / maxVal) * plotHeight, m.expenses > 0 ? 3 : 0);
    const yExpenses = padTop + plotHeight - hExpenses;

    const hProfit = Math.max((Math.max(m.profit, 0) / maxVal) * plotHeight, m.profit > 0 ? 3 : 0);
    const yProfit = padTop + plotHeight - hProfit;

    // 1. Collected bar (Mint #10b981)
    ctx.fillStyle = '#10b981';
    if (hCollected > 0) {
      drawRoundedBar(ctx, xCollected, yCollected, barWidth, hCollected, 3);
    } else {
      ctx.fillStyle = '#f1f5f9';
      drawRoundedBar(ctx, xCollected, padTop + plotHeight - 2, barWidth, 2, 1);
    }

    // 2. Expenses bar (Coral #f43f5e)
    ctx.fillStyle = '#f43f5e';
    if (hExpenses > 0) {
      drawRoundedBar(ctx, xExpenses, yExpenses, barWidth, hExpenses, 3);
    } else {
      ctx.fillStyle = '#f1f5f9';
      drawRoundedBar(ctx, xExpenses, padTop + plotHeight - 2, barWidth, 2, 1);
    }

    // 3. Net Profit bar (Forest #205646)
    ctx.fillStyle = '#205646';
    if (hProfit > 0) {
      drawRoundedBar(ctx, xProfit, yProfit, barWidth, hProfit, 3);
    } else {
      ctx.fillStyle = '#f1f5f9';
      drawRoundedBar(ctx, xProfit, padTop + plotHeight - 2, barWidth, 2, 1);
    }

    // Month label
    ctx.fillStyle = '#64748b';
    ctx.font = '11px -apple-system, BlinkMacSystemFont, sans-serif';
    ctx.textAlign = 'center';
    ctx.fillText(m.month, groupCenterX, height - 8);

    barPositions.push({
      x: groupCenterX,
      month: m.month,
      fullDate: m.fullDate || m.month,
      collected: m.collected,
      expenses: m.expenses,
      profit: m.profit
    });
  });

  function drawRoundedBar(c, x, y, w, h, r) {
    c.beginPath();
    c.moveTo(x + r, y);
    c.lineTo(x + w - r, y);
    c.quadraticCurveTo(x + w, y, x + w, y + r);
    c.lineTo(x + w, y + h);
    c.lineTo(x, y + h);
    c.lineTo(x, y + r);
    c.quadraticCurveTo(x, y, x + r, y);
    c.closePath();
    c.fill();
  }

  // Interactive Hover Tooltip
  canvas.onmousemove = function(e) {
    const mouseX = e.offsetX;
    let closest = null;
    let minDist = Infinity;
    barPositions.forEach(b => {
      const dist = Math.abs(b.x - mouseX);
      if (dist < minDist && dist < groupSlot * 0.7) {
        minDist = dist;
        closest = b;
      }
    });

    const tip = document.getElementById('expense-chart-tooltip');
    if (tip && closest) {
      tip.style.left = `${Math.min(Math.max(closest.x - 90, 10), width - 200)}px`;
      tip.style.top = `10px`;
      tip.style.display = 'block';
      tip.innerHTML = `
        <div class="chart-tooltip-title">${closest.fullDate}</div>
        <div class="chart-tooltip-row">
          <span style="color:#10b981; font-weight:600;">■ Collected:</span>
          <strong>${fmtExpCurrency(closest.collected)}</strong>
        </div>
        <div class="chart-tooltip-row">
          <span style="color:#f43f5e; font-weight:600;">■ Expenses:</span>
          <strong>${fmtExpCurrency(closest.expenses)}</strong>
        </div>
        <div class="chart-tooltip-row">
          <span style="color:#205646; font-weight:700;">■ Net Profit:</span>
          <strong>${fmtExpCurrency(closest.profit)}</strong>
        </div>
      `;
    } else if (tip) {
      tip.style.display = 'none';
    }
  };

  canvas.onmouseleave = function() {
    const tip = document.getElementById('expense-chart-tooltip');
    if (tip) tip.style.display = 'none';
  };
}

// ==========================================================================
// 5. EXPORT EXPENSES (BRANDED EXCEL & PDF)
// ==========================================================================
function _buildExpenseFilterQuery() {
  const category = document.getElementById('expense-category-filter')?.value || '';
  const from = document.getElementById('expense-from')?.value || '';
  const to = document.getElementById('expense-to')?.value || '';
  const search = document.getElementById('expense-search')?.value.trim() || '';
  const params = new URLSearchParams();
  if (category) params.append('category', category);
  if (from) params.append('from', from);
  if (to) params.append('to', to);
  if (search) params.append('search', search);
  return params.toString();
}

async function exportExpensesCsv() {
  if (!currentExpenses || currentExpenses.length === 0) {
    if (typeof showToast === 'function') showToast('No expenses to export', 'warning');
    return;
  }
  const btn = document.getElementById('export-expenses-csv');
  const q = _buildExpenseFilterQuery();
  const today = new Date().toISOString().split('T')[0];
  await downloadAuthenticatedFile(
    `/api/export/expenses/xlsx${q ? '?' + q : ''}`,
    `InvoiceMate_Expenses_${today}.xlsx`,
    'Branded Expenses Excel downloaded!',
    { button: btn, loadingText: 'Exporting...' }
  );
}

async function exportExpensesPdf() {
  const btn = document.getElementById('export-expenses-pdf');
  const q = _buildExpenseFilterQuery();
  const today = new Date().toISOString().split('T')[0];
  await downloadAuthenticatedFile(
    `/api/export/expenses/pdf${q ? '?' + q : ''}`,
    `InvoiceMate_Expenses_${today}.pdf`,
    'Expenses PDF statement downloaded!',
    { button: btn, loadingText: 'Generating PDF...' }
  );
}

// ==========================================================================
// 6. AI RECEIPT & VENDOR BILL SCANNER (Image OCR + MateAI Extraction)
// ==========================================================================
let lastScannedExpense = null;
let lastSavedAiExpense = null;

function initReceiptScanner() {
  const modal = document.getElementById('receipt-scanner-modal');
  const openBtn = document.getElementById('open-receipt-scanner-btn');
  const closeBtn = document.getElementById('close-receipt-modal');
  const cancelBtn = document.getElementById('cancel-receipt-btn');
  const dropzone = document.getElementById('receipt-dropzone');
  const fileInput = document.getElementById('receipt-image-input');
  const tabImage = document.getElementById('scan-tab-image');
  const tabText = document.getElementById('scan-tab-text');
  const panelImage = document.getElementById('scan-panel-image');
  const rawTextArea = document.getElementById('receipt-raw-text');
  const runBtn = document.getElementById('run-receipt-scan-btn');
  const applyBtn = document.getElementById('apply-receipt-expense-btn');
  const sampleBtn = document.getElementById('fill-sample-receipt-btn');

  if (!modal || !openBtn) return;

  function syncScannerLockUi() {
    const lock = typeof window.getAiRateLock === 'function' ? window.getAiRateLock() : null;
    const statusEl = document.getElementById('receipt-ocr-status');
    if (lock && runBtn) {
      const rem = typeof window.formatAiCountdown === 'function' ? window.formatAiCountdown(lock.resetAtMs) : 'soon';
      runBtn.disabled = true;
      runBtn.textContent = `AI Locked (${rem})`;
      if (statusEl) {
        statusEl.style.display = 'block';
        statusEl.style.color = '#b91c1c';
        statusEl.textContent = `MateAI limit reached — AI features locked until ${lock.resetAtDisplay} (resets in ${rem}).`;
      }
      return true;
    }
    if (runBtn && runBtn.textContent.startsWith('AI Locked')) {
      runBtn.disabled = false;
      runBtn.textContent = 'Extract & Save with AI';
      if (statusEl && statusEl.style.color === 'rgb(185, 28, 28)') {
        statusEl.style.display = 'none';
        statusEl.style.color = '';
      }
    }
    return false;
  }

  function resetSavedState() {
    lastSavedAiExpense = null;
    const savedBadge = document.getElementById('receipt-saved-badge');
    if (savedBadge) savedBadge.style.display = 'none';
  }

  function openScanner() {
    lastScannedExpense = null;
    resetSavedState();
    if (applyBtn) applyBtn.style.display = 'none';
    const resBox = document.getElementById('receipt-ai-result');
    if (resBox) resBox.style.display = 'none';
    modal.style.display = 'flex';
    modal.classList.add('active');
    syncScannerLockUi();
  }

  window.addEventListener('invoza:ai-lock-changed', syncScannerLockUi);
  rawTextArea?.addEventListener('input', resetSavedState);

  function closeScanner() {
    modal.style.display = 'none';
    modal.classList.remove('active');
  }

  openBtn.addEventListener('click', openScanner);
  closeBtn?.addEventListener('click', closeScanner);
  cancelBtn?.addEventListener('click', closeScanner);
  modal.addEventListener('click', (e) => { if (e.target === modal) closeScanner(); });

  tabImage?.addEventListener('click', () => {
    tabImage.classList.add('active');
    tabText?.classList.remove('active');
    if (panelImage) panelImage.style.display = 'block';
  });

  tabText?.addEventListener('click', () => {
    tabText.classList.add('active');
    tabImage?.classList.remove('active');
    if (panelImage) panelImage.style.display = 'none';
    rawTextArea?.focus();
  });

  sampleBtn?.addEventListener('click', () => {
    if (!rawTextArea) return;
    resetSavedState();
    rawTextArea.value =
      'AMAZON WEB SERVICES INDIA PVT LTD\nTax Invoice #AWS-IN-2026-8842\nDate: ' +
      new Date().toISOString().split('T')[0] +
      '\nCloud EC2 & RDS PostgreSQL Hosting\nSubtotal: INR 2,500.00\nIGST (18%): INR 450.00\nTotal Paid via UPI: INR 2,950.00';
  });

  async function processReceiptImageFile(file) {
    if (!file || !file.type.startsWith('image/')) {
      if (typeof showToast === 'function') showToast('Please upload a valid PNG/JPG receipt image', 'warning');
      return;
    }
    resetSavedState();

    const previewImg = document.getElementById('receipt-preview-img');
    const ocrStatus = document.getElementById('receipt-ocr-status');
    const reader = new FileReader();
    reader.onload = (ev) => {
      if (previewImg) {
        previewImg.src = ev.target.result;
        previewImg.style.display = 'block';
      }
    };
    reader.readAsDataURL(file);

    if (ocrStatus) {
      ocrStatus.style.display = 'block';
      ocrStatus.textContent = 'Loading local OCR engine...';
    }

    try {
      if (!window.Tesseract) {
        await new Promise((resolve, reject) => {
          const s = document.createElement('script');
          s.src = 'https://cdn.jsdelivr.net/npm/tesseract.js@5/dist/tesseract.min.js';
          s.onload = resolve;
          s.onerror = () => reject(new Error('Could not load OCR library. Paste bill text below instead.'));
          document.head.appendChild(s);
        });
      }

      const result = await window.Tesseract.recognize(file, 'eng', {
        logger: (m) => {
          if (ocrStatus && m.status === 'recognizing text') {
            const pct = Math.round((m.progress || 0) * 100);
            ocrStatus.textContent = `Scanning receipt text... ${pct}%`;
          }
        }
      });

      const extracted = (result?.data?.text || '').trim();
      if (rawTextArea) rawTextArea.value = extracted;
      if (ocrStatus) {
        ocrStatus.textContent = extracted
          ? 'Text extracted from image! Extracting & saving expense with MateAI...'
          : 'No text detected cleanly — try pasting text below.';
      }
      if (extracted) {
        await extractReceiptWithAi(extracted);
      }
    } catch (err) {
      if (ocrStatus) ocrStatus.textContent = err.message || 'Image OCR unavailable; paste text below.';
      if (typeof showToast === 'function') showToast(err.message || 'OCR failed', 'warning');
    }
  }

  dropzone?.addEventListener('click', () => fileInput?.click());
  fileInput?.addEventListener('change', (e) => {
    if (e.target.files && e.target.files[0]) processReceiptImageFile(e.target.files[0]);
  });
  dropzone?.addEventListener('dragover', (e) => {
    e.preventDefault();
    dropzone.classList.add('dragover');
  });
  dropzone?.addEventListener('dragleave', () => dropzone.classList.remove('dragover'));
  dropzone?.addEventListener('drop', (e) => {
    e.preventDefault();
    dropzone.classList.remove('dragover');
    if (e.dataTransfer?.files?.[0]) processReceiptImageFile(e.dataTransfer.files[0]);
  });

  async function extractReceiptWithAi(textOverride = null) {
    if (syncScannerLockUi()) {
      if (typeof showToast === 'function') {
        const lock = window.getAiRateLock();
        showToast(lock?.message || 'MateAI limit reached — please wait for reset.', 'warning');
      }
      return;
    }
    const rawText = (textOverride !== null ? textOverride : (rawTextArea?.value || '')).trim();
    if (!rawText) {
      if (typeof showToast === 'function') showToast('Please upload a receipt image or paste bill text first', 'warning');
      return;
    }

    const origText = runBtn ? runBtn.textContent : '';
    try {
      if (runBtn) {
        runBtn.disabled = true;
        runBtn.textContent = 'Analyzing with AI...';
      }
      const data = await apiRequest('POST', '/api/ai/scan-receipt', { rawText });
      if (!data || data.error) throw new Error(data?.error || 'Extraction failed');

      lastScannedExpense = data;
      const resBox = document.getElementById('receipt-ai-result');
      const grid = document.getElementById('receipt-extracted-grid');
      const badge = document.getElementById('receipt-ai-model-badge');
      const savedBadge = document.getElementById('receipt-saved-badge');
      if (badge) badge.textContent = 'Extracted by MateAI';

      const gstAmt = Number(data.gstAmount || 0);
      const parsedAmount = Number(data.amount || 0);
      const expensePayload = {
        title: String(data.title || data.vendor || 'AI Scanned Expense').trim(),
        category: data.category || 'Other',
        amount: parsedAmount,
        expenseDate: data.expenseDate || new Date().toISOString().split('T')[0],
        paymentMethod: data.paymentMethod || 'UPI',
        notes: ((data.notes || '') + (gstAmt > 0 ? ` [GST ITC: ₹${gstAmt.toFixed(2)}]` : '')).trim()
      };

      if (grid) {
        grid.innerHTML = `
          <div class="receipt-extracted-field"><label>Title / Vendor</label><strong>${escapeHtml(expensePayload.title)}</strong></div>
          <div class="receipt-extracted-field"><label>Category</label><strong>${escapeHtml(expensePayload.category)}</strong></div>
          <div class="receipt-extracted-field"><label>Total Amount</label><strong style="color:#205646;">${formatCurrency(parsedAmount)}</strong></div>
          <div class="receipt-extracted-field"><label>GST / ITC Paid</label><strong>${gstAmt > 0 ? formatCurrency(gstAmt) : '—'}</strong></div>
          <div class="receipt-extracted-field"><label>Date</label><strong>${escapeHtml(expensePayload.expenseDate)}</strong></div>
          <div class="receipt-extracted-field"><label>Payment Method</label><strong>${escapeHtml(expensePayload.paymentMethod)}</strong></div>
        `;
      }
      if (resBox) resBox.style.display = 'block';

      if (parsedAmount > 0) {
        if (runBtn) runBtn.textContent = 'Saving to Expenses...';
        let savedRecord = null;
        if (lastSavedAiExpense?.id) {
          savedRecord = await apiRequest('PUT', `/api/expenses/${lastSavedAiExpense.id}`, expensePayload);
        } else {
          savedRecord = await apiRequest('POST', '/api/expenses', expensePayload);
        }
        lastSavedAiExpense = savedRecord || { ...expensePayload };
        if (savedBadge) savedBadge.style.display = 'inline-block';
        if (applyBtn) {
          applyBtn.textContent = 'Edit Saved Expense';
          applyBtn.style.display = 'inline-flex';
        }
        currentExpPage = 0;
        await Promise.all([loadExpenses(), loadProfitSummary()]);
        if (typeof showToast === 'function') {
          showToast(`Saved "${expensePayload.title}" (${formatCurrency(parsedAmount)}) to Expenses!`, 'success');
        }
      } else {
        if (savedBadge) savedBadge.style.display = 'none';
        if (applyBtn) {
          applyBtn.textContent = 'Review & Save Manually';
          applyBtn.style.display = 'inline-flex';
        }
        if (typeof showToast === 'function') showToast('Extracted receipt — please confirm the amount to save.', 'warning');
      }
    } catch (err) {
      if (err?.status === 429 || err?.data?.aiLocked) {
        syncScannerLockUi();
      }
      if (typeof showToast === 'function') showToast(err.message || 'Failed to analyze receipt', 'error');
    } finally {
      if (!syncScannerLockUi() && runBtn) {
        runBtn.disabled = false;
        runBtn.textContent = origText;
      }
    }
  }

  runBtn?.addEventListener('click', () => extractReceiptWithAi(null));

  applyBtn?.addEventListener('click', () => {
    if (lastSavedAiExpense?.id) {
      closeScanner();
      openExpenseModal(lastSavedAiExpense);
      return;
    }
    if (!lastScannedExpense) return;
    closeScanner();
    openExpenseModal(null);
    document.getElementById('expense-input-title').value = lastScannedExpense.title || lastScannedExpense.vendor || '';
    document.getElementById('expense-input-category').value = lastScannedExpense.category || 'Other';
    document.getElementById('expense-input-amount').value = Number(lastScannedExpense.amount || 0).toFixed(2);
    if (lastScannedExpense.expenseDate) {
      document.getElementById('expense-input-date').value = lastScannedExpense.expenseDate;
    }
    document.getElementById('expense-input-method').value = lastScannedExpense.paymentMethod || 'UPI';
    const gstPart = Number(lastScannedExpense.gstAmount || 0) > 0
      ? ` [GST ITC: ₹${Number(lastScannedExpense.gstAmount).toFixed(2)}]`
      : '';
    document.getElementById('expense-input-notes').value = (lastScannedExpense.notes || '') + gstPart;
  });
}
