package com.shixi.business.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.shixi.ApprovalTestDatabase;
import com.shixi.business.mapper.ApplicationIdentityLockMapper;
import com.shixi.business.mapper.ApprovalMapper;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationIdentityMysqlTest {
    private static final LocalDate START = LocalDate.of(2026, 6, 1);

    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private EmployeeBusinessService service;
    private String employeeId;
    private String managerId;
    private String hrId;

    @BeforeEach
    void setUp() {
        dataSource = ApprovalTestDatabase.dataSource();
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
        jdbc = new JdbcTemplate(dataSource);
        new SchemaMigrationService(jdbc).ensureApplicationIdentityUniqueness();
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("identity", new SpringManagedTransactionFactory(), dataSource));
        config.addMapper(EmployeeMapper.class);
        config.addMapper(LeaveApplicationMapper.class);
        config.addMapper(LeaveBalanceMapper.class);
        config.addMapper(ReimbursementApplicationMapper.class);
        config.addMapper(ApprovalMapper.class);
        config.addMapper(ApplicationIdentityLockMapper.class);
        SqlSessionFactory factory = new MybatisSqlSessionFactoryBuilder().build(config);
        var sessions = new SqlSessionTemplate(factory);
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        service = new EmployeeBusinessService(
                sessions.getMapper(EmployeeMapper.class),
                sessions.getMapper(LeaveBalanceMapper.class),
                sessions.getMapper(LeaveApplicationMapper.class),
                sessions.getMapper(ReimbursementApplicationMapper.class),
                sessions.getMapper(ApplicationIdentityLockMapper.class),
                new ApprovalService(sessions.getMapper(ApprovalMapper.class), sessions.getMapper(EmployeeMapper.class)),
                org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));
        employeeId = "D" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        managerId = "M" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        hrId = "H" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        jdbc.update("INSERT INTO employees VALUES (?,?,?,?,?,?,?)",
                employeeId, "申请人", "技术", "员工", "", "", "2020-01-01");
        jdbc.update("INSERT INTO employees VALUES (?,?,?,?,?,?,?)",
                managerId, "主管", "技术", "主管", "", "", "2018-01-01");
        jdbc.update("INSERT INTO employees VALUES (?,?,?,?,?,?,?)",
                hrId, "HR专员", "人力资源", "考勤专员", "", "", "2017-01-01");
        jdbc.update("INSERT INTO employee_managers VALUES (?,?)", employeeId, managerId);
        jdbc.update("INSERT INTO leave_balances VALUES (?,?,?,?,?)", employeeId, 10, 5, 0, 0);
    }

    @AfterEach
    void clearUser() {
        CurrentUserContext.clear();
    }

    @Test
    void sameLeaveIdentityCreatesOneOrderAndPointsToIt() {
        var first = submitLeave(START, START.plusDays(1), "家里有事");
        var second = submitLeave(START, START.plusDays(1), "改了原因也还是同一段假期");

        assertTrue(first.success());
        assertFalse(second.success());
        assertEquals(first.applicationId(), second.applicationId());
        assertTrue(second.message().contains(first.applicationId()));
        assertEquals(1, countLeaves());
        assertEquals(8, jdbc.queryForObject(
                "SELECT annual_leave FROM leave_balances WHERE employee_id=?", Integer.class, employeeId));
    }

    @Test
    void differentLeaveDatesAndTypesStillSubmit() {
        assertTrue(submitLeave(START, START, "一天年假").success());
        assertTrue(submitLeave(START.plusDays(2), START.plusDays(2), "另一天年假").success());
        assertTrue(tx.execute(status -> service.applyLeave(
                employeeId, "SICK", START.plusDays(3), START.plusDays(3), "病假")).success());
        assertEquals(3, countLeaves());
    }

    @Test
    void adjacentLeaveDatesStillSubmit() {
        assertTrue(submitLeave(START, START.plusDays(1), "两天年假").success());
        assertTrue(submitLeave(START.plusDays(2), START.plusDays(2), "紧接着的一天").success());
        assertEquals(2, countLeaves());
    }

    @Test
    void overlappingLeaveAcrossTypesIsBlocked() {
        var first = submitLeave(START, START.plusDays(2), "年假");
        var overlap = tx.execute(status -> service.applyLeave(
                employeeId, "SICK", START.plusDays(2), START.plusDays(3), "病假"));

        assertTrue(first.success());
        assertFalse(overlap.success());
        assertEquals(first.applicationId(), overlap.applicationId());
        assertTrue(overlap.message().contains(first.applicationId()));
        assertEquals(1, countLeaves());
        assertEquals(7, jdbc.queryForObject(
                "SELECT annual_leave FROM leave_balances WHERE employee_id=?", Integer.class, employeeId));
        assertEquals(5, jdbc.queryForObject(
                "SELECT sick_leave FROM leave_balances WHERE employee_id=?", Integer.class, employeeId));
    }

    @Test
    void rejectedOverlappingLeaveCanBeResubmitted() {
        var first = submitLeave(START, START.plusDays(1), "先提交");
        rejectLeave(first.applicationId());
        var again = tx.execute(status -> service.applyLeave(
                employeeId, "SICK", START.plusDays(1), START.plusDays(1), "驳回后改请病假"));

        assertTrue(again.success());
        assertNotEquals(first.applicationId(), again.applicationId());
        assertEquals(2, countLeaves());
    }

    @Test
    void approvedLeaveStillBlocksOverlappingDates() {
        var first = submitLeave(START, START.plusDays(1), "年假");
        approveLeave(first.applicationId());
        var again = submitLeave(START.plusDays(1), START.plusDays(2), "重叠一天");

        assertFalse(again.success());
        assertEquals(first.applicationId(), again.applicationId());
        assertTrue(again.message().contains("已通过"));
        assertEquals(1, countLeaves());
    }

    @Test
    void rejectedLeaveCanBeResubmitted() {
        var first = submitLeave(START, START, "先提交");
        rejectLeave(first.applicationId());
        var again = submitLeave(START, START, "驳回后重提");

        assertTrue(again.success());
        assertNotEquals(first.applicationId(), again.applicationId());
        assertEquals(2, countLeaves());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM leave_applications WHERE employee_id=? AND status='PENDING'",
                Integer.class, employeeId));
    }

    @Test
    void approvedLeaveStillBlocksTheSameDates() {
        var first = submitLeave(START, START, "年假");
        approveLeave(first.applicationId());
        var again = submitLeave(START, START, "再次申请同一天");

        assertFalse(again.success());
        assertEquals(first.applicationId(), again.applicationId());
        assertTrue(again.message().contains("已通过"));
        assertEquals(1, countLeaves());
    }

    @Test
    void concurrentLeaveConfirmationsCreateOneOrder() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<EmployeeBusinessService.LeaveApplicationResult>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return submitLeave(START, START.plusDays(1), "并发确认");
                }));
            }
            var one = results.get(0).get();
            var two = results.get(1).get();
            assertNotEquals(one.success(), two.success());
            String winner = one.success() ? one.applicationId() : two.applicationId();
            String loserMessage = one.success() ? two.message() : one.message();
            assertTrue(loserMessage.contains(winner));
        }
        assertEquals(1, countLeaves());
        assertEquals(8, jdbc.queryForObject(
                "SELECT annual_leave FROM leave_balances WHERE employee_id=?", Integer.class, employeeId));
    }

    @Test
    void concurrentOverlappingLeaveConfirmationsCreateOneOrder() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<EmployeeBusinessService.LeaveApplicationResult>> results = new ArrayList<>();
            results.add(pool.submit(() -> {
                start.await();
                return submitLeave(START, START.plusDays(2), "并发年假");
            }));
            results.add(pool.submit(() -> {
                start.await();
                return tx.execute(status -> service.applyLeave(
                        employeeId, "SICK", START.plusDays(1), START.plusDays(3), "并发病假"));
            }));
            var one = results.get(0).get();
            var two = results.get(1).get();
            assertNotEquals(one.success(), two.success());
            String winner = one.success() ? one.applicationId() : two.applicationId();
            String loserMessage = one.success() ? two.message() : one.message();
            assertTrue(loserMessage.contains(winner));
        }
        assertEquals(1, countLeaves());
        Integer annual = jdbc.queryForObject(
                "SELECT annual_leave FROM leave_balances WHERE employee_id=?", Integer.class, employeeId);
        Integer sick = jdbc.queryForObject(
                "SELECT sick_leave FROM leave_balances WHERE employee_id=?", Integer.class, employeeId);
        assertTrue((annual == 7 && sick == 5) || (annual == 10 && sick == 2));
    }

    @Test
    void samePendingReimbursementIsRejectedAndDifferentExpensePasses() {
        var first = submitExpense("TRANSPORT", "80.00", "由智能工具调用根据用户描述创建", null);
        var duplicate = submitExpense("TRANSPORT", "80.00", "由智能工具调用根据用户描述创建", null);
        var otherAmount = submitExpense("TRANSPORT", "81.00", "由智能工具调用根据用户描述创建", null);
        var otherDescription = submitExpense("TRANSPORT", "80.00", "另一趟出差打车", null);

        assertTrue(first.success());
        assertFalse(duplicate.success());
        assertEquals(first.applicationId(), duplicate.applicationId());
        assertTrue(duplicate.message().contains(first.applicationId()));
        assertTrue(duplicate.message().contains("所属月份"));
        assertTrue(otherAmount.success());
        assertTrue(otherDescription.success());
        assertEquals(3, countExpenses());
    }

    @Test
    void rejectedReimbursementCanBeResubmittedAndApprovedInvoiceStaysBlocked() {
        var first = submitExpense("MEAL", "35.50", "午餐", "INV-1001");
        rejectExpense(first.applicationId());
        var again = submitExpense("MEAL", "35.50", "午餐", "INV-1001");
        assertTrue(again.success());

        approveExpense(again.applicationId());
        var reuseInvoice = submitExpense("MEAL", "40.00", "另一顿", "INV-1001");
        assertFalse(reuseInvoice.success());
        assertEquals(again.applicationId(), reuseInvoice.applicationId());
        assertTrue(reuseInvoice.message().contains(again.applicationId()));
    }

    @Test
    void legacyFixedDescriptionDoesNotBlockANewPurposeClaim() {
        var legacy = submitExpense("TRANSPORT", "80.00", "由智能工具调用根据用户描述创建", null);
        approveExpense(legacy.applicationId());
        var purpose = submitExpense("TRANSPORT", "80.00", "12月交通费", null);
        var samePurpose = submitExpense("TRANSPORT", "80.00", "12月交通费", null);
        var spacedPurpose = submitExpense("TRANSPORT", "80.00", "12 月交通费", null);

        assertTrue(legacy.success());
        assertTrue(purpose.success());
        assertFalse(samePurpose.success());
        assertEquals(purpose.applicationId(), samePurpose.applicationId());
        assertTrue(spacedPurpose.success());
        assertEquals(3, countExpenses());
    }

    @Test
    void approvedReimbursementBlocksALaterIdenticalExpenseWithoutInvoice() {
        var first = submitExpense("TRANSPORT", "80.00", "打车", null);
        approveExpense(first.applicationId());
        var later = submitExpense("TRANSPORT", "80.00", "打车", null);
        var distinguished = submitExpense("TRANSPORT", "80.00", "打车（2026年7月）", null);

        assertFalse(later.success());
        assertEquals(first.applicationId(), later.applicationId());
        assertTrue(later.message().contains(first.applicationId()));
        assertTrue(later.message().contains("已通过"));
        assertTrue(later.message().contains("所属月份"));
        assertTrue(distinguished.success());
        assertEquals(2, countExpenses());
    }

    @Test
    void concurrentReimbursementConfirmationsCreateOneOrder() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<EmployeeBusinessService.ReimbursementResult>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return submitExpense("TRANSPORT", "80.00", "由智能工具调用根据用户描述创建", null);
                }));
            }
            var one = results.get(0).get();
            var two = results.get(1).get();
            assertNotEquals(one.success(), two.success());
            String winner = one.success() ? one.applicationId() : two.applicationId();
            String loserMessage = one.success() ? two.message() : one.message();
            assertTrue(loserMessage.contains(winner));
        }
        assertEquals(1, countExpenses());
    }

    @Test
    void migrationKeepsHistoricalDuplicatesAndBlocksAThirdCopy() {
        jdbc.update("DELETE FROM application_identity_locks");
        jdbc.execute("ALTER TABLE leave_applications DROP INDEX uk_leave_active_identity");
        String firstId = "L" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String secondId = "L" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        insertLegacyLeave(firstId, START.plusDays(10));
        insertLegacyLeave(secondId, START.plusDays(10));

        try {
            new SchemaMigrationService(jdbc).ensureApplicationIdentityUniqueness();

            Integer uniqueIndexes = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'leave_applications'
                      AND INDEX_NAME = 'uk_leave_active_identity'
                    """, Integer.class);
            assertEquals(0, uniqueIndexes);
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM leave_applications WHERE employee_id=? AND start_date=?",
                    Integer.class, employeeId, START.plusDays(10)));

            var third = submitLeave(START.plusDays(10), START.plusDays(10), "第三次");
            assertFalse(third.success());
            assertTrue(third.message().contains(firstId) || third.message().contains(secondId));
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM leave_applications WHERE employee_id=? AND start_date=?",
                    Integer.class, employeeId, START.plusDays(10)));
        } finally {
            jdbc.update("DELETE FROM application_identity_locks WHERE application_id IN (?, ?)", firstId, secondId);
            jdbc.update("DELETE FROM leave_applications WHERE application_id IN (?, ?)", firstId, secondId);
            restoreUniqueIndexIfClean("leave_applications", "uk_leave_active_identity", "active_leave_identity", """
                    SELECT COUNT(*) FROM (
                      SELECT 1 FROM leave_applications
                      WHERE status IN ('PENDING', 'APPROVED')
                      GROUP BY employee_id, leave_type, start_date, end_date
                      HAVING COUNT(*) > 1
                    ) duplicates
                    """);
        }
    }

    @Test
    void migrationKeepsHistoricalOverlappingLeaveAndBlocksANewOverlap() {
        String firstId = "L" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String secondId = "L" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        insertLegacyLeave(firstId, "ANNUAL", START.plusDays(20), START.plusDays(21));
        insertLegacyLeave(secondId, "SICK", START.plusDays(21), START.plusDays(22));

        try {
            new SchemaMigrationService(jdbc).ensureApplicationIdentityUniqueness();
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM leave_applications WHERE application_id IN (?, ?)",
                    Integer.class, firstId, secondId));

            var third = submitLeave(START.plusDays(20), START.plusDays(22), "第三次重叠");
            assertFalse(third.success());
            assertTrue(third.message().contains(firstId) || third.message().contains(secondId));
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM leave_applications WHERE employee_id=? AND start_date>=?",
                    Integer.class, employeeId, START.plusDays(20)));
        } finally {
            jdbc.update("DELETE FROM application_identity_locks WHERE application_id IN (?, ?)", firstId, secondId);
            jdbc.update("DELETE FROM leave_applications WHERE application_id IN (?, ?)", firstId, secondId);
        }
    }

    @Test
    void migrationKeepsHistoricalApprovedExpenseDuplicatesAndBlocksAThirdCopy() {
        dropIndexIfPresent("reimbursement_applications", "uk_reimbursement_active_expense");
        jdbc.update("DELETE FROM application_identity_locks");
        String firstId = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String secondId = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        insertLegacyApprovedExpense(firstId);
        insertLegacyApprovedExpense(secondId);

        try {
            new SchemaMigrationService(jdbc).ensureApplicationIdentityUniqueness();

            Integer uniqueIndexes = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'reimbursement_applications'
                      AND INDEX_NAME = 'uk_reimbursement_active_expense'
                    """, Integer.class);
            assertEquals(0, uniqueIndexes);
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM reimbursement_applications WHERE application_id IN (?, ?)",
                    Integer.class, firstId, secondId));

            var third = submitExpense("TRANSPORT", "80.00", "历史重复打车", null);
            assertFalse(third.success());
            assertTrue(third.message().contains(firstId) || third.message().contains(secondId));
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM reimbursement_applications WHERE employee_id=? AND description=?",
                    Integer.class, employeeId, "历史重复打车"));
        } finally {
            jdbc.update("DELETE FROM application_identity_locks WHERE application_id IN (?, ?)", firstId, secondId);
            jdbc.update("DELETE FROM reimbursement_applications WHERE application_id IN (?, ?)", firstId, secondId);
            restoreUniqueIndexIfClean("reimbursement_applications", "uk_reimbursement_active_expense",
                    "active_expense_identity", """
                    SELECT COUNT(*) FROM (
                      SELECT 1 FROM reimbursement_applications
                      WHERE status = 'PENDING'
                         OR (status = 'APPROVED' AND (invoice_number IS NULL OR invoice_number = ''))
                      GROUP BY employee_id, type, amount, description
                      HAVING COUNT(*) > 1
                    ) duplicates
                    """);
        }
    }

    private EmployeeBusinessService.LeaveApplicationResult submitLeave(LocalDate start, LocalDate end, String reason) {
        return tx.execute(status -> service.applyLeave(employeeId, "ANNUAL", start, end, reason));
    }

    private EmployeeBusinessService.ReimbursementResult submitExpense(
            String type, String amount, String description, String invoice) {
        return tx.execute(status -> service.applyReimbursement(
                employeeId, type, new BigDecimal(amount), description, invoice));
    }

    private void rejectLeave(String applicationId) {
        CurrentUserContext.set(new CurrentUser("U-" + managerId, "manager", managerId, "主管", "MANAGER"));
        tx.executeWithoutResult(status -> service.reviewLeaveApplication(applicationId, "REJECTED", "资料不全", "U-" + managerId));
        CurrentUserContext.clear();
    }

    private void approveLeave(String applicationId) {
        CurrentUserContext.set(new CurrentUser("U-" + managerId, "manager", managerId, "主管", "MANAGER"));
        tx.executeWithoutResult(status -> service.reviewLeaveApplication(applicationId, "APPROVED", "同意", "U-" + managerId));
        CurrentUserContext.clear();
        CurrentUserContext.set(new CurrentUser("U-" + hrId, "hr", hrId, "HR", "HR"));
        tx.executeWithoutResult(status -> service.reviewLeaveApplication(applicationId, "APPROVED", "备案", "U-" + hrId));
        CurrentUserContext.clear();
    }

    private void rejectExpense(String applicationId) {
        CurrentUserContext.set(new CurrentUser("U-" + managerId, "manager", managerId, "主管", "MANAGER"));
        tx.executeWithoutResult(status ->
                service.reviewReimbursementApplication(applicationId, "REJECTED", "票据不清", "U-" + managerId));
        CurrentUserContext.clear();
    }

    private void approveExpense(String applicationId) {
        CurrentUserContext.set(new CurrentUser("U-" + managerId, "manager", managerId, "主管", "MANAGER"));
        tx.executeWithoutResult(status ->
                service.reviewReimbursementApplication(applicationId, "APPROVED", "同意", "U-" + managerId));
        CurrentUserContext.clear();
        CurrentUserContext.set(new CurrentUser("U-FIN", "finance", "F001", "财务", "FINANCE"));
        tx.executeWithoutResult(status ->
                service.reviewReimbursementApplication(applicationId, "APPROVED", "复核", "U-FIN"));
        CurrentUserContext.clear();
    }

    private void insertLegacyLeave(String applicationId, LocalDate day) {
        insertLegacyLeave(applicationId, "ANNUAL", day, day);
    }

    private void insertLegacyLeave(String applicationId, String leaveType, LocalDate start, LocalDate end) {
        int days = Math.toIntExact(end.toEpochDay() - start.toEpochDay() + 1);
        jdbc.update("""
                INSERT INTO leave_applications (
                  application_id, employee_id, leave_type, start_date, end_date, days, reason,
                  status, balance_reserved, apply_date)
                VALUES (?, ?, ?, ?, ?, ?, '历史重复', 'PENDING', 1, ?)
                """, applicationId, employeeId, leaveType, start, end, days, start);
    }

    private void insertLegacyApprovedExpense(String applicationId) {
        jdbc.update("""
                INSERT INTO reimbursement_applications (
                  application_id, employee_id, type, amount, description, invoice_number,
                  status, apply_date)
                VALUES (?, ?, 'TRANSPORT', 80.00, '历史重复打车', NULL, 'APPROVED', ?)
                """, applicationId, employeeId, START);
    }

    private void restoreUniqueIndexIfClean(String tableName, String indexName, String columnName, String duplicateSql) {
        Integer uniqueIndexes = jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?
                """, Integer.class, tableName, indexName);
        Integer duplicates = jdbc.queryForObject(duplicateSql, Integer.class);
        if ((uniqueIndexes == null || uniqueIndexes == 0) && (duplicates == null || duplicates == 0)) {
            jdbc.execute("CREATE UNIQUE INDEX " + indexName + " ON " + tableName + " (" + columnName + ")");
        }
    }

    private void dropIndexIfPresent(String tableName, String indexName) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?
                """, Integer.class, tableName, indexName);
        if (count != null && count > 0) {
            jdbc.execute("ALTER TABLE " + tableName + " DROP INDEX " + indexName);
        }
    }

    private int countLeaves() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM leave_applications WHERE employee_id=?", Integer.class, employeeId);
    }

    private int countExpenses() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM reimbursement_applications WHERE employee_id=?", Integer.class, employeeId);
    }
}
