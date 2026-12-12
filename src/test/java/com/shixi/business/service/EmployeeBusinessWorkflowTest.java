package com.shixi.business.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.shixi.business.mapper.*;
import com.shixi.tool.ToolArgumentParser;
import com.shixi.gateway.ToolIntentClassifier;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(EmployeeBusinessWorkflowTest.Config.class)
class EmployeeBusinessWorkflowTest {
    @Configuration
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = EmployeeMapper.class)
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:workflow;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
            var factory = new MybatisSqlSessionFactoryBean();
            var configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            factory.setConfiguration(configuration);
            factory.setDataSource(dataSource);
            return factory.getObject();
        }
        @Bean PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }
        @Bean EmployeeBusinessService service(EmployeeMapper employees, LeaveBalanceMapper balances,
                                              LeaveApplicationMapper leaves, ReimbursementApplicationMapper reimbursements) {
            return new EmployeeBusinessService(employees, balances, leaves, reimbursements);
        }
    }

    @Autowired EmployeeBusinessService service;
    @Autowired DataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach void resetDatabase() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP ALL OBJECTS");
        jdbc.execute("CREATE TABLE employees(employee_id VARCHAR(32) PRIMARY KEY, name VARCHAR(64), department VARCHAR(64), job_position VARCHAR(128), email VARCHAR(128), phone VARCHAR(32), join_date DATE)");
        jdbc.execute("CREATE TABLE leave_balances(employee_id VARCHAR(32) PRIMARY KEY, annual_leave INT, sick_leave INT, marriage_leave INT, maternity_leave INT)");
        jdbc.execute("CREATE TABLE leave_applications(application_id VARCHAR(32) PRIMARY KEY, employee_id VARCHAR(32), leave_type VARCHAR(32), start_date DATE, end_date DATE, days INT, reason VARCHAR(512), status VARCHAR(32), apply_date DATE, reviewer_id VARCHAR(64), review_comment VARCHAR(512), reviewed_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE reimbursement_applications(application_id VARCHAR(32) PRIMARY KEY, employee_id VARCHAR(32), type VARCHAR(32), amount DECIMAL(12,2), description VARCHAR(512), invoice_number VARCHAR(128), status VARCHAR(32), apply_date DATE, reviewer_id VARCHAR(64), review_comment VARCHAR(512), reviewed_at TIMESTAMP)");
        jdbc.update("INSERT INTO employees(employee_id,name,department) VALUES('E001','张三','研发')");
        jdbc.update("INSERT INTO leave_balances VALUES('E001',5,10,3,30)");
    }

    private String request(String type, int days) {
        var result = service.applyLeave("E001", type, LocalDate.of(2026, 12, 14),
                LocalDate.of(2026, 12, 14).plusDays(days - 1), "测试申请");
        assertTrue(result.success(), result.message());
        return result.applicationId();
    }
    private int annualBalance() {
        return jdbc.queryForObject("SELECT annual_leave FROM leave_balances WHERE employee_id='E001'", Integer.class);
    }

    @Test void approvalDeductsOnceAndRejectionDoesNotDeduct() {
        String approved = request("ANNUAL", 2);
        assertEquals(5, annualBalance());
        service.reviewLeaveApplication(approved, "APPROVED", "同意", "HR1");
        assertEquals(3, annualBalance());
        assertThrows(IllegalStateException.class, () -> service.reviewLeaveApplication(approved, "APPROVED", "重试", "HR2"));
        service.reviewLeaveApplication(request("ANNUAL", 1), "REJECTED", "驳回", "HR1");
        assertEquals(3, annualBalance());
    }

    @Test void insufficientBalanceLeavesApplicationPending() {
        String first = request("ANNUAL", 4);
        String second = request("ANNUAL", 4);
        service.reviewLeaveApplication(first, "APPROVED", "同意", "HR1");
        assertThrows(IllegalStateException.class, () -> service.reviewLeaveApplication(second, "APPROVED", "同意", "HR1"));
        assertEquals(1, annualBalance());
        assertEquals("PENDING", service.findLeaveApplication(second).orElseThrow().getStatus());
    }

    @Test void failedApplicationUpdateRollsBackBalanceDeduction() {
        String id = request("ANNUAL", 2);
        jdbc.execute("ALTER TABLE leave_applications ADD CONSTRAINT reject_approval CHECK(status <> 'APPROVED')");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> service.reviewLeaveApplication(id, "APPROVED", "同意", "HR1"));
        assertEquals(5, annualBalance());
        assertEquals("PENDING", service.findLeaveApplication(id).orElseThrow().getStatus());
    }

    @Test void personalLeaveDoesNotNeedBalanceAndUnknownTypesAreRejected() {
        jdbc.update("DELETE FROM leave_balances");
        service.reviewLeaveApplication(request("PERSONAL", 2), "APPROVED", "同意", "HR1");
        assertFalse(service.applyLeave("E001", "ANNUAL", LocalDate.now(), LocalDate.now(), "申请").success());
        assertFalse(service.applyLeave("E001", "UNKNOWN", LocalDate.now(), LocalDate.now(), "申请").success());
    }

    @Test void concurrentReviewOfSameRequestDeductsOnce() throws Exception {
        String id = request("ANNUAL", 2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        Callable<Boolean> approve = () -> {
            ready.countDown();
            assertTrue(start.await(5, TimeUnit.SECONDS));
            try { service.reviewLeaveApplication(id, "APPROVED", "同意", "HR1"); return true; }
            catch (IllegalStateException alreadyReviewed) { return false; }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = List.of(executor.submit(approve), executor.submit(approve));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(1, results.stream().filter(result -> {
                try { return result.get(); } catch (Exception error) { throw new RuntimeException(error); }
            }).count());
        }
        assertEquals(3, annualBalance());
    }

    @Test void concurrentRequestsCannotOverdrawBalance() throws Exception {
        String first = request("ANNUAL", 4);
        String second = request("ANNUAL", 4);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = List.of(executor.submit(() -> {
                ready.countDown(); assertTrue(start.await(5, TimeUnit.SECONDS)); return approveSafely(first);
            }), executor.submit(() -> {
                ready.countDown(); assertTrue(start.await(5, TimeUnit.SECONDS)); return approveSafely(second);
            }));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            assertNotEquals(results.get(0).get(), results.get(1).get());
        }
        assertEquals(1, annualBalance());
    }

    private boolean approveSafely(String id) {
        try { service.reviewLeaveApplication(id, "APPROVED", "同意", "HR1"); return true; }
        catch (IllegalStateException insufficientBalance) { return false; }
    }

    @Test void reimbursementReviewsAreAlsoSingleUse() {
        var result = service.applyReimbursement("E001", "TRAVEL", 80, "交通费", "INV-1");
        service.reviewReimbursementApplication(result.applicationId(), "APPROVED", "同意", "HR1");
        assertThrows(IllegalStateException.class, () -> service.reviewReimbursementApplication(
                result.applicationId(), "REJECTED", "重复审批", "HR2"));
    }

    @Test void newApplicationIdsRemainQueryableThroughNaturalLanguage() {
        String id = request("ANNUAL", 1);
        assertTrue(id.matches("L[A-F0-9]{30}"));
        assertEquals(id, new ToolArgumentParser(new com.shixi.tool.TimeTools()).extractLeaveApplicationId("查询 " + id + " 的状态").orElseThrow());
        assertEquals(ToolIntentClassifier.RouteType.BUSINESS_TOOL,
                new ToolIntentClassifier().classify("查询 " + id + " 的状态").routeType());
    }
}
