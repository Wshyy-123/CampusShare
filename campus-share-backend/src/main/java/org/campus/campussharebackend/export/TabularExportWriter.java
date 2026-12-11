package org.campus.campussharebackend.export;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 表格导出写入器：CSV 带 UTF-8 BOM 与 CRLF，Excel 使用 POI，所有单元格按字符串写入，
 * 避免预约号/资源编号被 Excel 转成数字或科学计数法（XIA-37）。
 */
public final class TabularExportWriter {

    private static final String LINE_SEPARATOR = "\r\n";

    private TabularExportWriter() {
    }

    public static byte[] csv(List<String> headers, List<List<String>> rows) {
        StringBuilder builder = new StringBuilder("\uFEFF");
        appendCsvLine(builder, headers);
        for (List<String> row : rows) {
            appendCsvLine(builder, row);
        }
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] xlsx(String sheetName, List<String> headers, List<List<String>> rows) {
        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet(sheetName);
            CellStyle headerStyle = workbook.createCellStyle();
            Font bold = workbook.createFont();
            bold.setBold(true);
            headerStyle.setFont(bold);

            Row headerRow = sheet.createRow(0);
            for (int index = 0; index < headers.size(); index++) {
                Cell cell = headerRow.createCell(index);
                cell.setCellValue(headers.get(index));
                cell.setCellStyle(headerStyle);
            }

            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                Row row = sheet.createRow(rowIndex + 1);
                List<String> values = rows.get(rowIndex);
                for (int column = 0; column < headers.size(); column++) {
                    String value = column < values.size() ? values.get(column) : "";
                    row.createCell(column).setCellValue(value == null ? "" : value);
                }
            }

            for (int column = 0; column < headers.size(); column++) {
                sheet.setColumnWidth(column, 20 * 256);
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("生成 Excel 失败", exception);
        }
    }

    private static void appendCsvLine(StringBuilder builder, List<String> values) {
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                builder.append(',');
            }
            builder.append(escape(values.get(index)));
        }
        builder.append(LINE_SEPARATOR);
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        // Quoted TAB forces spreadsheet text. Import normalization strips this
        // presentation prefix, preserving round-trip notes (including '=...').
        String leading = value.stripLeading();
        boolean formula = (!leading.isEmpty() && "=+-@＝＋－＠".indexOf(leading.charAt(0)) >= 0)
                || (!value.isEmpty() && "\t\r\n".indexOf(value.charAt(0)) >= 0);
        if (formula) value = "\t" + value;
        boolean needsQuote = formula || value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!needsQuote) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }
}
