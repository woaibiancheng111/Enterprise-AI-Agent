package com.shixi.business.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.model.ServiceTicketDraft;
import com.shixi.business.entity.ServiceTicketEntity;
import com.shixi.business.mapper.ServiceTicketMapper;
import com.shixi.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class ServiceTicketServiceTest {

    private final ServiceTicketMapper mapper = mock(ServiceTicketMapper.class);
    private final ServiceTicketService service = new ServiceTicketService(mapper, new ObjectMapper(),
            org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));
    private final CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

    @Test
    void repeatedTicketIdReturnsIdempotentSuccess() {
        LocalDateTime submittedAt = LocalDateTime.of(2026, 9, 5, 10, 0);
        when(mapper.selectById("TK-1")).thenReturn(existing(submittedAt));

        ServiceTicketService.SubmitTicketResult result = service.submit(ticket(), user);

        assertTrue(result.success());
        assertEquals("SUBMITTED", result.ticket().status());
        assertEquals(submittedAt.toString(), result.submittedAt());
        verify(mapper, never()).insert(any(ServiceTicketEntity.class));
    }

    @Test
    void duplicateKeyDuringInsertIsAlsoIdempotent() {
        when(mapper.selectById("TK-1")).thenReturn(null);
        doThrow(new DuplicateKeyException("duplicate")).when(mapper).insert(any(ServiceTicketEntity.class));

        ServiceTicketService.SubmitTicketResult result = service.submit(ticket(), user);

        assertTrue(result.success());
        assertEquals("SUBMITTED", result.ticket().status());
    }

    private ServiceTicketDraft ticket() {
        return new ServiceTicketDraft("TK-1", "张三", "E001", "技术部", "办公", "设备申请",
                "申请显示器", "P2", "READY_TO_SUBMIT", "行政服务台", "1 个工作日",
                List.of("设备型号"), List.of(), List.of("提交服务台"), "2026-09-05T09:00:00");
    }

    private ServiceTicketEntity existing(LocalDateTime submittedAt) {
        return new ServiceTicketEntity("TK-1", "E001", "张三", "技术部", "办公", "设备申请",
                "申请显示器", "P2", "SUBMITTED", "行政服务台", "1 个工作日", "[]", "[]", "U001",
                submittedAt, submittedAt);
    }
}
