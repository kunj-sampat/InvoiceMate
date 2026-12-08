// js/invoice-detail.js

document.addEventListener('DOMContentLoaded', () => {
  const urlParams = new URLSearchParams(window.location.search);
  const id = urlParams.get('id');

  if (id) {
    loadInvoice(id);
    setupEventListeners(id);
  } else {
    if (typeof showToast === 'function') showToast('No invoice ID provided', 'error');
  }
});

let currentInvoice = null;
let activeReminderStage = 'REMINDER_UPCOMING';

async function loadInvoice(id) {
  try {
    const data = await apiRequest('GET', `/api/invoices/${id}`);
    if (!data) return;
    currentInvoice = data;

    document.title = `${data.estimate ? 'Estimate' : 'Invoice'} #${data.invoiceNumber} | InvoiceMate`;
    const pageTitleEl = document.getElementById('page-title');
    if (pageTitleEl) pageTitleEl.textContent = `${data.estimate ? 'Estimate' : 'Invoice'} #${data.invoiceNumber}`;
    renderInvoice(data);

    const invCurrency = normalizeCurrencyCode(data.currency || 'INR');
    const invSym = typeof getCurrencyMeta === 'function' ? getCurrencyMeta(invCurrency).symbol.trim() : '₹';
    const payAmtLbl = document.getElementById('payment-amount-label');
    if (payAmtLbl) payAmtLbl.textContent = `Amount Received (${invSym})`;
    const cnAmtLbl = document.getElementById('cn-amount-label');
    if (cnAmtLbl) cnAmtLbl.textContent = `Credit / Refund Amount (${invSym})`;
    const fxRate = (Number(data.exchangeRate) > 0 && invCurrency !== 'INR') ? Number(data.exchangeRate) : 1.0;

    const totalEl = document.getElementById('summary-total');
    if (totalEl) totalEl.textContent = formatCurrency(data.grandTotal, invCurrency);

    const paidAmount = data.amountPaid || 0;
    const paidEl = document.getElementById('summary-paid');
    if (paidEl) paidEl.textContent = formatCurrency(paidAmount, invCurrency);

    const creditedAmount = data.creditedAmount || 0;
    const creditedRow = document.getElementById('summary-credited-row');
    const creditedEl = document.getElementById('summary-credited');
    if (creditedRow && creditedEl) {
      if (creditedAmount > 0) {
        creditedRow.style.display = 'flex';
        creditedEl.textContent = '-' + formatCurrency(creditedAmount, invCurrency);
      } else {
        creditedRow.style.display = 'none';
      }
    }

    const remaining = Math.max(0, (data.grandTotal || 0) - paidAmount - creditedAmount);
    const remainingEl = document.getElementById('summary-remaining');
    if (remainingEl) remainingEl.textContent = formatCurrency(remaining, invCurrency);

    let fxMetaEl = document.getElementById('summary-fx-note');
    if (!fxMetaEl && remainingEl && remainingEl.parentElement) {
      fxMetaEl = document.createElement('div');
      fxMetaEl.id = 'summary-fx-note';
      fxMetaEl.style.cssText = 'font-size:12px;color:#0f766e;background:#f0fdfa;padding:6px 10px;border-radius:6px;margin-top:8px;font-weight:600;display:none;';
      remainingEl.parentElement.insertAdjacentElement('afterend', fxMetaEl);
    }
    if (fxMetaEl) {
      if (invCurrency !== 'INR') {
        const refVal = remaining > 0 ? remaining : (data.grandTotal || 0);
        const inrEquiv = Math.round(refVal * fxRate * 100) / 100;
        const dtPart = data.exchangeRateDate ? ` • ${formatDate(data.exchangeRateDate)}` : '';
        fxMetaEl.style.display = 'block';
        fxMetaEl.textContent = `1 ${invCurrency} = ₹${formatFxRate(fxRate)}${dtPart} • INR Equiv: ${formatCurrency(inrEquiv, 'INR')}`;
      } else {
        fxMetaEl.style.display = 'none';
      }
    }

    const statusBadge = document.getElementById('summary-status');
    if (statusBadge) {
      statusBadge.textContent = data.status;
      statusBadge.className = `badge ${getStatusBadgeClass(data.status)}`;
    }

    const convertBtn = document.getElementById('convert-estimate-btn');
    const viewConvertedBtn = document.getElementById('view-converted-invoice-btn');
    const issueCnBtn = document.getElementById('issue-credit-note-btn');
    const recordPayBtn = document.getElementById('record-payment-btn');

    if (data.estimate) {
      if (convertBtn) convertBtn.style.display = data.convertedInvoiceId ? 'none' : 'inline-flex';
      if (viewConvertedBtn) {
        if (data.convertedInvoiceId) {
          viewConvertedBtn.href = `invoice-detail.html?id=${data.convertedInvoiceId}`;
          viewConvertedBtn.style.display = 'inline-flex';
        } else {
          viewConvertedBtn.style.display = 'none';
        }
      }
      if (issueCnBtn) issueCnBtn.style.display = 'none';
      if (recordPayBtn) recordPayBtn.style.display = 'none';
    } else {
      if (convertBtn) convertBtn.style.display = 'none';
      if (viewConvertedBtn) viewConvertedBtn.style.display = 'none';
      if (issueCnBtn) issueCnBtn.style.display = data.draft ? 'none' : 'inline-flex';
      if (recordPayBtn) recordPayBtn.style.display = remaining > 0.01 && !data.draft ? 'block' : 'none';
    }

    const remindBtn = document.getElementById('whatsapp-remind-btn');
    if (remindBtn) {
      const s = (data.status || '').toUpperCase();
      if (!data.estimate && (s === 'PENDING' || s === 'OVERDUE' || s === 'PARTIALLY_PAID')) {
        remindBtn.style.display = 'inline-flex';
      } else {
        remindBtn.style.display = 'none';
      }
    }

    const editBtn = document.getElementById('edit-invoice-btn');
    if (editBtn) {
      editBtn.href = `create-invoice.html?id=${encodeURIComponent(id)}`;
    }
    const viewClientBtn = document.getElementById('btn-open-client-portal');
    if (viewClientBtn && data.shareToken) {
      viewClientBtn.href = `pay.html?token=${encodeURIComponent(data.shareToken)}`;
    }

    loadPayments(id);
    if (!data.estimate) loadCreditNotes(id);
    loadActivities(id);
    initReminderStageForInvoice(data);

  } catch (error) {
    if (typeof showToast === 'function') showToast('Failed to load invoice details', 'error');
  }
}

