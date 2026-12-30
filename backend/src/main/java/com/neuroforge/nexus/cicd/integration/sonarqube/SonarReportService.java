package com.neuroforge.nexus.cicd.integration.sonarqube;

import com.neuroforge.nexus.cicd.domain.CicdEnums.AnalysisLifecycleStatus;
import com.neuroforge.nexus.cicd.domain.CicdEnums.AssociationStatus;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun.RunStatus;
import com.neuroforge.nexus.cicd.domain.ProviderConnection;
import com.neuroforge.nexus.cicd.repository.SonarQubeAnalysisRepository;
import com.neuroforge.nexus.cicd.security.CicdAccessService;
import com.neuroforge.nexus.domain.UserAccount;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Read one section on demand. Only the quality gate is addressed by analysis ID. */
@Service
public class SonarReportService {
    public enum Section { GATE, ISSUES, FILES, LINES, HOTSPOTS, HISTORY }
    public record Report(String gateStatus, List<Map<String, String>> rows, Integer total, boolean more) {}

    private final CicdAccessService access;
    private final SonarQubeAnalysisRepository analyses;
    private final SonarQubeApiClient client;

    public SonarReportService(CicdAccessService access, SonarQubeAnalysisRepository analyses, SonarQubeApiClient client) {
        this.access = access;
        this.analyses = analyses;
        this.client = client;
    }

