package org.campus.campussharebackend.integration.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.integration.dto.ScheduleExchangeRequest;
import org.campus.campussharebackend.integration.mapper.ScheduleExchangeMapper;
import org.campus.campussharebackend.integration.vo.ScheduleExchangeVO;
import org.campus.campussharebackend.resource.entity.ResourceRecord;
import org.campus.campussharebackend.resource.mapper.ResourceMapper;
import org.campus.campussharebackend.schedule.service.ScheduleService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduleExchangeService {

    private final ScheduleExchangeMapper batches;
    private final ResourceMapper resources;
    private final ScheduleService schedules;
    private final ObjectMapper json;

    public ScheduleExchangeService(ScheduleExchangeMapper batches, ResourceMapper resources,
                                   ScheduleService schedules, ObjectMapper json) {
        this.batches = batches;
        this.resources = resources;
        this.schedules = schedules;
        this.json = json;
    }

    @Transactional
    public ScheduleExchangeVO exchange(ScheduleExchangeRequest request) {
        if (request == null || blank(request.batchId())) {
            throw invalid("batchId 批次号必填");
        }
        String batchId = request.batchId().trim();
        if (batchId.length() > 64) {
            throw invalid("batchId 长度不能超过64");
        }
        if (request.courses() == null || request.courses().isEmpty()) {
            throw invalid("courses 课程列表不能为空");
        }
        String hash = hash(request);
        // Claim the idempotency key before taking resource locks. A concurrent retry
        // waits for the first transaction and then sees its committed result.
        int claimed = batches.insertBatch(batchId, hash, request.courses().size(), LocalDateTime.now());
        if (claimed == 0) {
            String existingHash = batches.findHash(batchId);
            if (!existingHash.equals(hash)) {
                throw new BusinessException(409, "IDEMPOTENCY_CONFLICT",
                        "batchId 已用于不同内容，请更换批次号");
            }
            Integer count = batches.findItemCount(batchId);
            return new ScheduleExchangeVO(batchId, count == null ? 0 : count, true,
                    List.of(), "批次已处理，本次未重复写入");
        }

        List<String> scheduleIds = new ArrayList<>();
        for (int index = 0; index < request.courses().size(); index++) {
            ScheduleExchangeRequest.Course course = request.courses().get(index);
            if (course == null) {
                throw invalid("courses[" + index + "] 课程不能为空");
            }
            scheduleIds.add(writeCourse(index, course));
        }
        return new ScheduleExchangeVO(batchId, scheduleIds.size(), false, scheduleIds,
                "课表写入成功");
    }

    private String writeCourse(int index, ScheduleExchangeRequest.Course course) {
        String prefix = "courses[" + index + "].";
        if (blank(course.unitLabel())) {
            throw invalid(prefix + "unitLabel 教室编号必填");
        }
        if (blank(course.date())) {
            throw invalid(prefix + "date 日期必填");
        }
        LocalDate date;
        try {
            date = LocalDate.parse(course.date().trim());
        } catch (DateTimeParseException exception) {
            throw invalid(prefix + "date 日期格式必须为 yyyy-MM-dd");
        }
        LocalTime start = parseTime(prefix, "startTime", course.startTime());
        LocalTime end = parseTime(prefix, "endTime", course.endTime());
        if (!start.isBefore(end)) {
            throw invalid(prefix + "endTime 时间区间不合法，必须晚于 startTime");
        }
        if (blank(course.courseName())) {
            throw invalid(prefix + "courseName 课程名称必填");
        }
        if (blank(course.teacher())) {
            throw invalid(prefix + "teacher 教师必填");
        }
        List<ResourceRecord> candidates = resources.findByUnitLabel(
                course.unitLabel().trim(), blank(course.location()) ? null : course.location().trim());
        if (candidates.isEmpty()) {
            throw new BusinessException(400, "RESOURCE_NOT_FOUND",
                    prefix + "unitLabel 未找到可用教室: " + course.unitLabel());
        }
        if (candidates.size() > 1) {
            throw new BusinessException(409, "RESOURCE_AMBIGUOUS",
                    prefix + "unitLabel 匹配到多个教室，请补充 location");
        }
        ResourceRecord resource = candidates.get(0);
        String reason = course.courseName().trim() + " / " + course.teacher().trim();
        if (!blank(course.className())) {
            reason += " / " + course.className().trim();
        }
        return schedules.createTeachingBlockInternal(
                resource.getId(), date.atTime(start), date.atTime(end), reason).scheduleId();
    }

    private static LocalTime parseTime(String prefix, String field, String value) {
        if (blank(value)) {
            throw invalid(prefix + field + (field.equals("startTime") ? " 开始时间必填" : " 结束时间必填"));
        }
        try {
            return LocalTime.parse(value.trim());
        } catch (DateTimeParseException exception) {
            throw invalid(prefix + field + " 时间格式必须为 HH:mm");
        }
    }

    private String hash(ScheduleExchangeRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                builder.append(String.format("%02x", item));
            }
            return builder.toString();
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("无法计算课表批次指纹", exception);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(400, "INVALID_ARGUMENT", message);
    }
}
