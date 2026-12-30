package com.neuroforge.nexus.cicd.integration.sonarqube;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.neuroforge.nexus.cicd.domain.CicdEnums.AnalysisLifecycleStatus;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.domain.RepositoryIntegration;
import com.neuroforge.nexus.cicd.domain.SonarQubeAnalysis;
import com.neuroforge.nexus.cicd.domain.SonarQubeProjectAssociation;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarReportService.Section;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SonarReportServiceTest {
    private final SonarQubeApiClient client = mock(SonarQubeApiClient.class);
    private final SonarQubeAnalysisRepository analyses = mock(SonarQubeAnalysisRepository.class);
    private final CicdAccessService access = mock(CicdAccessService.class);
    private final SonarReportService service = new SonarReportService(access, analyses, client);
    private final ProviderConnection connection = new ProviderConnection();
    private final UserAccount actor = new UserAccount();
    private final SonarQubeAnalysis analysis = new SonarQubeAnalysis();
    private final Map<String, Integer> paging = Map.of("pageIndex", 1, "pageSize", 25, "total", 1);

    @BeforeEach
    void setup() {
        var run = new CodeAnalysisRun();
        run.id = 6L;
        run.status = CodeAnalysisRun.RunStatus.COMPLETED;
        run.project = new Project();
        run.project.id = 2L;
        run.repositoryIntegration = new RepositoryIntegration();
        run.repositoryIntegration.id = 3L;
        run.repositoryIntegration.project = run.project;
        var mapping = new SonarQubeProjectAssociation();
        mapping.id = 4L;
        mapping.connection = connection;
        mapping.project = run.project;
        mapping.repositoryIntegration = run.repositoryIntegration;
        mapping.sonarProjectKey = "app";
        run.association = analysis.association = mapping;
        analysis.evidenceServerId = connection.id = 8L;
        analysis.lifecycleStatus = AnalysisLifecycleStatus.COMPLETED;
        analysis.codeAnalysisRun = run;
        analysis.analysisId = run.analysisId = "stored";
        analysis.ceTaskId = run.ceTaskId = "task";
        when(analyses.findByCodeAnalysisRunIdAndEvidenceServerIdIsNotNull(6L)).thenReturn(Optional.of(analysis));
    }

    @Test
    void verifiesFileMembershipAndNeverExposesSourceOrAuthors() {
        when(client.files(connection, "app", 1)).thenReturn(Map.of("baseComponent", Map.of("key", "app"),
                "paging", paging, "components", List.of(Map.of("key", "app:X", "path", "X", "qualifier", "FIL",
                        "measures", List.of(Map.of("metric", "coverage", "value", "0.0"))))));
        assertThrows(ResponseStatusException.class, () -> service.read(actor, 2L, 6L, Section.LINES, 1, "app:Y", 1));
        verify(client, never()).lines(any(), any(), anyInt(), anyInt());
        when(client.lines(connection, "app:X", 201, 401)).thenReturn(Map.of("sources", List.of(
                Map.of("line", 201, "lineHits", 0, "code", "private", "scmAuthor", "author"),
                Map.of("line", 202), Map.of("line", 203, "duplicated", true))));
        var report = service.read(actor, 2L, 6L, Section.LINES, 1, "app:X", 2);
        assertThat(report.rows()).containsExactly(
                Map.of("line", "201", "uncovered", "true", "duplicated", "false"),
                Map.of("line", "203", "uncovered", "false", "duplicated", "true"));
    }

    @Test
    void alignsSparseHistoryByDateAndKeepsZeroDistinctFromMissing() {
        when(client.history(connection, "app", 1)).thenReturn(Map.of("paging", paging, "measures", List.of(
                Map.of("metric", "coverage", "history", List.of(Map.of("date", "a", "value", "0.0"), Map.of("date", "b"))),
                Map.of("metric", "bugs", "history", List.of(Map.of("date", "b", "value", "2"))))));
        var report = service.read(actor, 2L, 6L, Section.HISTORY, 1, null, 1);
        assertThat(report.rows()).containsExactly(Map.of("date", "a", "coverage", "0.0"), Map.of("date", "b", "bugs", "2"));
    }

    @Test
    void rejectsWrongProjectOriginAndInvalidPagesBeforeProviderAccess() {
        assertThrows(ResponseStatusException.class, () -> service.read(actor, 3L, 6L, Section.GATE, 1, null, 1));
        assertThrows(ResponseStatusException.class, () -> service.read(actor, 2L, 6L, Section.FILES, 0, null, 1));
        analysis.evidenceServerId = 9L;
        assertThrows(ResponseStatusException.class, () -> service.read(actor, 2L, 6L, Section.ISSUES, 1, null, 1));
        verifyNoInteractions(client);
    }

    @Test
    void rejectsFindingsOutsideTheAssociatedProject() {
        when(client.hotspots(connection, "app", 1)).thenReturn(Map.of("paging", paging,
                "hotspots", List.of(Map.of("project", "other", "component", "other:X"))));
        assertThrows(ResponseStatusException.class, () -> service.read(actor, 2L, 6L, Section.HOTSPOTS, 1, null, 1));
    }
}
