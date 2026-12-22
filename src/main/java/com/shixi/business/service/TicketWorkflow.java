package com.shixi.business.service;

import com.shixi.integration.OutboundEvents;

import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
public class TicketWorkflow {
    private final OutboundEvents events;
    private final JdbcTemplate db;
    private static final Set<String> GROUPS = Set.of("HR 服务台", "财务服务台", "行政服务台", "IT 服务台", "综合服务台");
    private static final String SELECT = """
            SELECT ticket_id, employee_id, employee_name, title, description, priority, status,
                   assignee_group, submitted_at, submitted_by FROM service_tickets
            """;
    private static final RowMapper<Ticket> ROW = (r, i) -> new Ticket(r.getString(1), r.getString(2),
            r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getString(7),
            r.getString(8), r.getObject(9, LocalDateTime.class), r.getString(10));

    public TicketWorkflow(JdbcTemplate db, OutboundEvents events) {
        this.db = db;
        this.events = events;
    }

    public record Ticket(String id, String employeeId, String employeeName, String title, String description,
                         String priority, String status, String group, LocalDateTime submittedAt, String submittedBy) {}
    public record Event(long id, String action, String actor, String note, Integer rating, LocalDateTime time) {}
    public record View(Ticket ticket, List<Event> events, LocalDateTime due, List<String> actions, long revision) {}
    public record Request(String action, String note, String group, Integer rating, Long revision) {}

    static LocalDateTime due(LocalDateTime start, String priority) {
        if ("P0".equals(priority)) return start.plusHours(2);
        if ("P1".equals(priority)) return start.plusHours(4);
        int days = "P2".equals(priority) ? 1 : 2;
        while (days > 0) {
            start = start.plusDays(1);
            if (start.getDayOfWeek().getValue() < DayOfWeek.SATURDAY.getValue()) days--;
        }
        return start;
    }

    private CurrentUser requireUser() {
        var user = CurrentUserContext.require();
        if (user.employeeId() == null || !user.canAccessEmployee(user.employeeId())) {
            throw new ForbiddenException("当前账号无权访问工单");
        }
        return user;
    }

    @Transactional(readOnly = true)
    public List<View> list(int page) {
        var user = requireUser();
        if (page < 0 || page > 1000000) throw new IllegalArgumentException("页码无效");
        var tickets = db.query(SELECT + """
                WHERE (? OR employee_id=?) ORDER BY submitted_at DESC, ticket_id DESC LIMIT 20 OFFSET ?
                """, ROW, user.isHr(), user.employeeId(), page * 20);
        return tickets.stream().map(ticket -> view(ticket, user)).toList();
    }

    private View view(Ticket ticket, CurrentUser user) {
        var events = db.query("""
                SELECT id,event_type,actor_id,note,rating,created_at FROM ticket_events WHERE ticket_id=? ORDER BY id
                """, (r, i) -> new Event(r.getLong(1), r.getString(2), r.getString(3), r.getString(4),
                r.getObject(5, Integer.class), r.getObject(6, LocalDateTime.class)), ticket.id());
        boolean own = user.employeeId().equalsIgnoreCase(ticket.employeeId());
        boolean agent = user.isHr() && !own;
        String handler = events.stream().filter(e -> "CLAIM".equals(e.action())).map(Event::actor)
                .reduce((a, b) -> b).orElse(null);
        var actions = new java.util.ArrayList<String>();
        switch (ticket.status()) {
            case "SUBMITTED" -> {
                if (agent) actions.add("CLAIM");
            }
            case "IN_PROGRESS" -> {
                if (agent && user.userId().equals(handler)) actions.addAll(List.of("TRANSFER", "RESOLVE"));
            }
            case "RESOLVED" -> {
                if (own) actions.addAll(List.of("CLOSE", "REOPEN"));
            }
            case "CLOSED" -> {
                if (own && events.stream().noneMatch(e -> e.rating() != null)) actions.add("RATE");
            }
            default -> throw new IllegalStateException("工单状态异常");
        }
        if ((own || agent) && List.of("SUBMITTED", "IN_PROGRESS").contains(ticket.status())
                && !"P0".equals(ticket.priority())) actions.add("ESCALATE");
        return new View(ticket, events, due(ticket.submittedAt(), ticket.priority()), actions,
                events.isEmpty() ? 0 : events.getLast().id());
    }

