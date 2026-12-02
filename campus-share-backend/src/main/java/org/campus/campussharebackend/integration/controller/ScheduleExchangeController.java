package org.campus.campussharebackend.integration.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.campus.campussharebackend.common.ApiResponse;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.integration.dto.ScheduleExchangeRequest;
import org.campus.campussharebackend.integration.service.ScheduleExchangeService;
import org.campus.campussharebackend.integration.vo.ScheduleExchangeVO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/integration/schedules")
public class ScheduleExchangeController {

    private final ScheduleExchangeService service;
    private final String apiKey;

    public ScheduleExchangeController(ScheduleExchangeService service,
                                      @Value("${campusshare.integration.api-key}") String apiKey) {
        this.service = service;
        this.apiKey = apiKey;
    }

    @PostMapping
    public ApiResponse<ScheduleExchangeVO> exchange(
            @RequestHeader(name = "X-API-Key", required = false) String providedKey,
            @RequestBody ScheduleExchangeRequest request) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException(503, "INTEGRATION_DISABLED", "课表交换接口尚未配置密钥");
        }
        if (providedKey == null || !MessageDigest.isEqual(
                providedKey.getBytes(StandardCharsets.UTF_8),
                apiKey.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(401, "INVALID_API_KEY", "API Key 缺失或错误");
        }
        return ApiResponse.ok("OK", service.exchange(request));
    }
}
