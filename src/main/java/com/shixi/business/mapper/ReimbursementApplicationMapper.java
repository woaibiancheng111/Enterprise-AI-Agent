package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReimbursementApplicationMapper extends BaseMapper<ReimbursementApplicationEntity> {
    @Select("SELECT * FROM reimbursement_applications WHERE application_id = #{id} FOR UPDATE")
    ReimbursementApplicationEntity selectForReview(@Param("id") String applicationId);
}