function renderInvoice(data) {
  const preview = document.getElementById('invoice-preview');
  if (!preview) return;

  let bizSettings = {};
  try {
    bizSettings = JSON.parse(localStorage.getItem('bizSettings') || '{}');
  } catch (e) { }

  const subtotal = data.subtotal || 0;
  const discountPercent = data.discountPercent || 0;
  const discountAmount = data.discountAmount || (subtotal * discountPercent / 100);
  const gstPercent = data.gstPercent || 0;
  const gstAmount = data.gstAmount || ((subtotal - discountAmount) * gstPercent / 100);
  const grandTotal = data.grandTotal || 0;

  renderInvoiceTemplate(preview, data.template || 'modern', {
    isEstimate: Boolean(data.estimate),
    docTitle: data.estimate ? 'ESTIMATE' : 'INVOICE',
    docNumber: data.invoiceNumber || 'INV-0001',
    docDate: formatDate(data.invoiceDate),
    dueDate: formatDate(data.dueDate),
    dueLabel: data.estimate ? 'Valid Until' : 'Due Date',
    businessName: data.businessName || bizSettings.businessName || localStorage.getItem('businessName') || localStorage.getItem('userName') || 'Your Business',
    bizName: data.businessName || bizSettings.businessName || localStorage.getItem('businessName') || localStorage.getItem('userName') || 'Your Business',
    businessAddress: data.businessAddress || bizSettings.businessAddress || '',
    businessPhone: data.businessPhone || bizSettings.businessPhone || '',
    businessEmail: data.businessEmail || bizSettings.businessEmail || localStorage.getItem('userEmail') || '',
    logoUrl: data.logoUrl !== undefined ? (data.logoUrl || '') : (bizSettings.logoPath || ''),
    signatureUrl: data.signatureUrl !== undefined ? (data.signatureUrl || '') : (bizSettings.signaturePath || ''),
    upiId: data.estimate ? '' : (data.upiId || ''),
    customerName: typeof getClientDisplayName === 'function' ? getClientDisplayName(data) : (data.customerName || 'Customer Deleted'),
    customerEmail: data.customerEmail || '',
    customerPhone: data.customerPhone || '',
    customerAddress: data.customerAddress || '',
    notes: data.notes || '',
    currency: data.currency || 'INR',
    exchangeRate: data.exchangeRate || 1.0,
    exchangeRateDate: data.exchangeRateDate || null,
    exchangeRateSource: data.exchangeRateSource || null,
    items: data.items || [],
    subtotal: subtotal,
    discountAmount: discountAmount,
    gstAmount: gstAmount,
    grandTotal: grandTotal,
    amountPaid: data.amountPaid || 0,
    advancePaid: data.amountPaid || 0
  });
}

async function loadPayments(invoiceId) {
  try {
    const data = await apiRequest('GET', `/api/payments?invoiceId=${invoiceId}`);
    const list = document.getElementById('payments-list');
    if (!list) return;

    list.innerHTML = '';
    if (!data || data.length === 0) {
      list.innerHTML = '<p>No payments recorded.</p>';
      return;
    }

    data.forEach(p => {
      const div = document.createElement('div');
      div.className = 'payment-item';
      div.innerHTML = `<strong>${formatCurrency(p.amount, p.currency || currentInvoice?.currency || 'INR')}</strong> on ${formatDate(p.paymentDate)} via ${(window.escapeHtml || ((s) => String(s ?? '')))(p.paymentMethod)}`;
      list.appendChild(div);
    });
  } catch (e) { }
}

