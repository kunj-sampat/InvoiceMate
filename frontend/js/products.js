// js/products.js — Product & Service Catalog with Inventory Tracking

function escapeHtml(str) {
  if (!str) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;');
}

let debounceTimer;
let editingProductId = null;
let allProducts = [];
let currentProdPage = 0;
let prodPageSize = 12;
let lastProductsPaged = null;
let prodModalFxSeq = 0;
let prodModalManualFx = false;

function prodToInr(p, amount) {
  const num = Number(amount || 0);
  if (!Number.isFinite(num)) return 0;
  const curr = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(p?.currency || 'INR')
    : String(p?.currency || 'INR').toUpperCase();
  const rate = (curr !== 'INR' && Number(p?.exchangeRate) > 0) ? Number(p.exchangeRate) : 1.0;
  return curr === 'INR' ? num : num * rate;
}

function fmtProdDisplay(inrVal) {
  return typeof formatDisplayCurrency === 'function'
    ? formatDisplayCurrency(inrVal)
    : formatCurrency(inrVal);
}

function renderProdAmountHtml(nativeAmt, prod, suffixHtml = '') {
  const curr = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(prod?.currency || 'INR')
    : (prod?.currency || 'INR');
  const rate = (curr !== 'INR' && Number(prod?.exchangeRate) > 0) ? Number(prod.exchangeRate) : 1.0;
  const meta = typeof formatAmountDisplayMeta === 'function'
    ? formatAmountDisplayMeta(nativeAmt, curr, rate)
    : { primary: formatCurrency(nativeAmt, curr), secondary: curr !== 'INR' ? formatCurrency(Number(nativeAmt || 0) * rate, 'INR') : '' };
  const sec = meta.secondary
    ? `<div style="font-size:11px;font-weight:500;color:var(--color-text-tertiary);margin-top:1px;">&approx; ${meta.secondary}</div>`
    : '';
  return `<div>${meta.primary}${suffixHtml}</div>${sec}`;
}

function syncProductModalCurrencyUi(fetchRate = false) {
  const currSel = document.getElementById('modal-prod-currency');
  const priceLabel = document.getElementById('modal-prod-price-label');
  const costLabel = document.getElementById('modal-prod-cost-label');
  const fxBar = document.getElementById('modal-prod-fx-bar');
  const fxCode = document.getElementById('modal-prod-fx-code');
  const fxStatus = document.getElementById('modal-prod-fx-status');
  const fxRateInput = document.getElementById('modal-prod-fx-rate');
  const priceInput = document.getElementById('modal-prod-price');

  const code = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(currSel?.value || 'INR')
    : (currSel?.value || 'INR');
  const sym = typeof getCurrencyMeta === 'function'
    ? getCurrencyMeta(code).symbol.trim()
    : '₹';

  if (priceLabel) priceLabel.textContent = `Selling Price (${sym}) *`;
  if (costLabel) costLabel.textContent = `Cost / Purchase Price (${sym})`;
  if (fxCode) fxCode.textContent = code;

  if (code === 'INR') {
    if (fxBar) fxBar.style.display = 'none';
    if (fxRateInput) fxRateInput.value = '1.0000';
    return;
  }

  if (fxBar) fxBar.style.display = 'flex';
  const enteredPrice = Number(priceInput?.value || 0);
  const currentRate = Number(fxRateInput?.value || 0);
  const updateInrHint = (rateVal, prefix = 'FX rate') => {
    if (!fxStatus) return;
    const rateTxt = typeof formatFxRate === 'function' ? formatFxRate(rateVal) : Number(rateVal).toFixed(2);
    const inrPreview = enteredPrice > 0
      ? ` &bull; Est. ${formatCurrency(enteredPrice * rateVal, 'INR')}`
      : '';
    fxStatus.innerHTML = `${prefix}: 1 ${code} = &#8377;${rateTxt}${inrPreview}`;
  };

  if (!fetchRate && currentRate > 0 && currentRate !== 1) {
    updateInrHint(currentRate, prodModalManualFx ? 'Custom FX' : 'Locked FX');
    return;
  }

  const seq = ++prodModalFxSeq;
  if (fxStatus) fxStatus.textContent = `Fetching live ${code} → INR ECB rate...`;
  if (typeof fetchLiveForexRate === 'function') {
    fetchLiveForexRate(code)
      .then(quote => {
        if (seq !== prodModalFxSeq) return;
        const currNow = currSel ? currSel.value : 'INR';
        if (currNow !== code) return;
        const liveRate = Number(quote?.rate || 0);
        if (liveRate > 0) {
          if (fxRateInput) fxRateInput.value = liveRate.toFixed(4);
          updateInrHint(liveRate, quote?.live === false ? 'Cached ECB rate' : 'Live ECB rate');
        }
      })
      .catch(() => {
        if (seq !== prodModalFxSeq) return;
        if (fxStatus) fxStatus.textContent = `Enter custom ${code} → INR rate on the right`;
      });
  }
}

