package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ReimbursementApplicationMapper extends BaseMapper<ReimbursementApplicationEntity> {

    @Update("UPDATE reimbursement_applications SET status = #{status}, reviewer_id = #{reviewerId}, review_comment = #{comment}, reviewed_at = NOW() WHERE application_id = #{applicationId} AND status = 'PENDING'")
    int reviewIfPending(@Param("applicationId") String applicationId,
                        @Param("status") String status,
                        @Param("reviewerId") String reviewerId,
                        @Param("comment") String comment);

    @Select("SELECT * FROM reimbursement_applications WHERE application_id = #{applicationId} FOR UPDATE")
    ReimbursementApplicationEntity lockById(@Param("applicationId") String applicationId);
}
