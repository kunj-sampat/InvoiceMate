// js/pay.js - Public Client Invoice & Settlement Logic

let currentInvoice = null;
let currentToken = null;

document.addEventListener('DOMContentLoaded', () => {
  const params = new URLSearchParams(window.location.search);
  currentToken = params.get('token') || params.get('id');

  if (!currentToken) {
    showError();
    return;
  }

  loadPublicInvoice(currentToken);
});

async function loadPublicInvoice(token) {
  const loader = document.getElementById('portal-loader');
  const content = document.getElementById('portal-content');
  const errorEl = document.getElementById('portal-error');

  try {
    const res = await fetch(`/api/public/invoices/${encodeURIComponent(token)}`);
    if (!res.ok) {
      throw new Error(`Failed to load invoice: ${res.status}`);
    }

    const data = await res.json();
    currentInvoice = data;

    // Set page title
    const docWord = data.estimate ? 'Estimate' : 'Invoice';
    document.title = `${docWord} #${data.invoiceNumber} - ${data.businessName || 'InvoiceMate'}`;

    // Update Header Brand
    const bizNameEl = document.getElementById('portal-biz-name');
    if (bizNameEl && data.businessName) {
      bizNameEl.textContent = data.businessName;
    }
    const logoEl = document.getElementById('portal-logo');
    const safeLogo = typeof window.sanitizeLogoUrl === 'function' ? window.sanitizeLogoUrl(data.logoUrl) : '';
    if (logoEl && safeLogo) {
      logoEl.src = safeLogo;
    }

    // Set PDF download URL
    const pdfBtn = document.getElementById('btn-download-pdf');
    if (pdfBtn) {
      pdfBtn.href = `/api/public/invoices/${encodeURIComponent(token)}/pdf`;
      pdfBtn.setAttribute('download', `${docWord}_${data.invoiceNumber || 'document'}.pdf`);
    }

    // Render Paper Invoice Template
    renderInvoicePaper(data);

    // Setup Settlement Sidebar & UPI
    renderSettlementSidebar(data);

    // Show Content
    if (loader) loader.style.display = 'none';
    if (content) content.style.display = 'grid';

  } catch (err) {
    console.error('Error fetching public invoice:', err);
    if (loader) loader.style.display = 'none';
    if (errorEl) errorEl.style.display = 'block';
  }
}

function renderInvoicePaper(data) {
  const preview = document.getElementById('invoice-preview');
  if (!preview) return;

  const subtotal = data.subtotal || 0;
  const discountAmount = data.discountAmount || 0;
  const gstAmount = data.gstAmount || 0;
  const grandTotal = data.grandTotal || 0;
  const amountPaid = data.amountPaid || 0;

  renderInvoiceTemplate(preview, data.template || 'modern', {
    isEstimate: Boolean(data.estimate),
    docTitle: data.estimate ? 'ESTIMATE' : 'INVOICE',
    docNumber: data.invoiceNumber || 'INV-0001',
    docDate: formatDate(data.invoiceDate),
    dueDate: formatDate(data.dueDate),
    dueLabel: data.estimate ? 'Valid Until' : 'Due Date',
    businessName: data.businessName || 'Merchant',
    bizName: data.businessName || 'Merchant',
    businessAddress: data.businessAddress || '',
    businessPhone: data.businessPhone || '',
    businessEmail: data.businessEmail || '',
    logoUrl: data.logoUrl || '',
    signatureUrl: data.signatureUrl || '',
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
    amountPaid: amountPaid,
    advancePaid: amountPaid
  });
}

function renderSettlementSidebar(data) {
  const grandTotal = data.grandTotal || 0;
  const amountPaid = data.amountPaid || 0;
  const creditedAmount = data.creditedAmount || 0;
  const balanceDue = Math.max(0, grandTotal - amountPaid - creditedAmount);
  const status = (data.status || 'PENDING').toUpperCase();
  const invCurrency = typeof normalizeCurrencyCode === 'function' ? normalizeCurrencyCode(data.currency || 'INR') : (data.currency || 'INR');
  const fxRate = (Number(data.exchangeRate) > 0 && invCurrency !== 'INR') ? Number(data.exchangeRate) : 1.0;
  const isForeign = invCurrency !== 'INR';
  const payableInr = isForeign ? Math.round(balanceDue * fxRate * 100) / 100 : balanceDue;

  // Status Badge
  const badge = document.getElementById('settlement-badge');
  if (badge) {
    badge.textContent = status;
    badge.className = status === 'PAID' ? 'badge-paid' : (status === 'OVERDUE' ? 'badge-overdue' : 'badge-pending');
  }

  // Amount Payable Display
  const amountEl = document.getElementById('settlement-amount');
  const amountLabel = document.getElementById('settlement-amount-label');
  const dueDateEl = document.getElementById('settlement-due-date');
  const fxNoteEl = document.getElementById('settlement-fx-note');

  if (fxNoteEl) {
    if (isForeign) {
      const refVal = (status === 'PAID' || data.estimate) ? grandTotal : balanceDue;
      const refInr = Math.round(refVal * fxRate * 100) / 100;
      fxNoteEl.style.display = 'block';
      fxNoteEl.textContent = `1 ${invCurrency} = ₹${typeof formatFxRate === 'function' ? formatFxRate(fxRate) : fxRate} • ${data.estimate ? 'INR Equiv' : 'UPI Pay'}: ${formatCurrency(refInr, 'INR')}`;
    } else {
      fxNoteEl.style.display = 'none';
    }
  }

  const upiBlock = document.getElementById('settlement-upi-block');
  const paidBlock = document.getElementById('settlement-paid-block');
  const notifyBtn = document.getElementById('btn-paid-confirm');

  if (data.estimate) {
    if (amountLabel) amountLabel.textContent = 'Estimated Total';
    if (amountEl) amountEl.textContent = formatCurrency(grandTotal, invCurrency);
    if (dueDateEl) dueDateEl.textContent = `Valid Until: ${formatDate(data.dueDate)}`;
    if (upiBlock) upiBlock.style.display = 'none';
    if (paidBlock) paidBlock.style.display = 'none';
    if (notifyBtn) notifyBtn.style.display = 'none';
    return;
  }

  if (status === 'PAID') {
    if (amountLabel) amountLabel.textContent = 'Total Settled';
    if (amountEl) {
      amountEl.textContent = formatCurrency(grandTotal, invCurrency);
      amountEl.style.color = '#10b981';
    }
    if (upiBlock) upiBlock.style.display = 'none';
    if (paidBlock) paidBlock.style.display = 'block';
    if (notifyBtn) notifyBtn.style.display = 'none';
  } else {
    if (amountLabel) amountLabel.textContent = amountPaid > 0 ? 'Remaining Balance' : 'Amount Payable';
    if (amountEl) amountEl.textContent = formatCurrency(balanceDue, invCurrency);
    if (dueDateEl) dueDateEl.textContent = `Due Date: ${formatDate(data.dueDate)}`;

    // Generate Dynamic Scan-to-Pay UPI QR Code (always INR-converted)
    setupUpiQr(data, payableInr);
  }
}