document.addEventListener('DOMContentLoaded', () => {
  if (typeof initDisplayCurrencySwitcher === 'function') {
    initDisplayCurrencySwitcher(() => {
      if (lastProductsPaged?.summary) updateCatalogSummaryFromServer(lastProductsPaged.summary);
      else updateCatalogSummary(allProducts);
      renderFilteredProducts();
    }, '.invoza-page-header .invoza-toolbar-actions');
  }

  const prodCurrSel = document.getElementById('modal-prod-currency');
  if (prodCurrSel && typeof populateCurrencySelect === 'function') {
    populateCurrencySelect(prodCurrSel, 'INR');
  }
  prodCurrSel?.addEventListener('change', () => {
    prodModalManualFx = false;
    if (document.getElementById('modal-prod-fx-rate')) {
      document.getElementById('modal-prod-fx-rate').value = '';
    }
    syncProductModalCurrencyUi(true);
  });
  document.getElementById('modal-prod-price')?.addEventListener('input', () => syncProductModalCurrencyUi(false));
  document.getElementById('modal-prod-fx-rate')?.addEventListener('input', () => {
    prodModalManualFx = true;
    syncProductModalCurrencyUi(false);
  });

  const urlParams = new URLSearchParams(window.location.search);
  const initialSearch = urlParams.get('search');
  const searchInput = document.getElementById('product-search');
  if (initialSearch && searchInput) {
    searchInput.value = initialSearch;
  }

  loadProducts();

  if (searchInput) {
    searchInput.addEventListener('input', () => {
      clearTimeout(debounceTimer);
      debounceTimer = setTimeout(() => { currentProdPage = 0; loadProducts(); }, 250);
    });
  }

  document.getElementById('filter-category')?.addEventListener('change', () => { currentProdPage = 0; loadProducts(); });
  document.getElementById('filter-stock')?.addEventListener('change', () => { currentProdPage = 0; loadProducts(); });

  document.getElementById('add-product-btn')?.addEventListener('click', () => openProductModal(null));
  setupCsvAndBarcodeListeners();
  document.getElementById('save-product-btn')?.addEventListener('click', saveProduct);
  document.getElementById('cancel-product-btn')?.addEventListener('click', closeProductModal);
  document.getElementById('close-product-modal')?.addEventListener('click', closeProductModal);

  const catSelect = document.getElementById('modal-prod-category');
  if (catSelect) {
    catSelect.addEventListener('change', toggleInventoryFields);
  }
});

function toggleInventoryFields() {
  const cat = document.getElementById('modal-prod-category')?.value || 'PRODUCT';
  const invRow = document.getElementById('inventory-fields-row');
  const unitSelect = document.getElementById('modal-prod-unit');
  if (invRow) {
    invRow.style.display = cat === 'SERVICE' ? 'none' : 'flex';
  }
  if (unitSelect && !editingProductId) {
    unitSelect.value = cat === 'SERVICE' ? 'hrs' : 'pcs';
  }
}

async function loadProducts() {
  try {
    const q = (document.getElementById('product-search')?.value || '').trim();
    const category = document.getElementById('filter-category')?.value || 'ALL';
    const stockFilter = document.getElementById('filter-stock')?.value || 'ALL';
    const params = new URLSearchParams({ category, stockFilter, page: String(currentProdPage), size: String(prodPageSize) });
    if (q) params.append('search', q);
    const paged = await apiRequest('GET', `/api/products/paged?${params.toString()}`);
    lastProductsPaged = paged;
    allProducts = Array.isArray(paged?.content) ? paged.content : [];
    window.allProducts = allProducts;
    if (paged?.summary) updateCatalogSummaryFromServer(paged.summary);
    else updateCatalogSummary(allProducts);
    renderFilteredProducts();
  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load catalog', 'error');
  }
}

function updateCatalogSummaryFromServer(summary) {
  const setEl = (id, val) => { const el = document.getElementById(id); if (el) el.textContent = val; };
  const lowStockCount = Number(summary.lowStockCount || 0);
  setEl('cat-total-items', summary.totalItems ?? 0);
  setEl('cat-split-sub', `${summary.prodCount ?? 0} Products • ${summary.servCount ?? 0} Services`);
  setEl('cat-total-units', Number(summary.totalUnits || 0).toLocaleString('en-IN'));
  setEl('cat-low-stock', lowStockCount);
  setEl('cat-low-sub', lowStockCount > 0 ? `${lowStockCount} item(s) need attention` : 'All stock healthy');
  setEl('cat-stock-value', fmtProdDisplay(summary.totalStockValue || 0));
}

