package com.shixi.business.service;

import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LeaveApplicationReservationTest {
    private static final String ID = "L12345678ABCD";
    private final LeaveBalanceMapper balances = mock(LeaveBalanceMapper.class);
    private final LeaveApplicationMapper applications = mock(LeaveApplicationMapper.class);
    private final ApprovalService approvals = mock(ApprovalService.class);
    private final EmployeeBusinessService service = new EmployeeBusinessService(mock(EmployeeMapper.class),
            balances, applications, mock(ReimbursementApplicationMapper.class),
            mock(com.shixi.business.mapper.ApplicationIdentityLockMapper.class), approvals,
            org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));

    @org.junit.jupiter.api.BeforeEach
    void singleStageFixture() {
        when(approvals.terminal(anyString(), anyString(), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(true);
    }

    @Test
    void approvingAnExistingRandomIdDoesNotChargeTwice() {
        pending("ANNUAL", null);
        when(applications.reviewIfPending(ID, "APPROVED", true, "HR1", "通过")).thenReturn(1);

        service.reviewLeaveApplication(ID, "APPROVED", "通过", "HR1");

        verifyNoInteractions(balances);
    }

    @Test
    void rejectingAnExistingRandomIdRefundsTheReservation() {
        pending("ANNUAL", null);
        when(applications.reviewIfPending(ID, "REJECTED", false, "HR1", "驳回")).thenReturn(1);
        when(balances.release("E001", "ANNUAL", 1)).thenReturn(1);

        service.reviewLeaveApplication(ID, "REJECTED", "驳回", "HR1");

        verify(balances).release("E001", "ANNUAL", 1);
    }

    @Test
    void explicitFalseOverridesTheHistoricalIdFormat() {
        pending("ANNUAL", false);
        when(applications.reviewIfPending(ID, "APPROVED", true, "HR1", "通过")).thenReturn(1);
        when(balances.reserve("E001", "ANNUAL", 1)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> service.reviewLeaveApplication(ID, "APPROVED", "通过", "HR1"));

        verify(balances).reserve("E001", "ANNUAL", 1);
    }

    @Test
    void personalLeaveNeverRefundsEvenWithARandomId() {
        pending("PERSONAL", null);
        when(applications.reviewIfPending(ID, "REJECTED", false, "HR1", "驳回")).thenReturn(1);

        service.reviewLeaveApplication(ID, "REJECTED", "驳回", "HR1");

        verifyNoInteractions(balances);
    }

    private void pending(String type, Boolean reserved) {
        LocalDate day = LocalDate.of(2026, 9, 5);
        when(applications.selectById(ID)).thenReturn(new LeaveApplicationEntity(ID, "E001", type,
                day, day, 1, "休假", "PENDING", day, null, null, null, reserved));
    }
}
