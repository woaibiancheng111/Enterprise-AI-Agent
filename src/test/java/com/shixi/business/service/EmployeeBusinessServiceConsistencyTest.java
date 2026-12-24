package com.shixi.business.service;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.LeaveBalanceEntity;
import com.shixi.business.mapper.ApplicationIdentityLockMapper;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmployeeBusinessServiceConsistencyTest {

    private final EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
    private final LeaveBalanceMapper leaveBalanceMapper = mock(LeaveBalanceMapper.class);
    private final LeaveApplicationMapper leaveApplicationMapper = mock(LeaveApplicationMapper.class);
    private final ReimbursementApplicationMapper reimbursementApplicationMapper = mock(ReimbursementApplicationMapper.class);
    private final ApplicationIdentityLockMapper identityLocks = mock(ApplicationIdentityLockMapper.class);
    private final ApprovalService approvals = mock(ApprovalService.class);
    private final EmployeeBusinessService service = new EmployeeBusinessService(
            employeeMapper, leaveBalanceMapper, leaveApplicationMapper, reimbursementApplicationMapper, identityLocks,
            approvals, org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));

    @BeforeEach
    void setUp() {
        when(employeeMapper.selectById("E001")).thenReturn(employee());
        when(employeeMapper.lockEmployeeId("E001")).thenReturn("E001");
        when(leaveApplicationMapper.lockOverlappingActive(any(), any(), any())).thenReturn(java.util.List.of());
    }

    @org.junit.jupiter.api.BeforeEach
    void singleStageFixture() {
        when(approvals.terminal(anyString(), anyString(), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(true);
    }

    @Test
    void rejectsNullDatesWithoutTouchingBalance() {
        EmployeeBusinessService.LeaveApplicationResult result = service.applyLeave(
                "E001", "ANNUAL", null, LocalDate.of(2026, 9, 10), "休假");

        assertFalse(result.success());
        assertTrue(result.message().contains("日期不能为空"));
        verify(leaveBalanceMapper, never()).reserve(any(), any(), anyInt());
    }

    @Test
    void rejectsDateRangeThatCannotFitApplicationDays() {
        EmployeeBusinessService.LeaveApplicationResult result = service.applyLeave(
                "E001", "ANNUAL", LocalDate.MIN, LocalDate.MAX, "休假");

        assertFalse(result.success());
        assertTrue(result.message().contains("日期范围超出"));
        verify(leaveBalanceMapper, never()).reserve(any(), any(), anyInt());
    }

    @Test
    void rejectsUnknownLeaveTypeBeforeReadingBalance() {
        EmployeeBusinessService.LeaveApplicationResult result = service.applyLeave(
                "E001", "SABBATICAL", LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 10), "休假");

        assertFalse(result.success());
        assertTrue(result.message().contains("请假类型不支持"));
        verify(leaveBalanceMapper, never()).selectById(any());
    }

    @Test
    void marksNewApplicationAsBalanceReservedAndUsesRandomCompatibleId() {
        when(leaveBalanceMapper.selectById("E001")).thenReturn(new LeaveBalanceEntity("E001", 10, 5, 2, 1));
        when(leaveBalanceMapper.reserve("E001", "ANNUAL", 2)).thenReturn(1);
        AtomicReference<LeaveApplicationEntity> inserted = new AtomicReference<>();
        doAnswer(invocation -> {
            inserted.set(invocation.getArgument(0));
            return 1;
        }).when(leaveApplicationMapper).insert(any(LeaveApplicationEntity.class));

        EmployeeBusinessService.LeaveApplicationResult result = service.applyLeave(
                "E001", "ANNUAL", LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 11), "休假");

        assertTrue(result.success());
        assertTrue(result.applicationId().matches("L[0-9A-F]{12}"));
        assertTrue(inserted.get().isBalanceReserved());
        verify(leaveBalanceMapper).reserve("E001", "ANNUAL", 2);
    }

    @Test
    void rejectsLegacyPendingWithoutReleasingUnreservedBalance() {
        LeaveApplicationEntity legacy = legacyPending(2);
        when(leaveApplicationMapper.selectById("L0001")).thenReturn(legacy);
        when(leaveApplicationMapper.reviewIfPending("L0001", "REJECTED", false, "U002", "不符合条件"))
                .thenReturn(1);

        EmployeeBusinessService.ReviewResult result = service.reviewLeaveApplication(
                "L0001", "REJECTED", "不符合条件", "U002");

        assertTrue(result.success());
        verify(leaveBalanceMapper, never()).release(any(), any(), anyInt());
    }

    @Test
    void settlesLegacyPendingBalanceOnlyWhenApproved() {
        LeaveApplicationEntity legacy = legacyPending(2);
        when(leaveApplicationMapper.selectById("L0001")).thenReturn(legacy);
        when(leaveApplicationMapper.reviewIfPending("L0001", "APPROVED", true, "U002", "余额充足"))
                .thenReturn(1);
        when(leaveBalanceMapper.reserve("E001", "ANNUAL", 2)).thenReturn(1);

        EmployeeBusinessService.ReviewResult result = service.reviewLeaveApplication(
                "L0001", "APPROVED", "余额充足", "U002");

        assertTrue(result.success());
        verify(leaveBalanceMapper).reserve("E001", "ANNUAL", 2);
        verify(leaveBalanceMapper, never()).release(any(), any(), anyInt());
    }

    @Test
    void releasesOnlyBalanceReservedApplicationOnRejection() {
        LeaveApplicationEntity reserved = legacyPending(2);
        reserved.setBalanceReserved(true);
        when(leaveApplicationMapper.selectById("L0001")).thenReturn(reserved);
        when(leaveApplicationMapper.reviewIfPending("L0001", "REJECTED", false, "U002", "不符合条件"))
                .thenReturn(1);
        when(leaveBalanceMapper.release("E001", "ANNUAL", 2)).thenReturn(1);

        EmployeeBusinessService.ReviewResult result = service.reviewLeaveApplication(
                "L0001", "REJECTED", "不符合条件", "U002");

        assertTrue(result.success());
        verify(leaveBalanceMapper).release("E001", "ANNUAL", 2);
    }

    @Test
    void doesNotTouchBalanceWhenConditionalReviewLosesRace() {
        LeaveApplicationEntity legacy = legacyPending(2);
        when(leaveApplicationMapper.selectById("L0001")).thenReturn(legacy);
        when(leaveApplicationMapper.reviewIfPending("L0001", "APPROVED", true, "U002", "通过"))
                .thenReturn(0);

        assertThrows(IllegalStateException.class, () -> service.reviewLeaveApplication(
                "L0001", "APPROVED", "通过", "U002"));
        verify(leaveBalanceMapper, never()).reserve(any(), any(), anyInt());
        verify(leaveBalanceMapper, never()).release(any(), any(), anyInt());
    }

    private EmployeeEntity employee() {
        return new EmployeeEntity("E001", "张三", "技术部", "工程师", "zhangsan@example.com",
                "13800000000", LocalDate.of(2020, 1, 1));
    }

    private LeaveApplicationEntity legacyPending(int days) {
        return new LeaveApplicationEntity("L0001", "E001", "ANNUAL",
                LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 10).plusDays(days - 1L), days,
                "休假", "PENDING", LocalDate.of(2026, 9, 1), null, null, null);
    }
}
