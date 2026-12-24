package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.LeaveApplicationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface LeaveApplicationMapper extends BaseMapper<LeaveApplicationEntity> {

    @Update("""
            UPDATE leave_applications
            SET status = #{status}, balance_reserved = #{balanceReserved},
                reviewer_id = #{reviewerId}, review_comment = #{comment}, reviewed_at = NOW()
            WHERE application_id = #{applicationId} AND status = 'PENDING'
            """)
    int reviewIfPending(@Param("applicationId") String applicationId,
                        @Param("status") String status,
                        @Param("balanceReserved") boolean balanceReserved,
                        @Param("reviewerId") String reviewerId,
                        @Param("comment") String comment);

    @Select("SELECT * FROM leave_applications WHERE application_id = #{applicationId} FOR UPDATE")
    LeaveApplicationEntity lockById(@Param("applicationId") String applicationId);

    @Select("""
            SELECT * FROM leave_applications
            WHERE employee_id = #{employeeId}
              AND status IN ('PENDING', 'APPROVED')
              AND start_date <= #{endDate}
              AND end_date >= #{startDate}
            ORDER BY apply_date, application_id
            FOR UPDATE
            """)
    List<LeaveApplicationEntity> lockOverlappingActive(@Param("employeeId") String employeeId,
                                                       @Param("startDate") LocalDate startDate,
                                                       @Param("endDate") LocalDate endDate);
}
