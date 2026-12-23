package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.LeaveApplicationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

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
}
