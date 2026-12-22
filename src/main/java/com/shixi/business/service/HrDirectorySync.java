package com.shixi.business.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class HrDirectorySync {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public HrDirectorySync(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public record Profile(String employeeId, String name, String department, String position,
                          String email, String phone, LocalDate joinDate, String managerId) {}
    public record Batch(long version, List<Profile> employees) {}
    public record Change(String employeeId, String operation, List<String> fields) {}
    public record Result(long version, String status, int inserted, int updated, int unchanged, List<Change> changes) {}
    public record Receipt(long version, String actor, int inserted, int updated, int unchanged, LocalDateTime appliedAt) {}

    public List<Receipt> recent() {
        return db.query("""
                SELECT batch_version,actor_id,inserted,updated,unchanged,applied_at
                FROM hr_sync_receipts ORDER BY batch_version DESC LIMIT 30
                """, (rs, i) -> new Receipt(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getInt(4),
                rs.getInt(5), rs.getObject(6, LocalDateTime.class)));
    }

    @Transactional
    public Result process(Batch batch, boolean preview, String actor) {
        if (batch == null || batch.version() <= 0 || batch.version() > 9007199254740991L || batch.employees() == null
                || batch.employees().isEmpty() || batch.employees().size() > 500) {
            throw new IllegalArgumentException("批次版本须为正整数，每批 1–500 人");
        }
        long last = db.queryForObject("SELECT last_version FROM hr_sync_state WHERE id=1 FOR UPDATE", Long.class);
        String hash = digest(batch);
        if (batch.version() <= last) {
            var existing = db.query("""
                    SELECT inserted,updated,unchanged FROM hr_sync_receipts
                    WHERE batch_version=? AND payload_hash=?
                    """, (r,i) -> new Result(batch.version(), "REPLAY", r.getInt(1), r.getInt(2), r.getInt(3), List.of()),
                    batch.version(), hash);
            if (!existing.isEmpty()) return existing.getFirst();
            throw new IllegalStateException("批次版本过旧或同版本内容不一致");
        }
        Set<String> ids = new HashSet<>();
        for (var p : batch.employees()) {
            if (p == null || !validId(p.employeeId()) || !ids.add(p.employeeId())
                    || !valid(p.name(), 64) || !valid(p.department(), 64)
                    || p.position() == null || p.position().length() > 128
                    || p.email() == null || p.email().length() > 128 || p.phone() == null || p.phone().length() > 32
                    || p.joinDate() == null || p.joinDate().getYear() < 1000 || p.joinDate().getYear() > 9999
                    || p.managerId() == null || (!p.managerId().isEmpty() && !validId(p.managerId()))) {
                throw new IllegalArgumentException("员工字段缺失、超长或工号重复。无主管时 managerId 请传空字符串");
            }
        }
        Map<String, String> managers = new HashMap<>();
        db.query("SELECT employee_id,manager_id FROM employee_managers FOR UPDATE",
                r -> { managers.put(r.getString(1), r.getString(2)); });
        var changes = new ArrayList<Change>();
        int inserted = 0, updated = 0;
        for (var p : batch.employees()) {
            String id = p.employeeId();
            String manager = p.managerId();
            if (!manager.isEmpty() && !ids.contains(manager) &&
                    db.queryForObject("SELECT COUNT(*) FROM employees WHERE employee_id=?", Integer.class, manager) == 0) {
                throw new IllegalArgumentException(id + " 的主管不存在");
            }
            var previous = db.query("""
                    SELECT employee_id,name,department,job_position,email,phone,join_date
                    FROM employees WHERE employee_id=? FOR UPDATE
                    """, (r, i) -> new Profile(r.getString(1), r.getString(2), r.getString(3), r.getString(4),
                    r.getString(5), r.getString(6), r.getObject(7, LocalDate.class), managers.getOrDefault(id,"")), id);
            if (previous.isEmpty()) {
                changes.add(new Change(id, "INSERT", List.of()));
                inserted++;
            } else {
                var old = previous.getFirst();
                if (!old.employeeId().equals(id)) throw new IllegalArgumentException("工号大小写不一致");
                if (!old.equals(p)) {
                    changes.add(new Change(id, "UPDATE", differences(old, p)));
                    updated++;
                }
            }
            if (manager.isEmpty()) managers.remove(id);
            else managers.put(id, manager);
        }
        for (String id : ids) {
            var seen = new HashSet<String>();
            for (String cursor = id; cursor != null; cursor = managers.get(cursor)) {
                if (!seen.add(cursor)) throw new IllegalArgumentException(id + " 的主管关系存在循环");
            }
        }
        int unchanged = ids.size() - inserted - updated;
        if (!preview) {
            Set<String> changed = new HashSet<>();
            changes.forEach(c -> changed.add(c.employeeId()));
            for (var p : batch.employees()) {
                if (!changed.contains(p.employeeId())) continue;
                db.update("""
                        INSERT INTO employees(employee_id,name,department,job_position,email,phone,join_date)
                        VALUES (?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE name=VALUES(name),department=VALUES(department),
                        job_position=VALUES(job_position),email=VALUES(email),phone=VALUES(phone),join_date=VALUES(join_date)
                        """, p.employeeId(), p.name(), p.department(), p.position(), p.email(), p.phone(), p.joinDate());
                db.update("UPDATE employee_users SET display_name=? WHERE employee_id=?", p.name(), p.employeeId());
            }
            for (var p : batch.employees()) {
                if (!changed.contains(p.employeeId())) continue;
                if (p.managerId().isEmpty()) db.update("DELETE FROM employee_managers WHERE employee_id=?", p.employeeId());
                else db.update("""
                        INSERT INTO employee_managers(employee_id,manager_id) VALUES (?,?)
                        ON DUPLICATE KEY UPDATE manager_id=VALUES(manager_id)
                        """, p.employeeId(), p.managerId());
            }
            db.update("INSERT INTO hr_sync_receipts VALUES (?,?,?,?,?,?,?)", batch.version(), hash, actor,
                    inserted, updated, unchanged, LocalDateTime.now());
            db.update("UPDATE hr_sync_state SET last_version=? WHERE id=1", batch.version());
        }
        return new Result(batch.version(), preview ? "PREVIEW" : "APPLIED", inserted, updated, unchanged, changes);
    }

    private static List<String> differences(Profile old, Profile current) {
        List<String> fields = new ArrayList<>();
        if (!old.name().equals(current.name())) fields.add("name");
        if (!old.department().equals(current.department())) fields.add("department");
        if (!old.position().equals(current.position())) fields.add("position");
        if (!old.email().equals(current.email())) fields.add("email");
        if (!old.phone().equals(current.phone())) fields.add("phone");
        if (!old.joinDate().equals(current.joinDate())) fields.add("joinDate");
        if (!old.managerId().equals(current.managerId())) fields.add("managerId");
        return fields;
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[A-Z0-9][A-Z0-9_-]{0,31}");
    }

    private static boolean valid(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }

    private String digest(Batch batch) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(batch)));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("无法生成批次摘要", e);
        }
    }
}