function updateCatalogSummary(items) {
  const totalItems = items.length;
  const prodCount = items.filter(p => (p.category || 'PRODUCT') !== 'SERVICE').length;
  const servCount = totalItems - prodCount;

  let totalUnits = 0;
  let lowStockCount = 0;
  let totalStockValue = 0;

  items.forEach(p => {
    const isService = (p.category || 'PRODUCT') === 'SERVICE' || p.trackInventory === false;
    if (!isService) {
      const qty = Number(p.stockQuantity || 0);
      const threshold = Number(p.lowStockThreshold ?? 5);
      const unitValuation = (p.costPrice != null && Number(p.costPrice) > 0) ? Number(p.costPrice) : Number(p.price || 0);
      totalUnits += qty;
      totalStockValue += prodToInr(p, qty * unitValuation);
      if (qty <= threshold) {
        lowStockCount++;
      }
    }
  });

  const setEl = (id, val) => {
    const el = document.getElementById(id);
    if (el) el.textContent = val;
  };

  setEl('cat-total-items', totalItems);
  setEl('cat-split-sub', `${prodCount} Products • ${servCount} Services`);
  setEl('cat-total-units', totalUnits.toLocaleString('en-IN'));
  setEl('cat-low-stock', lowStockCount);
  setEl('cat-low-sub', lowStockCount > 0 ? `${lowStockCount} item(s) need attention` : 'All stock healthy');
  setEl('cat-stock-value', fmtProdDisplay(totalStockValue));
}

function renderFilteredProducts() {
  const tbody = document.getElementById('products-body');
  if (!tbody) return;
  const filtered = allProducts;
  tbody.innerHTML = '';
  if (filtered.length === 0) {
    tbody.innerHTML = `
      <tr>
        <td colspan="8" style="text-align:center; padding: 48px 20px; color: var(--color-text-tertiary);">
          No catalog items match your filter. Click <strong>+ Add Item</strong> to add products or services.
        </td>
      </tr>
    `;
    if (lastProductsPaged && typeof renderPaginationBar === 'function') renderPaginationBar('products-pagination', lastProductsPaged);
    return;
  }

  filtered.forEach(p => {
    const isService = (p.category || 'PRODUCT') === 'SERVICE' || p.trackInventory === false;
    const qty = Number(p.stockQuantity || 0);
    const threshold = Number(p.lowStockThreshold ?? 5);
    const unit = p.unit || (isService ? 'hrs' : 'pcs');

    let statusBadge = '<span class="badge badge-info">Service</span>';
    let stockCell = '<span style="color:var(--color-text-tertiary);font-size:12.5px;">Unlimited</span>';
    let stockValueCell = '<span style="color:var(--color-text-tertiary);">&mdash;</span>';

    if (!isService) {
      if (qty <= 0) {
        statusBadge = '<span class="badge badge-danger">Out of Stock</span>';
      } else if (qty <= threshold) {
        statusBadge = '<span class="badge badge-warning">Low Stock</span>';
      } else {
        statusBadge = '<span class="badge badge-success">In Stock</span>';
      }

      stockCell = `
        <div class="stock-control">
          <button type="button" class="stock-btn stock-btn-minus" onclick="quickAdjustStock(${p.id}, -1)" title="Decrease stock">&minus;</button>
          <span class="stock-qty-val" style="min-width: 52px; text-align: center; font-weight: 700;">${qty} <small style="font-weight:500;color:var(--color-text-tertiary);">${unit}</small></span>
          <button type="button" class="stock-btn stock-btn-plus" onclick="quickAdjustStock(${p.id}, 1)" title="Increase stock">+</button>
        </div>
      `;

      const unitValuation = (p.costPrice != null && Number(p.costPrice) > 0) ? Number(p.costPrice) : Number(p.price || 0);
      const valMeta = typeof formatAmountDisplayMeta === 'function'
        ? formatAmountDisplayMeta(qty * unitValuation, p.currency || 'INR', p.exchangeRate || 1.0)
        : { primary: formatCurrency(qty * unitValuation, p.currency || 'INR'), secondary: '' };
      stockValueCell = `<strong style="color:var(--color-text);">${valMeta.primary}</strong>${valMeta.secondary ? `<div style="font-size:10.5px;color:var(--color-text-tertiary);">&approx; ${valMeta.secondary}</div>` : ''}${p.costPrice != null && Number(p.costPrice) > 0 ? '<div style="font-size:10.5px;color:var(--color-text-tertiary);">At cost</div>' : ''}`;
    }

    const rateSuffix = ` <span style="font-size:11.5px;font-weight:500;color:var(--color-text-tertiary);">/ ${escapeHtml(unit)}</span>`;
    const priceHtml = renderProdAmountHtml(p.price || 0, p, rateSuffix);
    const hasCost = !isService && p.costPrice != null && Number(p.costPrice) > 0;
    const costMeta = hasCost
      ? (typeof formatAmountDisplayMeta === 'function'
          ? formatAmountDisplayMeta(p.costPrice, p.currency || 'INR', p.exchangeRate || 1.0)
          : { primary: formatCurrency(p.costPrice, p.currency || 'INR'), secondary: '' })
      : null;

    const tr = document.createElement('tr');
    tr.innerHTML = `
      <td>
        <div style="font-weight: 700; color: var(--color-text);">${escapeHtml(p.name)}</div>
        ${p.sku ? `<span class="sku-pill">${escapeHtml(p.sku)}</span>` : ''}
        ${p.description ? `<div style="font-size:12px;color:var(--color-text-tertiary);margin-top:3px;">${escapeHtml(p.description)}</div>` : ''}
      </td>
      <td>
        <span class="badge ${isService ? 'badge-purple' : 'badge-secondary'}">
          ${isService ? 'Service' : 'Product'}
        </span>
      </td>
      <td>
        <span style="font-family:monospace;font-size:12px;background:var(--color-bg-secondary);padding:3px 7px;border-radius:4px;border:1px solid var(--color-border);">${escapeHtml(p.hsnSacCode) || '&mdash;'}</span>
      </td>
      <td style="font-weight: 700;">
        ${priceHtml}
        ${hasCost ? `<div style="font-size:11px;font-weight:600;color:#059669;margin-top:2px;">Cost: ${costMeta.primary}${costMeta.secondary ? ` (${costMeta.secondary})` : ''}</div>` : ''}
      </td>
      <td>${stockCell}</td>
      <td>${statusBadge}</td>
      <td>${stockValueCell}</td>
      <td>
        <div style="display:flex;gap:5px;justify-content:flex-end;white-space:nowrap;">
          <button class="btn btn-sm btn-secondary" onclick="openBarcodeModalById(${p.id})" title="Print Shelf Label & Barcode" style="padding: 4px 8px; font-size: 11.5px; display:inline-flex; align-items:center; gap:4px;">
            <svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M20.59 13.41l-7.17 7.17a2 2 0 0 1-2.83 0L2 12V2h10l8.59 8.59a2 2 0 0 1 0 2.82z"></path><line x1="7" y1="7" x2="7.01" y2="7"></line></svg>
            <span>Barcode</span>
          </button>
          <button class="btn btn-sm btn-secondary" onclick="editProduct(${p.id})" title="Edit Details" style="padding: 3px 8px; font-size: 11.5px;">Edit</button>
          <button class="btn btn-sm btn-danger" onclick="deleteProduct(${p.id})" title="Delete" style="padding: 3px 7px; font-size: 11.5px;">&times;</button>
        </div>
      </td>
    `;
    tbody.appendChild(tr);
  });
  if (lastProductsPaged && typeof renderPaginationBar === 'function') {
    renderPaginationBar(
      'products-pagination',
      lastProductsPaged,
      (nextPage) => { currentProdPage = nextPage; loadProducts(); },
      (newSize) => { prodPageSize = newSize; currentProdPage = 0; loadProducts(); }
    );
  }
}

