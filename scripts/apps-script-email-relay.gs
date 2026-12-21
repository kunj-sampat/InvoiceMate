// InvoiceMate - Free Gmail HTTPS Email Relay for Google Apps Script (script.google.com)
//
// Setup Instructions:
// 1. Go to https://script.google.com -> New project -> paste this file into Code.gs.
// 2. Replace CHANGE_ME_TO_A_STRONG_SECRET with a long random secret (and match it in Render env var MAIL_RELAY_SECRET).
// 3. Click Deploy -> New deployment -> Select type: Web app
//    - Execute as: Me (your Gmail account)
//    - Who has access: Anyone
// 4. Authorize Gmail permissions once, then copy the Web app URL (ends with /exec) into Render env var MAIL_RELAY_URL.

const RELAY_SECRET = 'CHANGE_ME_TO_A_STRONG_SECRET';

function doPost(e) {
  try {
    if (!e || !e.postData || !e.postData.contents) {
      return jsonResponse({ ok: false, error: 'Empty request body' });
    }

    var data = JSON.parse(e.postData.contents);

    if (RELAY_SECRET && RELAY_SECRET !== 'CHANGE_ME_TO_A_STRONG_SECRET') {
      if (!data.secret || data.secret !== RELAY_SECRET) {
        return jsonResponse({ ok: false, error: 'Unauthorized relay secret' });
      }
    }

    var recipient = String(data.to || '').trim();
    var subject = String(data.subject || 'InvoiceMate Notification').trim();
    var htmlBody = String(data.htmlBody || '');
    if (!recipient) {
      return jsonResponse({ ok: false, error: 'Recipient email (to) is required' });
    }

    var options = {
      htmlBody: htmlBody,
      name: data.fromName ? String(data.fromName) : 'InvoiceMate'
    };

    if (data.replyTo) {
      options.replyTo = String(data.replyTo).trim();
    }

    if (data.attachmentBase64 && data.attachmentName) {
      var bytes = Utilities.base64Decode(String(data.attachmentBase64));
      var mimeType = data.attachmentMimeType ? String(data.attachmentMimeType) : 'application/pdf';
      options.attachments = [Utilities.newBlob(bytes, mimeType, String(data.attachmentName))];
    }

    var plainBody = data.textBody
      ? String(data.textBody)
      : 'This notification was sent from InvoiceMate. View in an HTML-capable email viewer.';

    GmailApp.sendEmail(
      recipient,
      subject,
      plainBody,
      options
    );

    return jsonResponse({ ok: true });
  } catch (err) {
    return jsonResponse({ ok: false, error: err && err.message ? err.message : String(err) });
  }
}

function jsonResponse(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