async function loadCreditNotes(invoiceId) {
  const card = document.getElementById('credit-notes-card');
  const list = document.getElementById('credit-notes-list');
  if (!card || !list) return;
  try {
    const notes = await apiRequest('GET', `/api/credit-notes/invoice/${invoiceId}`);
    if (!notes || notes.length === 0) {
      card.style.display = 'none';
      return;
    }
    card.style.display = 'block';
    const esc = window.escapeHtml || ((s) => String(s ?? ''));
    list.innerHTML = notes.map(cn => `
      <div style="padding:10px 0;border-bottom:1px solid #f1f5f9;display:flex;justify-content:space-between;align-items:flex-start;gap:10px;">
        <div>
          <div style="font-weight:700;font-size:13px;color:#7c3aed;">${esc(cn.creditNoteNumber)} &bull; -${formatCurrency(cn.amount, cn.currency || currentInvoice?.currency || 'INR')}</div>
          <div style="font-size:12px;color:#64748b;margin-top:2px;">${esc(cn.reason)} (${esc(cn.refundMethod || 'Credit Balance')})</div>
          <div style="font-size:11px;color:#94a3b8;margin-top:2px;">${formatDate(cn.issueDate)}${cn.restockItems ? ' &bull; Items Restocked' : ''}</div>
        </div>
        <button type="button" onclick="voidDetailCreditNote(${Number(cn.id)}, ${Number(invoiceId)})" class="btn btn-sm btn-secondary" style="padding:3px 8px;font-size:11px;color:#dc2626;">Void</button>
      </div>
    `).join('');
  } catch (e) {
    card.style.display = 'none';
  }
}

async function voidDetailCreditNote(cnId, invoiceId) {
  const ok = await showConfirmDialog({
    title: 'Void Credit Note?',
    message: 'Are you sure you want to void this credit note? The credited amount will be added back to the invoice balance.',
    confirmText: 'Void Credit Note',
    isDanger: true
  });
  if (!ok) return;
  try {
    await apiRequest('DELETE', `/api/credit-notes/${cnId}`);
    if (typeof showToast === 'function') showToast('Credit note voided', 'success');
    await loadInvoice(invoiceId);
  } catch (e) {
    if (typeof showToast === 'function') showToast(e.message || 'Failed to void credit note', 'error');
  }
}
window.voidDetailCreditNote = voidDetailCreditNote;

async function loadActivities(invoiceId) {
  try {
    const data = await apiRequest('GET', `/api/invoices/${invoiceId}/activities`);
    const list = document.getElementById('activity-list');
    if (!list) return;

    list.innerHTML = '';
    if (!data || data.length === 0) {
      list.innerHTML = '<p>No activity recorded.</p>';
      return;
    }

    data.forEach(a => {
      const div = document.createElement('div');
      div.className = 'activity-item';
      div.innerHTML = `<em>${formatDate(a.createdAt)}</em> - ${(window.escapeHtml || ((s) => String(s ?? '')))(a.description)}`;
      list.appendChild(div);
    });
  } catch (e) { }
}

