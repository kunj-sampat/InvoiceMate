// js/stocks.js — Low Stock Radar, Stock Movement History & WhatsApp Alerts

let allProducts = [];
let activeTab = 'ATTENTION';
let activeRestockProduct = null;
let debounceTimer;
let lastStockAiResult = null;
let lastStockAiBudget = null;

function stockProdToInr(p, amount) {
  const num = Number(amount || 0);
  if (!Number.isFinite(num)) return 0;
  const curr = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(p?.currency || 'INR')
    : String(p?.currency || 'INR').toUpperCase();
  const rate = (curr !== 'INR' && Number(p?.exchangeRate) > 0) ? Number(p.exchangeRate) : 1.0;
  return curr === 'INR' ? num : num * rate;
}

function fmtStockDisplay(inrVal) {
  return typeof formatDisplayCurrency === 'function'
    ? formatDisplayCurrency(inrVal)
    : formatCurrency(inrVal);
}

function syncStockBudgetSymbol() {
  const el = document.getElementById('ai-stock-budget-sym');
  if (!el) return;
  const st = typeof getDisplayCurrencyState === 'function' ? getDisplayCurrencyState() : { symbol: '₹' };
  el.textContent = st.symbol || '₹';
}

document.addEventListener('DOMContentLoaded', () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      syncStockBudgetSymbol();
      renderRadarTable();
      if (lastStockAiResult) {
        const resEl = document.getElementById('ai-stock-results');
        if (resEl) renderStockAiResults(resEl, lastStockAiResult, lastStockAiBudget);
      }
    }, '.invoza-page-header .invoza-toolbar-actions');
  }
  syncStockBudgetSymbol();
  loadRadarData();

  // Tab buttons
  document.querySelectorAll('.radar-tab-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      document.querySelectorAll('.radar-tab-btn').forEach(b => b.classList.remove('active'));
      btn.classList.add('active');
      activeTab = btn.dataset.tab;
      renderRadarTable();
    });
  });

  // Top summary cards filter shortcuts
  document.getElementById('card-filter-critical')?.addEventListener('click', () => switchTab('OUT_OF_STOCK'));
  document.getElementById('card-filter-warning')?.addEventListener('click', () => switchTab('LOW_STOCK'));
  document.getElementById('card-filter-healthy')?.addEventListener('click', () => switchTab('HEALTHY'));

  // Search input
  const searchInput = document.getElementById('radar-search');
  if (searchInput) {
    searchInput.addEventListener('input', () => {
      clearTimeout(debounceTimer);
      debounceTimer = setTimeout(renderRadarTable, 200);
    });
  }

  // Export CSV
  document.getElementById('export-radar-btn')?.addEventListener('click', exportRadarCSV);

  // AI Stock Intelligence (#2 Restock Priority & Budget Planner + #4 Slow-Mover & Margin Audit)
  initStockAiIntelligence();

  // Restock modal triggers
  document.getElementById('close-restock-modal')?.addEventListener('click', closeRestockModal);
  document.getElementById('btn-dispatch-whatsapp')?.addEventListener('click', dispatchWhatsAppRestock);
  document.getElementById('btn-print-po')?.addEventListener('click', printPurchaseOrder);
  document.getElementById('btn-quick-receive-stock')?.addEventListener('click', quickReceiveStock);

  // Movement history modal
  document.getElementById('close-movement-modal')?.addEventListener('click', closeMovementModal);
  document.getElementById('movement-modal')?.addEventListener('click', (e) => {
    if (e.target.id === 'movement-modal') closeMovementModal();
  });
  document.getElementById('restock-modal')?.addEventListener('click', (e) => {
    if (e.target.id === 'restock-modal') closeRestockModal();
  });

  // Set default target date to 7 days from now
  const targetDateInput = document.getElementById('restock-target-date');
  if (targetDateInput) {
    const d = new Date();
    d.setDate(d.getDate() + 7);
    targetDateInput.value = d.toISOString().split('T')[0];
  }

  // Low-stock alert toast dismiss
  document.addEventListener('click', e => {
    if (e.target.closest('.ls-alert-dismiss')) {
      e.target.closest('.ls-alert-toast')?.remove();
    }
  });
});

function switchTab(tabKey) {
  activeTab = tabKey;
  document.querySelectorAll('.radar-tab-btn').forEach(btn => {
    btn.classList.toggle('active', btn.dataset.tab === tabKey);
  });
  renderRadarTable();
}

async function loadRadarData() {
  const tbody = document.getElementById('radar-table-body');
  try {
    const data = await apiRequest('GET', '/api/products');
    allProducts = (Array.isArray(data) ? data : []).filter(p => {
      return (p.category || 'PRODUCT') !== 'SERVICE' && p.trackInventory !== false;
    });
    updateRadarMetrics();
    renderRadarTable();
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to load stock radar data', 'error');
    if (tbody) tbody.innerHTML = '<tr><td colspan="8" style="text-align:center;padding:40px;color:#ef4444;">Failed to load radar data. Please refresh.</td></tr>';
  }
}

function updateRadarMetrics() {
  let criticalCount = 0, warningCount = 0, healthyCount = 0;

  allProducts.forEach(p => {
    const qty = Number(p.stockQuantity || 0);
    const threshold = Number(p.lowStockThreshold ?? 5);
    if (qty <= 0) criticalCount++;
    else if (qty <= threshold) warningCount++;
    else healthyCount++;
  });

  const attentionCount = criticalCount + warningCount;
  const setEl = (id, val) => { const el = document.getElementById(id); if (el) el.textContent = val; };

  setEl('radar-count-critical', criticalCount);
  setEl('radar-count-critical-badge', `${criticalCount} Items`);
  setEl('radar-count-warning', warningCount);
  setEl('radar-count-warning-badge', `${warningCount} Items`);
  setEl('radar-count-healthy', healthyCount);
  setEl('radar-count-healthy-badge', `${healthyCount} Items`);
  setEl('tab-count-attention', attentionCount);
  setEl('tab-count-critical', criticalCount);
  setEl('tab-count-warning', warningCount);
  setEl('tab-count-healthy', healthyCount);
  setEl('tab-count-all', allProducts.length);
}

