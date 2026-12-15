package com.shixi.controller;

import com.shixi.business.model.ServiceTicketDraft;
import com.shixi.business.service.ServiceTicketDraftService;
import com.shixi.business.service.ServiceTicketService;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.AccessPermission;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 服务台工单：先起草（只读，不落库），员工确认后再提交（写入 MySQL 并进审计）。
 */
@RestController
@RequestMapping("tickets")
@Tag(name = "服务工单", description = "自然语言诉求转结构化工单")
public class ServiceTicketController {

    private final ServiceTicketDraftService draftService;
    private final ServiceTicketService ticketService;
    private final ToolAuditService toolAuditService;

    public ServiceTicketController(
            ServiceTicketDraftService draftService,
            ServiceTicketService ticketService,
            ToolAuditService toolAuditService) {
        this.draftService = draftService;
        this.ticketService = ticketService;
        this.toolAuditService = toolAuditService;
    }

    @PostMapping("/draft")
    @Operation(summary = "起草工单", description = "把自然语言诉求整理成结构化草稿，不产生任何业务写入")
    public ServiceTicketDraft draft(@Valid @RequestBody DraftRequest request) {
        requireSelfService();
        return draftService.draft(request.message());
    }

    @PostMapping
    @Operation(summary = "提交工单", description = "校验字段齐全与数据权限后落库，并记录审计")
    public ServiceTicketService.SubmitTicketResult submit(@RequestBody ServiceTicketDraft ticket) {
        CurrentUser user = requireSelfService();
        if (ticket.employeeId() == null || ticket.employeeId().isBlank() || !user.canAccessEmployee(ticket.employeeId())) {
            throw new ForbiddenException("当前账号无权提交该员工的工单");
        }
        ServiceTicketService.SubmitTicketResult result = ticketService.submit(ticket, user);
        toolAuditService.record(
                "submitServiceTicket",
                "ticket",
                ticket.employeeId(),
                ticket,
                result,
                result.success()
        );
        return result;
    }

    private CurrentUser requireSelfService() {
        CurrentUser user = CurrentUserContext.require();
        if (!user.hasPermission(AccessPermission.EMPLOYEE_SELF_SERVICE)) {
            throw new ForbiddenException("当前账号无权办理员工工单");
        }
        return user;
    }

    public record DraftRequest(
            @NotBlank(message = "message 不能为空")
            @Size(max = 2000, message = "message 不能超过 2000 个字符")
            String message) {
    }
}