function setupEventListeners(id) {
  const recordBtn = document.getElementById('record-payment-btn');
  const paymentModal = document.getElementById('payment-modal');
  const closePaymentModalBtn = document.getElementById('close-payment-modal');
  const cancelPaymentBtn = document.getElementById('cancel-payment-btn');

  function openPaymentModal() {
    if (!paymentModal) return;
    paymentModal.style.display = 'flex';
    paymentModal.classList.add('active');

    // Pre-fill remaining amount and today's date
    if (currentInvoice) {
      const remaining = Math.max(0, (currentInvoice.grandTotal || 0) - (currentInvoice.amountPaid || 0) - (currentInvoice.creditedAmount || 0));
      const amtInput = document.getElementById('payment-amount');
      if (amtInput) amtInput.value = remaining > 0 ? remaining : (currentInvoice.grandTotal || 0);

      const dateInput = document.getElementById('payment-date');
      if (dateInput) dateInput.value = new Date().toISOString().split('T')[0];
    }
  }

  function closePaymentModal() {
    if (!paymentModal) return;
    paymentModal.style.display = 'none';
    paymentModal.classList.remove('active');
  }

  if (recordBtn) recordBtn.addEventListener('click', openPaymentModal);
  if (closePaymentModalBtn) closePaymentModalBtn.addEventListener('click', closePaymentModal);
  if (cancelPaymentBtn) cancelPaymentBtn.addEventListener('click', closePaymentModal);
  if (paymentModal) {
    paymentModal.addEventListener('click', (e) => {
      if (e.target === paymentModal) closePaymentModal();
    });
  }

  // Convert Estimate to Invoice button
  const convertBtn = document.getElementById('convert-estimate-btn');
  if (convertBtn) {
    convertBtn.addEventListener('click', async () => {
      const ok = await showConfirmDialog({
        title: 'Convert Estimate to Invoice?',
        message: 'This will create a numbered tax invoice and deduct tracked inventory stock.',
        confirmText: 'Convert Now',
        isDanger: false
      });
      if (!ok) return;
      try {
        convertBtn.disabled = true;
        convertBtn.textContent = 'Converting...';
        const res = await apiRequest('POST', `/api/invoices/${id}/convert`);
        if (res && res.id) {
          if (typeof showToast === 'function') showToast(`Converted to ${res.invoiceNumber}!`, 'success');
          setTimeout(() => { window.location.href = `invoice-detail.html?id=${res.id}`; }, 800);
        }
      } catch (e) {
        if (typeof showToast === 'function') showToast(e.message || 'Conversion failed', 'error');
        convertBtn.disabled = false;
        convertBtn.textContent = 'Convert to Invoice';
      }
    });
  }

  // Credit Note Modal handlers
  const cnModal = document.getElementById('credit-note-modal');
  const issueCnBtn = document.getElementById('issue-credit-note-btn');
  const closeCnBtn = document.getElementById('close-cn-modal');
  const cancelCnBtn = document.getElementById('cancel-cn-btn');
  const saveCnBtn = document.getElementById('save-cn-btn');

  function openCnModal() {
    if (!cnModal || !currentInvoice) return;
    const maxCredit = Math.max(0, (currentInvoice.grandTotal || 0) - (currentInvoice.creditedAmount || 0));
    const amtInput = document.getElementById('cn-amount');
    const hint = document.getElementById('cn-max-hint');
    const dateInput = document.getElementById('cn-date');
    if (amtInput) {
      amtInput.max = maxCredit.toFixed(2);
      amtInput.value = maxCredit > 0 ? maxCredit.toFixed(2) : '';
    }
    if (hint) hint.textContent = `Maximum creditable amount: ${formatCurrency(maxCredit, currentInvoice?.currency || 'INR')}`;
    if (dateInput) dateInput.value = new Date().toISOString().split('T')[0];
    cnModal.style.display = 'flex';
    cnModal.classList.add('active');
  }

  function closeCnModal() {
    if (!cnModal) return;
    cnModal.style.display = 'none';
    cnModal.classList.remove('active');
  }

  if (issueCnBtn) issueCnBtn.addEventListener('click', openCnModal);
  if (closeCnBtn) closeCnBtn.addEventListener('click', closeCnModal);
  if (cancelCnBtn) cancelCnBtn.addEventListener('click', closeCnModal);
  if (cnModal) {
    cnModal.addEventListener('click', (e) => {
      if (e.target === cnModal) closeCnModal();
    });
  }

  if (saveCnBtn) {
    saveCnBtn.addEventListener('click', async () => {
      const amount = Number(document.getElementById('cn-amount')?.value);
      const issueDate = document.getElementById('cn-date')?.value || new Date().toISOString().split('T')[0];
      const reason = document.getElementById('cn-reason')?.value || 'Goods Returned';
      const refundMethod = document.getElementById('cn-method')?.value || 'Credit Balance';
      const restockItems = Boolean(document.getElementById('cn-restock')?.checked);
      const notes = document.getElementById('cn-notes')?.value || '';

      if (isNaN(amount) || amount <= 0) {
        if (typeof showToast === 'function') showToast('Please enter a valid credit amount', 'error');
        return;
      }

      try {
        saveCnBtn.disabled = true;
        saveCnBtn.textContent = 'Issuing...';
        await apiRequest('POST', '/api/credit-notes', {
          invoiceId: Number(id),
          amount,
          issueDate,
          reason,
          refundMethod,
          restockItems,
          notes
        });
        closeCnModal();
        if (typeof showToast === 'function') showToast('Credit note issued successfully!', 'success');
        await loadInvoice(id);
      } catch (e) {
        if (typeof showToast === 'function') showToast(e.message || 'Failed to issue credit note', 'error');
      } finally {
        saveCnBtn.disabled = false;
        saveCnBtn.textContent = 'Issue Credit Note';
      }
    });
  }

  const savePaymentBtn = document.getElementById('save-payment-btn');
  if (savePaymentBtn) {
    savePaymentBtn.addEventListener('click', async () => {
      const amountInput = document.getElementById('payment-amount') || document.getElementById('pay-amount');
      const dateInput = document.getElementById('payment-date') || document.getElementById('pay-date');
      const methodInput = document.getElementById('payment-method') || document.getElementById('pay-method');
      const notesInput = document.getElementById('payment-notes') || document.getElementById('pay-notes');

      const amount = Number(amountInput?.value);
      const date = dateInput?.value || new Date().toISOString().split('T')[0];
      const method = methodInput?.value || 'Bank Transfer';
      const notes = notesInput?.value || '';

      if (isNaN(amount) || amount <= 0) {
        if (typeof showToast === 'function') showToast('Please enter a valid payment amount', 'error');
        return;
      }

      try {
        savePaymentBtn.disabled = true;
        savePaymentBtn.textContent = 'Saving...';
        await apiRequest('POST', '/api/payments', { invoiceId: id, amount, paymentDate: date, paymentMethod: method, notes });
        closePaymentModal();
        if (typeof showToast === 'function') showToast('Payment recorded successfully', 'success');
        await loadInvoice(id);
      } catch (error) {
        if (typeof showToast === 'function') showToast(error.message || 'Failed to record payment', 'error');
      } finally {
        savePaymentBtn.disabled = false;
        savePaymentBtn.textContent = 'Save Payment';
      }
    });
  }

  const waShareBtn = document.getElementById('whatsapp-share-btn');
  if (waShareBtn) {
    waShareBtn.addEventListener('click', () => {
      if (currentInvoice && typeof shareOnWhatsApp === 'function') {
        shareOnWhatsApp(currentInvoice, currentInvoice.estimate ? 'estimate' : 'invoice');
      }
    });
  }

  // 1. Share Client Link (Copy public URL)
  const copyClientLinkBtn = document.getElementById('btn-copy-client-link');
  if (copyClientLinkBtn) {
    copyClientLinkBtn.addEventListener('click', () => {
      const token = currentInvoice?.shareToken || '';
      if (!token) {
        if (typeof showToast === 'function') showToast('Share link unavailable until invoice is saved', 'warning');
        return;
      }
      const url = `${window.location.origin}/pay.html?token=${encodeURIComponent(token)}`;
      navigator.clipboard.writeText(url).then(() => {
        if (typeof showToast === 'function') {
          showToast('Public client link copied to clipboard!', 'success');
        } else {
          alert('Client link: ' + url);
        }
      }).catch(() => {
        prompt('Copy client link:', url);
      });
    });
  }

  // Set View as Client link href
  const viewClientBtn = document.getElementById('btn-open-client-portal');
  if (viewClientBtn) {
    const token = currentInvoice?.shareToken || '';
    if (token) {
      viewClientBtn.href = `pay.html?token=${encodeURIComponent(token)}`;
    }
  }

  const waRemindBtn = document.getElementById('whatsapp-remind-btn');
  if (waRemindBtn) {
    waRemindBtn.addEventListener('click', () => {
      if (currentInvoice && typeof shareOnWhatsApp === 'function') {
        shareOnWhatsApp(currentInvoice, 'reminder');
      }
    });
  }

  const printBtn = document.getElementById('print-btn') || document.getElementById('print-invoice-btn');
  if (printBtn) printBtn.addEventListener('click', () => window.print());

  // Styled vector PDF download: uses server PdfService (identical to Email, Client Portal & Bulk ZIP)
  const downloadBtn = document.getElementById('download-pdf-btn');
  if (downloadBtn) {
    downloadBtn.addEventListener('click', async () => {
      const isEst = Boolean(currentInvoice?.estimate);
      const invNum = String(currentInvoice?.invoiceNumber || id).replace(/[^a-zA-Z0-9._-]/g, '_');
      const pdfFilename = `${isEst ? 'Estimate' : 'Invoice'}_${invNum}.pdf`;
      const origHtml = downloadBtn.innerHTML;
      downloadBtn.disabled = true;
      downloadBtn.innerHTML = `
        <div class="invoza-bar-loader" style="height:14px; margin-right:4px;">
          <span style="height:14px; width:3px;"></span>
          <span style="height:11px; width:3px;"></span>
          <span style="height:8px; width:3px;"></span>
          <span style="height:5px; width:3px;"></span>
        </div>
        <span>Generating PDF...</span>
      `;

      try {
        const token = localStorage.getItem('token');
        const base = typeof API_BASE_URL !== 'undefined' ? API_BASE_URL : '';
        const resp = await fetch(`${base}/api/invoices/${encodeURIComponent(id)}/pdf`, {
          headers: token ? { 'Authorization': `Bearer ${token}` } : {}
        });
        if (resp.status === 401 || resp.status === 403) {
          window.location.href = 'login.html';
          return;
        }
        if (!resp.ok) throw new Error('Download failed');
        const blob = await resp.blob();
        const url = window.URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = pdfFilename;
        document.body.appendChild(a);
        a.click();
        a.remove();
        window.URL.revokeObjectURL(url);
        if (typeof showToast === 'function') showToast('PDF downloaded successfully!', 'success');
      } catch (error) {
        console.error('PDF error:', error);
        if (typeof showToast === 'function') showToast('PDF download failed — opening print view', 'warning');
        window.print();
      } finally {
        downloadBtn.disabled = false;
        downloadBtn.innerHTML = origHtml;
      }
    });
  }

  const dupBtn = document.getElementById('duplicate-btn') || document.getElementById('duplicate-invoice-btn');
  if (dupBtn) {
    dupBtn.addEventListener('click', async () => {
      try {
        const resp = await apiRequest('POST', `/api/invoices/${id}/duplicate`);
        if (resp && resp.id) {
          window.location.href = `invoice-detail.html?id=${resp.id}`;
        }
      } catch (error) {
        if (typeof showToast === 'function') showToast(error.message, 'error');
      }
    });
  }

  const delBtn = document.getElementById('delete-btn') || document.getElementById('delete-invoice-btn');
  if (delBtn) {
    delBtn.addEventListener('click', async () => {
      const ok = await showConfirmDialog({
        title: 'Delete Invoice?',
        message: 'Are you sure you want to permanently delete this invoice? This action cannot be undone.',
        confirmText: 'Delete Invoice',
        isDanger: true
      });
      if (!ok) return;
      try {
        await apiRequest('DELETE', `/api/invoices/${id}`);
        window.location.href = 'invoices.html';
      } catch (error) {
        if (typeof showToast === 'function') showToast(error.message, 'error');
      }
    });
  }

  // 3-Stage Escalation Reminders + Email Dispatch
  const stagePills = document.querySelectorAll('#reminder-stage-pills .reminder-stage-pill');
  stagePills.forEach(pill => {
    pill.addEventListener('click', () => {
      activeReminderStage = pill.dataset.stage || 'REMINDER_UPCOMING';
      stagePills.forEach(p => p.classList.toggle('active', p === pill));
      generateReminderText(activeReminderStage);
    });
  });

  const genReminderBtn = document.getElementById('reminder-btn') || document.getElementById('generate-reminder-btn');
  if (genReminderBtn) {
    genReminderBtn.addEventListener('click', () => {
      generateReminderText(activeReminderStage);
      if (typeof showToast === 'function') showToast('Reminder draft updated', 'info');
    });
  }

  const copyBtn = document.getElementById('copy-reminder-btn');
  if (copyBtn) {
    copyBtn.addEventListener('click', () => {
      const ta = document.getElementById('reminder-text');
      const text = (ta && ta.value) ? ta.value : generateReminderText(activeReminderStage);
      navigator.clipboard.writeText(text || '');
      if (typeof showToast === 'function') showToast('Reminder copied to clipboard', 'success');
    });
  }

  const copyWaBtn = document.getElementById('copy-whatsapp-btn');
  if (copyWaBtn) {
    copyWaBtn.addEventListener('click', () => {
      const ta = document.getElementById('reminder-text');
      const text = (ta && ta.value) ? ta.value : generateReminderText(activeReminderStage);
      if (!text) return;

      const rawPhone = currentInvoice?.customerPhone || '';
      let cleanPhone = rawPhone.replace(/\D/g, '');
      if (cleanPhone.length === 10) cleanPhone = '91' + cleanPhone;

      if (cleanPhone) {
        window.open(`https://wa.me/${cleanPhone}?text=${encodeURIComponent(text)}`, '_blank');
      } else if (typeof promptWhatsAppPhone === 'function') {
        promptWhatsAppPhone(text);
      } else {
        window.open(`https://wa.me/?text=${encodeURIComponent(text)}`, '_blank');
      }
    });
  }

  // Email Dispatch Modal wiring
  const emailModal = document.getElementById('email-dispatch-modal');
  const emailModeSelect = document.getElementById('email-mode');
  const emailToInput = document.getElementById('email-to');
  const emailSubjectInput = document.getElementById('email-subject');
  const emailMessageInput = document.getElementById('email-message');
  const emailAttachCb = document.getElementById('email-attach-pdf');
  const emailAttachLabel = document.getElementById('email-attach-label');
  const emailModalTitle = document.getElementById('email-modal-title');
  const sendEmailSubmitBtn = document.getElementById('send-email-submit-btn');

  function populateEmailFormForMode(mode) {
    if (!currentInvoice) return;
    const docNum = currentInvoice.invoiceNumber || `INV-${id}`;
    const bizName = currentInvoice.businessName || localStorage.getItem('businessName') || 'Our Business';
    const isEst = Boolean(currentInvoice.estimate);
    const effectiveMode = mode || (isEst ? 'ESTIMATE' : 'INVOICE');

    if (emailModeSelect) emailModeSelect.value = effectiveMode;
    if (emailSubjectInput) {
      if (effectiveMode === 'REMINDER_UPCOMING') {
        emailSubjectInput.value = `Friendly Reminder: Invoice #${docNum} from ${bizName}`;
      } else if (effectiveMode === 'REMINDER_DUE_TODAY') {
        emailSubjectInput.value = `Payment Due Today: Invoice #${docNum} from ${bizName}`;
      } else if (effectiveMode === 'REMINDER_OVERDUE') {
        emailSubjectInput.value = `Overdue Notice: Immediate Attention for Invoice #${docNum} (${bizName})`;
      } else if (isEst || effectiveMode === 'ESTIMATE') {
        emailSubjectInput.value = `Quotation / Estimate #${docNum} from ${bizName}`;
      } else {
        emailSubjectInput.value = `Tax Invoice #${docNum} from ${bizName}`;
      }
    }

    if (emailMessageInput) {
      emailMessageInput.value = buildEmailPlainBody(currentInvoice, effectiveMode);
    }

    if (emailAttachLabel) {
      emailAttachLabel.textContent = `Attach PDF (${isEst ? 'Estimate' : 'Invoice'}_${docNum}.pdf)`;
    }
    if (emailModalTitle) {
      emailModalTitle.textContent = effectiveMode.startsWith('REMINDER_')
        ? 'Send Payment Reminder by Email'
        : `Send ${isEst ? 'Estimate' : 'Invoice'} by Email`;
    }
  }

  function openEmailModal(preferredMode = null) {
    if (!emailModal || !currentInvoice) return;
    const defaultMode = preferredMode || (currentInvoice.estimate ? 'ESTIMATE' : 'INVOICE');
    if (emailToInput && !emailToInput.value) {
      emailToInput.value = currentInvoice.customerEmail || '';
    } else if (emailToInput && currentInvoice.customerEmail) {
      emailToInput.value = currentInvoice.customerEmail;
    }
    if (emailAttachCb) emailAttachCb.checked = true;
    populateEmailFormForMode(defaultMode);
    emailModal.style.display = 'flex';
    emailModal.classList.add('active');
    setTimeout(() => emailToInput?.focus(), 20);
  }

  function closeEmailModal() {
    if (!emailModal) return;
    emailModal.style.display = 'none';
    emailModal.classList.remove('active');
  }

  document.getElementById('email-invoice-btn')?.addEventListener('click', () => {
    openEmailModal(currentInvoice?.estimate ? 'ESTIMATE' : 'INVOICE');
  });

  document.getElementById('email-reminder-btn')?.addEventListener('click', () => {
    openEmailModal(activeReminderStage || 'REMINDER_UPCOMING');
  });

  document.getElementById('close-email-modal')?.addEventListener('click', closeEmailModal);
  document.getElementById('cancel-email-btn')?.addEventListener('click', closeEmailModal);
  if (emailModal) {
    emailModal.addEventListener('click', (e) => {
      if (e.target === emailModal) closeEmailModal();
    });
  }

  if (emailModeSelect) {
    emailModeSelect.addEventListener('change', () => {
      populateEmailFormForMode(emailModeSelect.value);
    });
  }

  if (sendEmailSubmitBtn) {
    sendEmailSubmitBtn.addEventListener('click', async () => {
      const toEmail = (emailToInput?.value || '').trim();
      if (!toEmail || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(toEmail)) {
        if (typeof showToast === 'function') showToast('Please enter a valid recipient email address', 'error');
        emailToInput?.focus();
        return;
      }

      const mode = emailModeSelect?.value || 'INVOICE';
      const subject = (emailSubjectInput?.value || '').trim();
      const message = (emailMessageInput?.value || '').trim();
      const attachPdf = Boolean(emailAttachCb?.checked);

      const origText = sendEmailSubmitBtn.textContent;
      try {
        sendEmailSubmitBtn.disabled = true;
        sendEmailSubmitBtn.textContent = 'Sending...';
        await apiRequest('POST', `/api/invoices/${id}/email`, {
          toEmail,
          subject,
          message,
          mode,
          attachPdf,
          publicBaseUrl: window.location.origin
        });
        closeEmailModal();
        if (typeof showToast === 'function') {
          showToast(`Email sent to ${toEmail}${attachPdf ? ' with PDF attached!' : '!'}`, 'success');
        }
        await loadActivities(id);
      } catch (err) {
        if (typeof showToast === 'function') showToast(err.message || 'Failed to send email', 'error');
      } finally {
        sendEmailSubmitBtn.disabled = false;
        sendEmailSubmitBtn.textContent = origText;
      }
    });
  }
}

