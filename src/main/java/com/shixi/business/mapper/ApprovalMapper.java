package com.shixi.business.mapper;

import org.apache.ibatis.annotations.*;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ApprovalMapper {
    record Step(int ordinal, String version, String role, String decision, String reviewerId,
                String reviewerEmployee, String comment, LocalDateTime reviewedAt) {}

    @Select("SELECT manager_id FROM employee_managers WHERE employee_id = #{id}")
    String manager(String id);

    @Select("""
            SELECT step_no, policy_version, required_role, decision, reviewer_id,
                   reviewer_employee, review_comment, reviewed_at
            FROM approval_steps WHERE application_id = #{id} ORDER BY step_no
            """)
    List<Step> steps(String id);

    @Insert("""
            INSERT INTO approval_steps(application_id, step_no, policy_version, required_role)
            VALUES (#{id}, #{step.ordinal}, #{step.version}, #{step.role})
            ON DUPLICATE KEY UPDATE step_no = step_no
            """)
    void append(@Param("id") String id, @Param("step") Step step);

    @Update("""
            UPDATE approval_steps SET decision = #{decision}, reviewer_id = #{userId},
                reviewer_employee = #{employee}, review_comment = #{comment}, reviewed_at = NOW()
            WHERE application_id = #{id} AND step_no = #{ordinal}
              AND required_role = #{role} AND decision IS NULL
            """)
    int decide(@Param("id") String id, @Param("ordinal") int ordinal, @Param("role") String role,
               @Param("decision") String decision, @Param("userId") String userId,
               @Param("employee") String employee, @Param("comment") String comment);
}
