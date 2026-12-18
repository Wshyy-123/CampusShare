package org.campus.campussharebackend.controller;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.ApiResponse;
import org.campus.campussharebackend.common.BusinessException;
import org.campus.campussharebackend.common.TimeFormats;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class MemberController {
    private final CurrentUserProvider users;
    private final JdbcTemplate db;
    private final Clock clock;

    public MemberController(CurrentUserProvider users, JdbcTemplate db, @Qualifier("lifecycleClock") Clock clock) {
        this.users = users;
        this.db = db;
        this.clock = clock;
    }

    private long member() {
        var user = users.require();
        if ("RESOURCE_ADMIN".equals(user.role())) throw new BusinessException(403,"FORBIDDEN","请使用学生或教师账号");
        return user.userId();
    }

    @GetMapping("/favorites")
    public ApiResponse<List<String>> favorites() {
        return ApiResponse.ok("OK", db.queryForList(
                "SELECT resource_id FROM resource_favorite WHERE user_id=? ORDER BY saved_at DESC, resource_id", String.class, member()));
    }

    @PutMapping("/favorites/{id}")
    public ApiResponse<Boolean> save(@PathVariable long id) {
        var owner = member();
        if (db.queryForObject("SELECT COUNT(*) FROM resource WHERE id=?",Integer.class,id)==0)
            throw new BusinessException(404,"NOT_FOUND","资源不存在");
        db.update("""
                INSERT INTO resource_favorite(user_id,resource_id,saved_at) VALUES (?,?,?)
                ON DUPLICATE KEY UPDATE saved_at=saved_at
                """,owner,id,TimeFormats.now(clock));
        return ApiResponse.ok("OK",true);
    }

    @DeleteMapping("/favorites/{id}")
    public ApiResponse<Boolean> remove(@PathVariable long id) {
        db.update("DELETE FROM resource_favorite WHERE user_id=? AND resource_id=?",member(),id);
        return ApiResponse.ok("OK",false);
    }

    public record Case(String id,String account,String reservationId,String resource,String reason,
                       LocalDateTime occurredAt,String explanation,String decision,String response,
                       LocalDateTime submittedAt,LocalDateTime reviewedAt,String reviewer) {}
    public record Credit(int score,String grade,int completed,int violations,List<Case> records) {}
    public record Review(String text,Boolean approve) {}

    private List<Case> records(Long owner) {
        return db.query("""
                SELECT v.id,u.account,v.reservation_id,r.name,v.violation_type,v.occurred_at,
                       a.explanation,a.decision,a.response,a.submitted_at,a.reviewed_at,staff.account
                FROM violation_record v JOIN reservation b ON b.id=v.reservation_id AND b.user_id=v.user_id
                JOIN resource r ON r.id=b.resource_id JOIN app_user u ON u.id=v.user_id
                LEFT JOIN credit_appeal a ON a.violation_id=v.id
                LEFT JOIN app_user staff ON staff.id=a.reviewer_id
                WHERE (? IS NULL OR v.user_id=?)
                ORDER BY CASE WHEN a.decision='PENDING' THEN 0 ELSE 1 END,v.occurred_at DESC,v.id DESC
                """, (rs,n)->new Case(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),
                    rs.getString(5),rs.getTimestamp(6).toLocalDateTime(),rs.getString(7),rs.getString(8),rs.getString(9),
                    rs.getTimestamp(10)==null?null:rs.getTimestamp(10).toLocalDateTime(),
                    rs.getTimestamp(11)==null?null:rs.getTimestamp(11).toLocalDateTime(),rs.getString(12)),owner,owner);
    }

    @GetMapping("/credit")
    @Transactional(readOnly=true)
    public ApiResponse<Credit> credit() {
        var owner = member();
        var now = TimeFormats.now(clock);
        var since = now.toLocalDate().minusDays(29).atStartOfDay();
        var changes = db.queryForList("""
                SELECT delta FROM (
                  SELECT v.occurred_at AS moment,-5 AS delta FROM violation_record v
                  JOIN reservation b ON b.id=v.reservation_id AND b.user_id=v.user_id
                  LEFT JOIN credit_appeal a ON a.violation_id=v.id
                  WHERE v.user_id=? AND COALESCE(a.decision,'')!='APPROVED'
                  UNION ALL
                  SELECT MIN(e.occurred_at),1 FROM reservation_event e JOIN reservation b ON b.id=e.reservation_id
                  WHERE b.user_id=? AND e.event_type='COMPLETED'
                  AND NOT EXISTS (SELECT 1 FROM violation_record v WHERE v.reservation_id=b.id)
                  GROUP BY b.id
                ) changes WHERE moment BETWEEN ? AND ? ORDER BY moment,delta
                """,Integer.class,owner,owner,since,now);
        int score=100, violations=0;
        for (int delta:changes) {
            if (delta<0) violations++;
            score=Math.max(0,Math.min(100,score+delta));
        }
        String grade=score>=90?"优秀":score>=80?"良好":score>=60?"一般":"需改善";
        return ApiResponse.ok("OK",new Credit(score,grade,changes.size()-violations,violations,records(owner)));
    }

    private String text(Review input) {
        if (input.text()==null || input.text().isBlank() || input.text().length()>500)
            throw new BusinessException(400,"INVALID_ARGUMENT","请填写 1 至 500 字说明");
        return input.text().strip();
    }

    @PostMapping("/credit/{id}/appeal")
    public ApiResponse<Boolean> appeal(@PathVariable long id,@RequestBody Review input) {
        long owner=member();
        try {
            int count=db.update("""
                    INSERT INTO credit_appeal(violation_id,explanation,submitted_at)
                    SELECT v.id,?,? FROM violation_record v JOIN reservation b ON b.id=v.reservation_id
                    WHERE v.id=? AND v.user_id=? AND b.user_id=?
                    """,text(input),TimeFormats.now(clock),id,owner,owner);
            if (count!=1) throw new BusinessException(404,"NOT_FOUND","未找到本人违规记录");
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(409,"DUPLICATE","这条记录已经申诉过");
        }
        return ApiResponse.ok("OK",true);
    }

    @GetMapping("/admin/credit")
    public ApiResponse<Map<String,Object>> overview() {
        var day=TimeFormats.now(clock).toLocalDate().atStartOfDay();
        var rows=records(null);
        return ApiResponse.ok("OK",Map.of("records",rows,
                "today",db.queryForObject("SELECT COUNT(*) FROM reservation WHERE start_at>=? AND start_at<? AND status!='CANCELLED'",Long.class,day,day.plusDays(1)),
                "inUse",db.queryForObject("SELECT COUNT(*) FROM reservation WHERE status='CHECKED_IN' AND start_at<=? AND end_at>?",Long.class,TimeFormats.now(clock),TimeFormats.now(clock)),
                "enabled",db.queryForObject("SELECT COUNT(*) FROM resource WHERE enabled=TRUE",Long.class)));
    }

    @PostMapping("/admin/credit/{id}/review")
    public ApiResponse<Boolean> review(@PathVariable long id,@RequestBody Review input) {
        if(input.approve()==null) throw new BusinessException(400,"INVALID_ARGUMENT","请选择审核结果");
        int count=db.update("""
                UPDATE credit_appeal SET decision=?,response=?,reviewer_id=?,reviewed_at=?
                WHERE violation_id=? AND decision='PENDING'
                """,input.approve()?"APPROVED":"REJECTED",text(input),users.require().userId(),TimeFormats.now(clock),id);
        if(count!=1) throw new BusinessException(409,"STALE","申诉已处理或不存在，请刷新");
        return ApiResponse.ok("OK",true);
    }
}
