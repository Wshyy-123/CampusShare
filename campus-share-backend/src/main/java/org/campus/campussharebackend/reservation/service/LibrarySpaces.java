package org.campus.campussharebackend.reservation.service;

import java.time.*;
import java.util.*;
import org.campus.campussharebackend.common.*;
import org.campus.campussharebackend.reservation.dto.CreateReservationRequest;
import org.campus.campussharebackend.reservation.mapper.ReservationRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LibrarySpaces {
    public record Rule(int minPeople,int capacity,int opens,int closes,int minMinutes,int maxMinutes) {}
    static final Map<String,Rule> rules=Map.of(
        "SEMINAR_2",new Rule(2,4,480,1200,60,180),
        "SEMINAR_3",new Rule(3,4,480,1200,60,180),
        "SEMINAR_6",new Rule(6,8,480,1200,60,180),
        "GROUP_POD",new Rule(2,4,480,1200,60,180),
        "CAREER_ROOM",new Rule(1,1,480,1200,60,120),
        "QUIET_POD",new Rule(1,1,450,1320,30,120));
    public static boolean supports(String type){ return rules.containsKey(type); }
    private final JdbcTemplate db;
    private final ReservationRepository events;
    private final Clock clock;
    public LibrarySpaces(JdbcTemplate db,ReservationRepository events,@Qualifier("lifecycleClock") Clock clock){
        this.db=db; this.events=events; this.clock=clock;
    }
    private static BusinessException fail(String message){
        return new BusinessException(409,"LIBRARY_RULE",message);
    }

    public record Application(Set<Long> people,int required,byte[] image) {}
    public LocalDateTime suspendedUntil(long user){
        var dates=db.queryForList("""
            SELECT v.occurred_at FROM violation_record v LEFT JOIN credit_appeal a ON a.violation_id=v.id
            WHERE v.user_id=? AND v.violation_type='MULTI_NO_SHOW' AND COALESCE(a.decision,'')!='APPROVED'
            ORDER BY v.occurred_at,v.id
            """,LocalDateTime.class,user);
        int groups=dates.size()/3;
        return groups==0?null:dates.get(groups*3-1).plusDays(7);
    }
    Application validate(long owner,String type,CreateReservationRequest request,LocalDateTime start,
                         LocalDateTime end,LocalDateTime now){
        Rule rule=rules.get(type);
        var day=start.toLocalDate().atStartOfDay();
        if(day.isAfter(now.toLocalDate().plusDays(1).atStartOfDay()) || start.isBefore(day.plusMinutes(rule.opens))
                || end.isAfter(day.plusMinutes(rule.closes)) || end.isBefore(start.plusMinutes(rule.minMinutes))
                || end.isAfter(start.plusMinutes(rule.maxMinutes))) throw fail("仅限今明两天，请检查开放时间和预约时长");
        var until=suspendedUntil(owner);
        if(until!=null && now.isBefore(until)) throw fail("多元空间预约已暂停至 "+until.toString().replace('T',' '));
        if(db.queryForObject("""
            SELECT COUNT(*) FROM library_application a JOIN reservation r ON r.id=a.reservation_id
            WHERE r.user_id=? AND r.start_at>=? AND r.start_at<? AND
            (r.status!='CANCELLED' OR r.cancel_reason='NO_SHOW')
            """,Integer.class,owner,day,day.plusDays(1))>0) throw fail("每个使用日只能申请一次多元空间");
        var people=new LinkedHashSet<Long>();
        people.add(owner);
        if(request.attendees()!=null) for(String account:request.attendees()){
            var ids=db.queryForList("SELECT id FROM app_user WHERE account=? AND enabled=1 AND role IN ('STUDENT','TEACHER')",
                    Long.class,account.strip());
            if(ids.size()!=1 || !people.add(ids.getFirst())) throw fail("参与账号无效、重复或包含申请人");
        }
        if(people.size()<rule.minPeople || people.size()>rule.capacity) throw fail("人数含申请人，需 "+rule.minPeople+" 至 "+rule.capacity+" 人");
        byte[] image=null;
        if ("CAREER_ROOM".equals(type)){
            try {
                image=Base64.getDecoder().decode(request.proof()==null?"":request.proof());
                if(image.length<12 || image.length>1024*1024 ||
                        !(image[0]==(byte)0xff && image[1]==(byte)0xd8 || image[0]==(byte)0x89 && image[1]==80))
                    throw new IllegalArgumentException();
                try(var stream=new javax.imageio.stream.MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(image))){
                    var reader=javax.imageio.ImageIO.getImageReaders(stream).next();
                    try {
                        reader.setInput(stream);
                        if((long)reader.getWidth(0)*reader.getHeight(0)>12000000 || reader.read(0)==null)
                            throw new IllegalArgumentException();
                    } finally {reader.dispose();}
                }
            } catch(Exception e){throw fail("请上传有效的面试通知截图（PNG/JPEG，最多 1 MB、1200 万像素）");}
        }
        return new Application(people,rule.minPeople,image);
    }
    void save(long id,Application app){
        db.update("INSERT INTO library_application(reservation_id,required_count,review_state,proof) VALUES (?,?,?,?)",
                id,app.required,app.image==null?"APPROVED":"PENDING",app.image);
        for(long person:app.people) db.update("INSERT INTO library_attendee(reservation_id,user_id) VALUES(?,?)",id,person);
    }

    public record Entry(String id,String resourceId,String name,String type,LocalDateTime begin,LocalDateTime finish,
        String state,String review,String note,int required,int arrived,boolean signed,boolean owner) {}
    public List<Entry> list(long user,boolean admin){
        return db.query("""
            SELECT b.id,b.resource_id,r.name,r.resource_type,b.start_at,b.end_at,b.status,a.review_state,a.review_note,
             a.required_count,(SELECT COUNT(*) FROM library_attendee t WHERE t.reservation_id=b.id AND t.arrived_at IS NOT NULL),
             m.arrived_at,b.user_id FROM library_application a JOIN reservation b ON b.id=a.reservation_id
             JOIN resource r ON r.id=b.resource_id LEFT JOIN library_attendee m ON m.reservation_id=b.id AND m.user_id=?
             WHERE (m.user_id IS NOT NULL AND ?=0) OR (?=1 AND a.review_state='PENDING' AND b.status='RESERVED')
             ORDER BY b.start_at DESC
            """,(rs,n)->new Entry(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),
            rs.getTimestamp(5).toLocalDateTime(),rs.getTimestamp(6).toLocalDateTime(),rs.getString(7),rs.getString(8),
            rs.getString(9),rs.getInt(10),rs.getInt(11),rs.getTimestamp(12)!=null,rs.getLong(13)==user),user,admin?1:0,admin?1:0);
    }
    private record Locked(long owner,long resource,String type,LocalDateTime start,LocalDateTime end,
                          String state,String review,int required,boolean enabled) {}
    private Locked lock(long id){
        var ids=db.queryForList("SELECT resource_id FROM reservation WHERE id=?",Long.class,id);
        if(ids.isEmpty()) throw fail("预约不存在");
        db.queryForObject("SELECT id FROM resource WHERE id=? FOR UPDATE",Long.class,ids.getFirst());
        var rows=db.query("""
            SELECT b.user_id,b.resource_id,r.resource_type,b.start_at,b.end_at,b.status,a.review_state,a.required_count,r.enabled
            FROM reservation b JOIN library_application a ON a.reservation_id=b.id JOIN resource r ON r.id=b.resource_id
            WHERE b.id=? FOR UPDATE
            """,(rs,n)->new Locked(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getTimestamp(4).toLocalDateTime(),
            rs.getTimestamp(5).toLocalDateTime(),rs.getString(6),rs.getString(7),rs.getInt(8),rs.getBoolean(9)),id);
        if(rows.isEmpty()) throw fail("未找到多元空间申请");
        return rows.getFirst();
    }
    @Transactional
    public void review(long id,long admin,boolean approved,String note){
        var r=lock(id);
        var now=TimeFormats.now(clock);
        if(!"PENDING".equals(r.review) || !"RESERVED".equals(r.state) || !now.isBefore(r.start.plusMinutes(15)))
            throw fail("该申请已处理或截止");
        if(note==null || note.isBlank() || note.length()>300) throw fail("请填写审核意见，最多 300 字");
        db.update("UPDATE library_application SET reviewer=?,reviewed_at=?,review_note=?,review_state=?,proof=NULL WHERE reservation_id=?",
                admin,now,note,approved?"APPROVED":"REJECTED",id);
        if(!approved) cancel(id,"REVIEW_REJECTED",now);
    }
    @Transactional
    public void attend(long id,long user,long place,boolean qr){
        var r=lock(id);
        var now=TimeFormats.now(clock);
        if(place!=r.resource || !r.enabled || qr!="QUIET_POD".equals(r.type)) throw fail("地点或签到方式不匹配");
        if(!"APPROVED".equals(r.review) || !"RESERVED".equals(r.state) && !"CHECKED_IN".equals(r.state))
            throw fail("申请未通过或已结束");
        if(now.isBefore(r.start.minusMinutes(15)) || !now.isBefore(r.start.plusMinutes(15))) throw fail("请在开始前后 15 分钟内签到");
        if(db.queryForObject("""
            SELECT COUNT(*) FROM reservation WHERE resource_id=? AND id<>? AND status IN ('RESERVED','CHECKED_IN')
            AND start_at<=? AND end_at>?
            """,Integer.class,place,id,now,now)>0 || db.queryForObject("""
            SELECT COUNT(*) FROM resource_block WHERE resource_id=? AND start_at<=? AND end_at>?
            """,Integer.class,place,now,now)>0) throw fail("当前时段尚有占用");
        if(db.queryForObject("SELECT COUNT(*) FROM library_attendee WHERE reservation_id=? AND user_id=?",Integer.class,id,user)==0)
            throw fail("不在参与名单中");
        if(db.update("UPDATE library_attendee SET arrived_at=? WHERE reservation_id=? AND user_id=? AND arrived_at IS NULL",now,id,user)==0) return;
        events.insertEvent(id,"ARRIVAL",user,now,UUID.randomUUID().toString(),qr?"QR":"CARD_SIMULATION");
        if("RESERVED".equals(r.state) && db.queryForObject("SELECT COUNT(*) FROM library_attendee WHERE reservation_id=? AND arrived_at IS NOT NULL",Integer.class,id)>=r.required){
            db.update("UPDATE reservation SET status='CHECKED_IN',check_in_at=?,updated_at=? WHERE id=?",now,now,id);
            events.insertEvent(id,"CHECKED_IN",user,now,UUID.randomUUID().toString(),"MULTI");
        }
    }
    private void cancel(long id,String reason,LocalDateTime now){
        db.update("UPDATE reservation SET status='CANCELLED',cancel_reason=?,updated_at=? WHERE id=?",reason,now,id);
        db.update("UPDATE library_application SET proof=NULL WHERE reservation_id=?",id);
        events.insertEvent(id,"CANCELLED",null,now,UUID.randomUUID().toString(),reason);
    }
    @Transactional
    public void expire(long id){
        var r=lock(id);
        var now=TimeFormats.now(clock);
        if("CHECKED_IN".equals(r.state) && !now.isBefore(r.end)){
            db.update("UPDATE reservation SET status='COMPLETED',updated_at=? WHERE id=?",now,id);
            events.insertEvent(id,"COMPLETED",null,now,UUID.randomUUID().toString(),"AUTO_END");
        } else if("RESERVED".equals(r.state) && !now.isBefore(r.start.plusMinutes(15))){
            boolean penalize="APPROVED".equals(r.review);
            cancel(id,penalize?"NO_SHOW":"REVIEW_EXPIRED",now);
            if(penalize) db.update("INSERT INTO violation_record(reservation_id,user_id,violation_type,occurred_at) VALUES(?,?,'MULTI_NO_SHOW',?)",id,r.owner,r.start.plusMinutes(15));
        }
    }
}
