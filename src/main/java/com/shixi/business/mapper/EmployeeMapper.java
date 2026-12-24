package com.shixi.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shixi.business.entity.EmployeeEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface EmployeeMapper extends BaseMapper<EmployeeEntity> {

    @Select("SELECT employee_id FROM employees WHERE employee_id = #{employeeId} FOR UPDATE")
    String lockEmployeeId(@Param("employeeId") String employeeId);
}
