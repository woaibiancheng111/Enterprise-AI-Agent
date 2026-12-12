package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.LeaveBalanceEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface LeaveBalanceMapper extends BaseMapper<LeaveBalanceEntity> {
    @Update("""
            UPDATE leave_balances SET
              annual_leave = annual_leave - CASE WHEN #{type} = 'ANNUAL' THEN #{days} ELSE 0 END,
              sick_leave = sick_leave - CASE WHEN #{type} = 'SICK' THEN #{days} ELSE 0 END,
              marriage_leave = marriage_leave - CASE WHEN #{type} = 'MARRIAGE' THEN #{days} ELSE 0 END,
              maternity_leave = maternity_leave - CASE WHEN #{type} = 'MATERNITY' THEN #{days} ELSE 0 END
            WHERE employee_id = #{employeeId} AND #{days} > 0 AND
              CASE #{type}
                WHEN 'ANNUAL' THEN annual_leave WHEN 'SICK' THEN sick_leave
                WHEN 'MARRIAGE' THEN marriage_leave WHEN 'MATERNITY' THEN maternity_leave
                ELSE -1
              END >= #{days}
            """)
    int deductIfAvailable(@Param("employeeId") String employeeId,
                          @Param("type") String leaveType, @Param("days") int days);
}
