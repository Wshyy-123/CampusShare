package org.campus.campussharebackend.integration.mapper;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ScheduleExchangeMapper {

    String findHash(@Param("batchId") String batchId);

    Integer findItemCount(@Param("batchId") String batchId);

    void insertBatch(@Param("batchId") String batchId,
                     @Param("requestHash") String requestHash,
                     @Param("itemCount") int itemCount,
                     @Param("createdAt") LocalDateTime createdAt);
}