function setupUpiQr(data, payableAmount) {
  if (data && data.estimate) return;

  const rawUpiId = String(data.upiId || '').trim().replace(/[^a-zA-Z0-9._@-]/g, '');
  const hasValidUpi = Boolean(rawUpiId && rawUpiId.includes('@'));
  const upiPill = document.getElementById('upi-display-id');
  if (upiPill) {
    upiPill.textContent = hasValidUpi ? rawUpiId : 'Contact merchant for UPI';
  }

  const qrContainer = document.getElementById('upi-qr-box');
  if (!qrContainer) return;
  qrContainer.innerHTML = '';

  if (!hasValidUpi) {
    qrContainer.innerHTML = '<p style="color:#64748b;font-size:0.8rem;padding:20px;">UPI ID not set by merchant.</p>';
    return;
  }

  // Dynamic NPCI UPI QR Scheme (strictly sanitized — generated 100% locally offline)
  const upiUri = (typeof InvoiceMateUPI !== 'undefined')
    ? InvoiceMateUPI.buildUpiUri({
        upiId: rawUpiId,
        payeeName: data.businessName || 'InvoiceMate Merchant',
        amount: payableAmount,
        invoiceNumber: data.invoiceNumber
      })
    : `upi://pay?pa=${rawUpiId}&pn=${encodeURIComponent(data.businessName || 'InvoiceMate Merchant')}&cu=INR${Number(payableAmount) > 0 ? '&am=' + Number(payableAmount).toFixed(2) : ''}&tn=${encodeURIComponent('Invoice ' + (data.invoiceNumber || ''))}`;

  let renderedOffline = false;
  if (upiUri && typeof InvoiceMateUPI !== 'undefined') {
    const svgHtml = InvoiceMateUPI.generateQRCodeSVG(upiUri, 170);
    if (svgHtml && svgHtml.includes('<svg')) {
      qrContainer.innerHTML = svgHtml;
      renderedOffline = true;
    }
  }
  if (!renderedOffline && upiUri && typeof QRCode !== 'undefined') {
    try {
      new QRCode(qrContainer, {
        text: upiUri,
        width: 170,
        height: 170,
        colorDark: '#0f172a',
        colorLight: '#ffffff',
        correctLevel: QRCode.CorrectLevel ? QRCode.CorrectLevel.M : 0
      });
      renderedOffline = true;
    } catch (err) {
      console.warn('Offline QRCode canvas fallback failed:', err);
    }
  }
  if (!renderedOffline) {
    qrContainer.innerHTML = '<p style="color:#64748b;font-size:0.8rem;padding:20px;">QR preview unavailable. Copy the UPI ID below to pay.</p>';
  }

  // Set Mobile Intent Link only when strictly valid upi://pay URI
  const intentBtn = document.getElementById('btn-upi-intent');
  if (intentBtn && upiUri.startsWith('upi://pay?')) {
    intentBtn.href = upiUri;
  }
}

function copyUpiId() {
  if (!currentInvoice || !currentInvoice.upiId) {
    if (typeof showToast === 'function') showToast('No UPI ID configured', 'info');
    return;
  }
  navigator.clipboard.writeText(currentInvoice.upiId).then(() => {
    if (typeof showToast === 'function') {
      showToast('UPI ID copied to clipboard!', 'success');
    } else {
      alert('UPI ID copied: ' + currentInvoice.upiId);
    }
  }).catch(() => {
    alert('UPI ID: ' + currentInvoice.upiId);
  });
}

function confirmPaymentSent() {
  const btn = document.getElementById('btn-paid-confirm');
  if (btn) {
    btn.innerHTML = '<i class="fa-solid fa-check-double" style="color:#10b981;"></i> Payment notification recorded!';
    btn.style.borderColor = '#10b981';
    btn.style.color = '#10b981';
    btn.disabled = true;
  }
  if (typeof showToast === 'function') {
    showToast('Payment notice received! The merchant will verify and mark invoice as settled.', 'success');
  }
}

function showError() {
  const loader = document.getElementById('portal-loader');
  const errorEl = document.getElementById('portal-error');
  if (loader) loader.style.display = 'none';
  if (errorEl) errorEl.style.display = 'block';
}
