package com.shixi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApprovalTestDatabaseTest {
    @Test
    void readsDatabaseNameFromJdbcUrl() {
        assertEquals("approval_test", ApprovalTestDatabase.databaseName(
                "jdbc:mysql://127.0.0.1:3306/approval_test?allowPublicKeyRetrieval=true&useSSL=false"));
        assertEquals("enterprise_ai_agent", ApprovalTestDatabase.databaseName(
                "jdbc:mysql://localhost:3306/enterprise_ai_agent?serverTimezone=Asia/Shanghai"));
    }

    @Test
    void refusesApplicationAndDemoDatabase() {
        var error = assertThrows(IllegalStateException.class, () -> ApprovalTestDatabase.rejectApplicationDatabase(
                "jdbc:mysql://127.0.0.1:3306/enterprise_ai_agent?useSSL=false"));
        assertTrue(error.getMessage().contains("enterprise_ai_agent"));
        assertDoesNotThrow(() -> ApprovalTestDatabase.rejectApplicationDatabase(
                "jdbc:mysql://127.0.0.1:3307/approval_test?useSSL=false"));
    }
}
