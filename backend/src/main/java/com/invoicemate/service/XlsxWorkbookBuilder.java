package com.invoicemate.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Zero-dependency OOXML (.xlsx) workbook generator styled in InvoiceMate's emerald-green & white palette.
 * Keeps memory minimal for 512MB cloud containers while delivering full Excel formatting,
 * auto-sized columns, frozen headers, currency formatting, and green "Powered by InvoiceMate" footers.
 */
public class XlsxWorkbookBuilder {

    public enum CellKind {
        TEXT,
        DECIMAL,
        INTEGER,
        STATUS
    }

    public record ColumnSpec(String header, CellKind kind, int minWidth) {
        public ColumnSpec(String header, CellKind kind) {
            this(header, kind, 11);
        }
    }

    private XlsxWorkbookBuilder() {}

    public static byte[] buildStyledSheet(
            String sheetName,
            String titleBanner,
            String subtitleBanner,
            List<ColumnSpec> columns,
            List<List<Object>> rows,
            List<Object> totalsRow
    ) {
        String safeSheetName = sanitizeSheetName(sheetName);
        int colCount = Math.max(1, columns.size());
        int[] widths = computeColumnWidths(columns, rows, totalsRow);

        StringBuilder sheetXml = new StringBuilder(16384);
        sheetXml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        sheetXml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        sheetXml.append("<sheetViews><sheetView workbookViewId=\"0\" showGridLines=\"1\">");
        sheetXml.append("<pane ySplit=\"4\" topLeftCell=\"A5\" activePane=\"bottomLeft\" state=\"frozen\"/>");
        sheetXml.append("</sheetView></sheetViews>");
        sheetXml.append("<sheetFormatPr defaultRowHeight=\"20\"/>");

        sheetXml.append("<cols>");
        for (int i = 0; i < colCount; i++) {
            int colIdx = i + 1;
            sheetXml.append("<col min=\"").append(colIdx).append("\" max=\"").append(colIdx)
                    .append("\" width=\"").append(widths[i]).append("\" customWidth=\"1\"/>");
        }
        sheetXml.append("</cols>");

        sheetXml.append("<sheetData>");

        // Row 1: Deep Forest Green Title Banner (#205646)
        int r = 1;
        sheetXml.append("<row r=\"1\" ht=\"28\" customHeight=\"1\">");
        appendInlineTextRowBanner(sheetXml, 1, colCount, 1, titleBanner);
        sheetXml.append("</row>");

        // Row 2: Soft Mint Subtitle Bar (#ECFDF5)
        r = 2;
        sheetXml.append("<row r=\"2\" ht=\"20\" customHeight=\"1\">");
        appendInlineTextRowBanner(sheetXml, 2, colCount, 2, subtitleBanner);
        sheetXml.append("</row>");

        // Row 3: Crisp spacer
        r = 3;
        sheetXml.append("<row r=\"3\" ht=\"8\" customHeight=\"1\">");
        appendSpacerRow(sheetXml, 3, colCount);
        sheetXml.append("</row>");

        // Row 4: Emerald Green Header Row (#059669)
        r = 4;
        sheetXml.append("<row r=\"4\" ht=\"23\" customHeight=\"1\">");
        for (int c = 0; c < colCount; c++) {
            ColumnSpec spec = columns.get(c);
            boolean isNumCol = spec.kind() == CellKind.DECIMAL || spec.kind() == CellKind.INTEGER;
            int headerStyle = isNumCol ? 4 : 3;
            appendInlineStringCell(sheetXml, cellRef(r, c), spec.header(), headerStyle);
        }
        sheetXml.append("</row>");
        int headerRowIndex = 4;

        // Data Rows (Alternating Pure White #FFFFFF & Mint-White #F0FDF4)
        for (int idx = 0; idx < rows.size(); idx++) {
            r++;
            boolean even = (idx % 2 == 0);
            List<Object> rowVals = rows.get(idx);
            sheetXml.append("<row r=\"").append(r).append("\" ht=\"20\" customHeight=\"1\">");
            for (int c = 0; c < colCount; c++) {
                ColumnSpec spec = columns.get(c);
                Object val = (rowVals != null && c < rowVals.size()) ? rowVals.get(c) : "";
                String ref = cellRef(r, c);

                if ((spec.kind() == CellKind.DECIMAL || spec.kind() == CellKind.INTEGER) && val instanceof Number num) {
                    double d = num.doubleValue();
                    if (Double.isNaN(d) || Double.isInfinite(d)) d = 0.0;
                    int style = spec.kind() == CellKind.INTEGER ? (even ? 9 : 10) : (even ? 7 : 8);
                    String formatted = spec.kind() == CellKind.INTEGER
                            ? Long.toString(Math.round(d))
                            : String.format(Locale.US, "%.2f", d);
                    appendNumericCell(sheetXml, ref, formatted, style);
                } else if (spec.kind() == CellKind.STATUS) {
                    String txt = val != null ? String.valueOf(val) : "";
                    int statusStyle = resolveStatusStyle(txt, even);
                    appendInlineStringCell(sheetXml, ref, txt, statusStyle);
                } else {
                    int txtStyle = even ? 5 : 6;
                    appendInlineStringCell(sheetXml, ref, val != null ? String.valueOf(val) : "", txtStyle);
                }
            }
            sheetXml.append("</row>");
        }
        int lastDataRowIndex = Math.max(headerRowIndex, r);

        // Optional Totals Row
        if (totalsRow != null && !totalsRow.isEmpty()) {
            r++;
            sheetXml.append("<row r=\"").append(r).append("\" ht=\"22\" customHeight=\"1\">");
            for (int c = 0; c < colCount; c++) {
                ColumnSpec spec = columns.get(c);
                Object val = c < totalsRow.size() ? totalsRow.get(c) : "";
                String ref = cellRef(r, c);
                if (val instanceof Number num && (spec.kind() == CellKind.DECIMAL || spec.kind() == CellKind.INTEGER)) {
                    double d = num.doubleValue();
                    if (Double.isNaN(d) || Double.isInfinite(d)) d = 0.0;
                    int style = spec.kind() == CellKind.INTEGER ? 15 : 14;
                    String formatted = spec.kind() == CellKind.INTEGER
                            ? Long.toString(Math.round(d))
                            : String.format(Locale.US, "%.2f", d);
                    appendNumericCell(sheetXml, ref, formatted, style);
                } else {
                    appendInlineStringCell(sheetXml, ref, val != null ? String.valueOf(val) : "", 13);
                }
            }
            sheetXml.append("</row>");
        }

        // Blank Spacer before Branded Footer
        r++;
        sheetXml.append("<row r=\"").append(r).append("\" ht=\"10\" customHeight=\"1\">");
        appendSpacerRow(sheetXml, r, colCount);
        sheetXml.append("</row>");

        // Branded Footer Watermark Row ("Powered by " + Green Bold "InvoiceMate")
        r++;
        int footerRowIndex = r;
        sheetXml.append("<row r=\"").append(footerRowIndex).append("\" ht=\"22\" customHeight=\"1\">");
        appendBrandedFooterCell(sheetXml, cellRef(footerRowIndex, 0));
        for (int c = 1; c < colCount; c++) {
            appendEmptyStyledCell(sheetXml, cellRef(footerRowIndex, c), 16);
        }
        sheetXml.append("</row>");

        sheetXml.append("</sheetData>");

        // Enable filter on table header row across data rows
        sheetXml.append("<autoFilter ref=\"A").append(headerRowIndex).append(":")
                .append(cellRef(lastDataRowIndex, colCount - 1)).append("\"/>");

        // Merged ranges for Title Banner, Subtitle Banner, and Branded Footer
        List<String> merges = new ArrayList<>();
        if (colCount > 1) {
            String lastColLetter = colName(colCount - 1);
            merges.add("A1:" + lastColLetter + "1");
            merges.add("A2:" + lastColLetter + "2");
            merges.add("A" + footerRowIndex + ":" + lastColLetter + footerRowIndex);
        }
        if (!merges.isEmpty()) {
            sheetXml.append("<mergeCells count=\"").append(merges.size()).append("\">");
            for (String m : merges) {
                sheetXml.append("<mergeCell ref=\"").append(m).append("\"/>");
            }
            sheetXml.append("</mergeCells>");
        }

        sheetXml.append("<pageSetup orientation=\"landscape\" paperSize=\"9\" fitToWidth=\"1\" fitToHeight=\"0\"/>");
        sheetXml.append("</worksheet>");

        return packageXlsx(safeSheetName, sheetXml.toString());
    }