async function quickAdjustStock(id, delta) {
  const p = allProducts.find(x => Number(x.id) === Number(id));
  if (!p) return;
  const oldQty = Number(p.stockQuantity || 0);
  const newQty = Math.max(0, oldQty + delta);

  // 1. Optimistic UI update — instant visual change
  p.stockQuantity = newQty;
  updateCatalogSummary(allProducts);
  renderFilteredProducts();

  // 2. Clear API cache
  if (typeof _apiCache !== 'undefined' && _apiCache.invalidatePattern) {
    _apiCache.invalidatePattern('/api/products');
  }

  // 3. Send update to backend
  try {
    const updated = await apiRequest('PATCH', `/api/products/${id}/stock`, {
      delta,
      reason: delta >= 0 ? 'QUICK_INCREMENT' : 'ADJUSTMENT',
      note: delta >= 0 ? 'Stock adjusted (+1) via catalog' : 'Stock adjusted (-1) via catalog'
    });
    if (updated && updated.stockQuantity !== undefined) {
      p.stockQuantity = updated.stockQuantity;
      updateCatalogSummary(allProducts);
      renderFilteredProducts();
    }
  } catch (e) {
    // Revert on failure
    p.stockQuantity = oldQty;
    updateCatalogSummary(allProducts);
    renderFilteredProducts();
    if (typeof showToast === 'function') {
      showToast('Failed to update stock: ' + (e.message || 'Server error'), 'error');
    }
  }
}