function initReminderStageForInvoice(inv) {
  if (!inv) return;
  const status = (inv.status || '').toUpperCase();
  const todayStr = new Date().toISOString().split('T')[0];
  const dueStr = inv.dueDate ? String(inv.dueDate).slice(0, 10) : '';

  if (status === 'OVERDUE' || (dueStr && dueStr < todayStr && status !== 'PAID' && status !== 'CREDITED')) {
    activeReminderStage = 'REMINDER_OVERDUE';
  } else if (dueStr && dueStr === todayStr && status !== 'PAID' && status !== 'CREDITED') {
    activeReminderStage = 'REMINDER_DUE_TODAY';
  } else {
    activeReminderStage = 'REMINDER_UPCOMING';
  }

  document.querySelectorAll('#reminder-stage-pills .reminder-stage-pill').forEach(p => {
    p.classList.toggle('active', p.dataset.stage === activeReminderStage);
  });
  generateReminderText(activeReminderStage);
}

function buildEmailPlainBody(inv, mode) {
  const num = inv.invoiceNumber || 'INV';
  const bizName = inv.businessName || localStorage.getItem('businessName') || 'My Business';
  const dueDate = formatDate(inv.dueDate) || 'Due Date';
  const remaining = Math.max(0, (inv.grandTotal || 0) - (inv.amountPaid || 0) - (inv.creditedAmount || 0));
  const invCurr = normalizeCurrencyCode(inv.currency || 'INR');
  const fxRate = Number(inv.exchangeRate) > 0 ? Number(inv.exchangeRate) : 1.0;
  const nativeAmt = remaining > 0 ? remaining : (inv.grandTotal || 0);
  const amountText = formatCurrency(nativeAmt, invCurr)
    + (invCurr !== 'INR' ? ` (INR Equiv: ${formatCurrency(nativeAmt * fxRate, 'INR')})` : '');

  if (mode === 'REMINDER_UPCOMING') {
    return `This is a friendly reminder that Invoice #${num} for ${amountText} is coming due on ${dueDate}.\n\nPlease find the invoice PDF attached and use the button below to view or pay online at your convenience.`;
  }
  if (mode === 'REMINDER_DUE_TODAY') {
    return `This is a courteous notice that Invoice #${num} for ${amountText} is due today (${dueDate}).\n\nKindly arrange settlement using the online payment button below or bank details on the attached PDF. Please disregard if already paid.`;
  }
  if (mode === 'REMINDER_OVERDUE') {
    return `Our records indicate that Invoice #${num} (due ${dueDate}) remains unpaid with an outstanding balance of ${amountText}.\n\nKindly prioritize clearing this overdue invoice using the payment link below, or reply to this email with your payment reference.`;
  }
  if (inv.estimate || mode === 'ESTIMATE') {
    return `Please find attached Quotation / Estimate #${num} from ${bizName}.\n\nYou can review the complete proposal online using the button below and let us know if you would like to proceed.`;
  }
  return `Thank you for your business! Please find attached Tax Invoice #${num} from ${bizName}.\n\nYou can view the invoice details or pay instantly via UPI using the button below.`;
}