    private static byte[] packageXlsx(String sheetName, String sheetXml) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(16384);
             ZipOutputStream zos = new ZipOutputStream(baos)) {

            writeZipEntry(zos, "[Content_Types].xml", CONTENT_TYPES_XML);
            writeZipEntry(zos, "_rels/.rels", ROOT_RELS_XML);
            writeZipEntry(zos, "xl/workbook.xml", buildWorkbookXml(sheetName));
            writeZipEntry(zos, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML);
            writeZipEntry(zos, "xl/styles.xml", STYLES_XML);
            writeZipEntry(zos, "xl/worksheets/sheet1.xml", sheetXml);

            zos.finish();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("Failed to build styled Excel workbook", e);
        }
    }

    private static void writeZipEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static void appendInlineTextRowBanner(StringBuilder sb, int rowNum, int colCount, int styleIdx, String text) {
        appendInlineStringCell(sb, cellRef(rowNum, 0), text != null ? text : "", styleIdx);
        for (int c = 1; c < colCount; c++) {
            appendEmptyStyledCell(sb, cellRef(rowNum, c), styleIdx);
        }
    }

    private static void appendSpacerRow(StringBuilder sb, int rowNum, int colCount) {
        for (int c = 0; c < colCount; c++) {
            appendEmptyStyledCell(sb, cellRef(rowNum, c), 17);
        }
    }

    private static void appendInlineStringCell(StringBuilder sb, String ref, String text, int styleIdx) {
        String clean = escapeXml(text);
        sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\" s=\"").append(styleIdx).append("\">");
        sb.append("<is><t xml:space=\"preserve\">").append(clean).append("</t></is></c>");
    }

    private static void appendNumericCell(StringBuilder sb, String ref, String numLiteral, int styleIdx) {
        sb.append("<c r=\"").append(ref).append("\" t=\"n\" s=\"").append(styleIdx).append("\">");
        sb.append("<v>").append(numLiteral).append("</v></c>");
    }

    private static void appendEmptyStyledCell(StringBuilder sb, String ref, int styleIdx) {
        sb.append("<c r=\"").append(ref).append("\" s=\"").append(styleIdx).append("\"/>");
    }

    private static void appendBrandedFooterCell(StringBuilder sb, String ref) {
        sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\" s=\"16\"><is>")
          .append("<r><rPr><sz val=\"10\"/><color rgb=\"FF64748B\"/><rFont val=\"Calibri\"/></rPr><t xml:space=\"preserve\">Powered by </t></r>")
          .append("<r><rPr><b/><sz val=\"10.5\"/><color rgb=\"FF059669\"/><rFont val=\"Calibri\"/></rPr><t>InvoiceMate</t></r>")
          .append("</is></c>");
    }

    private static int resolveStatusStyle(String statusRaw, boolean even) {
        String s = statusRaw.trim().toUpperCase(Locale.ROOT);
        if (s.equals("PAID") || s.equals("HEALTHY") || s.equals("ACCEPTED") || s.equals("CONVERTED")) {
            return 11; // Soft Green Badge
        }
        if (s.equals("OVERDUE") || s.equals("OUT_OF_STOCK") || s.equals("DECLINED")) {
            return 12; // Soft Red Badge
        }
        if (s.equals("PENDING") || s.equals("PARTIALLY_PAID") || s.equals("LOW_STOCK") || s.equals("DRAFT") || s.equals("SENT") || s.equals("CREDITED")) {
            return even ? 18 : 19; // Soft Amber / Slate Badge
        }
        return even ? 5 : 6;
    }

    private static int[] computeColumnWidths(List<ColumnSpec> columns, List<List<Object>> rows, List<Object> totalsRow) {
        int[] widths = new int[columns.size()];
        for (int c = 0; c < columns.size(); c++) {
            ColumnSpec spec = columns.get(c);
            widths[c] = Math.max(spec.minWidth(), (spec.header() != null ? spec.header().length() : 0) + 4);
        }
        if (rows != null) {
            for (List<Object> row : rows) {
                if (row == null) continue;
                for (int c = 0; c < columns.size() && c < row.size(); c++) {
                    Object v = row.get(c);
                    if (v != null) {
                        int len = String.valueOf(v).length() + 3;
                        if (v instanceof Number) len += 4;
                        if (len > widths[c]) widths[c] = len;
                    }
                }
            }
        }
        if (totalsRow != null) {
            for (int c = 0; c < columns.size() && c < totalsRow.size(); c++) {
                Object v = totalsRow.get(c);
                if (v != null) {
                    int len = String.valueOf(v).length() + 5;
                    if (len > widths[c]) widths[c] = len;
                }
            }
        }
        for (int c = 0; c < widths.length; c++) {
            widths[c] = Math.max(10, Math.min(widths[c], 44));
        }
        return widths;
    }

    private static String cellRef(int row1Based, int col0Based) {
        return colName(col0Based) + row1Based;
    }

    private static String colName(int col0Based) {
        StringBuilder sb = new StringBuilder(3);
        int idx = col0Based;
        while (idx >= 0) {
            sb.insert(0, (char) ('A' + (idx % 26)));
            idx = (idx / 26) - 1;
        }
        return sb.toString();
    }

    private static String sanitizeSheetName(String raw) {
        String s = (raw == null || raw.isBlank()) ? "Sheet1" : raw.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        if (s.isEmpty()) s = "Sheet1";
        return s.length() > 31 ? s.substring(0, 31) : s;
    }

    private static String escapeXml(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        StringBuilder out = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '&') out.append("&amp;");
            else if (ch == '<') out.append("&lt;");
            else if (ch == '>') out.append("&gt;");
            else if (ch == '"') out.append("&quot;");
            else if (ch == '\'') out.append("&apos;");
            else if (ch == '\t' || ch == '\n' || ch == '\r' || (ch >= 0x20 && ch <= 0xD7FF) || (ch >= 0xE000 && ch <= 0xFFFD)) {
                out.append(ch);
            }
        }
        return out.toString();
    }

    private static String buildWorkbookXml(String sheetName) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"" + escapeXml(sheetName) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                + "</workbook>";
    }

    private static final String CONTENT_TYPES_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
            + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
            + "</Types>";

    private static final String ROOT_RELS_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
            + "</Relationships>";

    private static final String WORKBOOK_RELS_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
            + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
            + "</Relationships>";

    // Palette aligned with InvoiceMate web UI: Forest Green (#205646), Emerald (#059669), Mint (#ECFDF5 / #F0FDF4), Pure White (#FFFFFF)
    private static final String STYLES_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<numFmts count=\"2\">"
            +   "<numFmt numFmtId=\"164\" formatCode=\"#,##0.00\"/>"
            +   "<numFmt numFmtId=\"165\" formatCode=\"#,##0\"/>"
            + "</numFmts>"
            + "<fonts count=\"9\">"
            +   "<font><sz val=\"10.5\"/><color rgb=\"FF0F172A\"/><name val=\"Calibri\"/></font>"                      // 0: Body slate
            +   "<font><b/><sz val=\"13\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"                     // 1: Title white bold
            +   "<font><sz val=\"9.5\"/><color rgb=\"FF065F46\"/><name val=\"Calibri\"/></font>"                        // 2: Subtitle dark green
            +   "<font><b/><sz val=\"10.5\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>"                   // 3: Table header white bold
            +   "<font><b/><sz val=\"10\"/><color rgb=\"FF166534\"/><name val=\"Calibri\"/></font>"                     // 4: Status Paid green
            +   "<font><b/><sz val=\"10\"/><color rgb=\"FF991B1B\"/><name val=\"Calibri\"/></font>"                     // 5: Status Overdue red
            +   "<font><b/><sz val=\"10\"/><color rgb=\"FF92400E\"/><name val=\"Calibri\"/></font>"                     // 6: Status Pending amber
            +   "<font><b/><sz val=\"10.5\"/><color rgb=\"FF205646\"/><name val=\"Calibri\"/></font>"                   // 7: Totals forest green
            +   "<font><sz val=\"10\"/><color rgb=\"FF64748B\"/><name val=\"Calibri\"/></font>"                         // 8: Footer muted
            + "</fonts>"
            + "<fills count=\"10\">"
            +   "<fill><patternFill patternType=\"none\"/></fill>"                                                         // 0: required
            +   "<fill><patternFill patternType=\"gray125\"/></fill>"                                                      // 1: required
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF205646\"/></patternFill></fill>"              // 2: Forest Green title
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFECFDF5\"/></patternFill></fill>"              // 3: Mint subtitle & totals
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF059669\"/></patternFill></fill>"              // 4: Emerald table header
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFFFFF\"/></patternFill></fill>"              // 5: Pure White even row
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFF0FDF4\"/></patternFill></fill>"              // 6: Whisper Mint odd row
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFDCFCE7\"/></patternFill></fill>"              // 7: Soft Green status
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFEE2E2\"/></patternFill></fill>"              // 8: Soft Red status
            +   "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFEF3C7\"/></patternFill></fill>"              // 9: Soft Amber status
            + "</fills>"
            + "<borders count=\"7\">"
            +   "<border><left/><right/><top/><bottom/><diagonal/></border>"                                             // 0: none
            +   "<border><left/><right/><top/><bottom style=\"thin\"><color rgb=\"FFA7F3D0\"/></bottom><diagonal/></border>" // 1: Mint bottom
            +   "<border><left style=\"thin\"><color rgb=\"FF047857\"/></left><right style=\"thin\"><color rgb=\"FF047857\"/></right><top style=\"thin\"><color rgb=\"FF047857\"/></top><bottom style=\"medium\"><color rgb=\"FF205646\"/></bottom><diagonal/></border>" // 2: Header emerald border
            +   "<border><left style=\"thin\"><color rgb=\"FFE2E8F0\"/></left><right style=\"thin\"><color rgb=\"FFE2E8F0\"/></right><top style=\"thin\"><color rgb=\"FFE2E8F0\"/></top><bottom style=\"thin\"><color rgb=\"FFE2E8F0\"/></bottom><diagonal/></border>" // 3: Grid border
            +   "<border><left style=\"thin\"><color rgb=\"FFA7F3D0\"/></left><right style=\"thin\"><color rgb=\"FFA7F3D0\"/></right><top style=\"thin\"><color rgb=\"FF059669\"/></top><bottom style=\"medium\"><color rgb=\"FF205646\"/></bottom><diagonal/></border>" // 4: Totals border
            +   "<border><left/><right/><top style=\"dashed\"><color rgb=\"FF059669\"/></top><bottom style=\"thin\"><color rgb=\"FFD1FAE5\"/></bottom><diagonal/></border>" // 5: Branded footer top dashed green
            +   "<border><left style=\"thin\"><color rgb=\"FFFDE68A\"/></left><right style=\"thin\"><color rgb=\"FFFDE68A\"/></right><top style=\"thin\"><color rgb=\"FFFDE68A\"/></top><bottom style=\"thin\"><color rgb=\"FFFDE68A\"/></bottom><diagonal/></border>" // 6: Amber status border
            + "</borders>"
            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
            + "<cellXfs count=\"20\">"
            +   "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"5\" borderId=\"3\" xfId=\"0\"/>"                              // 0: Default
            +   "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" indent=\"1\"/></xf>" // 1: Title Banner
            +   "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"3\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" indent=\"1\"/></xf>" // 2: Subtitle Bar
            +   "<xf numFmtId=\"0\" fontId=\"3\" fillId=\"4\" borderId=\"2\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>" // 3: Header Text
            +   "<xf numFmtId=\"0\" fontId=\"3\" fillId=\"4\" borderId=\"2\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\" wrapText=\"1\"/></xf>" // 4: Header Numeric
            +   "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"5\" borderId=\"3\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>" // 5: Even Text
            +   "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"6\" borderId=\"3\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\" wrapText=\"1\"/></xf>" // 6: Odd Text (Mint)
            +   "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"5\" borderId=\"3\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\"/></xf>" // 7: Even Decimal
            +   "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"6\" borderId=\"3\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\"/></xf>" // 8: Odd Decimal (Mint)
            +   "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"5\" borderId=\"3\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\"/></xf>" // 9: Even Int
            +   "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"6\" borderId=\"3\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\"/></xf>" // 10: Odd Int (Mint)
            +   "<xf numFmtId=\"0\" fontId=\"4\" fillId=\"7\" borderId=\"3\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>" // 11: Status Green
            +   "<xf numFmtId=\"0\" fontId=\"5\" fillId=\"8\" borderId=\"3\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>" // 12: Status Red
            +   "<xf numFmtId=\"0\" fontId=\"7\" fillId=\"3\" borderId=\"4\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"center\"/></xf>" // 13: Totals Text
            +   "<xf numFmtId=\"164\" fontId=\"7\" fillId=\"3\" borderId=\"4\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\"/></xf>" // 14: Totals Decimal
            +   "<xf numFmtId=\"165\" fontId=\"7\" fillId=\"3\" borderId=\"4\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"right\" vertical=\"center\"/></xf>" // 15: Totals Int
            +   "<xf numFmtId=\"0\" fontId=\"8\" fillId=\"3\" borderId=\"5\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>" // 16: Branded Footer
            +   "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"5\" borderId=\"0\" xfId=\"0\" applyFill=\"1\"/>"                                                                                                                   // 17: Clean White Spacer
            +   "<xf numFmtId=\"0\" fontId=\"6\" fillId=\"9\" borderId=\"6\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>" // 18: Status Amber Even
            +   "<xf numFmtId=\"0\" fontId=\"6\" fillId=\"9\" borderId=\"6\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>" // 19: Status Amber Odd
            + "</cellXfs>"
            + "</styleSheet>";
}
