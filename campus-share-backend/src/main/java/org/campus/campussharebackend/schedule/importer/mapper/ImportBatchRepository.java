package org.campus.campussharebackend.schedule.importer.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ImportBatchRepository {
    String COLUMNS = """
            id, import_type, file_name, config_json, operator_id, operator_name, status,
            success_count, error_count, pending_count, created_at, confirmed_at,
            client_request_id, request_hash, result_json
            """;

    // 唯一键串行化同一管理员的同一提交，重试读取已提交的结果。
    @Insert("""
            INSERT INTO schedule_import_batch
                (import_type, file_name, config_json, operator_id, operator_name, status,
                 created_at, client_request_id, request_hash)
            VALUES
                (#{importType}, #{fileName}, #{configJson}, #{operatorId}, #{operatorName},
                 'CONFIRMED', #{createdAt}, #{clientRequestId}, #{requestHash})
            ON DUPLICATE KEY UPDATE id = id
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void claim(ImportBatchRecord record);

    @Select("SELECT " + COLUMNS + " FROM schedule_import_batch WHERE id = #{id}")
    ImportBatchRecord findById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + """
             FROM schedule_import_batch
             WHERE operator_id = #{operatorId} AND client_request_id = #{clientRequestId}
             FOR UPDATE
            """)
    ImportBatchRecord lockByRequestId(@Param("operatorId") long operatorId,
                                      @Param("clientRequestId") String clientRequestId);

    @Update("""
            UPDATE schedule_import_batch SET success_count = #{successCount}, error_count = #{errorCount},
                pending_count = #{pendingCount}, confirmed_at = #{confirmedAt}, result_json = #{resultJson}
            WHERE id = #{id}
            """)
    int finish(ImportBatchRecord record);
}
