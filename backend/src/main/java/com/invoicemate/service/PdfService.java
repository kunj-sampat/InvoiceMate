package com.invoicemate.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.invoicemate.config.CurrencyUtil;
import com.invoicemate.dto.InvoiceResponse;
import com.invoicemate.model.Expense;
import com.invoicemate.model.InvoiceItem;
import com.invoicemate.model.User;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfTemplate;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Generates template-faithful A4 PDF documents matching InvoiceMate's 4 HTML templates
 * ('business', 'modern', 'minimal', 'classic'), complete with multi-currency symbols,
 * locked ECB FX conversion summaries, embedded company logo, authorized signature box,
 * and offline NPCI UPI QR code on invoices (auto-converted to INR when billed abroad).
 */
@Service
public class PdfService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("dd MMM");

    @Value("${app.upload-dir:uploads}")
    private String uploadDir = "uploads";

    private enum TemplateKind {
        BUSINESS, MODERN, MINIMAL, CLASSIC;

        static TemplateKind from(String raw) {
            if (raw == null) return MODERN;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "business" -> BUSINESS;
                case "minimal" -> MINIMAL;
                case "classic" -> CLASSIC;
                default -> MODERN;
            };
        }
    }

    private record ThemePalette(
            TemplateKind kind,
            Color pageBg,
            Color accent,
            Color accentDark,
            Color softBg,
            Color tableHeaderBg,
            Color tableHeaderText,
            Color tableAltBg,
            Color totalBarBg,
            Color totalBarText,
            Color borderColor,
            Color mutedText,
            Color bodyText
    ) {
        static ThemePalette of(TemplateKind kind) {
            return switch (kind) {
                case BUSINESS -> new ThemePalette(
                        kind,
                        Color.WHITE,
                        new Color(132, 204, 22),   // Lime #84cc16
                        new Color(101, 163, 13),   // Lime dark #65a30d
                        new Color(248, 250, 252),  // Slate 50 #f8fafc
                        new Color(30, 41, 59),     // Navy #1e293b
                        Color.WHITE,
                        new Color(248, 250, 252),
                        new Color(132, 204, 22),   // Lime grand bar
                        new Color(30, 41, 59),
                        new Color(226, 232, 240),  // #e2e8f0
                        new Color(100, 116, 139),
                        new Color(30, 41, 59)
                );
                case MINIMAL -> new ThemePalette(
                        kind,
                        Color.WHITE,
                        new Color(17, 24, 39),     // #111827
                        new Color(17, 24, 39),
                        Color.WHITE,
                        Color.WHITE,
                        new Color(107, 114, 128),  // #6b7280
                        new Color(249, 250, 251),
                        Color.WHITE,
                        new Color(17, 24, 39),
                        new Color(229, 231, 235),  // #e5e7eb
                        new Color(107, 114, 128),
                        new Color(55, 65, 81)
                );
                case CLASSIC -> new ThemePalette(
                        kind,
                        new Color(253, 251, 247),  // Parchment #fdfbf7
                        new Color(180, 83, 9),     // Bronze #b45309
                        new Color(124, 45, 18),    // Espresso #7c2d12
                        new Color(254, 252, 243),  // Soft ivory #fefcf3
                        new Color(245, 237, 216),  // Tan #f5edd8
                        new Color(124, 45, 18),
                        new Color(250, 245, 232),  // #faf5e8
                        new Color(245, 237, 216),
                        new Color(124, 45, 18),
                        new Color(237, 226, 196),  // #ede2c4
                        new Color(120, 53, 15),
                        new Color(61, 46, 14)      // #3d2e0e
                );
                case MODERN -> new ThemePalette(
                        kind,
                        Color.WHITE,
                        new Color(37, 99, 235),    // Royal Blue #2563eb
                        new Color(30, 58, 138),    // Deep Navy Blue #1e3a8a
                        new Color(240, 247, 255),  // Ice Blue #f0f7ff
                        new Color(37, 99, 235),
                        Color.WHITE,
                        new Color(248, 250, 252),
                        new Color(30, 58, 138),
                        Color.WHITE,
                        new Color(191, 219, 254),  // #bfdbfe
                        new Color(100, 116, 139),
                        new Color(30, 41, 59)
                );
            };
        }
    }

    private static final class FontBundle {
        final BaseFont regularBase;
        final BaseFont boldBase;
        final BaseFont italicBase;
        final BaseFont monoBase;
        final String currencyPrefix;

        private FontBundle(BaseFont regularBase, BaseFont boldBase, BaseFont italicBase, BaseFont monoBase, boolean supportsRupee) {
            this.regularBase = regularBase;
            this.boldBase = boldBase;
            this.italicBase = italicBase;
            this.monoBase = monoBase;
            this.currencyPrefix = supportsRupee ? "\u20B9" : "Rs. ";
        }

        static FontBundle load(boolean serifPreferred) {
            String[] sansReg = {
                    "/fonts/DejaVuSans.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
                    "C:\\Windows\\Fonts\\segoeui.ttf",
                    "C:\\Windows\\Fonts\\arial.ttf"
            };
            String[] sansBold = {
                    "/fonts/DejaVuSans-Bold.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
                    "C:\\Windows\\Fonts\\segoeuib.ttf",
                    "C:\\Windows\\Fonts\\arialbd.ttf"
            };
            String[] sansItal = {
                    "/fonts/DejaVuSans-Oblique.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Oblique.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSans-Italic.ttf",
                    "C:\\Windows\\Fonts\\segoeuii.ttf",
                    "C:\\Windows\\Fonts\\ariali.ttf"
            };
            String[] serifReg = {
                    "/fonts/DejaVuSerif.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-Regular.ttf",
                    "C:\\Windows\\Fonts\\georgia.ttf",
                    "C:\\Windows\\Fonts\\times.ttf"
            };
            String[] serifBold = {
                    "/fonts/DejaVuSerif-Bold.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-Bold.ttf",
                    "C:\\Windows\\Fonts\\georgiab.ttf",
                    "C:\\Windows\\Fonts\\timesbd.ttf"
            };
            String[] serifItal = {
                    "/fonts/DejaVuSerif-Italic.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif-Italic.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-Italic.ttf",
                    "C:\\Windows\\Fonts\\georgiai.ttf",
                    "C:\\Windows\\Fonts\\timesi.ttf"
            };
            String[] monoPaths = {
                    "/fonts/DejaVuSansMono.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf",
                    "C:\\Windows\\Fonts\\consola.ttf",
                    "C:\\Windows\\Fonts\\cour.ttf"
            };

            BaseFont reg = serifPreferred ? findUnicodeBaseFont(serifReg) : null;
            BaseFont bold = serifPreferred ? findUnicodeBaseFont(serifBold) : null;
            BaseFont ital = serifPreferred ? findUnicodeBaseFont(serifItal) : null;

            if (reg == null) reg = findUnicodeBaseFont(sansReg);
            if (bold == null) bold = findUnicodeBaseFont(sansBold);
            if (ital == null) ital = findUnicodeBaseFont(sansItal);
            BaseFont mono = findUnicodeBaseFont(monoPaths);

            if (reg != null) {
                BaseFont b = bold != null ? bold : reg;
                BaseFont i = ital != null ? ital : reg;
                BaseFont m = mono != null ? mono : reg;
                return new FontBundle(reg, b, i, m, reg.charExists('\u20B9'));
            }

            try {
                String rName = serifPreferred ? BaseFont.TIMES_ROMAN : BaseFont.HELVETICA;
                String bName = serifPreferred ? BaseFont.TIMES_BOLD : BaseFont.HELVETICA_BOLD;
                String iName = serifPreferred ? BaseFont.TIMES_ITALIC : BaseFont.HELVETICA_OBLIQUE;
                return new FontBundle(
                        BaseFont.createFont(rName, BaseFont.CP1252, false),
                        BaseFont.createFont(bName, BaseFont.CP1252, false),
                        BaseFont.createFont(iName, BaseFont.CP1252, false),
                        BaseFont.createFont(BaseFont.COURIER, BaseFont.CP1252, false),
                        false
                );
            } catch (Exception e) {
                throw new RuntimeException("Unable to load PDF fonts", e);
            }
        }

        private static final Map<String, byte[]> FONT_BYTES_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

        private static BaseFont findUnicodeBaseFont(String[] candidates) {
            for (String path : candidates) {
                try {
                    byte[] fontBytes = FONT_BYTES_CACHE.get(path);
                    if (fontBytes == null && !FONT_BYTES_CACHE.containsKey(path + "::MISS")) {
                        if (path.startsWith("/fonts/")) {
                            try (java.io.InputStream is = PdfService.class.getResourceAsStream(path)) {
                                if (is != null) {
                                    fontBytes = is.readAllBytes();
                                }
                            }
                        } else {
                            Path p = Paths.get(path);
                            if (Files.isRegularFile(p)) {
                                fontBytes = Files.readAllBytes(p);
                            }
                        }
                        if (fontBytes != null) {
                            FONT_BYTES_CACHE.put(path, fontBytes);
                        } else {
                            FONT_BYTES_CACHE.put(path + "::MISS", new byte[0]);
                        }
                    }
                    if (fontBytes != null && fontBytes.length > 0) {
                        String logicalName = path.endsWith(".ttf") ? path : (path + ".ttf");
                        BaseFont bf = BaseFont.createFont(
                                logicalName, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, false, fontBytes, null);
                        if (bf.charExists('\u20B9')) return bf;
                    }
                } catch (Exception ignored) {}
            }
            return null;
        }

        boolean supportsChar(char ch) {
            return regularBase != null && regularBase.charExists(ch);
        }

        Font regular(float size, Color color) { return new Font(regularBase, size, Font.NORMAL, color); }
        Font bold(float size, Color color) { return new Font(boldBase, size, Font.NORMAL, color); }
        Font italic(float size, Color color) { return new Font(italicBase, size, Font.NORMAL, color); }
        Font mono(float size, Color color) { return new Font(monoBase, size, Font.NORMAL, color); }
    }

    private static final class PageThemeDecorator extends PdfPageEventHelper {
        private final ThemePalette theme;

        PageThemeDecorator(ThemePalette theme) {
            this.theme = theme;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            if (theme.kind != TemplateKind.CLASSIC) return;
            PdfContentByte canvas = writer.getDirectContentUnder();
            Rectangle pageSize = document.getPageSize();
            canvas.saveState();
            canvas.setColorFill(theme.pageBg);
            canvas.rectangle(0, 0, pageSize.getWidth(), pageSize.getHeight());
            canvas.fill();
            canvas.setColorStroke(new Color(212, 201, 160));
            canvas.setLineWidth(1.5f);
            canvas.rectangle(16, 16, pageSize.getWidth() - 32, pageSize.getHeight() - 32);
            canvas.stroke();
            canvas.restoreState();
        }
    }

    public byte[] generatePdf(InvoiceResponse invoice, User user) {
        TemplateKind kind = TemplateKind.from(invoice != null ? invoice.getTemplate() : "modern");
        ThemePalette theme = ThemePalette.of(kind);
        FontBundle fonts = FontBundle.load(kind == TemplateKind.CLASSIC);

        String currencyCode = CurrencyUtil.normalizeOrDefault(invoice != null ? invoice.getCurrency() : null);
        double fxRate = (invoice != null && invoice.getExchangeRate() > 0) ? invoice.getExchangeRate() : 1.0;

        String bizName = resolveBusinessName(invoice, user);
        String bizEmail = resolveBusinessEmail(invoice, user);
        String bizPhone = resolveBusinessPhone(invoice, user);
        String bizAddress = resolveBusinessAddress(invoice, user);
        boolean isEstimate = invoice != null && invoice.isEstimate();
        String docTitle = isEstimate ? "ESTIMATE" : "INVOICE";
        String docNum = (invoice != null && invoice.getInvoiceNumber() != null && !invoice.getInvoiceNumber().isBlank())
                ? invoice.getInvoiceNumber().trim()
                : "INV-0001";
        String dueLabel = isEstimate ? "Valid Until" : "Due Date";
        String docDateText = formatDate(invoice != null ? invoice.getInvoiceDate() : null);
        String dueDateText = formatDate(invoice != null ? invoice.getDueDate() : null);

        Image logoImg = loadImage(
                invoice != null ? invoice.getLogoUrl() : null,
                user != null ? user.getLogoPath() : null,
                user != null ? user.getLogoDataBase64() : null,
                "logos", 96f, 36f
        );
        Image signatureImg = loadImage(
                invoice != null ? invoice.getSignatureUrl() : null,
                user != null ? user.getSignaturePath() : null,
                user != null ? user.getSignatureDataBase64() : null,
                "signatures", 135f, 38f
        );

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            float sideMargin = kind == TemplateKind.BUSINESS ? 26f : 30f;
            float topBottomMargin = kind == TemplateKind.CLASSIC ? 28f : 24f;
            Document document = new Document(PageSize.A4, sideMargin, sideMargin, topBottomMargin, topBottomMargin);
            PdfWriter writer = PdfWriter.getInstance(document, out);
            writer.setPageEvent(new PageThemeDecorator(theme));
            document.open();

            // 1. Header Section (unique per template)
            addHeaderSection(document, theme, fonts, bizName, bizAddress, bizPhone, bizEmail,
                    docTitle, docNum, docDateText, dueLabel, dueDateText, logoImg);

            addVerticalSpacer(document, kind == TemplateKind.MINIMAL ? 12f : 14f);

            // 2. Meta / Party Cards Section
            addMetaSection(document, invoice, theme, fonts, currencyCode, fxRate,
                    bizName, bizAddress, bizPhone, bizEmail, docTitle, docNum, docDateText, dueLabel, dueDateText, isEstimate);

            addVerticalSpacer(document, 14f);

            // 3. Line Items Table (6 columns matching HTML templates)
            addItemsTable(document, invoice, theme, fonts, currencyCode);

            addVerticalSpacer(document, 14f);

            // 4. Bottom Split: Left = Notes + UPI QR Card (invoices only), Right = Totals Table + Signature Box
            addBottomSummarySection(document, writer, invoice, user, theme, fonts, currencyCode, fxRate,
                    bizName, docNum, isEstimate, signatureImg);

            // 5. Footer Section
            addFooterSection(document, user, theme, fonts, bizAddress, bizPhone, bizEmail, isEstimate);

            document.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate PDF", e);
        }
    }

    private void addHeaderSection(Document document, ThemePalette theme, FontBundle fonts,
                                  String bizName, String bizAddress, String bizPhone, String bizEmail,
                                  String docTitle, String docNum, String docDateText,
                                  String dueLabel, String dueDateText, Image logoImg) throws Exception {
        if (theme.kind == TemplateKind.BUSINESS) {
            PdfPTable accentBar = new PdfPTable(1);
            accentBar.setWidthPercentage(100);
            PdfPCell barCell = new PdfPCell();
            barCell.setFixedHeight(5f);
            barCell.setBackgroundColor(theme.accent);
            barCell.setBorder(Rectangle.NO_BORDER);
            accentBar.addCell(barCell);
            document.add(accentBar);

            PdfPTable headerWrap = new PdfPTable(1);
            headerWrap.setWidthPercentage(100);
            PdfPCell wrapCell = new PdfPCell();
            wrapCell.setBackgroundColor(theme.tableHeaderBg);
            wrapCell.setBorder(Rectangle.NO_BORDER);
            wrapCell.setPaddingTop(16f);
            wrapCell.setPaddingBottom(16f);
            wrapCell.setPaddingLeft(18f);
            wrapCell.setPaddingRight(18f);

            PdfPTable header = new PdfPTable(2);
            header.setWidthPercentage(100);
            header.setWidths(new float[]{62f, 38f});

            PdfPCell left = new PdfPCell();
            left.setBackgroundColor(theme.tableHeaderBg);
            left.setBorder(Rectangle.NO_BORDER);
            left.setPadding(0f);
            left.setVerticalAlignment(Element.ALIGN_MIDDLE);

            PdfPTable brandRow = new PdfPTable(2);
            brandRow.setWidthPercentage(100);
            brandRow.setWidths(new float[]{logoImg != null ? 36f : 18f, logoImg != null ? 64f : 82f});

            PdfPCell badgeCell = new PdfPCell();
            badgeCell.setBackgroundColor(theme.tableHeaderBg);
            badgeCell.setBorder(Rectangle.NO_BORDER);
            badgeCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
            badgeCell.setPadding(0f);
            if (logoImg != null) {
                PdfPTable logoWrap = new PdfPTable(1);
                logoWrap.setWidthPercentage(92);
                PdfPCell lCell = new PdfPCell(logoImg, true);
                lCell.setBackgroundColor(Color.WHITE);
                lCell.setBorder(Rectangle.NO_BORDER);
                lCell.setPadding(5f);
                lCell.setFixedHeight(42f);
                lCell.setHorizontalAlignment(Element.ALIGN_CENTER);
                lCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                logoWrap.addCell(lCell);
                badgeCell.addElement(logoWrap);
            } else {
                String initial = bizName.isEmpty() ? "I" : bizName.substring(0, 1).toUpperCase(Locale.ROOT);
                PdfPTable initBox = new PdfPTable(1);
                initBox.setWidthPercentage(75);
                PdfPCell iCell = new PdfPCell(new Phrase(initial, fonts.bold(16f, theme.accent)));
                iCell.setUseVariableBorders(true);
                iCell.setBorderWidth(1.5f);
                iCell.setBorderColor(theme.accent);
                iCell.setBackgroundColor(new Color(40, 53, 75));
                iCell.setFixedHeight(34f);
                iCell.setHorizontalAlignment(Element.ALIGN_CENTER);
                iCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
                initBox.addCell(iCell);
                badgeCell.addElement(initBox);
            }
            brandRow.addCell(badgeCell);

            PdfPCell titleCell = new PdfPCell();
            titleCell.setBackgroundColor(theme.tableHeaderBg);
            titleCell.setBorder(Rectangle.NO_BORDER);
            titleCell.setVerticalAlignment(Element.ALIGN_MIDDLE);
            titleCell.setPaddingLeft(10f);
            Paragraph pBiz = new Paragraph(bizName, fonts.bold(14.5f, Color.WHITE));
            pBiz.setSpacingAfter(2f);
            titleCell.addElement(pBiz);
            titleCell.addElement(new Paragraph("CORPORATE BUSINESS • GST READY", fonts.regular(7.5f, new Color(148, 163, 184))));
            brandRow.addCell(titleCell);
            left.addElement(brandRow);
            header.addCell(left);

            PdfPCell right = new PdfPCell();
            right.setBackgroundColor(theme.tableHeaderBg);
            right.setBorder(Rectangle.NO_BORDER);
            right.setPadding(0f);
            right.setHorizontalAlignment(Element.ALIGN_RIGHT);
            right.setVerticalAlignment(Element.ALIGN_MIDDLE);

            Paragraph pTitle = new Paragraph(docTitle, fonts.bold(19f, theme.accent));
            pTitle.setAlignment(Element.ALIGN_RIGHT);
            pTitle.setSpacingAfter(4f);
            right.addElement(pTitle);

            addRightMetaLine(right, docTitle + " No: ", "#" + docNum, fonts, new Color(203, 213, 225), Color.WHITE, 8.5f);
            addRightMetaLine(right, "Date: ", docDateText, fonts, new Color(203, 213, 225), Color.WHITE, 8.5f);
            addRightMetaLine(right, dueLabel + ": ", dueDateText, fonts, new Color(203, 213, 225), Color.WHITE, 8.5f);
            header.addCell(right);

            wrapCell.addElement(header);
            headerWrap.addCell(wrapCell);
            document.add(headerWrap);
            return;
        }

        if (theme.kind == TemplateKind.MINIMAL) {
            PdfPTable header = new PdfPTable(2);
            header.setWidthPercentage(100);
            header.setWidths(new float[]{48f, 52f});

            PdfPCell left = createDividerCell(theme.accent, 2f);
            left.setVerticalAlignment(Element.ALIGN_BOTTOM);
            left.setPaddingBottom(14f);
            left.addElement(new Paragraph(docTitle, fonts.regular(25f, theme.accent)));

            PdfPCell right = createDividerCell(theme.accent, 2f);
            right.setVerticalAlignment(Element.ALIGN_BOTTOM);
            right.setPaddingBottom(14f);
            right.setHorizontalAlignment(Element.ALIGN_RIGHT);
            if (logoImg != null) {
                logoImg.setAlignment(Image.ALIGN_RIGHT);
                logoImg.setSpacingAfter(4f);
                right.addElement(logoImg);
            }
            Paragraph rBiz = new Paragraph(bizName, fonts.bold(13f, theme.accent));
            rBiz.setAlignment(Element.ALIGN_RIGHT);
            rBiz.setSpacingAfter(2f);
            right.addElement(rBiz);
            if (!bizEmail.isBlank()) {
                Paragraph rMail = new Paragraph(bizEmail, fonts.regular(8.5f, theme.mutedText));
                rMail.setAlignment(Element.ALIGN_RIGHT);
                right.addElement(rMail);
            }
            if (!bizPhone.isBlank()) {
                Paragraph rPhone = new Paragraph(bizPhone, fonts.regular(8.5f, theme.mutedText));
                rPhone.setAlignment(Element.ALIGN_RIGHT);
                right.addElement(rPhone);
            }
            header.addCell(left);
            header.addCell(right);
            document.add(header);
            return;
        }

        if (theme.kind == TemplateKind.CLASSIC) {
            PdfPTable header = new PdfPTable(2);
            header.setWidthPercentage(100);
            header.setWidths(new float[]{68f, 32f});

            PdfPCell left = createDividerCell(theme.accent, 1.8f);
            left.setPaddingBottom(12f);
            if (logoImg != null) {
                logoImg.setSpacingAfter(5f);
                left.addElement(logoImg);
            }
            Paragraph cBiz = new Paragraph(bizName, fonts.bold(16f, theme.accentDark));
            cBiz.setSpacingAfter(3f);
            left.addElement(cBiz);
            String contactLine = joinNonBlank(" • ", bizAddress, bizPhone);
            if (!contactLine.isBlank()) {
                left.addElement(new Paragraph(contactLine, fonts.regular(8.5f, theme.mutedText)));
            }

            PdfPCell right = createDividerCell(theme.accent, 1.8f);
            right.setPaddingBottom(12f);
            right.setHorizontalAlignment(Element.ALIGN_RIGHT);
            right.setVerticalAlignment(Element.ALIGN_TOP);

            PdfPTable stampTbl = new PdfPTable(1);
            stampTbl.setWidthPercentage(75);
            stampTbl.setHorizontalAlignment(Element.ALIGN_RIGHT);
            PdfPCell stampCell = new PdfPCell(new Phrase(spacedLetters(docTitle), fonts.bold(10.5f, Color.WHITE)));
            stampCell.setBackgroundColor(new Color(154, 52, 18));
            stampCell.setBorder(Rectangle.NO_BORDER);
            stampCell.setPaddingTop(6f);
            stampCell.setPaddingBottom(6f);
            stampCell.setPaddingLeft(10f);
            stampCell.setPaddingRight(10f);
            stampCell.setHorizontalAlignment(Element.ALIGN_CENTER);
            stampTbl.addCell(stampCell);
            right.addElement(stampTbl);

            header.addCell(left);
            header.addCell(right);
            document.add(header);
            return;
        }

        // MODERN (Royal Blue header)
        PdfPTable header = new PdfPTable(2);
        header.setWidthPercentage(100);
        header.setWidths(new float[]{62f, 38f});

        PdfPCell left = createDividerCell(theme.accent, 2f);
        left.setPaddingBottom(14f);
        if (logoImg != null) {
            logoImg.setSpacingAfter(6f);
            left.addElement(logoImg);
        }
        Paragraph mBiz = new Paragraph(bizName, fonts.bold(16f, theme.accentDark));
        mBiz.setSpacingAfter(3f);
        left.addElement(mBiz);
        String contactLine = joinNonBlank(" • ", bizAddress, bizPhone, bizEmail);
        if (!contactLine.isBlank()) {
            left.addElement(new Paragraph(contactLine, fonts.regular(8.5f, theme.mutedText)));
        }

        PdfPCell right = createDividerCell(theme.accent, 2f);
        right.setPaddingBottom(14f);
        right.setHorizontalAlignment(Element.ALIGN_RIGHT);
        Paragraph mTitle = new Paragraph(docTitle, fonts.bold(21f, theme.accent));
        mTitle.setAlignment(Element.ALIGN_RIGHT);
        mTitle.setSpacingAfter(3f);
        right.addElement(mTitle);
        addRightMetaLine(right, "", "#" + docNum, fonts, theme.bodyText, new Color(15, 23, 42), 9.5f);
        addRightMetaLine(right, "Issued: ", docDateText, fonts, theme.mutedText, theme.bodyText, 8.5f);
        addRightMetaLine(right, dueLabel + ": ", dueDateText, fonts, theme.mutedText, theme.bodyText, 8.5f);

        header.addCell(left);
        header.addCell(right);
        document.add(header);
    }

    private void addMetaSection(Document document, InvoiceResponse invoice,
                                ThemePalette theme, FontBundle fonts,
                                String currencyCode, double fxRate,
                                String bizName, String bizAddress, String bizPhone, String bizEmail,
                                String docTitle, String docNum, String docDateText,
                                String dueLabel, String dueDateText, boolean isEstimate) throws Exception {
        String custName = (invoice != null && invoice.getCustomerName() != null && !invoice.getCustomerName().isBlank())
                ? invoice.getCustomerName() : "Valued Client";
        String custAddr = invoice != null && invoice.getCustomerAddress() != null ? invoice.getCustomerAddress().trim() : "";
        String custPhone = invoice != null && invoice.getCustomerPhone() != null ? invoice.getCustomerPhone().trim() : "";
        String custEmail = invoice != null && invoice.getCustomerEmail() != null ? invoice.getCustomerEmail().trim() : "";
        boolean isForeign = !"INR".equalsIgnoreCase(currencyCode);

        if (theme.kind == TemplateKind.MINIMAL) {
            PdfPTable grid = new PdfPTable(4);
            grid.setWidthPercentage(100);
            grid.setWidths(new float[]{24f, 24f, 24f, 28f});

            addMinimalMetaCell(grid, isEstimate ? "ESTIMATE NUMBER" : "INVOICE NUMBER", "#" + docNum, fonts, theme);
            addMinimalMetaCell(grid, "DATE ISSUED", docDateText, fonts, theme);
            addMinimalMetaCell(grid, dueLabel.toUpperCase(Locale.ROOT), dueDateText, fonts, theme);
            addMinimalMetaCell(grid, "BILLED TO", custName, fonts, theme);
            document.add(grid);

            if (isForeign) {
                String dateStr = (invoice != null && invoice.getExchangeRateDate() != null)
                        ? " • As of " + invoice.getExchangeRateDate().format(DATE_FMT) : "";
                Paragraph fxBanner = new Paragraph(
                        "Billing Currency: " + currencyCode + " (" + displaySymbol(currencyCode, fonts) + ")   •   Locked FX: 1 "
                                + currencyCode + " = " + formatFxRateInr(fxRate, fonts) + dateStr,
                        fonts.bold(8f, theme.mutedText)
                );
                fxBanner.setSpacingBefore(6f);
                document.add(fxBanner);
            }
            return;
        }

        if (theme.kind == TemplateKind.BUSINESS || theme.kind == TemplateKind.CLASSIC) {
            PdfPCell leftBox = createCardCell(theme.softBg, theme.borderColor, 11f);
            Color headCol = theme.kind == TemplateKind.BUSINESS ? theme.accentDark : new Color(154, 52, 18);
            Paragraph lHead = new Paragraph((theme.kind == TemplateKind.BUSINESS ? docTitle + " TO:" : "BILLED TO:"), fonts.bold(7.5f, headCol));
            lHead.setSpacingAfter(4f);
            leftBox.addElement(lHead);
            Paragraph lName = new Paragraph(custName, fonts.bold(11f, theme.bodyText));
            lName.setSpacingAfter(2f);
            leftBox.addElement(lName);
            if (!custAddr.isBlank()) leftBox.addElement(new Paragraph(custAddr, fonts.regular(8.5f, theme.mutedText)));
            if (!custPhone.isBlank()) leftBox.addElement(new Paragraph((theme.kind == TemplateKind.CLASSIC ? "" : "Phone: ") + custPhone, fonts.regular(8.5f, theme.mutedText)));
            if (!custEmail.isBlank()) leftBox.addElement(new Paragraph("Email: " + custEmail, fonts.regular(8.5f, theme.mutedText)));

            PdfPCell rightBox = createCardCell(theme.softBg, theme.borderColor, 11f);
            rightBox.setHorizontalAlignment(Element.ALIGN_RIGHT);
            if (theme.kind == TemplateKind.BUSINESS) {
                Paragraph rHead = new Paragraph(docTitle + " FROM:", fonts.bold(7.5f, headCol));
                rHead.setAlignment(Element.ALIGN_RIGHT);
                rHead.setSpacingAfter(4f);
                rightBox.addElement(rHead);
                Paragraph rName = new Paragraph(bizName, fonts.bold(11f, theme.bodyText));
                rName.setAlignment(Element.ALIGN_RIGHT);
                rName.setSpacingAfter(2f);
                rightBox.addElement(rName);
                if (!bizAddress.isBlank()) {
                    Paragraph p = new Paragraph(bizAddress, fonts.regular(8.5f, theme.mutedText));
                    p.setAlignment(Element.ALIGN_RIGHT);
                    rightBox.addElement(p);
                }
                if (!bizPhone.isBlank()) {
                    Paragraph p = new Paragraph("Phone: " + bizPhone, fonts.regular(8.5f, theme.mutedText));
                    p.setAlignment(Element.ALIGN_RIGHT);
                    rightBox.addElement(p);
                }
                if (!bizEmail.isBlank()) {
                    Paragraph p = new Paragraph("Email: " + bizEmail, fonts.regular(8.5f, theme.mutedText));
                    p.setAlignment(Element.ALIGN_RIGHT);
                    rightBox.addElement(p);
                }
                if (isForeign) {
                    Paragraph fxP = new Paragraph("FX: " + currencyCode + " • 1 " + currencyCode + " = " + formatFxRateInr(fxRate, fonts),
                            fonts.bold(8f, theme.accentDark));
                    fxP.setAlignment(Element.ALIGN_RIGHT);
                    fxP.setSpacingBefore(3f);
                    rightBox.addElement(fxP);
                }
            } else {
                Paragraph rHead = new Paragraph("DETAILS:", fonts.bold(7.5f, headCol));
                rHead.setAlignment(Element.ALIGN_RIGHT);
                rHead.setSpacingAfter(5f);
                rightBox.addElement(rHead);
                addRightMetaLine(rightBox, "Number: ", "#" + docNum, fonts, theme.bodyText, theme.bodyText, 9f);
                addRightMetaLine(rightBox, "Date: ", docDateText, fonts, theme.bodyText, theme.bodyText, 9f);
                addRightMetaLine(rightBox, dueLabel + ": ", dueDateText, fonts, theme.bodyText, theme.bodyText, 9f);
                if (isForeign) {
                    addRightMetaLine(rightBox, "Currency: ", currencyCode + " (1 = " + formatFxRateInr(fxRate, fonts) + ")",
                            fonts, theme.mutedText, theme.accentDark, 8.2f);
                }
            }

            PdfPTable wrapper = new PdfPTable(3);
            wrapper.setWidthPercentage(100);
            wrapper.setWidths(new float[]{48.5f, 3f, 48.5f});
            wrapper.addCell(leftBox);
            PdfPCell gap = new PdfPCell();
            gap.setBorder(Rectangle.NO_BORDER);
            wrapper.addCell(gap);
            wrapper.addCell(rightBox);
            document.add(wrapper);
            return;
        }

        // MODERN Meta Banner
        PdfPTable banner = new PdfPTable(1);
        banner.setWidthPercentage(100);
        PdfPCell outerCell = createCardCell(theme.softBg, theme.borderColor, 12f);

        PdfPTable inner = new PdfPTable(2);
        inner.setWidthPercentage(100);
        inner.setWidths(new float[]{54f, 46f});

        PdfPCell left = new PdfPCell();
        left.setBorder(Rectangle.NO_BORDER);
        left.setPadding(0f);
        Paragraph bHead = new Paragraph("BILLED TO:", fonts.bold(7.5f, theme.accent));
        bHead.setSpacingAfter(4f);
        left.addElement(bHead);
        Paragraph bName = new Paragraph(custName, fonts.bold(11f, new Color(15, 23, 42)));
        bName.setSpacingAfter(2f);
        left.addElement(bName);
        if (!custAddr.isBlank()) left.addElement(new Paragraph(custAddr, fonts.regular(8.5f, theme.mutedText)));
        if (!custPhone.isBlank()) left.addElement(new Paragraph("Phone: " + custPhone, fonts.regular(8.5f, theme.mutedText)));
        if (!custEmail.isBlank()) left.addElement(new Paragraph("Email: " + custEmail, fonts.regular(8.5f, theme.mutedText)));

        PdfPCell right = new PdfPCell();
        right.setBorder(Rectangle.NO_BORDER);
        right.setPadding(0f);
        right.setHorizontalAlignment(Element.ALIGN_RIGHT);
        Paragraph sHead = new Paragraph(isEstimate ? "ESTIMATE SUMMARY:" : "INVOICE SUMMARY:", fonts.bold(7.5f, theme.accent));
        sHead.setAlignment(Element.ALIGN_RIGHT);
        sHead.setSpacingAfter(4f);
        right.addElement(sHead);
        Paragraph t1 = new Paragraph("Payment Terms: Standard", fonts.regular(8.5f, theme.mutedText));
        t1.setAlignment(Element.ALIGN_RIGHT);
        right.addElement(t1);
        Paragraph t2 = new Paragraph("Currency: " + currencyCode + " (" + displaySymbol(currencyCode, fonts) + ")", fonts.regular(8.5f, theme.mutedText));
        t2.setAlignment(Element.ALIGN_RIGHT);
        right.addElement(t2);
        if (isForeign) {
            Paragraph tFx = new Paragraph("Locked FX: 1 " + currencyCode + " = " + formatFxRateInr(fxRate, fonts), fonts.regular(8.2f, theme.accentDark));
            tFx.setAlignment(Element.ALIGN_RIGHT);
            right.addElement(tFx);
        }

        double grandTotal = invoice != null ? invoice.getGrandTotal() : 0.0;
        double paid = (!isEstimate && invoice != null) ? invoice.getAmountPaid() : 0.0;
        double balance = paid > 0 ? Math.max(0.0, grandTotal - paid) : grandTotal;
        addRightMetaLine(right, "Total Balance: ", formatMoney(balance, currencyCode, fonts), fonts, theme.mutedText, theme.accent, 9.5f);

        inner.addCell(left);
        inner.addCell(right);
        outerCell.addElement(inner);
        banner.addCell(outerCell);
        document.add(banner);
    }

    private void addItemsTable(Document document, InvoiceResponse invoice, ThemePalette theme,
                               FontBundle fonts, String currencyCode) throws Exception {
        PdfPTable table = new PdfPTable(6);
        table.setWidthPercentage(100);
        table.setWidths(new float[]{7f, 38f, 14f, 16f, 8f, 17f});
        table.setHeaderRows(1);

        String col1 = switch (theme.kind) {
            case MINIMAL -> "#";
            case CLASSIC -> "S.NO";
            default -> "NO.";
        };
        String col2 = switch (theme.kind) {
            case BUSINESS -> "PRODUCT / SERVICE DESCRIPTION";
            case MINIMAL -> "DESCRIPTION";
            case CLASSIC -> "PARTICULARS / DESCRIPTION";
            default -> "ITEM & DESCRIPTION";
        };
        String col4 = theme.kind == TemplateKind.BUSINESS ? "PRICE" : "RATE";
        String col6 = (theme.kind == TemplateKind.MINIMAL || theme.kind == TemplateKind.CLASSIC) ? "AMOUNT" : "TOTAL";
        String[] headers = {col1, col2, "HSN / SAC", col4, "QTY", col6};

        for (int i = 0; i < headers.length; i++) {
            Color bg = theme.tableHeaderBg;
            Color fg = theme.tableHeaderText;
            if (theme.kind == TemplateKind.BUSINESS && i == 0) {
                bg = theme.accent;
                fg = theme.tableHeaderBg;
            }
            PdfPCell cell = new PdfPCell(new Phrase(headers[i], fonts.bold(8f, fg)));
            cell.setBackgroundColor(bg);
            cell.setPaddingTop(8f);
            cell.setPaddingBottom(8f);
            cell.setPaddingLeft(7f);
            cell.setPaddingRight(7f);
            cell.setUseVariableBorders(true);
            if (theme.kind == TemplateKind.MINIMAL || theme.kind == TemplateKind.CLASSIC) {
                cell.setBorder(Rectangle.BOTTOM);
                cell.setBorderWidthBottom(theme.kind == TemplateKind.MINIMAL ? 1.2f : 1.5f);
                cell.setBorderColorBottom(theme.accent);
            } else {
                cell.setBorder(Rectangle.NO_BORDER);
            }
            int align = (i == 0 || i == 2 || i == 4) ? Element.ALIGN_CENTER : (i == 1 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            cell.setHorizontalAlignment(align);
            table.addCell(cell);
        }

        List<InvoiceItem> items = invoice != null ? invoice.getItems() : null;
        if (items == null || items.isEmpty()) {
            PdfPCell empty = new PdfPCell(new Phrase("No line items listed.", fonts.regular(9f, theme.mutedText)));
            empty.setColspan(6);
            empty.setPadding(12f);
            empty.setHorizontalAlignment(Element.ALIGN_CENTER);
            empty.setBorderColor(theme.borderColor);
            table.addCell(empty);
        } else {
            for (int idx = 0; idx < items.size(); idx++) {
                InvoiceItem item = items.get(idx);
                Color rowBg = (idx % 2 == 1) ? theme.tableAltBg : (theme.kind == TemplateKind.CLASSIC ? theme.pageBg : Color.WHITE);
                if (theme.kind == TemplateKind.MINIMAL) rowBg = Color.WHITE;

                String numStr = theme.kind == TemplateKind.CLASSIC
                        ? String.valueOf(idx + 1)
                        : String.format(Locale.US, "%02d", idx + 1);
                String nameStr = item.getName() != null && !item.getName().isBlank() ? item.getName() : "Item";
                String hsnStr = (item.getHsnSacCode() != null && !item.getHsnSacCode().isBlank()) ? item.getHsnSacCode() : "-";
                String rateStr = formatMoney(item.getPrice(), currencyCode, fonts);
                String qtyStr = String.valueOf(item.getQuantity());
                double lineTotal = item.getTotal() > 0 ? item.getTotal() : item.getPrice() * item.getQuantity();
                String totalStr = formatMoney(lineTotal, currencyCode, fonts);

                Color rowDivider = theme.kind == TemplateKind.MINIMAL ? new Color(243, 244, 246)
                        : (theme.kind == TemplateKind.CLASSIC ? theme.borderColor : new Color(226, 232, 240));

                addItemRowCell(table, numStr, fonts.regular(8.5f, theme.mutedText), rowBg, rowDivider, Element.ALIGN_CENTER);
                addItemRowCell(table, nameStr, fonts.bold(9f, theme.bodyText), rowBg, rowDivider, Element.ALIGN_LEFT);
                addItemRowCell(table, hsnStr, fonts.mono(8f, theme.mutedText), rowBg, rowDivider, Element.ALIGN_CENTER);
                addItemRowCell(table, rateStr, fonts.regular(8.8f, theme.bodyText), rowBg, rowDivider, Element.ALIGN_RIGHT);
                addItemRowCell(table, qtyStr, fonts.regular(8.8f, theme.bodyText), rowBg, rowDivider, Element.ALIGN_CENTER);
                addItemRowCell(table, totalStr, fonts.bold(9f, theme.bodyText), rowBg, rowDivider, Element.ALIGN_RIGHT);
            }
        }

        document.add(table);
    }

    private void addBottomSummarySection(Document document, PdfWriter writer, InvoiceResponse invoice, User user,
                                         ThemePalette theme, FontBundle fonts, String currencyCode, double fxRate,
                                         String bizName, String docNum, boolean isEstimate, Image signatureImg) throws Exception {
        PdfPTable bottomSplit = new PdfPTable(3);
        bottomSplit.setWidthPercentage(100);
        bottomSplit.setWidths(new float[]{53f, 3f, 44f});
        bottomSplit.setSplitLate(true);

        // LEFT COLUMN: Notes Card + Scan & Pay UPI QR Card (Invoices only)
        PdfPCell leftCol = new PdfPCell();
        leftCol.setBorder(Rectangle.NO_BORDER);
        leftCol.setPadding(0f);
        leftCol.setVerticalAlignment(Element.ALIGN_TOP);

        String notesHeading = isEstimate ? "NOTES & TERMS:" : "PAYMENT INSTRUCTIONS & NOTES:";
        String rawNotes = invoice != null && invoice.getNotes() != null ? invoice.getNotes().trim() : "";
        String notesText = !rawNotes.isBlank()
                ? rawNotes
                : (isEstimate ? "Thank you for your business." : "Thank you for your business. Please remit payment by the due date.");

        if (theme.kind == TemplateKind.MINIMAL) {
            Paragraph nHead = new Paragraph(notesHeading, fonts.bold(8f, new Color(17, 24, 39)));
            nHead.setSpacingAfter(4f);
            leftCol.addElement(nHead);
            Paragraph nBody = new Paragraph(notesText, fonts.regular(8.5f, theme.mutedText));
            nBody.setLeading(12.5f);
            leftCol.addElement(nBody);
        } else {
            PdfPTable notesCard = new PdfPTable(1);
            notesCard.setWidthPercentage(100);
            Color nBg = theme.kind == TemplateKind.CLASSIC ? theme.softBg : new Color(248, 250, 252);
            Color nBorder = theme.kind == TemplateKind.CLASSIC ? theme.borderColor : new Color(226, 232, 240);
            PdfPCell nCell = createCardCell(nBg, nBorder, 10f);
            if (theme.kind == TemplateKind.CLASSIC) {
                Paragraph p = new Paragraph();
                p.add(new Phrase("Notes & Terms: ", fonts.bold(8.5f, theme.mutedText)));
                p.add(new Phrase(notesText, fonts.italic(8.5f, theme.mutedText)));
                p.setLeading(12.5f);
                nCell.addElement(p);
            } else {
                Color titleColor = theme.kind == TemplateKind.BUSINESS ? theme.accentDark : theme.accent;
                Paragraph h = new Paragraph(notesHeading, fonts.bold(7.5f, titleColor));
                h.setSpacingAfter(4f);
                nCell.addElement(h);
                Paragraph body = new Paragraph(notesText, fonts.regular(8.5f, theme.mutedText));
                body.setLeading(12.5f);
                nCell.addElement(body);
            }
            notesCard.addCell(nCell);
            leftCol.addElement(notesCard);
        }

        // Dynamic UPI QR Widget (strictly ONLY for Invoices, NEVER for Estimates; INR-converted when foreign)
        String rawUpi = (!isEstimate && user != null && user.getUpiId() != null)
                ? user.getUpiId().trim()
                : ((!isEstimate && invoice != null && invoice.getUpiId() != null) ? invoice.getUpiId().trim() : "");
        String cleanUpi = rawUpi.replaceAll("[^a-zA-Z0-9._@-]", "");
        if (!isEstimate && cleanUpi.contains("@")) {
            double grandTotal = invoice != null ? invoice.getGrandTotal() : 0.0;
            double amountPaid = invoice != null ? invoice.getAmountPaid() : 0.0;
            double payableNative = amountPaid > 0 ? Math.max(0.0, grandTotal - amountPaid) : grandTotal;
            PdfPTable upiCard = buildUpiWidgetCard(writer, theme, fonts, currencyCode, fxRate, cleanUpi, bizName, payableNative, docNum);
            if (upiCard != null) {
                PdfPTable spacer = new PdfPTable(1);
                spacer.setWidthPercentage(100);
                PdfPCell sCell = new PdfPCell();
                sCell.setBorder(Rectangle.NO_BORDER);
                sCell.setFixedHeight(10f);
                spacer.addCell(sCell);
                leftCol.addElement(spacer);
                leftCol.addElement(upiCard);
            }
        }

        // RIGHT COLUMN: Totals Box + Authorized Signature Box + "For [company_name]"
        PdfPCell rightCol = new PdfPCell();
        rightCol.setBorder(Rectangle.NO_BORDER);
        rightCol.setPadding(0f);
        rightCol.setVerticalAlignment(Element.ALIGN_TOP);

        rightCol.addElement(buildTotalsCard(invoice, theme, fonts, currencyCode, fxRate, isEstimate));
        rightCol.addElement(buildSignatureBlock(theme, fonts, signatureImg, bizName));

        PdfPCell midGap = new PdfPCell();
        midGap.setBorder(Rectangle.NO_BORDER);

        bottomSplit.addCell(leftCol);
        bottomSplit.addCell(midGap);
        bottomSplit.addCell(rightCol);
        document.add(bottomSplit);
    }

    private PdfPTable buildTotalsCard(InvoiceResponse invoice, ThemePalette theme, FontBundle fonts,
                                      String currencyCode, double fxRate, boolean isEstimate) {
        double subtotal = invoice != null ? invoice.getSubtotal() : 0.0;
        double discountAmt = invoice != null ? invoice.getDiscountAmount() : 0.0;
        double gstPct = invoice != null ? invoice.getGstPercent() : 0.0;
        double gstAmt = invoice != null ? invoice.getGstAmount() : 0.0;
        double grandTotal = invoice != null ? invoice.getGrandTotal() : 0.0;
        double amountPaid = (!isEstimate && invoice != null) ? invoice.getAmountPaid() : 0.0;
        double balanceDue = Math.max(0.0, grandTotal - amountPaid);
        boolean isForeign = !"INR".equalsIgnoreCase(currencyCode);

        PdfPTable inner = new PdfPTable(2);
        inner.setWidthPercentage(100);
        inner.setWidths(new float[]{54f, 46f});

        Color rowDivider = theme.kind == TemplateKind.CLASSIC ? theme.borderColor
                : (theme.kind == TemplateKind.MODERN ? new Color(240, 247, 255) : new Color(241, 245, 249));
        Color rowBg = theme.kind == TemplateKind.CLASSIC ? theme.softBg : Color.WHITE;

        addSummaryRow(inner, "Subtotal:", formatMoney(subtotal, currencyCode, fonts),
                fonts.regular(8.8f, theme.mutedText), fonts.bold(8.8f, theme.bodyText), rowBg, rowDivider, 7f);

        if (discountAmt > 0) {
            addSummaryRow(inner, "Discount:", "-" + formatMoney(discountAmt, currencyCode, fonts),
                    fonts.regular(8.8f, theme.mutedText), fonts.bold(8.8f, theme.bodyText), rowBg, rowDivider, 7f);
        }
        if (gstAmt > 0) {
            String gstLabel = gstPct > 0 ? String.format(Locale.US, "GST (%.0f%%):", gstPct) : "GST Amount:";
            addSummaryRow(inner, gstLabel, formatMoney(gstAmt, currencyCode, fonts),
                    fonts.regular(8.8f, theme.mutedText), fonts.bold(8.8f, theme.bodyText), rowBg, rowDivider, 7f);
        }

        addSummaryRow(inner, "Grand Total:", formatMoney(grandTotal, currencyCode, fonts),
                fonts.bold(8.8f, theme.bodyText), fonts.bold(8.8f, theme.bodyText), rowBg, rowDivider, 7f);

        if (amountPaid > 0) {
            Color emerald = new Color(5, 150, 105);
            Color emeraldBg = new Color(236, 253, 245);
            addSummaryRow(inner, "Less: Advance Paid:", "-" + formatMoney(amountPaid, currencyCode, fonts),
                    fonts.bold(8.5f, emerald), fonts.bold(8.5f, emerald), emeraldBg, rowDivider, 7f);
        }

        String finalLabel = amountPaid > 0 ? "Balance Due:" : (isEstimate ? "Estimated Total:" : (theme.kind == TemplateKind.MINIMAL ? "Total:" : "Total Due:"));
        double finalVal = amountPaid > 0 ? balanceDue : grandTotal;
        String finalText = formatMoney(finalVal, currencyCode, fonts);

        if (theme.kind == TemplateKind.MINIMAL) {
            PdfPCell lCell = new PdfPCell(new Phrase(finalLabel, fonts.bold(11f, theme.accent)));
            PdfPCell vCell = new PdfPCell(new Phrase(finalText, fonts.bold(11f, theme.accent)));
            for (PdfPCell c : new PdfPCell[]{lCell, vCell}) {
                c.setUseVariableBorders(true);
                c.setBorder(Rectangle.TOP);
                c.setBorderWidthTop(1.6f);
                c.setBorderColorTop(theme.accent);
                c.setPaddingTop(9f);
                c.setPaddingBottom(6f);
                c.setPaddingLeft(0f);
                c.setPaddingRight(0f);
            }
            vCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
            inner.addCell(lCell);
            inner.addCell(vCell);
            if (isForeign) {
                addFxSummaryRows(inner, invoice, currencyCode, fxRate, finalVal, theme, fonts, new Color(249, 250, 251), 0f);
            }
            return inner;
        }

        PdfPCell lFinal = new PdfPCell(new Phrase(finalLabel, fonts.bold(10f, theme.totalBarText)));
        PdfPCell vFinal = new PdfPCell(new Phrase(finalText, fonts.bold(10.5f, theme.totalBarText)));
        for (PdfPCell c : new PdfPCell[]{lFinal, vFinal}) {
            c.setBackgroundColor(theme.totalBarBg);
            c.setUseVariableBorders(true);
            if (theme.kind == TemplateKind.CLASSIC) {
                c.setBorder(Rectangle.TOP);
                c.setBorderWidthTop(1.6f);
                c.setBorderColorTop(theme.accent);
            } else {
                c.setBorder(Rectangle.NO_BORDER);
            }
            c.setPaddingTop(9f);
            c.setPaddingBottom(9f);
            c.setPaddingLeft(10f);
            c.setPaddingRight(10f);
        }
        vFinal.setHorizontalAlignment(Element.ALIGN_RIGHT);
        inner.addCell(lFinal);
        inner.addCell(vFinal);

        if (isForeign) {
            Color fxBg = theme.kind == TemplateKind.CLASSIC ? theme.softBg : new Color(248, 250, 252);
            addFxSummaryRows(inner, invoice, currencyCode, fxRate, finalVal, theme, fonts, fxBg, 10f);
        }

        PdfPTable outer = new PdfPTable(1);
        outer.setWidthPercentage(100);
        PdfPCell frame = new PdfPCell();
        frame.setUseVariableBorders(true);
        frame.setBorder(Rectangle.BOX);
        frame.setBorderWidth(1f);
        frame.setBorderColor(theme.borderColor);
        frame.setPadding(0f);
        frame.addElement(inner);
        outer.addCell(frame);
        return outer;
    }

    private void addFxSummaryRows(PdfPTable table, InvoiceResponse invoice, String currencyCode, double fxRate,
                                  double finalValNative, ThemePalette theme, FontBundle fonts, Color bg, float sidePad) {
        String dateNote = (invoice != null && invoice.getExchangeRateDate() != null)
                ? " (" + invoice.getExchangeRateDate().format(SHORT_DATE_FMT) + ")" : "";
        double inrEquiv = CurrencyUtil.round2(finalValNative * fxRate);
        String rateVal = "1 " + currencyCode + " = " + formatFxRateInr(fxRate, fonts) + dateNote;
        String inrVal = formatMoney(inrEquiv, "INR", fonts);

        addFxSubRow(table, "Locked FX (ECB):", rateVal, fonts.regular(7.8f, theme.mutedText),
                fonts.regular(7.8f, theme.bodyText), bg, theme.borderColor, 5f, 3f, sidePad);
        addFxSubRow(table, "INR Equivalent:", inrVal, fonts.bold(8.2f, theme.mutedText),
                fonts.bold(8.5f, theme.accentDark), bg, theme.borderColor, 3f, 6f, sidePad);
    }

    private void addFxSubRow(PdfPTable table, String label, String val, Font lFont, Font vFont,
                             Color bg, Color borderColor, float topPad, float botPad, float sidePad) {
        PdfPCell l = new PdfPCell(new Phrase(label, lFont));
        l.setBackgroundColor(bg);
        l.setBorder(Rectangle.NO_BORDER);
        l.setPaddingTop(topPad);
        l.setPaddingBottom(botPad);
        l.setPaddingLeft(sidePad);
        l.setPaddingRight(4f);

        PdfPCell v = new PdfPCell(new Phrase(val, vFont));
        v.setBackgroundColor(bg);
        v.setBorder(Rectangle.NO_BORDER);
        v.setHorizontalAlignment(Element.ALIGN_RIGHT);
        v.setPaddingTop(topPad);
        v.setPaddingBottom(botPad);
        v.setPaddingLeft(4f);
        v.setPaddingRight(sidePad);

        table.addCell(l);
        table.addCell(v);
    }

    private PdfPTable buildSignatureBlock(ThemePalette theme, FontBundle fonts, Image signatureImg, String bizName) {
        PdfPTable container = new PdfPTable(1);
        container.setWidthPercentage(100);

        PdfPCell topSpace = new PdfPCell();
        topSpace.setBorder(Rectangle.NO_BORDER);
        topSpace.setFixedHeight(10f);
        container.addCell(topSpace);

        PdfPCell sigBox = new PdfPCell();
        sigBox.setUseVariableBorders(true);
        sigBox.setBorder(Rectangle.BOX);
        sigBox.setBorderWidth(1f);
        sigBox.setBorderColor(theme.kind == TemplateKind.CLASSIC ? new Color(212, 201, 160) : new Color(203, 213, 225));
        sigBox.setBackgroundColor(Color.WHITE);
        sigBox.setFixedHeight(48f);
        sigBox.setPadding(5f);
        sigBox.setHorizontalAlignment(Element.ALIGN_CENTER);
        sigBox.setVerticalAlignment(Element.ALIGN_MIDDLE);
        if (signatureImg != null) {
            signatureImg.setAlignment(Image.ALIGN_CENTER);
            sigBox.addElement(signatureImg);
        } else {
            sigBox.addElement(new Phrase(" ", fonts.regular(8f, theme.mutedText)));
        }
        container.addCell(sigBox);

        PdfPCell labelCell = new PdfPCell();
        labelCell.setBorder(Rectangle.NO_BORDER);
        labelCell.setPaddingTop(5f);
        labelCell.setPaddingLeft(2f);
        labelCell.setPaddingRight(2f);
        labelCell.setPaddingBottom(2f);
        Paragraph pFor = new Paragraph("For " + bizName, fonts.bold(8.5f, theme.bodyText));
        pFor.setAlignment(Element.ALIGN_CENTER);
        labelCell.addElement(pFor);
        container.addCell(labelCell);

        return container;
    }

    private PdfPTable buildUpiWidgetCard(PdfWriter writer, ThemePalette theme, FontBundle fonts,
                                       String currencyCode, double fxRate, String upiId, String bizName,
                                       double payableNative, String docNum) {
        try {
            boolean isForeign = !"INR".equalsIgnoreCase(currencyCode);
            double payableInr = isForeign ? CurrencyUtil.round2(payableNative * fxRate) : payableNative;

            String encodedPn = URLEncoder.encode(bizName.length() > 80 ? bizName.substring(0, 80) : bizName, StandardCharsets.UTF_8)
                    .replace("+", "%20");
            String encodedTn = URLEncoder.encode("Invoice " + docNum, StandardCharsets.UTF_8)
                    .replace("+", "%20");
            StringBuilder uri = new StringBuilder("upi://pay?pa=").append(upiId)
                    .append("&pn=").append(encodedPn)
                    .append("&cu=INR");
            if (payableInr > 0) {
                uri.append("&am=").append(String.format(Locale.US, "%.2f", payableInr));
            }
            uri.append("&tn=").append(encodedTn);

            Image qrImage = renderVectorQrImage(writer, uri.toString(), 68f);
            if (qrImage == null) return null;

            PdfPTable card = new PdfPTable(1);
            card.setWidthPercentage(100);
            Color cardBg = theme.kind == TemplateKind.CLASSIC ? new Color(254, 252, 245) : Color.WHITE;
            Color cardBorder = theme.kind == TemplateKind.MINIMAL ? new Color(17, 24, 39) : theme.borderColor;
            PdfPCell outer = createCardCell(cardBg, cardBorder, 9f);

            // Header row
            PdfPTable hdr = new PdfPTable(2);
            hdr.setWidthPercentage(100);
            hdr.setWidths(new float[]{54f, 46f});

            PdfPCell hLeft = createDividerCell(new Color(226, 232, 240), 0.7f);
            hLeft.setPaddingBottom(6f);
            Paragraph title = new Paragraph("Scan & Pay via UPI", fonts.bold(9f, new Color(15, 23, 42)));
            hLeft.addElement(title);
            hLeft.addElement(new Paragraph("Zero fee • Instant confirmation", fonts.regular(7f, theme.mutedText)));

            PdfPCell hRight = createDividerCell(new Color(226, 232, 240), 0.7f);
            hRight.setPaddingBottom(6f);
            hRight.setHorizontalAlignment(Element.ALIGN_RIGHT);
            hRight.setVerticalAlignment(Element.ALIGN_MIDDLE);
            Paragraph chips = new Paragraph("GPay • PhonePe • Paytm • BHIM", fonts.bold(7f, theme.accentDark));
            chips.setAlignment(Element.ALIGN_RIGHT);
            hRight.addElement(chips);

            hdr.addCell(hLeft);
            hdr.addCell(hRight);
            outer.addElement(hdr);

            // Body row: QR Left + Details Right
            PdfPTable body = new PdfPTable(2);
            body.setWidthPercentage(100);
            body.setWidths(new float[]{36f, 64f});

            PdfPCell qrCol = new PdfPCell();
            qrCol.setBorder(Rectangle.NO_BORDER);
            qrCol.setPaddingTop(8f);
            qrCol.setPaddingRight(6f);
            qrCol.setHorizontalAlignment(Element.ALIGN_CENTER);

            PdfPTable qrBox = new PdfPTable(1);
            qrBox.setWidthPercentage(92);
            PdfPCell qrFrame = new PdfPCell(qrImage, false);
            qrFrame.setBackgroundColor(Color.WHITE);
            qrFrame.setUseVariableBorders(true);
            qrFrame.setBorder(Rectangle.BOX);
            qrFrame.setBorderWidth(0.8f);
            qrFrame.setBorderColor(new Color(203, 213, 225));
            qrFrame.setPadding(4f);
            qrFrame.setHorizontalAlignment(Element.ALIGN_CENTER);
            qrBox.addCell(qrFrame);
            qrCol.addElement(qrBox);

            Paragraph cap = new Paragraph("Scan with any UPI app", fonts.regular(6.8f, theme.mutedText));
            cap.setAlignment(Element.ALIGN_CENTER);
            cap.setSpacingBefore(3f);
            qrCol.addElement(cap);

            PdfPCell infoCol = new PdfPCell();
            infoCol.setBorder(Rectangle.NO_BORDER);
            infoCol.setPaddingTop(8f);
            infoCol.setPaddingLeft(8f);
            infoCol.setVerticalAlignment(Element.ALIGN_MIDDLE);

            addUpiInfoItem(infoCol, "PAYEE VPA / UPI ID:", upiId, fonts.mono(8f, new Color(15, 23, 42)), fonts, theme);
            addUpiInfoItem(infoCol,
                    isForeign ? "PAYABLE AMOUNT (INR):" : "PAYABLE AMOUNT:",
                    formatMoney(payableInr, "INR", fonts),
                    fonts.bold(10.5f, new Color(5, 150, 105)),
                    fonts, theme);
            if (isForeign) {
                addUpiInfoItem(infoCol,
                        "BILLED EQUIVALENT:",
                        formatMoney(payableNative, currencyCode, fonts) + " @ " + formatFxRateInr(fxRate, fonts),
                        fonts.regular(7.5f, theme.bodyText),
                        fonts, theme);
            }
            addUpiInfoItem(infoCol, "REFERENCE NOTE:", "Invoice " + docNum, fonts.regular(8f, theme.bodyText), fonts, theme);

            body.addCell(qrCol);
            body.addCell(infoCol);
            outer.addElement(body);

            card.addCell(outer);
            return card;
        } catch (Exception ignored) {
            return null;
        }
    }

    private Image renderVectorQrImage(PdfWriter writer, String content, float sizePt) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 1);
        BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints);
        int width = matrix.getWidth();
        int height = matrix.getHeight();
        float cellW = sizePt / width;
        float cellH = sizePt / height;

        PdfContentByte cb = writer.getDirectContent();
        PdfTemplate tpl = cb.createTemplate(sizePt, sizePt);
        tpl.setColorFill(Color.WHITE);
        tpl.rectangle(0, 0, sizePt, sizePt);
        tpl.fill();

        tpl.setColorFill(new Color(15, 23, 42));
        for (int y = 0; y < height; y++) {
            float pdfY = sizePt - (y + 1) * cellH;
            for (int x = 0; x < width; x++) {
                if (matrix.get(x, y)) {
                    tpl.rectangle(x * cellW, pdfY, cellW + 0.05f, cellH + 0.05f);
                }
            }
        }
        tpl.fill();
        return Image.getInstance(tpl);
    }

    private static final Color INVOICEMATE_BRAND_GREEN = new Color(5, 150, 105);   // #059669
    private static final Color INVOICEMATE_FOOTER_MUTED = new Color(100, 116, 139); // #64748B

    private void addFooterSection(Document document, User user, ThemePalette theme, FontBundle fonts,
                                  String bizAddress, String bizPhone, String bizEmail, boolean isEstimate) throws Exception {
        addVerticalSpacer(document, 12f);
        String customFooter = (user != null && user.getFooterText() != null && !user.getFooterText().isBlank())
                ? user.getFooterText().trim()
                : null;

        if (theme.kind == TemplateKind.BUSINESS) {
            PdfPTable footerWrap = new PdfPTable(1);
            footerWrap.setWidthPercentage(100);
            PdfPCell fWrapCell = new PdfPCell();
            fWrapCell.setBackgroundColor(theme.tableHeaderBg);
            fWrapCell.setBorder(Rectangle.NO_BORDER);
            fWrapCell.setPaddingTop(10f);
            fWrapCell.setPaddingBottom(10f);
            fWrapCell.setPaddingLeft(14f);
            fWrapCell.setPaddingRight(14f);

            PdfPTable footer = new PdfPTable(2);
            footer.setWidthPercentage(100);
            footer.setWidths(new float[]{64f, 36f});
            String leftText = joinNonBlank("  •  ", bizPhone, bizEmail, bizAddress);
            PdfPCell left = new PdfPCell(new Phrase(
                    leftText.isBlank() ? (isEstimate ? "Official Estimate Document" : "Authorized Billing Document") : leftText,
                    fonts.regular(7.8f, new Color(148, 163, 184))));
            left.setBackgroundColor(theme.tableHeaderBg);
            left.setBorder(Rectangle.NO_BORDER);
            left.setPadding(0f);
            left.setVerticalAlignment(Element.ALIGN_MIDDLE);

            PdfPCell right = new PdfPCell(new Phrase(customFooter != null ? customFooter : "Thank You For Your Business",
                    fonts.bold(8f, Color.WHITE)));
            right.setBackgroundColor(theme.tableHeaderBg);
            right.setBorder(Rectangle.NO_BORDER);
            right.setPadding(0f);
            right.setHorizontalAlignment(Element.ALIGN_RIGHT);
            right.setVerticalAlignment(Element.ALIGN_MIDDLE);

            footer.addCell(left);
            footer.addCell(right);
            fWrapCell.addElement(footer);
            footerWrap.addCell(fWrapCell);
            document.add(footerWrap);
        } else if (theme.kind == TemplateKind.MODERN) {
            PdfPTable footer = new PdfPTable(1);
            footer.setWidthPercentage(100);
            String msg = customFooter != null ? customFooter
                    : (isEstimate ? "Thank you for your business!" : "Thank you for your business! Please remit payment by the due date.");
            PdfPCell cell = new PdfPCell(new Phrase(msg, fonts.regular(8f, new Color(148, 163, 184))));
            cell.setUseVariableBorders(true);
            cell.setBorder(Rectangle.TOP);
            cell.setBorderWidthTop(0.7f);
            cell.setBorderColorTop(new Color(226, 232, 240));
            cell.setPaddingTop(9f);
            cell.setPaddingBottom(4f);
            cell.setHorizontalAlignment(Element.ALIGN_CENTER);
            footer.addCell(cell);
            document.add(footer);
        } else if (customFooter != null) {
            Paragraph footer = new Paragraph(customFooter, fonts.regular(8f, theme.mutedText));
            footer.setAlignment(Element.ALIGN_CENTER);
            footer.setSpacingAfter(4f);
            document.add(footer);
        }

        // Universal InvoiceMate Branded Watermark Footer across all templates
        appendBrandedFooterBar(document, fonts);
    }

    private void appendBrandedFooterBar(Document document, FontBundle fonts) throws Exception {
        PdfPTable brandBar = new PdfPTable(1);
        brandBar.setWidthPercentage(100);
        brandBar.setSpacingBefore(6f);

        Phrase brandPhrase = new Phrase();
        brandPhrase.add(new Phrase("Powered by ", fonts.regular(8f, INVOICEMATE_FOOTER_MUTED)));
        brandPhrase.add(new Phrase("InvoiceMate", fonts.bold(8.5f, INVOICEMATE_BRAND_GREEN)));

        PdfPCell brandCell = new PdfPCell(brandPhrase);
        brandCell.setUseVariableBorders(true);
        brandCell.setBorder(Rectangle.TOP);
        brandCell.setBorderWidthTop(0.6f);
        brandCell.setBorderColorTop(new Color(209, 250, 229));
        brandCell.setPaddingTop(7f);
        brandCell.setPaddingBottom(2f);
        brandCell.setHorizontalAlignment(Element.ALIGN_CENTER);
        brandBar.addCell(brandCell);
        document.add(brandBar);
    }

    /**
     * Generates a green-and-white A4 Expense Ledger PDF ending with "Powered by InvoiceMate"
     * (InvoiceMate highlighted in emerald green font).
     */
    public byte[] generateExpensesPdf(User user, List<Expense> expenses, String filterSummary) {
        FontBundle fonts = FontBundle.load(false);
        ThemePalette theme = ThemePalette.of(TemplateKind.MODERN);
        String bizName = resolveBusinessName(null, user);
        List<Expense> safeExpenses = expenses != null ? expenses : List.of();
        double totalAmt = safeExpenses.stream().mapToDouble(e -> e.getAmount() != null ? e.getAmount() : 0.0).sum();

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document document = new Document(PageSize.A4, 28f, 28f, 24f, 24f);
            PdfWriter.getInstance(document, out);
            document.open();

            // Branded Forest-Green Banner (#205646)
            PdfPTable banner = new PdfPTable(2);
            banner.setWidthPercentage(100);
            banner.setWidths(new float[]{68f, 32f});
            PdfPCell leftB = new PdfPCell();
            leftB.setBackgroundColor(new Color(32, 86, 70));
            leftB.setBorder(Rectangle.NO_BORDER);
            leftB.setPadding(14f);
            leftB.addElement(new Paragraph("EXPENSE STATEMENT", fonts.bold(15f, Color.WHITE)));
            leftB.addElement(new Paragraph(bizName, fonts.regular(9.5f, new Color(209, 250, 229))));

            PdfPCell rightB = new PdfPCell();
            rightB.setBackgroundColor(new Color(32, 86, 70));
            rightB.setBorder(Rectangle.NO_BORDER);
            rightB.setPadding(14f);
            rightB.setHorizontalAlignment(Element.ALIGN_RIGHT);
            addRightMetaLine(rightB, "Generated: ", formatDate(LocalDate.now()), fonts, new Color(167, 243, 208), Color.WHITE, 8.5f);
            addRightMetaLine(rightB, "Entries: ", String.valueOf(safeExpenses.size()), fonts, new Color(167, 243, 208), Color.WHITE, 8.5f);
            addRightMetaLine(rightB, "Total: ", formatMoney(totalAmt, "INR", fonts), fonts, new Color(167, 243, 208), Color.WHITE, 9.5f);

            banner.addCell(leftB);
            banner.addCell(rightB);
            document.add(banner);

            if (filterSummary != null && !filterSummary.isBlank()) {
                Paragraph meta = new Paragraph(filterSummary, fonts.regular(8.5f, INVOICEMATE_FOOTER_MUTED));
                meta.setSpacingBefore(6f);
                document.add(meta);
            }

            addVerticalSpacer(document, 10f);

            PdfPTable table = new PdfPTable(5);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{14f, 28f, 16f, 24f, 18f});
            table.setHeaderRows(1);

            Color hdrBg = INVOICEMATE_BRAND_GREEN;
            Color altBg = new Color(240, 253, 244);
            Color rowDivider = new Color(226, 232, 240);

            String[] cols = {"DATE", "TITLE / VENDOR", "CATEGORY", "METHOD / NOTES", "AMOUNT (INR)"};
            int[] aligns = {Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_LEFT, Element.ALIGN_RIGHT};
            for (int i = 0; i < cols.length; i++) {
                PdfPCell hc = new PdfPCell(new Phrase(cols[i], fonts.bold(8f, Color.WHITE)));
                hc.setBackgroundColor(hdrBg);
                hc.setBorder(Rectangle.NO_BORDER);
                hc.setPaddingTop(7f);
                hc.setPaddingBottom(7f);
                hc.setPaddingLeft(6f);
                hc.setPaddingRight(6f);
                hc.setHorizontalAlignment(aligns[i]);
                table.addCell(hc);
            }

            if (safeExpenses.isEmpty()) {
                PdfPCell empty = new PdfPCell(new Phrase("No recorded expenses in the selected range.", fonts.italic(9f, theme.mutedText)));
                empty.setColspan(5);
                empty.setPadding(16f);
                empty.setHorizontalAlignment(Element.ALIGN_CENTER);
                empty.setBorderColor(rowDivider);
                table.addCell(empty);
            } else {
                for (int idx = 0; idx < safeExpenses.size(); idx++) {
                    Expense e = safeExpenses.get(idx);
                    Color rowBg = (idx % 2 == 0) ? Color.WHITE : altBg;
                    String noteLine = joinNonBlank(" • ", e.getPaymentMethod(), e.getNotes());
                    if (noteLine.isBlank()) noteLine = "Bank Transfer";
                    double amt = e.getAmount() != null ? e.getAmount() : 0.0;

                    addItemRowCell(table, formatDate(e.getExpenseDate()), fonts.regular(8.5f, theme.bodyText), rowBg, rowDivider, Element.ALIGN_LEFT);
                    addItemRowCell(table, e.getTitle() != null ? e.getTitle() : "Expense", fonts.bold(8.5f, theme.bodyText), rowBg, rowDivider, Element.ALIGN_LEFT);
                    addItemRowCell(table, e.getCategory() != null ? e.getCategory() : "Other", fonts.regular(8f, new Color(6, 95, 70)), rowBg, rowDivider, Element.ALIGN_LEFT);
                    addItemRowCell(table, noteLine, fonts.regular(7.8f, theme.mutedText), rowBg, rowDivider, Element.ALIGN_LEFT);
                    addItemRowCell(table, formatMoney(amt, "INR", fonts), fonts.bold(8.5f, new Color(32, 86, 70)), rowBg, rowDivider, Element.ALIGN_RIGHT);
                }

                PdfPCell totalLabel = new PdfPCell(new Phrase("TOTAL EXPENSES (" + safeExpenses.size() + ")", fonts.bold(9f, new Color(32, 86, 70))));
                totalLabel.setColspan(4);
                totalLabel.setBackgroundColor(new Color(236, 253, 245));
                totalLabel.setBorderColor(new Color(167, 243, 208));
                totalLabel.setPadding(8f);
                table.addCell(totalLabel);

                PdfPCell totalVal = new PdfPCell(new Phrase(formatMoney(totalAmt, "INR", fonts), fonts.bold(9.5f, new Color(32, 86, 70))));
                totalVal.setBackgroundColor(new Color(236, 253, 245));
                totalVal.setBorderColor(new Color(167, 243, 208));
                totalVal.setHorizontalAlignment(Element.ALIGN_RIGHT);
                totalVal.setPadding(8f);
                table.addCell(totalVal);
            }

            document.add(table);
            addVerticalSpacer(document, 10f);
            appendBrandedFooterBar(document, fonts);

            document.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate expense PDF", e);
        }
    }

    private void addItemRowCell(PdfPTable table, String text, Font font, Color bg, Color border, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setBackgroundColor(bg);
        cell.setUseVariableBorders(true);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderWidthBottom(0.6f);
        cell.setBorderColorBottom(border);
        cell.setPaddingTop(8f);
        cell.setPaddingBottom(8f);
        cell.setPaddingLeft(7f);
        cell.setPaddingRight(7f);
        cell.setHorizontalAlignment(align);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        table.addCell(cell);
    }

    private void addSummaryRow(PdfPTable table, String label, String value, Font labelFont, Font valFont,
                               Color bg, Color dividerColor, float paddingV) {
        PdfPCell lCell = new PdfPCell(new Phrase(label, labelFont));
        lCell.setBackgroundColor(bg);
        lCell.setUseVariableBorders(true);
        lCell.setBorder(Rectangle.BOTTOM);
        lCell.setBorderWidthBottom(0.6f);
        lCell.setBorderColorBottom(dividerColor);
        lCell.setPaddingTop(paddingV);
        lCell.setPaddingBottom(paddingV);
        lCell.setPaddingLeft(10f);
        lCell.setPaddingRight(6f);

        PdfPCell vCell = new PdfPCell(new Phrase(value, valFont));
        vCell.setBackgroundColor(bg);
        vCell.setUseVariableBorders(true);
        vCell.setBorder(Rectangle.BOTTOM);
        vCell.setBorderWidthBottom(0.6f);
        vCell.setBorderColorBottom(dividerColor);
        vCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
        vCell.setPaddingTop(paddingV);
        vCell.setPaddingBottom(paddingV);
        vCell.setPaddingLeft(6f);
        vCell.setPaddingRight(10f);

        table.addCell(lCell);
        table.addCell(vCell);
    }

    private void addMinimalMetaCell(PdfPTable table, String label, String val, FontBundle fonts, ThemePalette theme) {
        PdfPCell cell = createDividerCell(theme.borderColor, 0.8f);
        cell.setPaddingTop(4f);
        cell.setPaddingBottom(10f);
        cell.setPaddingRight(6f);
        Paragraph l = new Paragraph(label, fonts.bold(7f, new Color(156, 163, 175)));
        l.setSpacingAfter(3f);
        cell.addElement(l);
        cell.addElement(new Paragraph(val, fonts.bold(9.5f, theme.accent)));
        table.addCell(cell);
    }

    private void addUpiInfoItem(PdfPCell container, String label, String value, Font valFont,
                                FontBundle fonts, ThemePalette theme) {
        Paragraph l = new Paragraph(label, fonts.bold(6.8f, theme.mutedText));
        l.setSpacingAfter(1f);
        container.addElement(l);
        Paragraph v = new Paragraph(value, valFont);
        v.setSpacingAfter(5f);
        container.addElement(v);
    }

    private void addRightMetaLine(PdfPCell container, String label, String value, FontBundle fonts,
                                  Color labelColor, Color valColor, float size) {
        Paragraph p = new Paragraph();
        p.setAlignment(Element.ALIGN_RIGHT);
        if (!label.isEmpty()) {
            p.add(new Phrase(label, fonts.regular(size, labelColor)));
        }
        p.add(new Phrase(value, fonts.bold(size, valColor)));
        p.setSpacingAfter(1.5f);
        container.addElement(p);
    }

    private PdfPCell createDividerCell(Color borderColor, float width) {
        PdfPCell cell = new PdfPCell();
        cell.setUseVariableBorders(true);
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderWidthBottom(width);
        cell.setBorderColorBottom(borderColor);
        cell.setPadding(0f);
        return cell;
    }

    private PdfPCell createCardCell(Color bg, Color borderColor, float padding) {
        PdfPCell cell = new PdfPCell();
        cell.setBackgroundColor(bg);
        cell.setUseVariableBorders(true);
        cell.setBorder(Rectangle.BOX);
        cell.setBorderWidth(1f);
        cell.setBorderColor(borderColor);
        cell.setPadding(padding);
        return cell;
    }

    private void addVerticalSpacer(Document document, float heightPt) throws Exception {
        PdfPTable sp = new PdfPTable(1);
        sp.setWidthPercentage(100);
        PdfPCell c = new PdfPCell();
        c.setBorder(Rectangle.NO_BORDER);
        c.setFixedHeight(heightPt);
        sp.addCell(c);
        document.add(sp);
    }

    private Image loadImage(String primaryPath, String userPath, String userBase64,
                            String subDir, float maxW, float maxH) {
        byte[] bytes = resolveImageBytes(primaryPath, userPath, userBase64, subDir);
        if (bytes == null || bytes.length == 0) return null;
        try {
            Image img = Image.getInstance(bytes);
            img.scaleToFit(maxW, maxH);
            return img;
        } catch (Exception ignored) {
            return null;
        }
    }

    private byte[] resolveImageBytes(String primaryPath, String userPath, String userBase64, String subDir) {
        if (userBase64 != null && !userBase64.isBlank()) {
            try {
                return Base64.getDecoder().decode(userBase64.trim());
            } catch (IllegalArgumentException ignored) {}
        }

        String path = (primaryPath != null && !primaryPath.isBlank()) ? primaryPath.trim() : userPath;
        if (path == null || path.isBlank()) return null;

        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.startsWith("data:image/") && path.contains(",")) {
            try {
                String b64Part = path.substring(path.indexOf(',') + 1).trim();
                return Base64.getDecoder().decode(b64Part);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }

        String prefix = "/uploads/" + subDir + "/";
        if (lower.startsWith(prefix) && !lower.contains("..")) {
            try {
                String fileName = Paths.get(path.substring(prefix.length())).getFileName().toString();
                Path root = Paths.get(uploadDir != null ? uploadDir : "uploads", subDir).toAbsolutePath().normalize();
                Path resolved = root.resolve(fileName).normalize();
                if (resolved.startsWith(root) && Files.isRegularFile(resolved)) {
                    return Files.readAllBytes(resolved);
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private boolean supportsAllChars(FontBundle fonts, String s) {
        if (s == null || fonts == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c) && !fonts.supportsChar(c)) {
                return false;
            }
        }
        return true;
    }

    private String displaySymbol(String currencyCode, FontBundle fonts) {
        String sym = CurrencyUtil.symbolFor(currencyCode);
        return supportsAllChars(fonts, sym) ? sym.trim() : CurrencyUtil.prefixFor(currencyCode, false).trim();
    }

    private String formatMoney(double amount, String currencyCode, FontBundle fonts) {
        String code = CurrencyUtil.normalizeOrDefault(currencyCode);
        String sym = CurrencyUtil.symbolFor(code);
        boolean unicodeSupported = supportsAllChars(fonts, sym);
        return CurrencyUtil.formatAmount(amount, code, unicodeSupported);
    }

    private String formatFxRateInr(double rate, FontBundle fonts) {
        String raw = String.format(Locale.US, "%.4f", Math.max(0.0, rate))
                .replaceAll("0+$", "")
                .replaceAll("\\.$", "");
        if (!raw.contains(".")) {
            raw += ".00";
        } else if (raw.length() - raw.indexOf('.') == 2) {
            raw += "0";
        }
        return displaySymbol("INR", fonts) + raw;
    }

    private String formatDate(LocalDate d) {
        return d == null ? "-" : d.format(DATE_FMT);
    }

    private String spacedLetters(String word) {
        if (word == null) return "";
        return String.join(" ", word.split(""));
    }

    private String joinNonBlank(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p != null && !p.isBlank()) {
                if (!sb.isEmpty()) sb.append(sep);
                sb.append(p.trim());
            }
        }
        return sb.toString();
    }

    private String resolveBusinessName(InvoiceResponse inv, User user) {
        if (inv != null && inv.getBusinessName() != null && !inv.getBusinessName().isBlank()) return inv.getBusinessName().trim();
        if (user != null && user.getBusinessName() != null && !user.getBusinessName().isBlank()) return user.getBusinessName().trim();
        if (user != null && user.getFullName() != null && !user.getFullName().isBlank()) return user.getFullName().trim();
        return "InvoiceMate Business";
    }

    private String resolveBusinessEmail(InvoiceResponse inv, User user) {
        if (inv != null && inv.getBusinessEmail() != null && !inv.getBusinessEmail().isBlank()) return inv.getBusinessEmail().trim();
        if (user != null && user.getBusinessEmail() != null && !user.getBusinessEmail().isBlank()) return user.getBusinessEmail().trim();
        if (user != null && user.getEmail() != null && !user.getEmail().isBlank()) return user.getEmail().trim();
        return "";
    }

    private String resolveBusinessPhone(InvoiceResponse inv, User user) {
        if (inv != null && inv.getBusinessPhone() != null && !inv.getBusinessPhone().isBlank()) return inv.getBusinessPhone().trim();
        if (user != null && user.getBusinessPhone() != null && !user.getBusinessPhone().isBlank()) return user.getBusinessPhone().trim();
        return "";
    }

    private String resolveBusinessAddress(InvoiceResponse inv, User user) {
        if (inv != null && inv.getBusinessAddress() != null && !inv.getBusinessAddress().isBlank()) return inv.getBusinessAddress().trim();
        if (user != null && user.getBusinessAddress() != null && !user.getBusinessAddress().isBlank()) return user.getBusinessAddress().trim();
        return "";
    }
}
