package org.campus.campussharebackend.controller;

import java.time.Clock;
import java.util.*;
import org.campus.campussharebackend.auth.CurrentUserProvider;
import org.campus.campussharebackend.common.*;
import org.campus.campussharebackend.reservation.service.LibrarySpaces;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;

@RestController
@RequestMapping("/api/v1")
public class LibrarySpacesController {
    private final CurrentUserProvider users;
    private final LibrarySpaces service;
    private final JdbcTemplate db;
    private final Clock clock;
    public LibrarySpacesController(CurrentUserProvider users,LibrarySpaces service,JdbcTemplate db,
                                   @Qualifier("lifecycleClock") Clock clock){
        this.users=users; this.service=service; this.db=db; this.clock=clock;
    }
    @GetMapping("/library/spaces")
    public ApiResponse<Map<String,Object>> list(){
        var user=users.require();
        var until=service.suspendedUntil(user.userId());
        return ApiResponse.ok("OK",Map.of("items",service.list(user.userId(),"RESOURCE_ADMIN".equals(user.role())),
            "until",until!=null && until.isAfter(TimeFormats.now(clock))?TimeFormats.format(until):""));
    }
    @GetMapping("/admin/library/spaces/{id}/proof")
    public ApiResponse<String> proof(@PathVariable long id){
        var images=db.queryForList("""
            SELECT a.proof FROM library_application a JOIN reservation r ON r.id=a.reservation_id
            WHERE r.status='RESERVED' AND a.review_state='PENDING' AND a.reservation_id=? AND a.proof IS NOT NULL
            """,byte[].class,id);
        if(images.isEmpty()) throw new BusinessException(404,"NOT_FOUND","凭证已失效");
        var bytes=images.getFirst();
        return ApiResponse.ok("OK","data:image/"+(bytes[0]==(byte)0xff?"jpeg":"png")+";base64,"+Base64.getEncoder().encodeToString(bytes));
    }
    public record Review(Boolean approve,String note){}
    @PostMapping("/admin/library/spaces/{id}/review")
    public ApiResponse<Boolean> review(@PathVariable long id,@RequestBody Review input){
        if(input.approve()==null) throw new BusinessException(400,"INVALID_ARGUMENT","请选择审核结果");
        service.review(id,users.require().userId(),input.approve(),input.note());
        return ApiResponse.ok("OK",true);
    }
    public record Arrival(long resourceId,String source){}
    @PostMapping("/library/spaces/{id}/attend")
    public ApiResponse<Boolean> arrive(@PathVariable long id,@RequestBody Arrival arrival){
        if(!Set.of("QR","CARD_SIMULATION").contains(Objects.toString(arrival.source(),"")))
            throw new BusinessException(400,"INVALID_ARGUMENT","签到来源不正确");
        service.attend(id,users.require().userId(),arrival.resourceId(),"QR".equals(arrival.source()));
        return ApiResponse.ok("OK",true);
    }

    @Scheduled(fixedDelay=30000,initialDelay=30000)
    public void scan(){
        var now=TimeFormats.now(clock);
        db.update("""
            UPDATE library_application SET proof=NULL WHERE proof IS NOT NULL AND reservation_id IN
            (SELECT id FROM reservation WHERE status='CANCELLED')
            """);
        for(long id:db.queryForList("""
            SELECT r.id FROM reservation r JOIN library_application a ON r.id=a.reservation_id
            WHERE (r.status='RESERVED' AND r.start_at<=?) OR (r.status='CHECKED_IN' AND r.end_at<=?)
            """,Long.class,now.minusMinutes(15),now)){
            try {service.expire(id);}
            catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Library application {}",id,e);}
        }
    }
}
