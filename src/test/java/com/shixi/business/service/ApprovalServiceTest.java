package com.shixi.business.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.shixi.business.mapper.*;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApprovalServiceTest {
    @AfterEach
    void clear() {
        CurrentUserContext.clear();
    }

    @Test
    void policyBoundaries() {
        assertEquals(List.of("MANAGER", "FINANCE"), roles(ApprovalService.expense(new BigDecimal("2000.00"))));
        assertEquals(List.of("MANAGER", "DIRECTOR", "FINANCE"), roles(ApprovalService.expense(new BigDecimal("2000.01"))));
        assertEquals(List.of("MANAGER"), roles(ApprovalService.leave(2)));
        assertEquals(List.of("MANAGER", "DIRECTOR"), roles(ApprovalService.leave(3)));
        assertEquals(ApprovalService.leave(3), ApprovalService.leave(5));
        assertEquals(List.of("MANAGER", "DIRECTOR", "HR", "HR_LEAD"), roles(ApprovalService.leave(6)));
    }

    private List<String> roles(List<ApprovalMapper.Step> steps) {
        return steps.stream().map(ApprovalMapper.Step::role).toList();
    }

    private void login(String id, String role) {
        CurrentUserContext.set(new CurrentUser(id, id, id, id, role));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "APPROVAL_TEST_JDBC", matches = ".+")
    void mysqlWorkflow() throws Exception {
        var db = new DriverManagerDataSource(System.getenv("APPROVAL_TEST_JDBC"),
                System.getenv("APPROVAL_TEST_USER"), System.getenv("APPROVAL_TEST_PASSWORD"));
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(db);
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("test", new JdbcTransactionFactory(), db));
        config.addMapper(EmployeeMapper.class);
        config.addMapper(LeaveApplicationMapper.class);
        config.addMapper(LeaveBalanceMapper.class);
        config.addMapper(ReimbursementApplicationMapper.class);
        config.addMapper(ApprovalMapper.class);
        config.addMapper(ApplicationIdentityLockMapper.class);
        try (var session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(false)) {
            var employees = session.getMapper(EmployeeMapper.class);
            var steps = session.getMapper(ApprovalMapper.class);
            var service = new EmployeeBusinessService(employees, session.getMapper(LeaveBalanceMapper.class),
                    session.getMapper(LeaveApplicationMapper.class), session.getMapper(ReimbursementApplicationMapper.class),
                    session.getMapper(ApplicationIdentityLockMapper.class),
                    new ApprovalService(steps, employees),
            org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));
            try (var sql = session.getConnection().createStatement()) {
                for (int i = 1; i <= 6; i++) {
                    sql.executeUpdate("INSERT INTO employees VALUES ('T" + i + "','测试','"
                            + (i == 6 ? "外部" : "技术") + "','员工','','','2020-01-01')");
                }
                sql.executeUpdate("INSERT INTO employee_managers VALUES ('T1','T2')");
                sql.executeUpdate("INSERT INTO leave_balances VALUES ('T1',10,0,0,0)");
            }
            String id = service.applyReimbursement("T1", "TRAVEL", new BigDecimal("2500"), "差旅", null).applicationId();
            assertEquals(3, steps.steps(id).size());
            login("T4", "HR");
            assertThrows(ForbiddenException.class, () -> service.reviewReimbursementApplication(id, "APPROVED", "通过", "T4"));
            for (String denied : List.of("T1", "T3", "T6")) {
                login(denied, "MANAGER");
                assertThrows(ForbiddenException.class, () -> service.reviewReimbursementApplication(id, "APPROVED", "通过", denied));
            }
            login("T2", "MANAGER");
            assertEquals("PENDING", service.reviewReimbursementApplication(id, "APPROVED", "通过", "T2").application().status());
            assertEquals(0, steps.decide(id, 1, "MANAGER", "REJECTED", "T6", "T6", "重复"));
            login("T2", "DIRECTOR");
            assertThrows(ForbiddenException.class, () -> service.reviewReimbursementApplication(id, "APPROVED", "通过", "T2"));
            login("T6", "DIRECTOR");
            assertThrows(ForbiddenException.class, () -> service.reviewReimbursementApplication(id, "APPROVED", "通过", "T6"));
            login("T3", "DIRECTOR");
            assertEquals("PENDING", service.reviewReimbursementApplication(id, "APPROVED", "通过", "T3").application().status());
            login("T5", "FINANCE");
            assertEquals("APPROVED", service.reviewReimbursementApplication(id, "APPROVED", "通过", "T5").application().status());
            assertThrows(IllegalStateException.class, () -> service.reviewReimbursementApplication(id, "APPROVED", "重复", "T5"));

            LocalDate start = LocalDate.now();
            String leave = service.applyLeave("T1", "ANNUAL", start, start.plusDays(5), "休假").applicationId();
            login("T2", "MANAGER");
            service.reviewLeaveApplication(leave, "APPROVED", "通过", "T2");
            login("T3", "DIRECTOR");
            service.reviewLeaveApplication(leave, "APPROVED", "通过", "T3");
            login("T4", "HR");
            assertEquals("PENDING", service.reviewLeaveApplication(leave, "APPROVED", "通过", "T4").application().status());
            assertEquals(4, service.findLeaveBalance("T1").orElseThrow().getAnnualLeave());
            login("T5", "HR_LEAD");
            assertEquals("REJECTED", service.reviewLeaveApplication(leave, "REJECTED", "退回", "T5").application().status());
            assertEquals(10, service.findLeaveBalance("T1").orElseThrow().getAnnualLeave());
            session.rollback();
        }
    }
}
