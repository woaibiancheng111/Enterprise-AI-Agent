package com.shixi.gateway;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.security.CurrentUser;
import com.shixi.tool.ToolArgumentParser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

@Service
public class ApplicationConversation {
    private static final Pattern LEAVE = Pattern.compile(
            "今天|明天|后天|[0-9]{4}-[0-9]{2}-[0-9]{2}|[一二两三四五六七八九十0-9]+天|年假|病假|事假|婚假|产假");
    private static final Pattern EXPENSE = Pattern.compile(
            "交通费|差旅费|餐费|办公费|打车费|[0-9]+(?:[.][0-9]{1,2})?元");
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ToolArgumentParser parser;

    public ApplicationConversation(JdbcTemplate db, ObjectMapper json, ToolArgumentParser parser) {
        this.db = db;
        this.json = json;
        this.parser = parser;
    }

    record Fields(String original, String employee, String tool, String date, Integer days,
                  String type, String reason, Double amount) {
        String render() {
            if ("applyReimbursement".equals(tool)) {
                String rendered = type + (amount == null ? "" : " " + java.math.BigDecimal.valueOf(amount).toPlainString() + "元");
                return reason == null || reason.isBlank() ? rendered : rendered + " 说明：" + reason;
            }
            return date + " " + (days == null ? "" : days + "天") + " " + type + " 原因：" + reason;
        }
    }

    private Fields merge(Fields old, String value) {
        String type = old.type();
        if ("applyLeave".equals(old.tool())) {
            type = parser.detectLeaveType(value).map(com.shixi.tool.ToolResponseFormatter::leaveTypeLabel).orElse(type);
            return new Fields(old.original(), old.employee(), old.tool(), parser.extractStartDate(value).orElse(old.date()),
                    parser.extractDays(value).orElse(old.days()), type, parser.extractLeaveReason(value).orElse(old.reason()), null);
        }
        String category = parser.detectReimbursementType(value);
        if (!"OTHER".equals(category)) {
            type = switch (category) {
                case "MEAL" -> "餐费";
                case "TRANSPORT" -> "交通费";
                case "TRAVEL" -> "差旅费";
                default -> "办公费";
            };
        }
        String purpose = parser.extractReimbursementPurpose(value).orElse(old.reason() == null ? "" : old.reason());
        return new Fields(old.original(), old.employee(), old.tool(), "", null, type, purpose,
                parser.extractAmount(value).orElse(old.amount()));
    }

    void remember(CurrentUser user, String chat, String original, ToolAccessDecision decision) {
        if ("default-user".equals(chat)) return;
        var empty = new Fields(original, decision.targetEmployeeId(), decision.toolName(), "", null, "", "", null);
        save(user, chat, merge(empty, original));
    }

    private void save(CurrentUser user, String chat, Fields fields) {
        try {
            db.update("""
                    INSERT INTO application_conversations(user_id,chat_id,expires_ms,payload)
                    VALUES (?,?,UNIX_TIMESTAMP()*1000.0 + 600000,?)
                    ON DUPLICATE KEY UPDATE expires_ms=VALUES(expires_ms), payload=VALUES(payload)
                    """, user.userId(), chat, json.writeValueAsString(fields));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法保存会话草稿", e);
        }
    }

    void clear(CurrentUser user, String chat) {
        db.update("DELETE FROM application_conversations WHERE user_id=? AND chat_id=?", user.userId(), chat);
    }

    @Transactional
    public Fields followUp(CurrentUser user, String chat, String message) {
        if ("default-user".equals(chat)) return null;
        String value = message.replaceAll("\\s+", "").replaceFirst("^(?:改成|改为|换成)", "");
        boolean leave = LEAVE.matcher(value).matches();
        boolean expenseField = EXPENSE.matcher(value).matches();
        boolean purposeFill = !leave && !expenseField && !value.isBlank() && !independentRequest(message);
        if (!leave && !expenseField && !purposeFill) return null;
        var rows = db.queryForList("""
                SELECT payload FROM application_conversations
                WHERE user_id=? AND chat_id=? AND expires_ms > UNIX_TIMESTAMP()*1000.0 FOR UPDATE
                """, String.class, user.userId(), chat);
        if (rows.isEmpty()) return null;
        try {
            Fields old = json.readValue(rows.getFirst(), Fields.class);
            if (purposeFill && !"applyReimbursement".equals(old.tool())) return null;
            if (!purposeFill && leave != "applyLeave".equals(old.tool())) return null;
            Fields next = merge(old, value);
            if (parser.prepareApplication(next.tool(), next.render()) instanceof ToolArgumentParser.Incomplete) {
                save(user, chat, next);
            } else {
                clear(user, chat);
            }
            return next;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法读取会话草稿", e);
        }
    }

    private boolean independentRequest(String message) {
        return ToolArgumentParser.hasApplicationId(message)
                || message.contains("请假")
                || message.contains("年假")
                || message.contains("余额")
                || message.contains("查询")
                || message.contains("？")
                || message.contains("?");
    }
}
