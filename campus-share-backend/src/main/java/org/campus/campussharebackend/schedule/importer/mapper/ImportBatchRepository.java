package org.campus.campussharebackend.schedule.importer.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ImportBatchRepository {

    @Insert("""
            INSERT INTO schedule_import_batch
                (import_type, file_name, config_json, operator_id, operator_name, status,
                 success_count, error_count, pending_count, created_at, confirmed_at)
            VALUES
                (#{importType}, #{fileName}, #{configJson}, #{operatorId}, #{operatorName}, #{status},
                 #{successCount}, #{errorCount}, #{pendingCount}, #{createdAt}, #{confirmedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(ImportBatchRecord record);

    @Select("""
            SELECT id, import_type, file_name, config_json, operator_id, operator_name, status,
                   success_count, error_count, pending_count, created_at, confirmed_at
            FROM schedule_import_batch
            WHERE id = #{id}
            """)
    ImportBatchRecord findById(@Param("id") long id);

    @Update("""
            UPDATE schedule_import_batch
            SET success_count = #{successCount}, error_count = #{errorCount}, pending_count = #{pendingCount}
            WHERE id = #{id}
            """)
    void updateCounts(ImportBatchRecord record);
}