function openProductModal(product) {
  editingProductId = product ? product.id : null;
  const title = document.getElementById('product-modal-title');
  if (title) title.textContent = product ? 'Edit Catalog Item' : 'Add Catalog Item';

  const activeDispCurr = typeof getDisplayCurrencyState === 'function' ? getDisplayCurrencyState().code : 'INR';
  const prodCurr = product
    ? (typeof normalizeCurrencyCode === 'function' ? normalizeCurrencyCode(product.currency || 'INR') : (product.currency || 'INR'))
    : activeDispCurr;

  const currSelect = document.getElementById('modal-prod-currency');
  if (currSelect) {
    if (typeof populateCurrencySelect === 'function') populateCurrencySelect(currSelect, prodCurr);
    else currSelect.value = prodCurr;
  }

  const cat = product ? (product.category || 'PRODUCT') : 'PRODUCT';
  document.getElementById('modal-prod-category').value = cat;
  document.getElementById('modal-prod-sku').value = product ? (product.sku || '') : `PRD-${String(allProducts.length + 1).padStart(3, '0')}`;
  document.getElementById('modal-prod-name').value = product ? product.name : '';
  document.getElementById('modal-prod-hsn').value = product ? (product.hsnSacCode || '') : '';
  document.getElementById('modal-prod-gst').value = product ? (product.defaultGstPercent || 18) : 18;
  document.getElementById('modal-prod-desc').value = product ? (product.description || '') : '';
  document.getElementById('modal-prod-price').value = product ? product.price : '';
  const costInput = document.getElementById('modal-prod-cost-price');
  if (costInput) costInput.value = product && product.costPrice != null && Number(product.costPrice) > 0 ? product.costPrice : '';
  document.getElementById('modal-prod-unit').value = product ? (product.unit || 'pcs') : 'pcs';
  document.getElementById('modal-prod-stock').value = product ? (product.stockQuantity ?? 10) : 10;
  document.getElementById('modal-prod-threshold').value = product ? (product.lowStockThreshold ?? 5) : 5;

  const fxRateInput = document.getElementById('modal-prod-fx-rate');
  prodModalManualFx = false;
  if (fxRateInput) {
    if (product && prodCurr !== 'INR' && Number(product.exchangeRate) > 0) {
      fxRateInput.value = Number(product.exchangeRate).toFixed(4);
      syncProductModalCurrencyUi(false);
    } else {
      fxRateInput.value = '';
      syncProductModalCurrencyUi(prodCurr !== 'INR');
    }
  } else {
    syncProductModalCurrencyUi(prodCurr !== 'INR');
  }

  toggleInventoryFields();

  const modal = document.getElementById('product-modal');
  if (modal) modal.style.display = 'flex';
}

function closeProductModal() {
  const modal = document.getElementById('product-modal');
  if (modal) modal.style.display = 'none';
}

async function editProduct(id) {
  const existing = allProducts.find(p => Number(p.id) === Number(id));
  if (existing) {
    openProductModal(existing);
    return;
  }
  try {
    const p = await apiRequest('GET', `/api/products/${id}`);
    openProductModal(p);
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to load product', 'error');
  }
}

async function saveProduct() {
  const category = document.getElementById('modal-prod-category').value;
  const sku = document.getElementById('modal-prod-sku').value.trim();
  const name = document.getElementById('modal-prod-name').value.trim();
  const hsnSacCode = document.getElementById('modal-prod-hsn')?.value.trim() || '';
  const defaultGstPercent = Number(document.getElementById('modal-prod-gst')?.value) || 18;
  const description = document.getElementById('modal-prod-desc').value.trim();
  const price = Number(document.getElementById('modal-prod-price').value);
  const rawCost = document.getElementById('modal-prod-cost-price')?.value;
  const parsedCost = rawCost !== '' && rawCost != null ? Number(rawCost) : null;
  const unit = document.getElementById('modal-prod-unit').value;
  const currency = typeof normalizeCurrencyCode === 'function'
    ? normalizeCurrencyCode(document.getElementById('modal-prod-currency')?.value || 'INR')
    : (document.getElementById('modal-prod-currency')?.value || 'INR');
  const rawFxRate = parseFloat(document.getElementById('modal-prod-fx-rate')?.value);
  const exchangeRate = currency === 'INR' ? 1.0 : (Number.isFinite(rawFxRate) && rawFxRate > 0 ? rawFxRate : null);
  const stockQuantity = Number(document.getElementById('modal-prod-stock').value) || 0;
  const lowStockThreshold = Number(document.getElementById('modal-prod-threshold').value) || 0;

  if (!name || isNaN(price) || price < 0) {
    if (typeof showToast === 'function') showToast('Please enter a valid name and price', 'error');
    return;
  }
  if (parsedCost !== null && (isNaN(parsedCost) || parsedCost < 0)) {
    if (typeof showToast === 'function') showToast('Cost price cannot be negative', 'error');
    return;
  }

  const payload = {
    name,
    sku,
    category,
    unit,
    hsnSacCode,
    defaultGstPercent,
    description,
    price,
    costPrice: category === 'SERVICE' ? null : (parsedCost && parsedCost > 0 ? parsedCost : null),
    currency,
    exchangeRate,
    trackInventory: category !== 'SERVICE',
    stockQuantity: category === 'SERVICE' ? 0 : stockQuantity,
    lowStockThreshold: category === 'SERVICE' ? 0 : lowStockThreshold
  };

  try {
    if (editingProductId) {
      await apiRequest('PUT', `/api/products/${editingProductId}`, payload);
      if (typeof showToast === 'function') showToast('Catalog item updated', 'success');
    } else {
      await apiRequest('POST', '/api/products', payload);
      if (typeof showToast === 'function') showToast('Catalog item added', 'success');
    }
    closeProductModal();
    loadProducts();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message || 'Save failed', 'error');
  }
}

async function deleteProduct(id) {
  const ok = await showConfirmDialog({
    title: 'Delete Catalog Item?',
    message: 'Are you sure you want to delete this product/service from your catalog?',
    confirmText: 'Delete Item',
    isDanger: true
  });
  if (!ok) return;
  try {
    await apiRequest('DELETE', `/api/products/${id}`);
    if (typeof showToast === 'function') showToast('Item deleted', 'success');
    loadProducts();
  } catch (error) {
    if (typeof showToast === 'function') showToast(error.message, 'error');
  }
}

