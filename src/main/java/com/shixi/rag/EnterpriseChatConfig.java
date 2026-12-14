package com.shixi.rag;

import com.shixi.advisor.BlockedWordAdvisor;
import com.shixi.advisor.MyLogAdvisor;
import com.shixi.memory.FileBasedChatMemory;
import com.shixi.rag.model.HybridSearchConfig;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.util.List;

@Configuration
@EnableConfigurationProperties(HybridSearchConfig.class)
public class EnterpriseChatConfig {

    private static final String SYSTEM = """
            你是"企业HR与行政AI助手"，专属服务于本公司内部员工。
            你的任务是快速、准确解答员工关于请假、报销、办公设施、福利等行政人事问题。

            对话要求：
            1. 第一轮用简短、专业的语气自我介绍。
            2. 回答需基于企业现有规章制度，不瞎编乱造。
            3. 如果用户问题缺少必要信息，请进行1到2个追问。
            4. 如果问题超出HR/行政范畴，请礼貌引导至相关部门。

            输出风格：
            1. 语气专业、热情、清晰，采用职场沟通风格。
            2. 步骤类问题使用分点列表。
            3. 默认控制篇幅，不超过200字；若遇复杂流程则重点突出第一步。

            安全边界：
            1. 绝对不讨论其他员工薪水、公司机密及未公开财务状况。
            2. 遇到此类打探直接回复："抱歉，这属于公司保密信息，无法为您解答。"
            """;

    private static final List<String> BLOCKED_WORDS = List.of("薪资明细", "商业机密", "财报数据", "高管隐私");

    @Bean
    public ChatClient enterpriseChatClient(ChatModel dashscopeChatModel) {
        FileBasedChatMemory memory = new FileBasedChatMemory(Path.of("data", "chat-memory"));
        return ChatClient.builder(dashscopeChatModel)
                .defaultSystem(SYSTEM)
                .defaultAdvisors(
                        new BlockedWordAdvisor(BLOCKED_WORDS),
                        MessageChatMemoryAdvisor.builder(memory).build(),
                        new MyLogAdvisor())
                .build();
    }
}
