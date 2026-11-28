package org.campus.campussharebackend.schedule.importer.controller;

import org.campus.campussharebackend.common.ApiResponse;
import org.campus.campussharebackend.schedule.importer.dto.ImportPreviewRequest;
import org.campus.campussharebackend.schedule.importer.service.ScheduleImportService;
import org.campus.campussharebackend.schedule.importer.vo.ImportBatchVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportConfirmResultVO;
import org.campus.campussharebackend.schedule.importer.vo.ImportPreviewVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminScheduleImportController {

    private final ScheduleImportService importService;

    public AdminScheduleImportController(ScheduleImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/schedule-imports/preview")
    public ApiResponse<ImportPreviewVO> preview(@RequestBody ImportPreviewRequest request) {
        return ApiResponse.ok("课表预览完成", importService.preview(request));
    }

    @PostMapping("/schedule-imports/confirm")
    public ApiResponse<ImportConfirmResultVO> confirm(@RequestBody ImportPreviewRequest request) {
        return ApiResponse.ok("课表导入完成", importService.confirm(request));
    }

    @GetMapping("/schedule-imports/{batchId}")
    public ApiResponse<ImportBatchVO> batch(@PathVariable String batchId) {
        return ApiResponse.ok("导入批次", importService.findBatch(batchId));
    }
}
