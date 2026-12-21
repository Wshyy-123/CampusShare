package org.campus.campussharebackend.export;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * 课表与预约记录导出接口（XIA-36 / XIA-38）。位于 /api/v1/admin/** 下，仅资源管理员可访问。
 */
@RestController
@RequestMapping("/api/v1/admin/exports")
public class ExportController {

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping("/reservations")
    public ResponseEntity<byte[]> reservations(
            @RequestParam(defaultValue = "xlsx") String format,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category) {
        return download(exportService.exportReservations(ExportFormat.parse(format), location, date, status, category));
    }

    @GetMapping("/schedules")
    public ResponseEntity<byte[]> schedules(
            @RequestParam(defaultValue = "xlsx") String format,
            @RequestParam(required = false) Long resourceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return download(exportService.exportSchedules(ExportFormat.parse(format), resourceId, date));
    }

    private static ResponseEntity<byte[]> download(ExportFile file) {
        String encoded = URLEncoder.encode(file.filename(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, file.contentType())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(file.content());
    }
}
