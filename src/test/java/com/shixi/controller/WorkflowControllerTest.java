package com.shixi.controller;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import com.shixi.business.service.EmployeeBusinessService;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.ApiExceptionHandler;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkflowControllerTest {
    private final EmployeeMapper employees = mock(EmployeeMapper.class);
    private final ReimbursementApplicationMapper reimbursements = mock(ReimbursementApplicationMapper.class);
    private final EmployeeBusinessService service = new EmployeeBusinessService(employees,
            mock(LeaveBalanceMapper.class), mock(LeaveApplicationMapper.class), reimbursements,
            mock(com.shixi.business.mapper.ApplicationIdentityLockMapper.class),
            new com.shixi.business.service.ApprovalService(mock(com.shixi.business.mapper.ApprovalMapper.class), employees),
            org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));
    private final ToolAuditService audit = mock(ToolAuditService.class);
    private final Map<String, ReimbursementApplicationEntity> submitted = new HashMap<>();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new WorkflowController(service, audit))
                .setControllerAdvice(new ApiExceptionHandler()).build();
        CurrentUserContext.set(new CurrentUser("U001", "employee", "E001", "员工", "EMPLOYEE"));
        when(employees.selectById("E001")).thenReturn(new EmployeeEntity());
        when(reimbursements.insert(any(ReimbursementApplicationEntity.class))).thenAnswer(invocation -> {
            ReimbursementApplicationEntity application = invocation.getArgument(0);
            submitted.put(application.getApplicationId(), application);
            return 1;
        });
        when(reimbursements.selectById(anyString())).thenAnswer(invocation -> submitted.get(invocation.getArgument(0)));
    }

    @AfterEach
    void clearUser() {
        CurrentUserContext.clear();
    }

    @Test
    void hrCannotAutoApprove() throws Exception {
        CurrentUserContext.set(new CurrentUser("U003", "hr", "E002", "HR", "HR"));
        mvc.perform(post("/workflow/leave").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"autoApprove\":true}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(employees, reimbursements, audit);
    }

    @Test
    void submitsOwnReimbursementAndRecordsAudit() throws Exception {
        mvc.perform(post("/api/workflow/reimbursement").contextPath("/api")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"type":"meal", "amount":120.05, "description":"午餐"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.application.type").value("reimbursement"))
                .andExpect(jsonPath("$.application.employeeId").value("E001"))
                .andExpect(jsonPath("$.application.applicationType").value("MEAL"))
                .andExpect(jsonPath("$.application.amount").value(120.05))
                .andExpect(jsonPath("$.application.status").value("PENDING"));
        verify(audit).record(eq("submitReimbursementApplication"), eq("workflow"), eq("E001"),
                any(), any(), eq(true));
    }

    @Test
    void employeeCannotSubmitForAnotherEmployee() throws Exception {
        mvc.perform(post("/workflow/reimbursement").contentType(MediaType.APPLICATION_JSON).content("""
                        {"employeeId":"E002", "type":"OFFICE", "amount":25, "description":"文具"}
                        """))
                .andExpect(status().isForbidden());
        verifyNoInteractions(employees, reimbursements);
    }

    @Test
    void invalidAmountIsAuditedWithoutCreatingAnApplication() throws Exception {
        mvc.perform(post("/workflow/reimbursement").contentType(MediaType.APPLICATION_JSON).content("""
                        {"type":"TRAVEL", "amount":5.006, "description":"差旅"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.application").doesNotExist());
        verifyNoInteractions(reimbursements);
        verify(audit).record(eq("submitReimbursementApplication"), eq("workflow"), eq("E001"),
                any(), any(), eq(false));
    }

    @Test
    void toolAndFormUseTheSameReimbursementRules() {
        assertFalse(service.applyReimbursement("E001", "INVALID", 80, "差旅", null).success());
        assertFalse(service.applyReimbursement("E001", "MEAL", Double.NaN, "午餐", null).success());
        assertFalse(service.applyReimbursement("E001", "MEAL", 0, "午餐", null).success());
        assertFalse(service.applyReimbursement("E001", "MEAL", 10_000_000_000d, "午餐", null).success());
        assertTrue(submitted.isEmpty());
        assertTrue(service.applyReimbursement("E001", "TRANSPORT", 80.0, "打车", null).success());
    }
}