window.editProduct = editProduct;
window.deleteProduct = deleteProduct;
window.quickAdjustStock = quickAdjustStock;


// ==========================================
// CSV IMPORT & EXPORT + BARCODE EXTENSIONS
// ==========================================

let parsedCsvItems = [];

function setupCsvAndBarcodeListeners() {
  document.getElementById('export-products-csv-btn')?.addEventListener('click', exportProductsCSV);
  document.getElementById('import-products-csv-btn')?.addEventListener('click', openImportModal);
  document.getElementById('batch-barcode-btn')?.addEventListener('click', batchPrintBarcodes);

  // Barcode modal close
  document.getElementById('close-barcode-modal')?.addEventListener('click', closeBarcodeModal);
  document.getElementById('cancel-barcode-btn')?.addEventListener('click', closeBarcodeModal);

  // Import modal close
  document.getElementById('close-import-modal')?.addEventListener('click', closeImportModal);
  document.getElementById('cancel-import-btn')?.addEventListener('click', closeImportModal);
  document.getElementById('download-sample-csv-btn')?.addEventListener('click', downloadSampleProductCSV);
  document.getElementById('btn-clear-csv')?.addEventListener('click', clearCsvSelection);
  document.getElementById('confirm-import-btn')?.addEventListener('click', executeCsvImport);

  // Drag & drop zone
  const dropzone = document.getElementById('csv-dropzone');
  const fileInput = document.getElementById('csv-file-input');

  if (dropzone && fileInput) {
    dropzone.addEventListener('click', () => fileInput.click());

    fileInput.addEventListener('change', (e) => {
      const file = e.target.files[0];
      if (file) handleCsvFile(file);
    });

    dropzone.addEventListener('dragover', (e) => {
      e.preventDefault();
      dropzone.style.borderColor = '#205646';
      dropzone.style.background = '#f0fdf4';
    });

    ['dragleave', 'dragend'].forEach(evt => {
      dropzone.addEventListener(evt, () => {
        dropzone.style.borderColor = '#cbd5e1';
        dropzone.style.background = '#f8fafc';
      });
    });

    dropzone.addEventListener('drop', (e) => {
      e.preventDefault();
      dropzone.style.borderColor = '#cbd5e1';
      dropzone.style.background = '#f8fafc';
      const file = e.dataTransfer.files[0];
      if (file) handleCsvFile(file);
    });
  }
}

function closeBarcodeModal() {
  const modal = document.getElementById('barcode-modal');
  if (modal) {
    modal.classList.remove('active');
    modal.style.display = 'none';
  }
}

function openBarcodeModalById(idOrProduct) {
  let p = null;
  if (typeof idOrProduct === 'object' && idOrProduct !== null) {
    p = idOrProduct;
  } else {
    const list = (typeof allProducts !== 'undefined' && Array.isArray(allProducts) && allProducts.length) ? allProducts : (window.allProducts || []);
    p = list.find(x => String(x.id) === String(idOrProduct) || x.sku === idOrProduct);
  }
  if (!p) {
    console.warn('Product not found for barcode modal:', idOrProduct);
    if (typeof showToast === 'function') showToast('Product not found for barcode generation', 'warning');
    return;
  }
  if (typeof window.openBarcodeModal === 'function') {
    window.openBarcodeModal(p);
  } else if (typeof openBarcodeModal === 'function') {
    openBarcodeModal(p);
  }
}

function batchPrintBarcodes() {
  if (!allProducts || allProducts.length === 0) {
    if (typeof showToast === 'function') showToast('No items in catalog to print', 'warning');
    return;
  }
  const physicalOnly = allProducts.filter(p => (p.category || 'PRODUCT') !== 'SERVICE');
  if (physicalOnly.length === 0) {
    if (typeof showToast === 'function') showToast('No physical products with barcodes to print', 'warning');
    return;
  }
  if (typeof executePrintLabels === 'function') {
    executePrintLabels(physicalOnly, 'shelf');
  }
}

function exportProductsCSV() {
  if (!allProducts || allProducts.length === 0) {
    if (typeof showToast === 'function') showToast('No catalog items to export', 'warning');
    return;
  }

  const headers = ['Name', 'SKU', 'Category', 'Unit', 'HSN/SAC', 'Currency', 'Price', 'StockQuantity', 'LowStockThreshold', 'GST%', 'Description'];
  const rows = allProducts.map(p => [
    `"${(p.name || '').replace(/"/g, '""')}"`,
    `"${p.sku || ''}"`,
    `"${p.category || 'PRODUCT'}"`,
    `"${p.unit || 'pcs'}"`,
    `"${p.hsnSacCode || ''}"`,
    `"${p.currency || 'INR'}"`,
    (p.price || 0).toFixed(2),
    p.stockQuantity ?? 0,
    p.lowStockThreshold ?? 5,
    p.defaultGstPercent ?? 18,
    `"${(p.description || '').replace(/"/g, '""')}"`
  ]);

  const csvContent = 'data:text/csv;charset=utf-8,' + [headers.join(','), ...rows.map(e => e.join(','))].join('\n');
  const encodedUri = encodeURI(csvContent);
  const link = document.createElement('a');
  link.setAttribute('href', encodedUri);
  link.setAttribute('download', `InvoiceMate_ProductCatalog_${new Date().toISOString().split('T')[0]}.csv`);
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  if (typeof showToast === 'function') showToast('Catalog exported successfully!', 'success');
}

