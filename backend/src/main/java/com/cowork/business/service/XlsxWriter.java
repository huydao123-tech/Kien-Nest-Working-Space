package com.cowork.business.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Ghi file .xlsx tối giản (file zip các file XML) để xuất báo cáo mà không thêm thư viện. Chỉ có chữ và số, không định dạng. */
final class XlsxWriter {

    private static final String HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships";

    private final List<Sheet> sheets = new ArrayList<>();

    static final class Sheet {

        private final String name;
        private final StringBuilder rows = new StringBuilder();
        private int rowNumber;

        private Sheet(String name) {
            this.name = name;
        }

        void row(Object... cells) {
            rowNumber++;
            rows.append("<row r=\"").append(rowNumber).append("\">");
            for (int i = 0; i < cells.length; i++) {
                String ref = (char) ('A' + i) + String.valueOf(rowNumber);
                if (cells[i] instanceof Number number) {
                    rows.append("<c r=\"").append(ref).append("\"><v>").append(number).append("</v></c>");
                } else {
                    rows.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t>").append(escape(String.valueOf(cells[i])))
                            .append("</t></is></c>");
                }
            }
            rows.append("</row>");
        }
    }

    Sheet sheet(String name) {
        Sheet sheet = new Sheet(name);
        sheets.add(sheet);
        return sheet;
    }

    byte[] toBytes() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            StringBuilder types = new StringBuilder(HEADER).append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
                    .append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
                    .append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
                    .append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>");
            StringBuilder workbook = new StringBuilder(HEADER).append("<workbook xmlns=\"").append(MAIN).append("\" xmlns:r=\"").append(REL).append("\"><sheets>");
            StringBuilder relations = new StringBuilder(HEADER).append("<Relationships xmlns=\"").append(PKG_REL).append("\">");
            for (int i = 1; i <= sheets.size(); i++) {
                Sheet sheet = sheets.get(i - 1);
                types.append("<Override PartName=\"/xl/worksheets/sheet").append(i).append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
                workbook.append("<sheet name=\"").append(escape(sheet.name)).append("\" sheetId=\"").append(i).append("\" r:id=\"rId").append(i).append("\"/>");
                relations.append("<Relationship Id=\"rId").append(i).append("\" Type=\"").append(REL).append("/worksheet\" Target=\"worksheets/sheet").append(i).append(".xml\"/>");
                put(zip, "xl/worksheets/sheet" + i + ".xml", HEADER + "<worksheet xmlns=\"" + MAIN + "\"><sheetData>" + sheet.rows + "</sheetData></worksheet>");
            }
            put(zip, "[Content_Types].xml", types.append("</Types>").toString());
            put(zip, "_rels/.rels", HEADER + "<Relationships xmlns=\"" + PKG_REL + "\"><Relationship Id=\"rId1\" Type=\"" + REL + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            put(zip, "xl/workbook.xml", workbook.append("</sheets></workbook>").toString());
            put(zip, "xl/_rels/workbook.xml.rels", relations.append("</Relationships>").toString());
        } catch (IOException e) {
            throw new UncheckedIOException("Không tạo được file Excel", e);
        }
        return out.toByteArray();
    }

    private static void put(ZipOutputStream zip, String path, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