function renderRadarTable() {
  const tbody = document.getElementById('radar-table-body');
  if (!tbody) return;

  const q = (document.getElementById('radar-search')?.value || '').toLowerCase().trim();

  const filtered = allProducts.filter(p => {
    const qty = Number(p.stockQuantity || 0);
    const threshold = Number(p.lowStockThreshold ?? 5);
    if (q) {
      const hay = `${p.name || ''} ${p.sku || ''} ${p.hsnSacCode || ''}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    if (activeTab === 'ATTENTION') return qty <= threshold;
    if (activeTab === 'OUT_OF_STOCK') return qty <= 0;
    if (activeTab === 'LOW_STOCK') return qty > 0 && qty <= threshold;
    if (activeTab === 'HEALTHY') return qty > threshold;
    return true;
  });

  tbody.innerHTML = '';

  if (filtered.length === 0) {
    tbody.innerHTML = `<tr><td colspan="7" style="text-align:center;padding:48px 20px;color:var(--color-text-tertiary);">
      ${activeTab === 'ATTENTION' ? '<div style="display:flex;align-items:center;justify-content:center;gap:8px;"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="#059669" stroke-width="2.5"><polyline points="20 6 9 17 4 12"></polyline></svg><strong style="color:#0f172a;">All inventory healthy!</strong> No items are currently depleted or below reorder threshold.</div>' : 'No inventory items match the current filter.'}
    </td></tr>`;
    return;
  }

  filtered.forEach(p => {
    const qty = Number(p.stockQuantity || 0);
    const threshold = Number(p.lowStockThreshold ?? 5);
    const unit = p.unit || 'pcs';
    const sku = p.sku || `PRD-${String(p.id).padStart(3, '0')}`;
    const hasCost = p.costPrice != null && Number(p.costPrice) > 0;
    const costRate = hasCost ? Number(p.costPrice) : 0;
    const suggestedReorder = Math.max(10, (threshold * 2) - Math.max(0, qty));
    const estCost = suggestedReorder * costRate;
    const maxScale = Math.max(1, threshold * 2);
    const pct = Math.min(100, Math.round((qty / maxScale) * 100));

    let statusPill = '', fillClass = 'success';
    if (qty <= 0) {
      statusPill = '<span class="badge badge-danger">Out of Stock</span>';
      fillClass = 'danger';
    } else if (qty <= threshold) {
      statusPill = `<span class="badge badge-warning">Low Stock</span>`;
      fillClass = 'warning';
    } else {
      statusPill = '<span class="badge badge-success">Healthy</span>';
    }

    const restockCostHtml = hasCost
      ? (() => {
          const prodCurr = p.currency || 'INR';
          const prodRate = (prodCurr !== 'INR' && Number(p.exchangeRate) > 0) ? Number(p.exchangeRate) : 1.0;
          const totalMeta = typeof formatAmountDisplayMeta === 'function'
            ? formatAmountDisplayMeta(estCost, prodCurr, prodRate)
            : { primary: formatCurrency(estCost, prodCurr), secondary: '' };
          const rateMeta = typeof formatAmountDisplayMeta === 'function'
            ? formatAmountDisplayMeta(costRate, prodCurr, prodRate)
            : { primary: formatCurrency(costRate, prodCurr), secondary: '' };
          const secLine = totalMeta.secondary ? `<div style="font-size:10.5px;color:#64748b;">&approx; ${totalMeta.secondary}</div>` : '';
          return `<div style="font-weight:700;color:#205646;">${totalMeta.primary}</div>${secLine}<div style="font-size:11px;color:#64748b;">@ ${rateMeta.primary} cost</div>`;
        })()
      : `<div style="font-weight:600;color:#94a3b8;">Cost not set</div><a href="products.html?search=${encodeURIComponent(p.name)}" style="font-size:11px;color:#2563eb;text-decoration:underline;">Set cost price</a>`;

    const tr = document.createElement('tr');
    tr.innerHTML = `
      <td>
        <div style="font-weight:700;color:var(--color-text);font-size:13.5px;">${escapeHtml(p.name)}</div>
        <div style="display:flex;align-items:center;gap:6px;margin-top:2px;">
          <span style="font-family:monospace;font-size:11px;background:#f1f5f9;padding:2px 6px;border-radius:4px;color:#475569;">${escapeHtml(sku)}</span>
          ${p.description ? `<span style="font-size:11.5px;color:#64748b;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;max-width:180px;">${escapeHtml(p.description)}</span>` : ''}
        </div>
      </td>
      <td>
        <span style="font-size:12px;color:#475569;">${p.hsnSacCode ? `HSN: <strong>${escapeHtml(p.hsnSacCode)}</strong>` : '—'}</span>
        <div style="font-size:11.5px;color:#64748b;">Unit: ${escapeHtml(unit)}</div>
      </td>
      <td style="min-width:140px;">
        <div style="display:flex;justify-content:space-between;font-size:12px;font-weight:600;">
          <span style="color:${qty <= 0 ? '#dc2626' : (qty <= threshold ? '#d97706' : '#059669')};font-weight:800;">${qty} ${unit}</span>
          <span style="color:#94a3b8;font-size:11px;">Min: ${threshold}</span>
        </div>
        <div class="stock-progress-track">
          <div class="stock-progress-fill ${fillClass}" style="width:${pct}%;"></div>
        </div>
      </td>
      <td>${statusPill}</td>
      <td>
        <span style="font-weight:700;color:#1e293b;">+${suggestedReorder}</span>
        <span style="font-size:11.5px;color:#64748b;"> ${unit}</span>
      </td>
      <td>${restockCostHtml}</td>
      <td style="text-align:center;white-space:nowrap;">
        <div style="display:flex;align-items:center;justify-content:center;gap:6px;">
          <button class="btn btn-sm btn-primary" onclick="openRestockModal(${p.id})" style="padding:4px 10px;font-size:12px;" title="1-Click Vendor Restock">⚡ Restock</button>
          <button class="btn btn-sm btn-secondary" onclick="quickAdjustRadarStock(${p.id}, -1)" style="padding:4px 8px;font-size:12px;" title="Manual reduce 1 unit">&minus;1</button>
          <button class="btn btn-sm btn-secondary" onclick="quickAdjustRadarStock(${p.id}, 5)" style="padding:4px 8px;font-size:12px;" title="Manual add +5 units">+5</button>
          <button type="button" class="btn btn-sm" onclick="openMovementHistory(${p.id})" style="padding:4px 8px;font-size:12px;background:#f1f5f9;color:#475569;border:1px solid #cbd5e1;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;border-radius:6px;" title="View Stock Movement Audit History">
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="pointer-events:none;"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>
          </button>
        </div>
      </td>
    `;
    tbody.appendChild(tr);
  });
}

function openRestockModal(productId, overrideQty = null) {
  const p = allProducts.find(x => Number(x.id) === Number(productId));
  if (!p) return;
  activeRestockProduct = p;
  const modal = document.getElementById('restock-modal');
  if (!modal) return;
  const qty = Number(p.stockQuantity || 0);
  const threshold = Number(p.lowStockThreshold ?? 5);
  const suggestedReorder = (overrideQty !== null && Number(overrideQty) > 0)
    ? Math.round(Number(overrideQty))
    : Math.max(10, (threshold * 2) - Math.max(0, qty));
  document.getElementById('modal-restock-prod-name').textContent = p.name;
  document.getElementById('modal-restock-sku').textContent = p.sku || `PRD-${String(p.id).padStart(3, '0')}`;
  document.getElementById('modal-restock-current-stock').textContent = `${qty} ${p.unit || 'pcs'}`;
  document.getElementById('modal-restock-current-stock').style.color = qty <= 0 ? '#dc2626' : (qty <= threshold ? '#d97706' : '#059669');
  document.getElementById('modal-restock-threshold').textContent = `${threshold} ${p.unit || 'pcs'}`;
  document.getElementById('restock-qty').value = suggestedReorder;
  modal.classList.add('active');
  modal.classList.add('show');
  modal.style.display = 'flex';
}

function closeRestockModal() {
  const modal = document.getElementById('restock-modal');
  if (modal) {
    modal.classList.remove('active');
    modal.classList.remove('show');
    modal.style.display = 'none';
  }
  activeRestockProduct = null;
}

async function quickAdjustRadarStock(productId, delta) {
  const p = allProducts.find(x => Number(x.id) === Number(productId));
  if (!p) return;
  const oldQty = Number(p.stockQuantity || 0);
  if (delta < 0 && oldQty <= 0) {
    if (typeof showToast === 'function') showToast('Stock is already at 0', 'warning');
    return;
  }
  p.stockQuantity = Math.max(0, oldQty + delta);
  updateRadarMetrics();
  renderRadarTable();

  if (typeof _apiCache !== 'undefined' && _apiCache.invalidatePattern) {
    _apiCache.invalidatePattern('/api/products');
  }

  try {
    const updated = await apiRequest('PATCH', `/api/products/${productId}/stock`, {
      delta,
      reason: delta >= 0 ? 'QUICK_INCREMENT' : 'ADJUSTMENT',
      note: delta >= 0 ? `Manual +${delta} units from Low Stock Radar` : `Manual ${delta} unit deduction from Low Stock Radar`
    });
    if (typeof showToast === 'function') {
      showToast(delta >= 0 ? `Added +${delta} units to stock!` : `Reduced stock by ${Math.abs(delta)} unit!`, 'success');
    }
    if (updated) {
      p.stockQuantity = updated.stockQuantity;
      updateRadarMetrics();
      renderRadarTable();
      checkAndAlertLowStock(p, updated.stockQuantity);
    }
  } catch (e) {
    p.stockQuantity = oldQty;
    updateRadarMetrics();
    renderRadarTable();
    if (typeof showToast === 'function') showToast('Failed to update stock: ' + (e.message || ''), 'error');
  }
}

async function quickIncrementStock(productId) {
  return quickAdjustRadarStock(productId, 5);
}

async function quickReceiveStock() {
  const prod = activeRestockProduct;
  if (!prod) return;
  const qty = parseInt(document.getElementById('restock-qty')?.value || '10', 10);
  if (qty <= 0) {
    if (typeof showToast === 'function') showToast('Please enter a valid received quantity', 'error');
    return;
  }
  const vendorName = document.getElementById('restock-vendor-name')?.value.trim();
  const poRef = `PO-${Math.floor(1000 + Math.random() * 9000)}`;

  const oldQty = Number(prod.stockQuantity || 0);
  prod.stockQuantity = oldQty + qty;
  updateRadarMetrics();
  renderRadarTable();
  closeRestockModal();

  if (typeof _apiCache !== 'undefined' && _apiCache.invalidatePattern) {
    _apiCache.invalidatePattern('/api/products');
  }

  try {
    const updated = await apiRequest('PATCH', `/api/products/${prod.id}/stock`, {
      delta: qty,
      reason: 'MANUAL_RESTOCK',
      reference: poRef,
      note: vendorName ? `Received from ${vendorName}` : 'Manual restock received'
    });
    if (typeof showToast === 'function') showToast(`✓ Received +${qty} units of ${prod.name}! Stock updated.`, 'success');
    if (updated) {
      prod.stockQuantity = updated.stockQuantity;
      updateRadarMetrics();
      renderRadarTable();
      checkAndAlertLowStock(prod, updated.stockQuantity);
    }
  } catch (e) {
    prod.stockQuantity = oldQty;
    updateRadarMetrics();
    renderRadarTable();
    if (typeof showToast === 'function') showToast('Failed to update received stock: ' + (e.message || ''), 'error');
  }
}

// ── WhatsApp Low-Stock Alert ──────────────────────────────────────────────────
function checkAndAlertLowStock(product, newQty) {
  const threshold = Number(product.lowStockThreshold ?? 5);
  if (newQty <= threshold) {
    const bizName = localStorage.getItem('businessName') || 'Your Business';
    const statusLabel = newQty <= 0 ? '🚨 OUT OF STOCK' : '⚠️ LOW STOCK ALERT';
    const msg = `${statusLabel}\n\n*${bizName}*\n\nItem: *${product.name}*\nSKU: ${product.sku || '—'}\nCurrent Stock: *${newQty} ${product.unit || 'pcs'}*\nMin Threshold: ${threshold}\n\nPlease reorder soon.`;
    const encoded = encodeURIComponent(msg);
    const waUrl = `https://wa.me/?text=${encoded}`;
    showLowStockAlertToast(product.name, newQty, product.unit || 'pcs', waUrl);
  }
}

function showLowStockAlertToast(itemName, qty, unit, waUrl) {
  // Remove existing alert for same item if any
  document.querySelectorAll('.ls-alert-toast').forEach(el => {
    if (el.dataset.item === itemName) el.remove();
  });

  const toast = document.createElement('div');
  toast.className = 'ls-alert-toast';
  toast.dataset.item = itemName;
  toast.style.cssText = `
    position:fixed;bottom:24px;right:24px;z-index:9999;
    background:#fff;border:1px solid #fca5a5;border-left:4px solid #ef4444;
    border-radius:12px;padding:14px 16px;box-shadow:0 8px 24px rgba(0,0,0,0.12);
    display:flex;align-items:flex-start;gap:12px;max-width:340px;
    animation:slideInRight 0.25s ease;
  `;
  toast.innerHTML = `
    <div style="width:36px;height:36px;border-radius:10px;background:#fef2f2;border:1px solid #fecaca;display:flex;align-items:center;justify-content:center;flex-shrink:0;">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#dc2626" stroke-width="2.2"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"></path><line x1="12" y1="9" x2="12" y2="13"></line><line x1="12" y1="17" x2="12.01" y2="17"></line></svg>
    </div>
    <div style="flex:1;min-width:0;">
      <div style="font-weight:700;font-size:13.5px;color:#0f172a;">Low Stock: ${escapeHtml(itemName)}</div>
      <div style="font-size:12px;color:#64748b;margin-top:2px;">Only <strong style="color:#dc2626;">${qty} ${unit}</strong> remaining — below threshold.</div>
      <div style="display:flex;gap:8px;margin-top:10px;">
        <a href="${waUrl}" target="_blank" style="display:inline-flex;align-items:center;gap:5px;background:#25d366;color:#fff;padding:5px 12px;border-radius:6px;font-size:12px;font-weight:600;text-decoration:none;">
          <svg width="13" height="13" viewBox="0 0 24 24" fill="currentColor"><path d="M17.472 14.382c-.297-.149-1.758-.867-2.03-.967-.273-.099-.471-.148-.67.15-.197.297-.767.966-.94 1.164-.173.199-.347.223-.644.075-.297-.15-1.255-.463-2.39-1.475-.883-.788-1.48-1.761-1.653-2.059-.173-.297-.018-.458.13-.606.134-.133.298-.347.446-.52.149-.174.198-.298.298-.497.099-.198.05-.371-.025-.52-.075-.149-.669-1.612-.916-2.207-.242-.579-.487-.5-.669-.51-.173-.008-.371-.01-.57-.01-.198 0-.52.074-.792.372-.272.297-1.04 1.016-1.04 2.479 0 1.462 1.065 2.875 1.213 3.074.149.198 2.096 3.2 5.077 4.487.709.306 1.262.489 1.694.625.712.227 1.36.195 1.871.118.571-.085 1.758-.719 2.006-1.413.248-.694.248-1.289.173-1.413-.074-.124-.272-.198-.57-.347z"/><path d="M11.998 2C6.477 2 2 6.477 2 11.998c0 1.771.465 3.432 1.279 4.869L2 22l5.272-1.254A9.953 9.953 0 0 0 11.998 22c5.52 0 9.998-4.478 9.998-9.998 0-5.521-4.478-10-9.998-10z"/></svg>
          Alert via WhatsApp
        </a>
        <button class="ls-alert-dismiss" style="background:#f1f5f9;border:none;border-radius:6px;padding:5px 10px;font-size:12px;cursor:pointer;color:#64748b;">Dismiss</button>
      </div>
    </div>
  `;

  // Add slide-in animation if not already there
  if (!document.getElementById('ls-alert-anim')) {
    const style = document.createElement('style');
    style.id = 'ls-alert-anim';
    style.textContent = `@keyframes slideInRight{from{transform:translateX(100%);opacity:0}to{transform:translateX(0);opacity:1}}`;
    document.head.appendChild(style);
  }

  document.body.appendChild(toast);
  // Auto-dismiss after 15 seconds
  setTimeout(() => toast.remove(), 15000);
}

// ── Stock Movement History ────────────────────────────────────────────────────
async function openMovementHistory(productId) {
  const p = allProducts.find(x => Number(x.id) === Number(productId));
  const modal = document.getElementById('movement-modal');
  const title = document.getElementById('movement-modal-title');
  const timeline = document.getElementById('movement-timeline');
  if (!modal || !timeline) return;

  if (title) title.textContent = p ? `Movement History — ${p.name}` : 'Stock Movement History';

  // Populate modal meta bar
  if (p) {
    const qty = Number(p.stockQuantity || 0);
    const threshold = Number(p.lowStockThreshold ?? 5);
    const currEl = document.getElementById('modal-curr-stock-val');
    const minEl = document.getElementById('modal-min-stock-val');
    const pillEl = document.getElementById('modal-stock-status-pill');
    if (currEl) currEl.textContent = `${qty} ${p.unit || 'pcs'}`;
    if (minEl) minEl.textContent = `${threshold} ${p.unit || 'pcs'}`;
    if (pillEl) {
      if (qty <= 0) {
        pillEl.className = 'badge badge-danger';
        pillEl.textContent = 'Out of Stock';
      } else if (qty <= threshold) {
        pillEl.className = 'badge badge-warning';
        pillEl.textContent = 'Low Stock';
      } else {
        pillEl.className = 'badge badge-success';
        pillEl.textContent = 'Healthy';
      }
    }
  }

  timeline.innerHTML = '<div style="text-align:center;padding:32px;color:#94a3b8;">Loading audit history...</div>';
  modal.classList.add('active');
  modal.classList.add('show');
  modal.style.display = 'flex';

  try {
    const movements = await apiRequest('GET', `/api/products/${productId}/movements`);
    renderMovementTimeline(timeline, movements);
  } catch (e) {
    timeline.innerHTML = '<div style="text-align:center;padding:32px;color:#ef4444;">Failed to load movement history.</div>';
  }
}

function closeMovementModal() {
  const modal = document.getElementById('movement-modal');
  if (modal) {
    modal.classList.remove('active');
    modal.classList.remove('show');
    modal.style.display = 'none';
  }
}

function renderMovementTimeline(container, movements) {
  if (!movements || movements.length === 0) {
    container.innerHTML = `<div style="text-align:center;padding:48px 20px;color:#94a3b8;">
      <div style="width:48px;height:48px;border-radius:12px;background:#f8fafc;border:1px solid #e2e8f0;display:inline-flex;align-items:center;justify-content:center;margin-bottom:12px;">
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="#94a3b8" stroke-width="2"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"></path><polyline points="14 2 14 8 20 8"></polyline><line x1="16" y1="13" x2="8" y2="13"></line><line x1="16" y1="17" x2="8" y2="17"></line><polyline points="10 9 9 9 8 9"></polyline></svg>
      </div>
      <div style="font-weight:700;font-size:14px;color:#475569;">No Movement History Recorded</div>
      <div style="font-size:12.5px;color:#94a3b8;margin-top:4px;max-width:320px;margin-left:auto;margin-right:auto;">Stock restocks, quick additions, and invoice deductions will appear here automatically.</div>
    </div>`;
    return;
  }

  const reasonMeta = {
    MANUAL_RESTOCK: {
      label: 'Manual Restock',
      color: '#059669',
      bg: '#ecfdf5',
      border: '#a7f3d0',
      iconSvg: `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#059669" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16z"></path><polyline points="3.27 6.96 12 12.01 20.73 6.96"></polyline><line x1="12" y1="22.08" x2="12" y2="12"></line></svg>`
    },
    QUICK_INCREMENT: {
      label: 'Quick Add',
      color: '#0284c7',
      bg: '#f0f9ff',
      border: '#bae6fd',
      iconSvg: `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#0284c7" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"><line x1="12" y1="5" x2="12" y2="19"></line><line x1="5" y1="12" x2="19" y2="12"></line></svg>`
    },
    INVOICE_DEDUCT: {
      label: 'Invoice Deduction',
      color: '#dc2626',
      bg: '#fef2f2',
      border: '#fecaca',
      iconSvg: `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#dc2626" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"></path><polyline points="14 2 14 8 20 8"></polyline><line x1="9" y1="15" x2="15" y2="15"></line></svg>`
    },
    ADJUSTMENT: {
      label: 'Adjustment',
      color: '#7c3aed',
      bg: '#f5f3ff',
      border: '#ddd6fe',
      iconSvg: `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#7c3aed" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><line x1="4" y1="21" x2="4" y2="14"></line><line x1="4" y1="10" x2="4" y2="3"></line><line x1="12" y1="21" x2="12" y2="12"></line><line x1="12" y1="8" x2="12" y2="3"></line><line x1="20" y1="21" x2="20" y2="16"></line><line x1="20" y1="12" x2="20" y2="3"></line><line x1="1" y1="14" x2="7" y2="14"></line><line x1="9" y1="8" x2="15" y2="8"></line><line x1="17" y1="16" x2="23" y2="16"></line></svg>`
    },
    INITIAL_STOCK: {
      label: 'Initial Stock',
      color: '#0891b2',
      bg: '#ecfeff',
      border: '#a5f3fc',
      iconSvg: `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#0891b2" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M4 15s1-1 4-1 5 2 8 2 4-1 4-1V3s-1 1-4 1-5-2-8-2-4 1-4 1z"></path><line x1="4" y1="22" x2="4" y2="15"></line></svg>`
    }
  };

  container.innerHTML = movements.map(m => {
    const meta = reasonMeta[m.reason] || {
      label: m.reason || 'Movement',
      color: '#475569',
      bg: '#f8fafc',
      border: '#e2e8f0',
      iconSvg: `<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="#475569" stroke-width="2"><circle cx="12" cy="12" r="10"></circle><polyline points="12 6 12 12 14 14"></polyline></svg>`
    };
    const isIn = m.delta >= 0;
    const deltaStr = isIn ? `+${m.delta}` : `${m.delta}`;
    const dt = m.createdAt ? new Date(m.createdAt) : null;
    const when = dt && !isNaN(dt)
      ? dt.toLocaleString('en-IN', {
          day: '2-digit',
          month: 'short',
          year: 'numeric',
          hour: '2-digit',
          minute: '2-digit',
          hour12: true
        })
      : '—';
    const ref = m.reference ? `<span style="font-size:11px;background:#f1f5f9;border:1px solid #e2e8f0;padding:1px 6px;border-radius:4px;font-family:monospace;color:#475569;">${escapeHtml(m.reference)}</span>` : '';
    return `
      <div style="display:flex;gap:14px;padding:14px 0;border-bottom:1px solid #f1f5f9;align-items:flex-start;">
        <div style="flex-shrink:0;width:38px;height:38px;border-radius:10px;background:${meta.bg};border:1px solid ${meta.border};display:flex;align-items:center;justify-content:center;box-shadow:0 1px 2px rgba(15,23,42,0.04);">
          ${meta.iconSvg}
        </div>
        <div style="flex:1;min-width:0;">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
            <div style="display:flex;align-items:center;gap:7px;">
              <span style="font-weight:800;font-size:14px;color:${isIn ? '#059669' : '#dc2626'};">${deltaStr} units</span>
              <span style="font-size:11px;background:${meta.bg};color:${meta.color};border:1px solid ${meta.border};padding:2px 8px;border-radius:999px;font-weight:700;">${meta.label}</span>
              ${ref}
            </div>
            <span style="font-size:12px;color:#64748b;font-weight:500;white-space:nowrap;">${when}</span>
          </div>
          <div style="font-size:12.5px;color:#64748b;margin-top:4px;display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
            <span><span style="font-family:monospace;color:#475569;">${m.quantityBefore}</span> &rarr; <strong style="font-family:monospace;color:#0f172a;">${m.quantityAfter}</strong> units</span>
            ${m.note ? `<span style="color:#cbd5e1;">&bull;</span><span style="color:#64748b;">${escapeHtml(m.note)}</span>` : ''}
          </div>
        </div>
      </div>
    `;
  }).join('');
}

function timeAgo(isoString) {
  const diff = Math.floor((Date.now() - new Date(isoString)) / 1000);
  if (diff < 60) return 'just now';
  if (diff < 3600) return `${Math.floor(diff / 60)}m ago`;
  if (diff < 86400) return `${Math.floor(diff / 3600)}h ago`;
  if (diff < 2592000) return `${Math.floor(diff / 86400)}d ago`;
  return new Date(isoString).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
}

function dispatchWhatsAppRestock() {
  if (!activeRestockProduct) return;
  const p = activeRestockProduct;
  const qty = document.getElementById('restock-qty')?.value || '10';
  const targetDate = document.getElementById('restock-target-date')?.value || 'Immediate';
  const vendorName = document.getElementById('restock-vendor-name')?.value.trim() || 'Supplier';
  const vendorPhone = document.getElementById('restock-vendor-phone')?.value.replace(/[^0-9]/g, '');
  const notes = document.getElementById('restock-notes')?.value.trim();
  const bizName = localStorage.getItem('businessName') || 'InvoiceMate Merchant';
  const poNumber = `PO-${Math.floor(1000 + Math.random() * 9000)}`;

  const message = `*PURCHASE ORDER: ${poNumber}*\n\n` +
    `From: *${bizName}*\nTo: *${vendorName}*\n\n` +
    `*Order Details:*\n- *Item:* ${p.name}\n- *SKU:* ${p.sku || '—'}\n` +
    `- *Quantity Required:* ${qty} ${p.unit || 'pcs'}\n- *Target Delivery:* ${targetDate}\n` +
    (notes ? `- *Notes:* ${notes}\n` : '') +
    `\nPlease confirm receipt and dispatch schedule.\n\nSincerely,\n*${bizName}*`;

  const encoded = encodeURIComponent(message);
  let url = `https://wa.me/?text=${encoded}`;
  if (vendorPhone && vendorPhone.length >= 10) {
    const phone = vendorPhone.length === 10 ? `91${vendorPhone}` : vendorPhone;
    url = `https://wa.me/${phone}?text=${encoded}`;
  }
  window.open(url, '_blank');
  if (typeof showToast === 'function') showToast('WhatsApp Purchase Order draft opened', 'success');
}

function printPurchaseOrder() {
  if (!activeRestockProduct) return;
  const p = activeRestockProduct;
  const qty = parseInt(document.getElementById('restock-qty')?.value || '10', 10);
  const targetDate = document.getElementById('restock-target-date')?.value || new Date().toISOString().split('T')[0];
  const vendorName = document.getElementById('restock-vendor-name')?.value.trim() || 'Valued Supplier';
  const notes = document.getElementById('restock-notes')?.value.trim() || 'Please enclose delivery challan and GST invoice.';
  const bizName = localStorage.getItem('businessName') || 'InvoiceMate Merchant';
  const poNumber = `PO-${Math.floor(1000 + Math.random() * 9000)}`;
  const prodCurr = p.currency || 'INR';
  const rate = p.costPrice != null && Number(p.costPrice) > 0 ? Number(p.costPrice) : 0;
  const estTotal = qty * rate;
  const fmtPo = (v) => typeof window.formatCurrency === 'function'
    ? window.formatCurrency(v, prodCurr)
    : ('₹' + Number(v || 0).toFixed(2));

  const poHtml = `<div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding:24px;color:#0f172a;max-width:700px;margin:0 auto;background:#fff;">
    <div style="display:flex;justify-content:space-between;align-items:flex-start;border-bottom:2px solid #205646;padding-bottom:16px;">
      <div><h2 style="margin:0;color:#205646;font-size:24px;font-weight:900;">${escapeHtml(bizName)}</h2>
      <div style="font-size:12px;color:#64748b;margin-top:4px;">OFFICIAL PURCHASE ORDER</div></div>
      <div style="text-align:right;"><div style="font-size:18px;font-weight:800;">${poNumber}</div>
      <div style="font-size:12px;color:#64748b;">Date: ${new Date().toLocaleDateString('en-IN')}</div>
      <div style="font-size:12px;color:#64748b;">Expected: ${targetDate}</div></div>
    </div>
    <div style="margin:20px 0;background:#f8fafc;border:1px solid #e2e8f0;border-radius:8px;padding:12px 16px;">
      <span style="font-size:11px;font-weight:700;color:#64748b;text-transform:uppercase;">Vendor:</span>
      <div style="font-size:15px;font-weight:700;color:#0f172a;margin-top:2px;">${escapeHtml(vendorName)}</div>
    </div>
    <table style="width:100%;border-collapse:collapse;margin-top:16px;">
      <thead><tr style="background:#f1f5f9;text-align:left;font-size:12px;text-transform:uppercase;">
        <th style="padding:10px;border-bottom:2px solid #cbd5e1;">Item</th>
        <th style="padding:10px;border-bottom:2px solid #cbd5e1;">SKU</th>
        <th style="padding:10px;border-bottom:2px solid #cbd5e1;text-align:center;">Qty</th>
        <th style="padding:10px;border-bottom:2px solid #cbd5e1;text-align:right;">Unit Rate</th>
        <th style="padding:10px;border-bottom:2px solid #cbd5e1;text-align:right;">Est. Total</th>
      </tr></thead>
      <tbody><tr>
        <td style="padding:12px 10px;border-bottom:1px solid #e2e8f0;font-weight:600;">${escapeHtml(p.name)}</td>
        <td style="padding:12px 10px;border-bottom:1px solid #e2e8f0;font-family:monospace;font-size:12px;">${escapeHtml(p.sku || '—')}</td>
        <td style="padding:12px 10px;border-bottom:1px solid #e2e8f0;text-align:center;font-weight:700;">${qty} ${escapeHtml(p.unit || 'pcs')}</td>
        <td style="padding:12px 10px;border-bottom:1px solid #e2e8f0;text-align:right;">${fmtPo(rate)}</td>
        <td style="padding:12px 10px;border-bottom:1px solid #e2e8f0;text-align:right;font-weight:700;">${fmtPo(estTotal)}</td>
      </tr></tbody>
    </table>
    <div style="margin-top:24px;font-size:12.5px;color:#475569;border-left:3px solid #205646;padding-left:12px;"><strong>Instructions:</strong> ${escapeHtml(notes)}</div>
    <div style="margin-top:50px;display:flex;justify-content:space-between;align-items:flex-end;">
      <div style="font-size:11px;color:#64748b;">Generated via InvoiceMate Inventory Radar</div>
      <div style="text-align:center;border-top:1px solid #0f172a;width:180px;padding-top:6px;"><div style="font-size:12px;font-weight:700;">Authorized Signatory</div></div>
    </div>
  </div>`;

  const printWin = window.open('', '_blank');
  if (printWin) {
    printWin.document.write(`<html><head><title>Purchase Order ${poNumber}</title></head><body>${poHtml}</body></html>`);
    printWin.document.close();
    printWin.focus();
    setTimeout(() => { printWin.print(); printWin.close(); }, 400);
  }
}

function exportRadarCSV() {
  if (!allProducts || allProducts.length === 0) {
    if (typeof showToast === 'function') showToast('No inventory items to export', 'warning');
    return;
  }
  const headers = ['Item Name', 'SKU', 'Category', 'Unit', 'Current Stock', 'Low Stock Threshold', 'Status', 'Suggested Reorder', 'Cost Price (INR)', 'Est Reorder Cost (INR)'];
  const rows = allProducts.map(p => {
    const qty = Number(p.stockQuantity || 0);
    const threshold = Number(p.lowStockThreshold ?? 5);
    const suggested = Math.max(10, (threshold * 2) - Math.max(0, qty));
    const status = qty <= 0 ? 'OUT_OF_STOCK' : (qty <= threshold ? 'LOW_STOCK' : 'HEALTHY');
    const unitCost = p.costPrice != null && Number(p.costPrice) > 0 ? Number(p.costPrice) : 0;
    const cost = (suggested * unitCost).toFixed(2);
    return [`"${(p.name || '').replace(/"/g, '""')}"`, `"${p.sku || ''}"`, `"${p.category || 'PRODUCT'}"`, `"${p.unit || 'pcs'}"`, qty, threshold, status, suggested, unitCost.toFixed(2), cost];
  });
  const csvContent = 'data:text/csv;charset=utf-8,' + [headers.join(','), ...rows.map(e => e.join(','))].join('\n');
  const link = document.createElement('a');
  link.setAttribute('href', encodeURI(csvContent));
  link.setAttribute('download', `InvoiceMate_LowStock_Radar_${new Date().toISOString().split('T')[0]}.csv`);
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  if (typeof showToast === 'function') showToast('Stock Radar exported successfully!', 'success');
}

function formatCurrency(amount) {
  if (typeof window.formatCurrency === 'function' && window.formatCurrency !== formatCurrency) return window.formatCurrency(amount);
  return '₹' + Number(amount).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function escapeHtml(str) {
  if (!str) return '';
  return String(str).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#039;');
}

window.openRestockModal = openRestockModal;
window.quickIncrementStock = quickIncrementStock;
window.quickAdjustRadarStock = quickAdjustRadarStock;
window.openMovementHistory = openMovementHistory;

// ==========================================================================
// AI INVENTORY INTELLIGENCE (#2 Restock Budget Planner + #4 Slow-Mover & Margin Audit)
// ==========================================================================
function initStockAiIntelligence() {
  const runBtn = document.getElementById('btn-run-stock-ai');
  const budgetInput = document.getElementById('ai-stock-budget');
  const lockNotice = document.getElementById('ai-stock-lock-notice');
  const resultsEl = document.getElementById('ai-stock-results');
  if (!runBtn || !resultsEl) return;

  let lockTimer = null;

  function syncStockAiLockUi() {
    const lock = typeof window.getAiRateLock === 'function' ? window.getAiRateLock() : null;
    if (!lock) {
      if (lockTimer) { clearInterval(lockTimer); lockTimer = null; }
      runBtn.disabled = false;
      const span = runBtn.querySelector('span');
      if (span && span.textContent.startsWith('AI Locked')) {
        span.textContent = 'Analyze Inventory with AI';
      }
      if (lockNotice) { lockNotice.style.display = 'none'; lockNotice.innerHTML = ''; }
      return false;
    }

    const rem = typeof window.formatAiCountdown === 'function' ? window.formatAiCountdown(lock.resetAtMs) : 'soon';
    runBtn.disabled = true;
    const span = runBtn.querySelector('span');
    if (span) span.textContent = `AI Locked (${rem})`;
    if (lockNotice) {
      lockNotice.style.display = 'flex';
      lockNotice.innerHTML = `
        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" style="flex-shrink:0;margin-top:2px;"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
        <div>
          <strong>MateAI Limit Reached — AI Features Locked</strong>
          <div>Will unlock automatically at <strong>${escapeHtml(lock.resetAtDisplay)}</strong> (resets in <strong>${escapeHtml(rem)}</strong>).</div>
        </div>
      `;
    }
    if (!lockTimer) {
      lockTimer = setInterval(() => {
        if (!syncStockAiLockUi()) {
          window.clearAiRateLock?.();
        }
      }, 1000);
    }
    return true;
  }

  window.addEventListener('invoza:ai-lock-changed', syncStockAiLockUi);
  syncStockAiLockUi();

  runBtn.addEventListener('click', async () => {
    if (syncStockAiLockUi()) return;
    const rawBudget = budgetInput?.value?.trim();
    const enteredBudget = rawBudget ? Number(rawBudget) : null;
    if (rawBudget && (isNaN(enteredBudget) || enteredBudget <= 0)) {
      if (typeof showToast === 'function') showToast('Please enter a valid positive budget amount (or leave blank)', 'warning');
      return;
    }
    const dispState = typeof getDisplayCurrencyState === 'function' ? getDisplayCurrencyState() : { isForeign: false, rate: 1.0 };
    const maxBudgetInr = enteredBudget
      ? (dispState.isForeign && Number(dispState.rate) > 0 ? Math.round(enteredBudget * Number(dispState.rate) * 100) / 100 : enteredBudget)
      : null;

    const span = runBtn.querySelector('span');
    runBtn.disabled = true;
    if (span) span.textContent = 'Analyzing with MateAI...';

    resultsEl.style.display = 'block';
    resultsEl.innerHTML = `
      <div class="gemini-shimmer-stack" style="max-width:520px;padding:6px 0;">
        <div class="gemini-shimmer-bar"></div>
        <div class="gemini-shimmer-bar"></div>
        <div class="gemini-shimmer-bar"></div>
      </div>
    `;

    try {
      const res = await apiRequest('POST', '/api/ai/stock-intelligence', maxBudgetInr ? { maxBudget: maxBudgetInr } : {});
      if (!res) throw new Error('No response from AI Stock Intelligence');
      lastStockAiResult = res;
      lastStockAiBudget = maxBudgetInr;
      renderStockAiResults(resultsEl, res, maxBudgetInr);
      if (typeof showToast === 'function') showToast('AI Restock Plan & Margin Audit ready!', 'success');
    } catch (err) {
      if (err?.status === 429 || err?.data?.aiLocked) {
        syncStockAiLockUi();
        resultsEl.style.display = 'none';
      } else {
        resultsEl.innerHTML = `<div class="ai-locked-msg-card">${escapeHtml(err.message || 'Could not generate AI stock insights right now.')}</div>`;
      }
      if (typeof showToast === 'function') showToast(err.message || 'AI stock audit failed', 'error');
    } finally {
      if (!syncStockAiLockUi()) {
        runBtn.disabled = false;
        if (span) span.textContent = 'Refresh AI Analysis';
      }
    }
  });
}

function renderStockAiResults(container, data, requestedBudget) {
  const restockPlan = Array.isArray(data.restockPlan) ? data.restockPlan : [];
  const slowMovers = Array.isArray(data.slowMovers) ? data.slowMovers : [];
  const marginAlerts = Array.isArray(data.marginAlerts) ? data.marginAlerts : [];
  const totalCapital = Number(data.totalCapitalTiedUp || 0);
  const totalSpend = Number(data.totalRecommendedSpend || 0);
  const avgMargin = data.avgMarginPct != null ? `${Number(data.avgMarginPct).toFixed(1)}%` : 'Set cost price';

  const priorityBadge = (pri) => {
    const p = String(pri || 'MEDIUM').toUpperCase();
    if (p === 'HIGH') return '<span class="badge badge-danger">HIGH</span>';
    if (p === 'DEFER') return '<span class="badge badge-secondary">DEFER</span>';
    return '<span class="badge badge-warning">MEDIUM</span>';
  };

  const restockHtml = restockPlan.length
    ? restockPlan.map(item => `
        <div style="background:#ffffff;border:1px solid #e2ebe6;border-radius:12px;padding:11px 13px;display:flex;justify-content:space-between;align-items:flex-start;gap:10px;">
          <div style="min-width:0;flex:1;">
            <div style="display:flex;align-items:center;gap:7px;flex-wrap:wrap;">
              ${priorityBadge(item.priority)}
              <strong style="font-size:13.5px;color:#0f172a;">${escapeHtml(item.name || 'Item')}</strong>
            </div>
            <div style="font-size:12px;color:#475569;margin-top:5px;line-height:1.45;">${escapeHtml(item.reason || '')}</div>
            <div style="font-size:11.5px;color:#047857;font-weight:700;margin-top:5px;">
              Order +${Number(item.recommendedQty || 0)} &bull; Est. ${fmtStockDisplay(item.estimatedSpend || 0)}
              ${item.unitCost ? ` <span style="color:#64748b;font-weight:500;">(@ ${fmtStockDisplay(item.unitCost)}/unit)</span>` : ''}
            </div>
          </div>
          ${item.productId ? `<button type="button" class="btn btn-sm btn-primary" onclick="openRestockModal(${Number(item.productId)}, ${Number(item.recommendedQty || 10)})" style="padding:5px 10px;font-size:11.5px;flex-shrink:0;">Restock &rarr;</button>` : ''}
        </div>
      `).join('')
    : '<div style="font-size:12.5px;color:#64748b;padding:10px 0;">All tracked inventory levels look healthy — no urgent reorders needed right now.</div>';

  const auditCards = [];
  slowMovers.forEach(s => {
    auditCards.push(`
      <div style="background:#ffffff;border:1px solid #fde68a;border-left:3.5px solid #f59e0b;border-radius:10px;padding:10px 12px;">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
          <strong style="font-size:13px;color:#0f172a;">${escapeHtml(s.name || 'Slow Mover')}</strong>
          <span class="badge badge-warning">Slow Mover</span>
        </div>
        <div style="font-size:12px;color:#475569;margin-top:4px;">${escapeHtml(s.issue || '')}</div>
        <div style="font-size:12px;color:#92400e;font-weight:600;margin-top:4px;">Action: ${escapeHtml(s.recommendation || '')}</div>
      </div>
    `);
  });
  marginAlerts.forEach(m => {
    auditCards.push(`
      <div style="background:#ffffff;border:1px solid #fecaca;border-left:3.5px solid #ef4444;border-radius:10px;padding:10px 12px;">
        <div style="display:flex;justify-content:space-between;align-items:center;gap:6px;">
          <strong style="font-size:13px;color:#0f172a;">${escapeHtml(m.name || 'Margin Alert')}</strong>
          <span class="badge badge-danger">${m.marginPct != null ? Number(m.marginPct).toFixed(1) + '% Margin' : 'Margin Check'}</span>
        </div>
        <div style="font-size:12px;color:#991b1b;font-weight:500;margin-top:4px;">${escapeHtml(m.advice || '')}</div>
      </div>
    `);
  });

  const auditHtml = auditCards.length
    ? auditCards.join('')
    : '<div style="font-size:12.5px;color:#64748b;padding:10px 0;">No dead-stock or thin-margin issues detected across your catalog.</div>';

  container.innerHTML = `
    <div style="display:flex;flex-wrap:wrap;gap:10px;margin-bottom:16px;">
      <div style="flex:1;min-width:170px;background:#ffffff;border:1px solid #e2ebe6;border-radius:12px;padding:10px 14px;">
        <div style="font-size:10.5px;font-weight:700;text-transform:uppercase;color:#64748b;">Capital Tied Up</div>
        <div style="font-size:18px;font-weight:800;color:#0f172a;margin-top:2px;">${fmtStockDisplay(totalCapital)}</div>
      </div>
      <div style="flex:1;min-width:170px;background:#ffffff;border:1px solid #e2ebe6;border-radius:12px;padding:10px 14px;">
        <div style="font-size:10.5px;font-weight:700;text-transform:uppercase;color:#64748b;">Recommended Restock Spend</div>
        <div style="font-size:18px;font-weight:800;color:#205646;margin-top:2px;">
          ${fmtStockDisplay(totalSpend)}
          ${requestedBudget ? `<span style="font-size:11.5px;font-weight:600;color:#64748b;"> / ${fmtStockDisplay(requestedBudget)} budget</span>` : ''}
        </div>
      </div>
      <div style="flex:1;min-width:150px;background:#ffffff;border:1px solid #e2ebe6;border-radius:12px;padding:10px 14px;">
        <div style="font-size:10.5px;font-weight:700;text-transform:uppercase;color:#64748b;">Avg Profit Margin</div>
        <div style="font-size:18px;font-weight:800;color:#047857;margin-top:2px;">${escapeHtml(avgMargin)}</div>
      </div>
    </div>

    <div style="display:grid;grid-template-columns:repeat(auto-fit, minmax(290px, 1fr));gap:16px;">
      <div style="background:#f8fbf9;border:1px solid #e2ebe6;border-radius:14px;padding:14px;">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
          <h4 style="margin:0;font-size:14px;font-weight:800;color:#0f172a;">Restock Priority &amp; Budget Plan</h4>
          <span style="font-size:11px;font-weight:600;color:#047857;">MateAI Priority</span>
        </div>
        <p style="margin:0 0 12px;font-size:12.5px;color:#475569;line-height:1.5;">${escapeHtml(data.budgetSummary || '')}</p>
        <div style="display:flex;flex-direction:column;gap:8px;">${restockHtml}</div>
      </div>

      <div style="background:#f8fbf9;border:1px solid #e2ebe6;border-radius:14px;padding:14px;">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
          <h4 style="margin:0;font-size:14px;font-weight:800;color:#0f172a;">Slow-Mover &amp; Margin Audit</h4>
          <span style="font-size:11px;font-weight:600;color:#64748b;">${Number(data.analyzedCount || 0)} items audited</span>
        </div>
        <p style="margin:0 0 12px;font-size:12.5px;color:#475569;line-height:1.5;">${escapeHtml(data.capitalHealthSummary || '')}</p>
        <div style="display:flex;flex-direction:column;gap:8px;">${auditHtml}</div>
      </div>
    </div>
  `;
}
