package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.LeaveApplicationEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LeaveApplicationMapper extends BaseMapper<LeaveApplicationEntity> {
    @Select("SELECT * FROM leave_applications WHERE application_id = #{id} FOR UPDATE")
    LeaveApplicationEntity selectForReview(@Param("id") String applicationId);
}
