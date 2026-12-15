package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.LeaveBalanceEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface LeaveBalanceMapper extends BaseMapper<LeaveBalanceEntity> {

    @Update({"<script>",
            "UPDATE leave_balances SET",
            "<choose>",
            "<when test='leaveType == \"ANNUAL\"'>annual_leave = annual_leave - #{days}</when>",
            "<when test='leaveType == \"SICK\"'>sick_leave = sick_leave - #{days}</when>",
            "<when test='leaveType == \"MARRIAGE\"'>marriage_leave = marriage_leave - #{days}</when>",
            "<when test='leaveType == \"MATERNITY\"'>maternity_leave = maternity_leave - #{days}</when>",
            "</choose>",
            "WHERE employee_id = #{employeeId}",
            "<choose>",
            "<when test='leaveType == \"ANNUAL\"'>AND annual_leave &gt;= #{days}</when>",
            "<when test='leaveType == \"SICK\"'>AND sick_leave &gt;= #{days}</when>",
            "<when test='leaveType == \"MARRIAGE\"'>AND marriage_leave &gt;= #{days}</when>",
            "<when test='leaveType == \"MATERNITY\"'>AND maternity_leave &gt;= #{days}</when>",
            "</choose>",
            "</script>"})
    int reserve(@Param("employeeId") String employeeId,
                @Param("leaveType") String leaveType,
                @Param("days") int days);

    @Update({"<script>",
            "UPDATE leave_balances SET",
            "<choose>",
            "<when test='leaveType == \"ANNUAL\"'>annual_leave = annual_leave + #{days}</when>",
            "<when test='leaveType == \"SICK\"'>sick_leave = sick_leave + #{days}</when>",
            "<when test='leaveType == \"MARRIAGE\"'>marriage_leave = marriage_leave + #{days}</when>",
            "<when test='leaveType == \"MATERNITY\"'>maternity_leave = maternity_leave + #{days}</when>",
            "</choose>",
            "WHERE employee_id = #{employeeId}",
            "</script>"})
    int release(@Param("employeeId") String employeeId,
                @Param("leaveType") String leaveType,
                @Param("days") int days);
}
