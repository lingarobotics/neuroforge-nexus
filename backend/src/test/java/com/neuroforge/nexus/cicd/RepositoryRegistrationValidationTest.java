package com.neuroforge.nexus.cicd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.neuroforge.nexus.cicd.domain.CicdEnums.GitHubInstallationStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ProviderType;
import com.neuroforge.nexus.cicd.domain.GitHubAppInstallation;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.integration.github.GitHubIntegrationService;
import com.neuroforge.nexus.cicd.repository.GitHubAppInstallationRepository;
import com.neuroforge.nexus.cicd.service.ProviderConnectionService;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.CredentialStatus;
import com.neuroforge.nexus.domain.EmploymentStatus;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import com.neuroforge.nexus.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:m3reporeg;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.default_schema=",
        "spring.flyway.enabled=false",
        "admin-transfer.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "cicd.credential-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "kafka.task-events.enabled=false"
})
@Transactional
class RepositoryRegistrationValidationTest {

    @Autowired private UserRepository users;
    @Autowired private ProjectRepository projects;
    @Autowired private ProjectMembershipRepository memberships;
    @Autowired private ProviderConnectionService connectionService;
    @Autowired private GitHubIntegrationService gitHubService;
    @Autowired private GitHubAppInstallationRepository installationRepo;

    private UserAccount admin;
    private UserAccount activePm;
    private UserAccount noticePm;
    private UserAccount devops;
    private Project projectA;
    private Project projectB;
    private GitHubAppInstallation activeInstall;

    @BeforeEach
    void setUp() {
        admin = saveUser("ADM", AppRole.ADMIN, EmploymentStatus.ACTIVE);
        activePm = saveUser("PM-ACT", AppRole.PROJECT_MANAGER, EmploymentStatus.ACTIVE);
        noticePm = saveUser("PM-NOT", AppRole.PROJECT_MANAGER, EmploymentStatus.IN_NOTICE_PERIOD);
        devops = saveUser("DEVOPS", AppRole.DEVOPS_ENGINEER, EmploymentStatus.ACTIVE);

        projectA = new Project();
        projectA.name = "Project A";
        projectA.status = "ACTIVE";
        projectA.owner = activePm;
        projectA = projects.save(projectA);

        projectB = new Project();
        projectB.name = "Project B";
        projectB.status = "ACTIVE";
        projectB.owner = activePm;
        projectB = projects.save(projectB);

        ProviderConnection conn = connectionService.register(
                admin, "gh-" + UUID.randomUUID().toString().substring(0, 6),
                ProviderType.GITHUB_APP, "https://api.github.com", "GITHUB_APP",
                "12345", "-----BEGIN PRIVATE KEY-----\nTEST\n-----END PRIVATE KEY-----", "sec", false);

        activeInstall = new GitHubAppInstallation();
        activeInstall.connection = conn;
        activeInstall.installationId = 5550001L;
        activeInstall.accountLogin = "lingarobotics";
        activeInstall.stateToken = UUID.randomUUID().toString();
        activeInstall.lifecycleStatus = GitHubInstallationStatus.ACTIVE;
        activeInstall.initiatedBy = admin;
        activeInstall = installationRepo.save(activeInstall);
    }

    @Test
    void rejectsInNoticePeriodAndDisallowedRoleForResponsibleEmployee() {
        ResponseStatusException noticeEx = assertThrows(ResponseStatusException.class,
                () -> gitHubService.registerRepository(
                        admin, projectA.id, activeInstall.id, "9001", "lingarobotics", "repo-1",
                        "https://github.com/lingarobotics/repo-1", "main", noticePm.userId, null, List.of()));
        assertEquals(HttpStatus.BAD_REQUEST, noticeEx.getStatusCode());

        ResponseStatusException devopsRespEx = assertThrows(ResponseStatusException.class,
                () -> gitHubService.registerRepository(
                        admin, projectA.id, activeInstall.id, "9002", "lingarobotics", "repo-2",
                        "https://github.com/lingarobotics/repo-2", "main", devops.userId, null, List.of()));
        assertEquals(HttpStatus.BAD_REQUEST, devopsRespEx.getStatusCode());

        ResponseStatusException devopsActorEx = assertThrows(ResponseStatusException.class,
                () -> gitHubService.registerRepository(
                        devops, projectA.id, activeInstall.id, "9003", "lingarobotics", "repo-3",
                        "https://github.com/lingarobotics/repo-3", "main", activePm.userId, null, List.of()));
        assertEquals(HttpStatus.FORBIDDEN, devopsActorEx.getStatusCode());
    }

    @Test
    void enforcesGlobalRepositoryUniquenessAcrossProjects() {
        RepositoryIntegration saved = gitHubService.registerRepository(
                activePm, projectA.id, activeInstall.id, "888001", "lingarobotics", "learning-insights-lgc",
                "https://github.com/lingarobotics/learning-insights-lgc", "main", activePm.userId, null, List.of());
        assertEquals("888001", saved.externalRepoId);

        ResponseStatusException dupEx = assertThrows(ResponseStatusException.class,
                () -> gitHubService.registerRepository(
                        admin, projectB.id, activeInstall.id, "888001", "lingarobotics", "learning-insights-lgc",
                        "https://github.com/lingarobotics/learning-insights-lgc", "main", admin.userId, null, List.of()));
        assertEquals(HttpStatus.CONFLICT, dupEx.getStatusCode());
    }

    private UserAccount saveUser(String prefix, AppRole role, EmploymentStatus status) {
        UserAccount u = new UserAccount();
        u.userId = prefix + "-" + UUID.randomUUID().toString().substring(0, 6);
        u.email = u.userId.toLowerCase() + "@neuroforge.test";
        u.name = prefix;
        u.role = role;
        u.employmentStatus = status;
        u.credentialStatus = CredentialStatus.ACTIVE;
        u.keycloakSubject = "sub-" + u.userId;
        return users.save(u);
    }
}
