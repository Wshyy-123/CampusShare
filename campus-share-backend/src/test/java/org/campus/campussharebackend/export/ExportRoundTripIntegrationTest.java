package org.campus.campussharebackend.export;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.campus.campussharebackend.support.BookingClockTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WithMockUser(username="admin01", roles="RESOURCE_ADMIN")
class ExportRoundTripIntegrationTest extends BookingClockTestBase {
    @Test void importedNotesRoundTripAcrossBothFormatsWithoutPrefixesOrDuplicateBlocks() throws Exception {
        var notes = List.of("普通课程", "教学占用｜字面前缀", "=1+1", "含逗号,引号\"及\r\n换行", "");
        var completeFile = new ArrayList<List<String>>();
        for (int index = 0; index < notes.size(); index++) {
            var start = tomorrowAt(9 + index, 0);
            completeFile.add(List.of("201", start.toLocalDate().toString(),
                    start.toLocalTime().toString(), start.plusHours(1).toLocalTime().toString(), notes.get(index)));
            confirm("first-" + index, completeFile);
            for (String format : List.of("csv", "xlsx")) {
                var exported = exportRows(format, start);
                assertThat(exported.get(index).get(4).strip()).isEqualTo(notes.get(index));
                var result = confirm(format + "-" + index, exported);
                assertThat(result.path("duplicateCount").asInt()).isEqualTo(index + 1);
                assertThat(result.path("errorCount").asInt()).isZero();
                assertThat(result.path("pendingCount").asInt()).isZero();
            }
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM resource_block", Integer.class)).isEqualTo(index + 1);
        }
    }

    @Test void manualNotesAreNotMistakenForInternalEnvelopes() throws Exception {
        var start = tomorrowAt(10, 0);
        jdbcTemplate.update("INSERT INTO resource_block(resource_id,block_type,start_at,end_at,reason) VALUES(201,'TEACHING',?,?,?)",
                start, start.plusHours(1), "教学占用｜手工说明");
        for (String format : List.of("csv", "xlsx")) {
            var rows = exportRows(format, start);
            assertThat(rows.getFirst().get(4)).isEqualTo("教学占用｜手工说明");
            var result = confirm("manual-" + format, rows);
            assertThat(result.path("successCount").asInt()).isEqualTo(format.equals("csv") ? 1 : 0);
            assertThat(result.path("duplicateCount").asInt()).isEqualTo(format.equals("csv") ? 0 : 1);
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM resource_block", Integer.class)).isEqualTo(1);
        }
    }

    @Test void crossDayDatesAndSubMinutePrecisionSurviveBothFormats() throws Exception {
        var start = tomorrowAt(22, 0).plusSeconds(12).plusNanos(123_000_000);
        var end = start.toLocalDate().plusDays(1).atTime(1, 0, 45, 456_000_000);
        confirm("night-first", List.of(List.of("201", start.toLocalDate().toString(), iso(start), iso(end), "夜间课程")));
        for (String format : List.of("csv", "xlsx")) {
            var rows = exportRows(format, start);
            assertThat(rows.getFirst().get(2)).isEqualTo(iso(start));
            assertThat(rows.getFirst().get(3)).isEqualTo(iso(end));
            var result = confirm("night-" + format, rows);
            assertThat(result.path("duplicateCount").asInt()).isEqualTo(1);
            assertThat(result.path("errorCount").asInt()).isZero();
        }
    }

    @Test void csvFormulaMarkersAreQuotedTextAndXlsxCellsRemainStrings() throws Exception {
        var values = List.of("=1+1", "+1+1", "-1+1", "@SUM(1;1)", "  =1+1", "\t=1+1", "\r=1+1", "\n=1+1", "＝1+1");
        for (String value : values) {
            byte[] csv = TabularExportWriter.csv(List.of("内容"), List.of(List.of(value)));
            assertThat(readCsv(csv).get(1).getFirst()).isEqualTo("\t" + value);
            assertThat(new String(csv, StandardCharsets.UTF_8)).contains("\r\n\"\t");
            try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(TabularExportWriter.xlsx("测试", List.of("内容"), List.of(List.of(value)))))) {
                var cell = workbook.getSheetAt(0).getRow(1).getCell(0);
                assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                assertThat(cell.getStringCellValue()).isEqualTo(value);
            }
        }
        String largeId = "9007199254740993";
        assertThat(readCsv(TabularExportWriter.csv(List.of("编号"), List.of(List.of(largeId)))).get(1).getFirst()).isEqualTo(largeId);
    }

    private com.fasterxml.jackson.databind.JsonNode confirm(String key, List<List<String>> rows) throws Exception {
        List<Map<String,Object>> input = new ArrayList<>();
        for (var row : rows) input.add(Map.of("rowNumber", input.size()+2, "resourceId", row.get(0), "date", row.get(1),
                "startTime", row.get(2), "endTime", row.get(3), "note", row.get(4)));
        var payload = Map.of("importType", "DATE", "fileName", "roundtrip.csv", "clientRequestId", key, "rows", input);
        var response = mockMvc.perform(post("/api/v1/admin/schedule-imports/confirm").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk()).andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsString()).path("data");
    }

    private List<List<String>> exportRows(String format, LocalDateTime start) throws Exception {
        byte[] bytes = mockMvc.perform(get("/api/v1/admin/exports/schedules").param("format", format)
                .param("date", start.toLocalDate().toString())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        if (format.equals("csv")) {
            var records = readCsv(bytes);
            return records.subList(1, records.size());
        }
        var rows = new ArrayList<List<String>>();
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheetAt(0);
            for (int r=1; r<=sheet.getLastRowNum(); r++) {
                var cells = new ArrayList<String>();
                for (int c=0; c<5; c++) {
                    var cell = sheet.getRow(r).getCell(c);
                    assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                    cells.add(cell.getStringCellValue());
                }
                rows.add(cells);
            }
        }
        return rows;
    }

    // Independent RFC-style reader: exercises actual CSV quoting and embedded newlines.
    private static List<List<String>> readCsv(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8).replaceFirst("^\\uFEFF", "");
        var rows = new ArrayList<List<String>>(); var row = new ArrayList<String>();
        var field = new StringBuilder(); boolean quoted = false;
        for (int i=0; i<text.length(); i++) {
            char c=text.charAt(i);
            if (c=='"') {
                if (quoted && i+1<text.length() && text.charAt(i+1)=='"') { field.append('"'); i++; }
                else quoted=!quoted;
            } else if (!quoted && (c==',' || c=='\r' || c=='\n')) {
                row.add(field.toString()); field.setLength(0);
                if (c!=',') { rows.add(row); row=new ArrayList<>(); if(c=='\r' && i+1<text.length() && text.charAt(i+1)=='\n') i++; }
            } else field.append(c);
        }
        return rows;
    }
}
