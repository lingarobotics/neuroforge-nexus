package com.neuroforge.nexus.service;

import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.UserRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NoticeTerminationService {
    private final UserRepository users;
    private final EmployeeService employees;
    private final NoticePeriodPolicy policy;

    public NoticeTerminationService(
            UserRepository users,
            EmployeeService employees,
            NoticePeriodPolicy policy) {
        this.users = users;
        this.employees = employees;
        this.policy = policy;
    }

    public RunResult terminateDueEmployees() {
        LocalDate today = policy.today();
        List<UserAccount> dueEmployees = users.findAllByEmploymentStatusAndExpectedLastWorkingDateLessThanEqualOrderByExpectedLastWorkingDateAsc(
                EmploymentStatus.IN_NOTICE_PERIOD, today);
        int terminated = 0;
        int noLongerEligible = 0;
        for (UserAccount employee : dueEmployees) {
            try {
                employees.terminateDueNoticePeriod(employee.userId, today);
                terminated++;
            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode().value() != 409) {
                    throw exception;
                }
                noLongerEligible++;
            }
        }
        return new RunResult(dueEmployees.size(), terminated, noLongerEligible, today);
    }

    public record RunResult(int due, int terminated, int noLongerEligible, LocalDate evaluatedDate) {
    }
}