function generateReminderText(stage = activeReminderStage) {
  if (!currentInvoice) return '';
  const remaining = Math.max(0, (currentInvoice.grandTotal || 0) - (currentInvoice.amountPaid || 0) - (currentInvoice.creditedAmount || 0));
  const bizName = currentInvoice.businessName || localStorage.getItem('businessName') || 'InvoiceMate';
  const custName = currentInvoice.customerName || 'Valued Client';
  const num = currentInvoice.invoiceNumber || 'INV';
  const dueDate = formatDate(currentInvoice.dueDate) || 'Due Date';
  const invCurr = normalizeCurrencyCode(currentInvoice.currency || 'INR');
  const fxRate = Number(currentInvoice.exchangeRate) > 0 ? Number(currentInvoice.exchangeRate) : 1.0;
  const nativeAmt = remaining > 0 ? remaining : (currentInvoice.grandTotal || 0);
  const amount = formatCurrency(nativeAmt, invCurr)
    + (invCurr !== 'INR' ? ` (INR Equiv: ${formatCurrency(nativeAmt * fxRate, 'INR')})` : '');
  const token = currentInvoice.shareToken || '';
  const link = token ? `${window.location.origin}/pay.html?token=${encodeURIComponent(token)}` : '';

  let header = '*PAYMENT REMINDER*';
  let intro = `This is a courteous reminder that Invoice *#${num}* from *${bizName}* is coming due on *${dueDate}*.`;
  let closing = 'Kindly arrange payment at your earliest convenience. Thank you for your prompt attention.';

  if (stage === 'REMINDER_DUE_TODAY') {
    header = '*PAYMENT DUE TODAY*';
    intro = `Just a quick reminder that Invoice *#${num}* from *${bizName}* for *${amount}* is due *today (${dueDate})*.`;
    closing = 'Please share confirmation once paid so we can update your ledger immediately.';
  } else if (stage === 'REMINDER_OVERDUE') {
    header = '*OVERDUE PAYMENT NOTICE*';
    intro = `Our records indicate that Invoice *#${num}* from *${bizName}* (due *${dueDate}*) is now *overdue* with an unpaid balance of *${amount}*.`;
    closing = 'Please prioritize settlement today or reply with your expected payment date to avoid service disruption.';
  }

  const text = `${header}\n\n` +
    `Dear *${custName}*,\n\n` +
    `${intro}\n\n` +
    `- *Invoice Number:* #${num}\n` +
    `- *Due Date:* ${dueDate}\n` +
    `- *Outstanding Balance:* ${amount}\n\n` +
    (link ? `View or Pay Online:\n${link}\n\n` : '') +
    `${closing}\n\n` +
    `Sincerely,\n*${bizName}*`;

  const ta = document.getElementById('reminder-text');
  if (ta) ta.value = text;
  return text;
}
