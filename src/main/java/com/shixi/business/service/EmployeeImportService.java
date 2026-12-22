package com.shixi.business.service;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.EmployeeUserEntity;
import com.shixi.business.entity.LeaveBalanceEntity;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.EmployeeUserMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import lombok.RequiredArgsConstructor;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class EmployeeImportService {
    public static final List<String> COLUMNS = List.of("工号", "姓名", "部门", "岗位", "邮箱", "手机号", "入职日期",
            "年假", "病假", "婚假", "产假", "角色", "初始密码");
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
    private final EmployeeMapper employees;
    private final EmployeeUserMapper users;
    private final LeaveBalanceMapper balances;
    private final ToolAuditService audit;

    @Transactional
    public int importEmployees(MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 1024 * 1024) {
            throw new IllegalArgumentException("请上传 1 MB 以内的员工 CSV 文件");
        }
        int imported = 0;
        try (CSVParser csv = openCsv(file)) {
            if (!COLUMNS.equals(csv.getHeaderNames())) {
                throw new IllegalArgumentException("列名或顺序有误，请按员工导入模板填写");
            }
            for (CSVRecord row : csv) {
                if (imported >= 200) throw new IllegalArgumentException("一次最多导入 200 名员工，请分批导入");
                try {
                    createEmployee(row);
                } catch (DuplicateKeyException duplicate) {
                    throw new IllegalArgumentException("第 " + (imported + 2) + " 行工号或登录账号已存在，整批未导入");
                } catch (IllegalArgumentException invalid) {
                    throw new IllegalArgumentException("第 " + (imported + 2) + " 行" + invalid.getMessage() + "，整批未导入");
                }
                imported++;
            }
        } catch (IOException | UncheckedIOException invalid) {
            throw new IllegalArgumentException("无法读取员工文件，请检查 CSV 格式和 UTF-8 编码");
        }
        if (imported == 0) throw new IllegalArgumentException("请在表头下填写员工数据");
        audit.record("importEmployees", "system-admin", null, Map.of(), Map.of("imported", imported), true);
        return imported;
    }

    private CSVParser openCsv(MultipartFile file) throws IOException {
        String content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.getBytes())).toString();
        try {
            return CSVParser.parse(content.replaceFirst("^\uFEFF", ""), FORMAT);
        } catch (IllegalArgumentException invalidHeader) {
            throw new IllegalArgumentException("请按员工导入模板填写表头");
        }
    }

    private void createEmployee(CSVRecord row) {
        if (!row.isConsistent()) throw new IllegalArgumentException("列数与表头不一致");
        String id = row.get("工号").strip().toUpperCase(Locale.ROOT);
        if (!id.matches("[A-Z0-9][A-Z0-9_-]{0,31}")) {
            throw new IllegalArgumentException("工号应以字母或数字开头，仅限字母、数字、短横线和下划线，最多 32 位");
        }
        String role = switch (row.get("角色").strip().toUpperCase(Locale.ROOT)) {
            case "", "员工", "EMPLOYEE" -> "EMPLOYEE";
            case "HR" -> "HR";
            default -> throw new IllegalArgumentException("角色请填写员工或 HR");
        };
        LocalDate joined;
        try {
            joined = LocalDate.parse(row.get("入职日期").strip());
        } catch (DateTimeParseException invalidDate) {
            throw new IllegalArgumentException("入职日期请填写有效日期，格式为 YYYY-MM-DD");
        }
        if (joined.getYear() < 1000 || joined.getYear() > 9999) throw new IllegalArgumentException("入职年份超出范围");
        String name = field(row, "姓名", 64);
        String department = field(row, "部门", 64);
        if (name.isEmpty() || department.isEmpty()) throw new IllegalArgumentException("姓名和部门必填");
        EmployeeEntity employee = new EmployeeEntity(id, name, department, field(row, "岗位", 128),
                field(row, "邮箱", 128), field(row, "手机号", 32), joined);
        String hash = AuthService.hashNewPassword(row.get("初始密码"));
        employees.insert(employee);
        if (List.of("年假", "病假", "婚假", "产假").stream().anyMatch(key -> !row.get(key).isBlank())) {
            balances.insert(new LeaveBalanceEntity(id, days(row, "年假"), days(row, "病假"),
                    days(row, "婚假"), days(row, "产假")));
        }
        users.insert(new EmployeeUserEntity(UUID.randomUUID().toString(), id, hash, id, name, role, true, LocalDateTime.now()));
    }

    private String field(CSVRecord row, String key, int maxLength) {
        String value = row.get(key).strip();
        if (value.length() > maxLength) throw new IllegalArgumentException(key + "最多 " + maxLength + " 个字符");
        return value;
    }

    private int days(CSVRecord row, String key) {
        try {
            int days = Integer.parseInt(row.get(key).strip());
            if (days >= 0) return days;
        } catch (NumberFormatException invalidDays) {
            throw new IllegalArgumentException(key + "余额请填写非负整数，或将四项余额全部留空");
        }
        throw new IllegalArgumentException(key + "余额不能为负数");
    }
}
