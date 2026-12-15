package com.shixi.business.service;

import com.shixi.business.model.ServiceTicketDraft;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 工单起草：模型只负责抽字段，优先级/SLA/受理组这些企业规则由代码兜底，
 * 模型挂掉时整条入口仍然可用。
 */
class ServiceTicketDraftServiceTest {

    private final ChatClient chatClient = mock(ChatClient.class);
    private final ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
    private final ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);
    private ServiceTicketDraftService service;

    @BeforeEach
    void setUp() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);

        service = new ServiceTicketDraftService(builder);
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
    }

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void rejectsBlankMessage() {
        assertThrows(IllegalArgumentException.class, () -> service.draft("  "));
    }

    @Test
    void fallsBackToRulesWhenModelFails() {
        when(callSpec.entity(ServiceTicketDraftService.ExtractedFields.class))
                .thenThrow(new RuntimeException("DashScope 不可用"));

        ServiceTicketDraft draft = service.draft("我想申请一台新鼠标");

        assertEquals("办公用品申领", draft.requirementType());
        assertEquals("行政服务台", draft.assigneeGroup());
        assertEquals("P3", draft.priority());
        // 兜底时不臆造"字段已齐全"，必填字段全部标为缺失，防止直接落库
        assertEquals(draft.requiredFields(), draft.missingFields());
        assertEquals(ServiceTicketDraft.STATUS_NEED_MORE_INFO, draft.status());
        assertTrue(draft.ticketId().startsWith("TK-OFFICE-"));
    }

    @Test
    void marksDraftReadyWhenModelReportsNoMissingFields() {
        when(callSpec.entity(ServiceTicketDraftService.ExtractedFields.class))
                .thenReturn(new ServiceTicketDraftService.ExtractedFields(
                        "请假处理", "年假申请工单", "5 月 12 日起请 3 天年假", "P2",
                        List.of("假期类型", "开始日期", "天数"), List.of(), List.of("校验余额", "生成申请")));

        ServiceTicketDraft draft = service.draft("我想 5 月 12 日起请 3 天年假");

        assertEquals(ServiceTicketDraft.STATUS_READY, draft.status());
        assertEquals("HR 服务台", draft.assigneeGroup());
        assertEquals("1 个工作日内响应", draft.sla());
        assertEquals("张三", draft.employeeName());
        assertEquals("E001", draft.employeeId());
    }

    @Test
    void normalizesInvalidPriorityFromModel() {
        when(callSpec.entity(ServiceTicketDraftService.ExtractedFields.class))
                .thenReturn(new ServiceTicketDraftService.ExtractedFields(
                        "行政咨询", "咨询", "描述", "非常紧急", List.of("诉求说明"), List.of("诉求说明"), List.of()));

        ServiceTicketDraft draft = service.draft("这个事情很紧急，必须马上处理");

        assertEquals("P1", draft.priority());
        assertEquals("4 小时内响应", draft.sla());
    }

    @Test
    void reusesTicketIdMentionedInMessage() {
        when(callSpec.entity(ServiceTicketDraftService.ExtractedFields.class))
                .thenReturn(new ServiceTicketDraftService.ExtractedFields(
                        "报销异常", "报销跟进", "描述", "P2", List.of("金额"), List.of(), List.of()));

        ServiceTicketDraft draft = service.draft("工单 TK-REIM-20260512-A1B2C3 到哪一步了");

        assertEquals("TK-REIM-20260512-A1B2C3", draft.ticketId());
    }

    @Test
    void submittedDraftClearsMissingFields() {
        ServiceTicketDraft draft = new ServiceTicketDraft(
                "TK-SVC-20260512-ABCDEF", "张三", "E001", "待服务台确认", "行政咨询",
                "咨询", "描述", "P3", ServiceTicketDraft.STATUS_NEED_MORE_INFO, "综合服务台",
                "2 个工作日内响应", List.of("诉求说明"), List.of("诉求说明"), List.of(), "2026-05-12T10:00:00");

        ServiceTicketDraft submitted = draft.withStatus(ServiceTicketDraft.STATUS_SUBMITTED);

        assertEquals(ServiceTicketDraft.STATUS_SUBMITTED, submitted.status());
        assertTrue(submitted.missingFields().isEmpty());
        assertEquals(List.of("诉求说明"), submitted.requiredFields());
    }
}
