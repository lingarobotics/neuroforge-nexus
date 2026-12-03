package com.neuroforge.nexus.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class NoticeTerminationServiceTest {
    @Test
    void processesDueEmployeesUsingTheIstCalendarDate() {
        UserRepository users = mock(UserRepository.class);
        EmployeeService employees = mock(EmployeeService.class);
        NoticePeriodPolicy policy = new NoticePeriodPolicy(
                Clock.fixed(Instant.parse("2026-12-01T18:30:00Z"), ZoneOffset.UTC),
                90,
                "Asia/Kolkata");
        UserAccount dueEmployee = new UserAccount();
        dueEmployee.userId = "EMPLOYEE-00001";
        when(users.findAllByEmploymentStatusAndExpectedLastWorkingDateLessThanEqualOrderByExpectedLastWorkingDateAsc(
                EmploymentStatus.IN_NOTICE_PERIOD, LocalDate.of(2026, 12, 2)))
                .thenReturn(List.of(dueEmployee));

        NoticeTerminationService service = new NoticeTerminationService(users, employees, policy);
        NoticeTerminationService.RunResult result = service.terminateDueEmployees();

        verify(employees).terminateDueNoticePeriod("EMPLOYEE-00001", LocalDate.of(2026, 12, 2));
        assertEquals(1, result.due());
        assertEquals(1, result.terminated());
        assertEquals(0, result.noLongerEligible());
        assertEquals(LocalDate.of(2026, 12, 2), result.evaluatedDate());
    }
}