    @Transactional
    public View act(String id, Request request) {
        var user = requireUser();
        var rows = db.query(SELECT + " WHERE ticket_id=? FOR UPDATE", ROW, id);
        if (rows.isEmpty() || !user.canAccessEmployee(rows.getFirst().employeeId())) {
            throw new ForbiddenException("工单不存在或无权处理");
        }
        var ticket = rows.getFirst();
        var before = view(ticket, user);
        if (request.revision() == null || request.revision() != before.revision()) {
            throw new IllegalStateException("工单已更新，请刷新后重试");
        }
        if (request.action() == null || !before.actions().contains(request.action())) {
            throw new ForbiddenException("无权执行此工单操作");
        }
        String note = request.note() == null ? "" : request.note().strip();
        if (note.length() > 450 || (note.isEmpty() && List.of("RESOLVE","TRANSFER","REOPEN","ESCALATE").contains(request.action()))) {
            throw new IllegalArgumentException("请填写处理说明，最多 450 字");
        }
        String group = ticket.group();
        String priority = ticket.priority();
        String status = ticket.status();
        Integer rating = null;
        switch (request.action()) {
            case "CLAIM" -> status = "IN_PROGRESS";
            case "RESOLVE" -> status = "RESOLVED";
            case "REOPEN" -> status = "IN_PROGRESS";
            case "CLOSE" -> status = "CLOSED";
            case "TRANSFER" -> {
                if (request.group() == null || !GROUPS.contains(request.group()) || group.equals(request.group())) {
                    throw new IllegalArgumentException("请选择其他受理组");
                }
                group = request.group();
                status = "SUBMITTED";
                note = "转至" + group + "，" + note;
            }
            case "ESCALATE" -> {
                priority = switch (priority) {
                    case "P3" -> "P2";
                    case "P2" -> "P1";
                    default -> "P0";
                };
                note = "升级至 " + priority + "，" + note;
            }
            case "RATE" -> {
                rating = request.rating();
                if (rating == null || rating < 1 || rating > 5) throw new IllegalArgumentException("评分必须在 1–5 之间");
            }
            default -> throw new IllegalArgumentException("无效操作");
        }
        db.update("UPDATE service_tickets SET status=?,priority=?,assignee_group=?,sla=? WHERE ticket_id=?",
                status, priority, group, ServiceTicketDraftService.detectSla(priority), ticket.id());
        db.update("INSERT INTO ticket_events(ticket_id,event_type,actor_id,note,rating,created_at) VALUES (?,?,?,?,?,?)",
                ticket.id(), request.action(), user.userId(), note, rating, LocalDateTime.now());
        events.ticket(ticket.id(), ticket.employeeId(), request.action());
        return view(db.queryForObject(SELECT + " WHERE ticket_id=?", ROW, ticket.id()), user);
    }

    @Scheduled(fixedDelayString = "${tickets.reminder-delay-ms:60000}")
    @Transactional
    public void remind() {
        var now = LocalDateTime.now();
        var waiting = db.query(SELECT + """
                WHERE status='SUBMITTED' AND NOT EXISTS
                (SELECT 1 FROM ticket_events e WHERE e.ticket_id=service_tickets.ticket_id
                  AND event_type IN ('CLAIM','OVERDUE'))
                """, ROW);
        for (var ticket : waiting) {
            if (due(ticket.submittedAt(), ticket.priority()).isAfter(now)) continue;
            int created = db.update("""
                    INSERT IGNORE INTO ticket_events(ticket_id,event_type,actor_id,note,reminder_key,created_at)
                    SELECT ticket_id,'OVERDUE','SYSTEM','首次响应已超时，请尽快接单',ticket_id,?
                    FROM service_tickets WHERE ticket_id=? AND status='SUBMITTED'
                      AND NOT EXISTS (SELECT 1 FROM ticket_events e WHERE e.ticket_id=? AND event_type='CLAIM')
                    """, now, ticket.id(), ticket.id());
            if (created == 1) events.ticket(ticket.id(), ticket.employeeId(), "OVERDUE");
        }
    }
}
