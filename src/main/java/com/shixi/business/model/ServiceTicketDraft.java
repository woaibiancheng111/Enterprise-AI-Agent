package com.shixi.business.model;

import java.util.List;

/**
 * 服务台工单草稿。
 *
 * 由 {@code ServiceTicketDraftService} 从员工的自然语言诉求中整理出来，
 * 员工确认后才由 {@code ServiceTicketService} 落库。草稿本身不产生任何业务写入。
 */
public record ServiceTicketDraft(
        String ticketId,
        String employeeName,
        String employeeId,
        String department,
        String requirementType,
        String title,
        String description,
        String priority,
        String status,
        String assigneeGroup,
        String sla,
        List<String> requiredFields,
        List<String> missingFields,
        List<String> actionItems,
        String createdAt) {

    /** 字段齐全，员工确认后即可提交服务台。 */
    public static final String STATUS_READY = "READY_TO_SUBMIT";

    /** 还缺必要字段，需要员工补充后重新起草。 */
    public static final String STATUS_NEED_MORE_INFO = "NEED_MORE_INFO";

    /** 已落库到服务台。 */
    public static final String STATUS_SUBMITTED = "SUBMITTED";

    public ServiceTicketDraft {
        requiredFields = requiredFields == null ? List.of() : List.copyOf(requiredFields);
        missingFields = missingFields == null ? List.of() : List.copyOf(missingFields);
        actionItems = actionItems == null ? List.of() : List.copyOf(actionItems);
    }

    public ServiceTicketDraft withStatus(String newStatus) {
        return new ServiceTicketDraft(
                ticketId,
                employeeName,
                employeeId,
                department,
                requirementType,
                title,
                description,
                priority,
                newStatus,
                assigneeGroup,
                sla,
                requiredFields,
                STATUS_SUBMITTED.equals(newStatus) ? List.of() : missingFields,
                actionItems,
                createdAt
        );
    }
}
