package com.shixi.observability.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OperationsMetricsMapper {
    record ToolCount(String name, long total, long successful) {}
    record StatusCount(String status, long total) {}

    @Select("""
            SELECT COALESCE(NULLIF(TRIM(tool_name), ''), 'unknown') AS name,
                   COUNT(*) AS total, SUM(success) AS successful
            FROM tool_call_logs
            WHERE created_at >= #{start} AND created_at < #{end}
              AND (event_type = 'TOOL_INVOCATION' OR event_type IS NULL)
            GROUP BY name
            """)
    List<ToolCount> tools(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT status, COUNT(*) AS total FROM service_tickets
            WHERE (submitted_at >= #{start} AND submitted_at < #{end})
               OR (submitted_at IS NULL AND created_at >= #{start} AND created_at < #{end})
            GROUP BY status
            """)
    List<StatusCount> tickets(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT status, COUNT(*) AS total FROM leave_applications
            WHERE apply_date BETWEEN #{first} AND #{last} GROUP BY status
            UNION ALL
            SELECT status, COUNT(*) AS total FROM reimbursement_applications
            WHERE apply_date BETWEEN #{first} AND #{last} GROUP BY status
            """)
    List<StatusCount> applications(@Param("first") LocalDate first, @Param("last") LocalDate last);
}
