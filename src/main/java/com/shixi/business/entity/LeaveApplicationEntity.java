package com.shixi.business.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@TableName("leave_applications")
public class LeaveApplicationEntity {

    @TableId
    private String applicationId;

    private String employeeId;

    private String leaveType;

    private LocalDate startDate;

    private LocalDate endDate;

    private int days;

    private String reason;

    private String status;

    private LocalDate applyDate;

    private String reviewerId;

    private String reviewComment;

    private LocalDateTime reviewedAt;

    @Getter(AccessLevel.NONE)
    private Boolean balanceReserved;

    public LeaveApplicationEntity(String applicationId, String employeeId, String leaveType,
                                  LocalDate startDate, LocalDate endDate, int days, String reason,
                                  String status, LocalDate applyDate, String reviewerId,
                                  String reviewComment, LocalDateTime reviewedAt) {
        this(applicationId, employeeId, leaveType, startDate, endDate, days, reason,
                status, applyDate, reviewerId, reviewComment, reviewedAt, null);
    }

    public boolean isBalanceReserved() {
        if (balanceReserved != null) {
            return balanceReserved;
        }
        // Submission-time reservation and the 12-hex-digit IDs shipped together in 9e8bf59.
        return !"PERSONAL".equals(leaveType) && !"REJECTED".equals(status)
                && applicationId != null && applicationId.matches("L[0-9A-F]{12}");
    }
}