function downloadSampleProductCSV() {
  const sampleData = [
    'Name,SKU,Category,Unit,HSN/SAC,Price,StockQuantity,LowStockThreshold,GST%,Description',
    '"Premium Ball Pen","PEN-101","PRODUCT","pcs","960810",25.00,100,15,18,"Smooth flowing gel ink ball pen"',
    '"Water Bottle 1L","BOT-202","PRODUCT","pcs","392330",150.00,45,10,18,"BPA-free durable plastic bottle"',
    '"Website Maintenance","SRV-303","SERVICE","hrs","998311",1200.00,0,0,18,"Monthly web uptime & security audit"'
  ].join('\n');

  const blob = new Blob([sampleData], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = 'InvoiceMate_Products_Sample_Template.csv';
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

function openImportModal() {
  clearCsvSelection();
  document.getElementById('import-csv-modal')?.classList.add('show');
}

function closeImportModal() {
  document.getElementById('import-csv-modal')?.classList.remove('show');
  clearCsvSelection();
}

function clearCsvSelection() {
  parsedCsvItems = [];
  const fileInput = document.getElementById('csv-file-input');
  if (fileInput) fileInput.value = '';
  const previewBox = document.getElementById('csv-preview-container');
  if (previewBox) previewBox.style.display = 'none';
  const confirmBtn = document.getElementById('confirm-import-btn');
  if (confirmBtn) confirmBtn.disabled = true;
}

function handleCsvFile(file) {
  if (!file.name.endsWith('.csv')) {
    if (typeof showToast === 'function') showToast('Please select a valid .csv file', 'error');
    return;
  }

  const reader = new FileReader();
  reader.onload = (e) => {
    const text = e.target.result;
    parseAndPreviewCSV(text);
  };
  reader.readAsText(file);
}

function parseAndPreviewCSV(text) {
  const lines = text.split(/\r?\n/).filter(line => line.trim().length > 0);
  if (lines.length < 2) {
    if (typeof showToast === 'function') showToast('CSV file is empty or missing data rows', 'error');
    return;
  }

  // Parse header
  const headers = splitCsvRow(lines[0]).map(h => h.trim().toLowerCase());
  const nameIdx = headers.findIndex(h => h.includes('name'));
  const skuIdx = headers.findIndex(h => h.includes('sku') || h.includes('code'));
  const catIdx = headers.findIndex(h => h.includes('cat') || h.includes('type'));
  const unitIdx = headers.findIndex(h => h.includes('unit'));
  const hsnIdx = headers.findIndex(h => h.includes('hsn') || h.includes('sac'));
  const currIdx = headers.findIndex(h => h.includes('curr'));
  const priceIdx = headers.findIndex(h => h.includes('price') || h.includes('rate') || h.includes('mrp'));
  const stockIdx = headers.findIndex(h => h.includes('stock') || h.includes('qty'));
  const threshIdx = headers.findIndex(h => h.includes('thresh') || h.includes('alert') || h.includes('min'));
  const gstIdx = headers.findIndex(h => h.includes('gst'));
  const descIdx = headers.findIndex(h => h.includes('desc'));

  if (nameIdx === -1 || priceIdx === -1) {
    if (typeof showToast === 'function') showToast('CSV must include "Name" and "Price" columns', 'error');
    return;
  }

  const existingSkus = new Set(allProducts.map(p => (p.sku || '').trim().toLowerCase()));
  parsedCsvItems = [];
  let newCount = 0;
  let updateCount = 0;

  for (let i = 1; i < lines.length; i++) {
    const cols = splitCsvRow(lines[i]);
    if (cols.length === 0 || !cols[nameIdx] || !cols[nameIdx].trim()) continue;

    const name = cols[nameIdx].trim();
    const price = parseFloat(cols[priceIdx]) || 0;
    const sku = skuIdx !== -1 && cols[skuIdx] ? cols[skuIdx].trim() : '';
    const category = catIdx !== -1 && cols[catIdx] ? cols[catIdx].trim().toUpperCase() : 'PRODUCT';
    const unit = unitIdx !== -1 && cols[unitIdx] ? cols[unitIdx].trim() : (category === 'SERVICE' ? 'hrs' : 'pcs');
    const hsn = hsnIdx !== -1 && cols[hsnIdx] ? cols[hsnIdx].trim() : '';
    const stock = stockIdx !== -1 ? (parseInt(cols[stockIdx], 10) || 0) : 10;
    const threshold = threshIdx !== -1 ? (parseInt(cols[threshIdx], 10) || 5) : 5;
    const gst = gstIdx !== -1 ? (parseFloat(cols[gstIdx]) || 18) : 18;
    const desc = descIdx !== -1 && cols[descIdx] ? cols[descIdx].trim() : '';
    const rawCurr = currIdx !== -1 && cols[currIdx] ? cols[currIdx].trim().toUpperCase() : 'INR';
    const currency = typeof normalizeCurrencyCode === 'function' ? normalizeCurrencyCode(rawCurr) : rawCurr;

    const isExisting = sku && existingSkus.has(sku.toLowerCase());
    if (isExisting) updateCount++; else newCount++;

    parsedCsvItems.push({
      name,
      sku: sku || `PRD-${String(allProducts.length + parsedCsvItems.length + 1).padStart(3, '0')}`,
      category: category === 'SERVICE' ? 'SERVICE' : 'PRODUCT',
      unit,
      hsnSacCode: hsn,
      currency,
      price,
      stockQuantity: stock,
      lowStockThreshold: threshold,
      defaultGstPercent: gst,
      description: desc,
      isExisting
    });
  }

  if (parsedCsvItems.length === 0) {
    if (typeof showToast === 'function') showToast('No valid product rows found in CSV', 'error');
    return;
  }

  // Render preview table
  const tbody = document.getElementById('csv-preview-tbody');
  if (tbody) {
    tbody.innerHTML = parsedCsvItems.slice(0, 50).map(item => `
      <tr>
        <td style="padding: 6px 10px; font-weight: 600;">${escapeHtml(item.name)}</td>
        <td style="padding: 6px 10px; font-family: monospace;">${escapeHtml(item.sku)}</td>
        <td style="padding: 6px 10px;"><span class="badge ${item.category === 'SERVICE' ? 'badge-purple' : 'badge-secondary'}" style="font-size: 10px;">${item.category}</span></td>
        <td style="padding: 6px 10px; text-align: right; font-weight: 700;">${typeof formatCurrency === 'function' ? formatCurrency(item.price, item.currency || 'INR') : ('₹' + item.price.toFixed(2))}</td>
        <td style="padding: 6px 10px; text-align: center;">${item.stockQuantity}</td>
        <td style="padding: 6px 10px; text-align: center;">
          <span class="badge ${item.isExisting ? 'badge-info' : 'badge-success'}" style="font-size: 10px;">
            ${item.isExisting ? 'Update' : 'New'}
          </span>
        </td>
      </tr>
    `).join('');
  }

  const summaryEl = document.getElementById('csv-preview-summary');
  if (summaryEl) {
    summaryEl.textContent = `Ready to import ${parsedCsvItems.length} items (${newCount} new, ${updateCount} updates by SKU)`;
  }

  document.getElementById('csv-preview-container').style.display = 'block';
  const confirmBtn = document.getElementById('confirm-import-btn');
  if (confirmBtn) {
    confirmBtn.disabled = false;
    confirmBtn.innerHTML = `<span>Import ${parsedCsvItems.length} Items</span>`;
  }
}

function splitCsvRow(row) {
  const result = [];
  let insideQuote = false;
  let entry = '';
  for (let i = 0; i < row.length; i++) {
    const c = row[i];
    if (c === '"') {
      if (insideQuote && row[i + 1] === '"') {
        entry += '"';
        i++;
      } else {
        insideQuote = !insideQuote;
      }
    } else if (c === ',' && !insideQuote) {
      result.push(entry.trim());
      entry = '';
    } else {
      entry += c;
    }
  }
  result.push(entry.trim());
  return result;
}

async function executeCsvImport() {
  if (!parsedCsvItems || parsedCsvItems.length === 0) return;
  const btn = document.getElementById('confirm-import-btn');
  if (btn) {
    btn.disabled = true;
    btn.innerHTML = '<span>Importing...</span>';
  }

  try {
    const payload = parsedCsvItems.map(p => ({
      name: p.name,
      sku: p.sku,
      category: p.category,
      unit: p.unit,
      hsnSacCode: p.hsnSacCode,
      currency: p.currency || 'INR',
      price: p.price,
      stockQuantity: p.stockQuantity,
      lowStockThreshold: p.lowStockThreshold,
      defaultGstPercent: p.defaultGstPercent,
      description: p.description,
      trackInventory: p.category !== 'SERVICE'
    }));

    await apiRequest('POST', '/api/products/bulk', payload);
    if (typeof showToast === 'function') {
      showToast(`Successfully imported ${payload.length} products!`, 'success');
    }
    closeImportModal();
    await loadProducts();
  } catch (e) {
    if (typeof showToast === 'function') showToast('Failed to import items. Please check connection.', 'error');
    if (btn) {
      btn.disabled = false;
      btn.innerHTML = '<span>Import Items</span>';
    }
  }
}

window.openBarcodeModalById = openBarcodeModalById;
window.batchPrintBarcodes = batchPrintBarcodes;

window.closeBarcodeModal = closeBarcodeModal;
