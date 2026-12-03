package com.neuroforge.nexus.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.ResignationRequest;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.service.EmployeeService;
import com.neuroforge.nexus.service.ResignationService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=PUBLIC",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.url=jdbc:h2:mem:resignation-pending-query;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ResignationPendingQueryTest {
    @Autowired
    private UserRepository users;

    @Autowired
    private ResignationRequestRepository requests;

    @Autowired
    private AuditLogRepository auditLogs;

    @Autowired
    private EntityManager entityManager;

    @Test
    void pendingResignationsPopulateEmployeeNameAndApplicationId() {
        UserAccount employee = new UserAccount();
        employee.userId = "EMPLOYEE_0002";
        employee.keycloakSubject = "employee-subject-2";
        employee.name = "Maharaja";
        employee.email = "maharaja@example.test";
        employee.role = AppRole.DEVELOPER;
        employee.employmentStatus = EmploymentStatus.ACTIVE;
        employee.credentialStatus = CredentialStatus.ACTIVE;
        employee = users.saveAndFlush(employee);

        ResignationRequest pending = new ResignationRequest();
        pending.employee = employee;
        pending.reason = "I would like to resign my job";
        pending.status = "PENDING";
        requests.saveAndFlush(pending);

        entityManager.clear();

        ResignationService service = new ResignationService(
                requests,
                users,
                Mockito.mock(EmployeeService.class),
                auditLogs,
                Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneOffset.UTC));

        var results = service.pending();

        assertEquals(1, results.size());
        assertEquals("EMPLOYEE_0002", results.getFirst().employeeUserId());
        assertEquals("Maharaja", results.getFirst().employeeName());
        assertEquals("I would like to resign my job", results.getFirst().reason());
    }
}
