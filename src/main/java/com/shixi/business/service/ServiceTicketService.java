package com.shixi.business.service;

import com.shixi.integration.OutboundEvents;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.entity.ServiceTicketEntity;
import com.shixi.business.model.ServiceTicketDraft;
import com.shixi.business.mapper.ServiceTicketMapper;
import com.shixi.security.CurrentUser;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ServiceTicketService {
    private final OutboundEvents events;

    private final ServiceTicketMapper serviceTicketMapper;
    private final ObjectMapper objectMapper;

    public ServiceTicketService(ServiceTicketMapper serviceTicketMapper, ObjectMapper objectMapper, OutboundEvents events) {
        this.events = events;
        this.serviceTicketMapper = serviceTicketMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public SubmitTicketResult submit(ServiceTicketDraft ticket, CurrentUser user) {
        if (ticket == null) {
            throw new IllegalArgumentException("工单不能为空");
        }
        if (ticket.missingFields() != null && !ticket.missingFields().isEmpty()) {
            throw new IllegalArgumentException("请先补齐工单缺失信息");
        }
        if (!ServiceTicketDraft.STATUS_READY.equals(ticket.status())) {
            throw new IllegalArgumentException("只有待提交状态的工单可以提交服务台");
        }
        if (ticket.ticketId() == null || ticket.ticketId().isBlank()) {
            throw new IllegalArgumentException("工单编号不能为空");
        }
        if (!ticket.ticketId().matches("[a-zA-Z0-9_-]{1,64}") || ticket.priority() == null
                || !ticket.priority().matches("P[0-3]")) {
            throw new IllegalArgumentException("工单编号或优先级无效");
        }
        ServiceTicketEntity existing = serviceTicketMapper.selectById(ticket.ticketId());
        if (existing != null) {
            if (!java.util.Objects.equals(existing.getEmployeeId(), ticket.employeeId())) {
                throw new IllegalStateException("工单编号已使用，请重新起草");
            }
            return alreadySubmitted(ticket, existing.getSubmittedAt());
        }

        LocalDateTime now = LocalDateTime.now();
        ServiceTicketEntity entity = new ServiceTicketEntity(
                ticket.ticketId(),
                blankToNull(ticket.employeeId()),
                ticket.employeeName(),
                ticket.department(),
                ticket.requirementType(),
                ticket.title(),
                ticket.description(),
                ticket.priority(),
                ServiceTicketDraft.STATUS_SUBMITTED,
                ticket.assigneeGroup(),
                ServiceTicketDraftService.detectSla(ticket.priority()),
                toJson(ticket.requiredFields()),
                toJson(ticket.actionItems()),
                user.userId(),
                now,
                parseDateTime(ticket.createdAt(), now)
        );
        try {
            serviceTicketMapper.insert(entity);
        } catch (DuplicateKeyException duplicateKeyException) {
            // The unique ticket id is the idempotency key. A concurrent retry is already complete.
            return alreadySubmitted(ticket, now);
        }

        events.ticket(entity.getTicketId(), entity.getEmployeeId(), "SUBMITTED");
        ServiceTicketDraft submittedTicket = ticket.withStatus(ServiceTicketDraft.STATUS_SUBMITTED);
        return new SubmitTicketResult(
                true,
                "工单已提交至" + ticket.assigneeGroup(),
                submittedTicket,
                now.toString()
        );
    }

    private SubmitTicketResult alreadySubmitted(ServiceTicketDraft ticket, LocalDateTime submittedAt) {
        LocalDateTime effectiveTime = submittedAt == null ? LocalDateTime.now() : submittedAt;
        return new SubmitTicketResult(true, "该工单已提交", ticket.withStatus(ServiceTicketDraft.STATUS_SUBMITTED), effectiveTime.toString());
    }

    private LocalDateTime parseDateTime(String value, LocalDateTime defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (RuntimeException ignored) {
            return defaultValue;
        }
    }

    private String toJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    public record SubmitTicketResult(
            boolean success,
            String message,
            ServiceTicketDraft ticket,
            String submittedAt) {
    }
}
