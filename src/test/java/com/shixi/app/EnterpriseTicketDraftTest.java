package com.shixi.app;

import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallbackProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EnterpriseTicketDraftTest {

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void emptyTicketFallsBackToMissingFieldsForCurrentEmployee() {
        EnterpriseApp.EmployeeTicket ticket = draftFrom("null");

        assertEquals("E001", ticket.employeeId());
        assertEquals("办公用品申领", ticket.requirementType());
        assertEquals("NEED_MORE_INFO", ticket.status());
        assertEquals(List.of("物品名称", "数量", "用途", "期望领取日期"), ticket.missingFields());
    }

    @Test
    void missingPriorityPreservesExtractedTicketDetails() {
        EnterpriseApp.EmployeeTicket ticket = draftFrom("""
                {"title":"领用鼠标", "missingFields":["数量"], "priority":null}
                """);

        assertEquals("P3", ticket.priority());
        assertEquals("领用鼠标", ticket.title());
        assertEquals(List.of("数量"), ticket.missingFields());
    }

    private EnterpriseApp.EmployeeTicket draftFrom(String response) {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        ChatModel model = mock(ChatModel.class);
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(response)))));
        EnterpriseApp app = new EnterpriseApp(ChatClient.create(model), ToolCallbackProvider.from(), mock(), mock());
        return app.doChatWithReport("请帮我整理一个办公用品申领服务工单", "chat-1");
    }
}
