package com.shixi.business.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;

/**
 * 请假和报销的业务身份。确认令牌只保证同一张卡片执行一次；
 * 两张卡片若指向同一占用，只能留下一张仍有效的申请。
 * 请假按员工的日期重叠判断；报销按员工、类型、金额和说明判断。
 */
public final class ApplicationIdentity {
    public static final String LEAVE = "LEAVE";
    public static final String REIMBURSEMENT = "REIMBURSEMENT";
    public static final String REIMBURSEMENT_INVOICE = "REIMBURSEMENT_INVOICE";

    private static final char SEP = '\u001f';

    private ApplicationIdentity() {
    }

    public static String leaveKey(String employeeId, String leaveType, LocalDate startDate, LocalDate endDate) {
        return sha256(employeeId + SEP + leaveType + SEP + startDate + SEP + endDate);
    }

    public static String reimbursementKey(String employeeId, String type, BigDecimal amount, String description) {
        return sha256(employeeId + SEP + type + SEP + amount.setScale(2).toPlainString() + SEP + description);
    }

    public static String invoiceKey(String employeeId, String invoiceNumber) {
        return sha256(employeeId + SEP + invoiceNumber);
    }

    public static String duplicateLeaveMessage(String applicationId, String status) {
        return "已有日期重叠的请假申请 " + applicationId + "（" + statusLabel(status) + "），请查看该申请，无需重复提交。";
    }

    public static String duplicateReimbursementMessage(String applicationId, String status) {
        return "已有相同的报销申请 " + applicationId + "（" + statusLabel(status)
                + "）。若这是另一笔真实费用，请在说明中写明区别，例如所属月份，再重新提交。";
    }

    public static String duplicateInvoiceMessage(String applicationId, String status) {
        return "发票号码已用于报销申请 " + applicationId + "（" + statusLabel(status) + "），请查看该申请，无需重复提交。";
    }

    public static String statusLabel(String status) {
        if ("APPROVED".equals(status)) {
            return "已通过";
        }
        if ("REJECTED".equals(status)) {
            return "已驳回";
        }
        return "待审批";
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("无法计算申请身份", e);
        }
    }
}