    public Report read(UserAccount actor, Long projectId, Long runId, Section section, int page, String file, int linePage) {
        access.requireProjectAccess(actor, projectId);
        if (page < 1 || page > 10000 || linePage < 1 || linePage > 10000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid report page");
        }
        var analysis = analyses.findByCodeAnalysisRunIdAndEvidenceServerIdIsNotNull(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Analysis unavailable"));
        var run = analysis.codeAnalysisRun;
        var association = analysis.association;
        if (run == null || !runId.equals(run.id) || !projectId.equals(run.project.id)
                || !projectId.equals(association.project.id) || !projectId.equals(run.repositoryIntegration.project.id)
                || !association.id.equals(run.association.id)
                || !association.repositoryIntegration.id.equals(run.repositoryIntegration.id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Analysis unavailable");
        }
        var connection = association.connection;
        String key = association.sonarProjectKey;
        if (run.status != RunStatus.COMPLETED || analysis.lifecycleStatus != AnalysisLifecycleStatus.COMPLETED
                || association.status != AssociationStatus.ACTIVE || !connection.id.equals(analysis.evidenceServerId)
                || run.analysisId == null || run.analysisId.isBlank() || !run.analysisId.equals(analysis.analysisId)
                || run.ceTaskId == null || !run.ceTaskId.equals(analysis.ceTaskId)
                || key.isBlank() || key.contains(",")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Completed analysis with matching origin required");
        }
        return switch (section) {
            case GATE -> gate(client.getQualityGateByAnalysisId(connection, analysis.analysisId));
            case ISSUES -> findings(client.issues(connection, key, page), key, "issues");
            case HOTSPOTS -> findings(client.hotspots(connection, key, page), key, "hotspots");
            case FILES -> files(client.files(connection, key, page), key);
            case LINES -> lines(connection, key, page, file, linePage);
            case HISTORY -> history(client.history(connection, key, page));
        };
    }

    private static Report gate(Map<String, Object> response) {
        if (!(response.get("projectStatus") instanceof Map<?, ?> gate)) throw invalid();
        var rows = new ArrayList<Map<String, String>>();
        for (var condition : entries(gate, "conditions")) {
            rows.add(fields(condition, "metricKey", "status", "comparator", "errorThreshold", "actualValue"));
        }
        return new Report(required(gate, "status"), rows, rows.size(), false);
    }

    private static Report findings(Map<String, Object> response, String project, String collection) {
        var rows = new ArrayList<Map<String, String>>();
        for (var item : entries(response, collection)) {
            if (!project.equals(item.get("project"))) throw invalid();
            var row = fields(item, "severity", "type", "line", "message", "status", "rule",
                    "securityCategory", "vulnerabilityProbability", "resolution");
            String component = required(item, "component");
            row.put("path", component.startsWith(project + ":") ? component.substring(project.length() + 1) : component);
            rows.add(row);
        }
        return paged(response, rows);
    }

    private static Report files(Map<String, Object> response, String project) {
        if (!(response.get("baseComponent") instanceof Map<?, ?> base) || !project.equals(base.get("key"))) throw invalid();
        var rows = new ArrayList<Map<String, String>>();
        for (var item : entries(response, "components")) {
            String key = required(item, "key");
            if (!key.startsWith(project + ":") || !"FIL".equals(item.get("qualifier"))) throw invalid();
            var row = fields(item, "key", "path");
            for (var measure : entries(item, "measures")) {
                String metric = required(measure, "metric");
                if (SonarQubeApiClient.FILE_METRICS.contains(metric) && measure.get("value") instanceof String value) {
                    row.put(metric, value);
                }
            }
            rows.add(row);
        }
        return paged(response, rows);
    }

    private Report lines(ProviderConnection connection, String project, int page, String file, int linePage) {
        // Never forward an arbitrary browser-supplied component key to the source endpoint.
        var allowed = files(client.files(connection, project, page), project).rows().stream()
                .map(row -> row.get("key")).filter(key -> key.equals(file)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File no longer on this page"));
        int from = (linePage - 1) * 200 + 1;
        var sources = entries(client.lines(connection, allowed, from, from + 200), "sources");
        var rows = new ArrayList<Map<String, String>>();
        for (var source : sources) {
            if (!(source.get("line") instanceof Number number)) throw invalid();
            if (number.intValue() >= from + 200) continue;
            boolean uncovered = source.get("lineHits") instanceof Number hits && hits.intValue() == 0;
            boolean duplicated = Boolean.TRUE.equals(source.get("duplicated"));
            if (uncovered || duplicated) {
                rows.add(Map.of("line", number.toString(), "uncovered", Boolean.toString(uncovered),
                        "duplicated", Boolean.toString(duplicated)));
            }
        }
        return new Report(null, rows, null, sources.size() > 200);
    }

    private static Report history(Map<String, Object> response) {
        var dates = new LinkedHashMap<String, Map<String, String>>();
        for (var measure : entries(response, "measures")) {
            String metric = required(measure, "metric");
            if (!SonarQubeApiClient.HISTORY_METRICS.contains(metric)) continue;
            for (var point : entries(measure, "history")) {
                String date = required(point, "date");
                var row = dates.computeIfAbsent(date, d -> new LinkedHashMap<>(Map.of("date", d)));
                if (point.get("value") instanceof String value) row.put(metric, value);
            }
        }
        return paged(response, List.copyOf(dates.values()));
    }

    private static Report paged(Map<String, Object> response, List<Map<String, String>> rows) {
        if (!(response.get("paging") instanceof Map<?, ?> paging)
                || !(paging.get("total") instanceof Number total) || !(paging.get("pageIndex") instanceof Number page)
                || !(paging.get("pageSize") instanceof Number size)) throw invalid();
        return new Report(null, rows, total.intValue(), page.longValue() * size.intValue() < total.longValue());
    }

    private static List<Map<?, ?>> entries(Map<?, ?> parent, String field) {
        if (!(parent.get(field) instanceof List<?> values)) throw invalid();
        var result = new ArrayList<Map<?, ?>>();
        for (var value : values) {
            if (!(value instanceof Map<?, ?> item)) throw invalid();
            result.add(item);
        }
        return result;
    }

    private static Map<String, String> fields(Map<?, ?> item, String... names) {
        var row = new LinkedHashMap<String, String>();
        for (String name : names) {
            Object value = item.get(name);
            if (value instanceof String || value instanceof Number) row.put(name, value.toString());
        }
        return row;
    }

    private static String required(Map<?, ?> item, String name) {
        if (item.get(name) instanceof String value && !value.isBlank()) return value;
        throw invalid();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid SonarQube report response");
    }
}
