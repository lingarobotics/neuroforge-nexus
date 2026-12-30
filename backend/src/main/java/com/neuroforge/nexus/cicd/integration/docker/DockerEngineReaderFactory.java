package com.neuroforge.nexus.cicd.integration.docker;

import com.neuroforge.nexus.cicd.domain.CicdEnums.ConnectionStatus;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection;
import com.neuroforge.nexus.cicd.domain.DockerEngineConnection.ConnectionType;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerIdentity;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerInspection;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerStatistics;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.DockerEventRecord;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineDiskUsage;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineInfoSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EngineVersionInfo;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EventBatch;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.EventWindow;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageIdentity;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageInspection;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageQuery;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ImageSnapshot;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.MountSummary;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.PortBindingSummary;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Creates a read-only DockerEngineReader for an approved, ACTIVE REMOTE_TLS connection.
 * Fails closed for unsupported transports (LOCAL_TCP, ISOLATED_RUNNER) or unapproved hosts.
 */
@Component
public class DockerEngineReaderFactory {

    private static final Set<String> ALLOWLISTED_LABEL_PREFIXES = Set.of(
            "org.opencontainers.image.",
            "com.neuroforge.");

    private final DockerEngineClient engineClient;

    public DockerEngineReaderFactory(DockerEngineClient engineClient) {
        this.engineClient = engineClient;
    }

    public DockerEngineReader openReader(DockerEngineConnection conn) {
        if (conn == null
                || conn.status != ConnectionStatus.ACTIVE
                || !conn.hostApproved
                || conn.approvedDestination == null
                || !conn.tlsEnabled
                || conn.connectionType != ConnectionType.REMOTE_TLS) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Docker Engine connection is not ACTIVE with approved REMOTE_TLS transport");
        }
        return new HttpsDockerEngineReader(conn, engineClient);
    }

    private static final class HttpsDockerEngineReader implements DockerEngineReader {
        private final DockerEngineConnection conn;
        private final DockerEngineClient client;
        private volatile String negotiatedApiVersion;

        private HttpsDockerEngineReader(DockerEngineConnection conn, DockerEngineClient client) {
            this.conn = conn;
            this.client = client;
            this.negotiatedApiVersion = conn.negotiatedApiVersion;
        }

        private String apiVersion() {
            if (negotiatedApiVersion != null && !negotiatedApiVersion.isBlank()) {
                return negotiatedApiVersion;
            }
            EngineVersionInfo v = version();
            negotiatedApiVersion = DockerEngineClient.negotiateApiVersion(v.apiVersion(), v.minApiVersion());
            return negotiatedApiVersion;
        }

        @Override
        public DockerEngineCapabilities capabilities() {
            return DockerEngineCapabilities.defaultForApi(apiVersion());
        }

        @Override
        public EngineVersionInfo version() {
            Map<String, Object> raw = client.getVersion(conn);
            DockerEngineClient.compatibleVersion(raw);
            String apiVer = asString(raw.get("ApiVersion"));
            String minApiVer = asString(raw.get("MinAPIVersion"));
            this.negotiatedApiVersion = DockerEngineClient.negotiateApiVersion(apiVer, minApiVer);
            return new EngineVersionInfo(
                    asString(raw.get("Version")),
                    apiVer,
                    minApiVer,
                    asString(raw.get("Os")),
                    asString(raw.get("Arch")));
        }

        @Override
        public EngineInfoSnapshot information() {
            Map<String, Object> raw = client.getInfo(conn, apiVersion());
            return new EngineInfoSnapshot(
                    asString(raw.get("ID")),
                    asString(raw.get("Name")),
                    asString(raw.get("OperatingSystem")),
                    asString(raw.get("Architecture")),
                    asInt(raw.get("NCPU")),
                    asLong(raw.get("MemTotal")),
                    asInt(raw.get("Containers")),
                    asInt(raw.get("ContainersRunning")),
                    asInt(raw.get("ContainersPaused")),
                    asInt(raw.get("ContainersStopped")),
                    asInt(raw.get("Images")));
        }

        @Override
        public List<ContainerSnapshot> containers(ContainerQuery query) {
            boolean all = query == null || query.all();
            int limit = query != null && query.limit() != null ? Math.min(Math.max(query.limit(), 1), 2000) : 2000;
            return client.listContainers(conn, apiVersion(), all).stream()
                    .limit(limit)
                    .map(HttpsDockerEngineReader::toContainerSnapshot)
                    .toList();
        }

        @Override
        public ContainerInspection inspectContainer(ContainerIdentity container) {
            Map<String, Object> raw = client.inspectContainer(conn, apiVersion(), container.dockerContainerId());
            Map<String, Object> stateMap = asMap(raw.get("State"));
            Map<String, Object> healthMap = asMap(stateMap.get("Health"));
            Map<String, Object> hostConfig = asMap(raw.get("HostConfig"));
            Map<String, Object> networkSettings = asMap(raw.get("NetworkSettings"));
            Map<String, Object> config = asMap(raw.get("Config"));
            Map<String, Object> networksMap = asMap(networkSettings.get("Networks"));
            return new ContainerInspection(
                    asString(raw.get("Id")),
                    stripLeadingSlash(asString(raw.get("Name"))),
                    asString(raw.get("Image")),
                    asString(config.get("Image")),
                    asString(stateMap.get("Status")),
                    asString(healthMap.get("Status")),
                    parseInstant(raw.get("Created")),
                    parseInstant(stateMap.get("StartedAt")),
                    parseInstant(stateMap.get("FinishedAt")),
                    asInt(raw.get("RestartCount")),
                    asLong(hostConfig.get("CpuQuota")),
                    asLong(hostConfig.get("CpuPeriod")),
                    asLong(hostConfig.get("Memory")),
                    extractPortsFromNetworkSettings(networkSettings),
                    new ArrayList<>(networksMap.keySet()),
                    extractMounts(raw.get("Mounts")),
                    filterLabels(asMap(config.get("Labels"))));
        }

        @Override
        public List<ImageSnapshot> images(ImageQuery query) {
            boolean all = query != null && query.all();
            return client.listImages(conn, apiVersion(), all).stream()
                    .map(raw -> new ImageSnapshot(
                            asString(raw.get("Id")),
                            asStringList(raw.get("RepoTags")),
                            asStringList(raw.get("RepoDigests")),
                            asLong(raw.get("Size")),
                            raw.get("Created") instanceof Number n ? Instant.ofEpochSecond(n.longValue()) : null))
                    .toList();
        }

        @Override
        public ImageInspection inspectImage(ImageIdentity image) {
            Map<String, Object> raw = client.inspectImage(conn, apiVersion(), image.dockerImageId());
            Map<String, Object> config = asMap(raw.get("Config"));
            Map<String, Object> rootFs = asMap(raw.get("RootFS"));
            return new ImageInspection(
                    asString(raw.get("Id")),
                    asStringList(raw.get("RepoTags")),
                    asStringList(raw.get("RepoDigests")),
                    asLong(raw.get("Size")),
                    parseInstant(raw.get("Created")),
                    asString(raw.get("Architecture")),
                    asString(raw.get("Os")),
                    asString(raw.get("Parent")),
                    asString(raw.get("Id")),
                    asStringList(rootFs.get("Layers")),
                    filterLabels(asMap(config.get("Labels"))));
        }

        @Override
        public ContainerStatistics statistics(ContainerIdentity container) {
            Map<String, Object> raw = client.containerStats(conn, apiVersion(), container.dockerContainerId());
            Map<String, Object> cpuStats = asMap(raw.get("cpu_stats"));
            Map<String, Object> cpuUsage = asMap(cpuStats.get("cpu_usage"));
            Map<String, Object> memStats = asMap(raw.get("memory_stats"));
            Map<String, Object> memDetailed = asMap(memStats.get("stats"));
            Long cacheBytes = firstNonNullLong(
                    asLong(memDetailed.get("inactive_file")),
                    asLong(memDetailed.get("cache")));
            Long[] net = sumNetworkBytes(asMap(raw.get("networks")));
            Long[] blk = sumBlockIoBytes(asMap(raw.get("blkio_stats")));
            Integer onlineCpus = asInt(cpuStats.get("online_cpus"));
            if (onlineCpus == null && cpuUsage.get("percpu_usage") instanceof List<?> perCpu) {
                onlineCpus = perCpu.size();
            }
            return new ContainerStatistics(
                    container.dockerContainerId(),
                    parseInstantOrNow(raw.get("read")),
                    asLong(cpuUsage.get("total_usage")),
                    asLong(cpuStats.get("system_cpu_usage")),
                    onlineCpus,
                    asLong(memStats.get("usage")),
                    cacheBytes,
                    asLong(memStats.get("limit")),
                    net[0],
                    net[1],
                    blk[0],
                    blk[1]);
        }

        @Override
        public EngineDiskUsage diskUsage() {
            Map<String, Object> raw = client.systemDf(conn, apiVersion());
            return new EngineDiskUsage(
                    sumSizeField(raw.get("Images"), "Size"),
                    sumSizeField(raw.get("Containers"), "SizeRw"),
                    sumNestedUsageDataSize(raw.get("Volumes")),
                    sumSizeField(raw.get("BuildCache"), "Size"));
        }

        @Override
        public EventBatch events(EventWindow window) {
            List<Map<String, Object>> rawEvents = client.events(conn, apiVersion(), window.since(), window.until());
            List<DockerEventRecord> records = new ArrayList<>();
            for (Map<String, Object> raw : rawEvents) {
                Map<String, Object> actor = asMap(raw.get("Actor"));
                Map<String, Object> attrs = asMap(actor.get("Attributes"));
                Long timeSec = asLong(raw.get("time"));
                Long timeNano = asLong(raw.get("timeNano"));
                Instant eventTime = timeSec != null ? Instant.ofEpochSecond(timeSec) : Instant.now();
                records.add(new DockerEventRecord(
                        eventTime,
                        timeNano,
                        asString(raw.get("Type")),
                        asString(actor.get("ID")),
                        asString(raw.get("Action")),
                        filterLabels(attrs)));
            }
            return new EventBatch(records, records.size() >= 256);
        }

        private static ContainerSnapshot toContainerSnapshot(Map<String, Object> raw) {
            List<String> names = asStringList(raw.get("Names"));
            String name = names.isEmpty() ? null : stripLeadingSlash(names.get(0));
            return new ContainerSnapshot(
                    asString(raw.get("Id")),
                    name,
                    asString(raw.get("Image")),
                    asString(raw.get("ImageID")),
                    asString(raw.get("State")),
                    asString(raw.get("Status")),
                    raw.get("Created") instanceof Number n ? Instant.ofEpochSecond(n.longValue()) : null,
                    extractPortList(raw.get("Ports")),
                    filterLabels(asMap(raw.get("Labels"))));
        }

        private static Map<String, String> filterLabels(Map<String, Object> rawLabels) {
            if (rawLabels.isEmpty()) {
                return Map.of();
            }
            Map<String, String> filtered = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : rawLabels.entrySet()) {
                String k = entry.getKey();
                if (k != null && ALLOWLISTED_LABEL_PREFIXES.stream().anyMatch(k::startsWith)
                        && entry.getValue() instanceof String v) {
                    filtered.put(k, v.length() > 512 ? v.substring(0, 512) : v);
                }
            }
            return filtered;
        }

        private static List<PortBindingSummary> extractPortList(Object rawPorts) {
            if (!(rawPorts instanceof List<?> list)) {
                return List.of();
            }
            List<PortBindingSummary> out = new ArrayList<>();
            for (Object item : list) {
                Map<String, Object> m = asMap(item);
                out.add(new PortBindingSummary(
                        asString(m.get("IP")),
                        asInt(m.get("PrivatePort")),
                        asInt(m.get("PublicPort")),
                        asString(m.get("Type"))));
            }
            return out;
        }

        private static List<PortBindingSummary> extractPortsFromNetworkSettings(Map<String, Object> networkSettings) {
            Map<String, Object> portsMap = asMap(networkSettings.get("Ports"));
            List<PortBindingSummary> out = new ArrayList<>();
            for (Map.Entry<String, Object> entry : portsMap.entrySet()) {
                String[] parts = entry.getKey().split("/", 2);
                Integer priv = parseIntOrNull(parts[0]);
                String type = parts.length > 1 ? parts[1] : "tcp";
                if (entry.getValue() instanceof List<?> bindings && !bindings.isEmpty()) {
                    for (Object b : bindings) {
                        Map<String, Object> bm = asMap(b);
                        out.add(new PortBindingSummary(
                                asString(bm.get("HostIp")),
                                priv,
                                parseIntOrNull(asString(bm.get("HostPort"))),
                                type));
                    }
                } else {
                    out.add(new PortBindingSummary(null, priv, null, type));
                }
            }
            return out;
        }

        private static List<MountSummary> extractMounts(Object rawMounts) {
            if (!(rawMounts instanceof List<?> list)) {
                return List.of();
            }
            List<MountSummary> out = new ArrayList<>();
            for (Object item : list) {
                Map<String, Object> m = asMap(item);
                out.add(new MountSummary(
                        asString(m.get("Type")),
                        asString(m.get("Destination")),
                        asString(m.get("Mode")),
                        m.get("RW") instanceof Boolean b ? b : null,
                        asString(m.get("Name"))));
            }
            return out;
        }

        private static Long[] sumNetworkBytes(Map<String, Object> networks) {
            if (networks.isEmpty()) {
                return new Long[] {null, null};
            }
            long rx = 0L;
            long tx = 0L;
            boolean any = false;
            for (Object val : networks.values()) {
                Map<String, Object> iface = asMap(val);
                Long r = asLong(iface.get("rx_bytes"));
                Long t = asLong(iface.get("tx_bytes"));
                if (r != null) { rx += r; any = true; }
                if (t != null) { tx += t; any = true; }
            }
            return any ? new Long[] {rx, tx} : new Long[] {null, null};
        }

        private static Long[] sumBlockIoBytes(Map<String, Object> blkio) {
            Object rawList = blkio.get("io_service_bytes_recursive");
            if (!(rawList instanceof List<?> list) || list.isEmpty()) {
                return new Long[] {null, null};
            }
            long read = 0L;
            long write = 0L;
            boolean any = false;
            for (Object item : list) {
                Map<String, Object> entry = asMap(item);
                String op = asString(entry.get("op"));
                Long v = asLong(entry.get("value"));
                if (v != null && op != null) {
                    if ("read".equalsIgnoreCase(op)) { read += v; any = true; }
                    else if ("write".equalsIgnoreCase(op)) { write += v; any = true; }
                }
            }
            return any ? new Long[] {read, write} : new Long[] {null, null};
        }

        private static Long sumSizeField(Object rawList, String field) {
            if (!(rawList instanceof List<?> list)) {
                return null;
            }
            long total = 0L;
            for (Object item : list) {
                Long v = asLong(asMap(item).get(field));
                if (v != null && v > 0) {
                    total += v;
                }
            }
            return total;
        }

        private static Long sumNestedUsageDataSize(Object rawList) {
            if (!(rawList instanceof List<?> list)) {
                return null;
            }
            long total = 0L;
            for (Object item : list) {
                Long v = asLong(asMap(asMap(item).get("UsageData")).get("Size"));
                if (v != null && v > 0) {
                    total += v;
                }
            }
            return total;
        }

        @SuppressWarnings("unchecked")
        private static Map<String, Object> asMap(Object o) {
            return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        }

        private static List<String> asStringList(Object o) {
            return o instanceof List<?> l ? l.stream().filter(String.class::isInstance)
                    .map(String.class::cast).limit(200).toList() : List.of();
        }

        private static String asString(Object o) {
            return o instanceof String s ? s : null;
        }

        private static Integer asInt(Object o) {
            return o instanceof Number n ? n.intValue() : null;
        }

        private static Long asLong(Object o) {
            return o instanceof Number n ? n.longValue() : null;
        }

        private static Long firstNonNullLong(Long a, Long b) {
            return a != null ? a : b;
        }

        private static Integer parseIntOrNull(String s) {
            if (s == null || s.isBlank()) {
                return null;
            }
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }

        private static String stripLeadingSlash(String s) {
            return s != null && s.startsWith("/") ? s.substring(1) : s;
        }

        private static Instant parseInstant(Object o) {
            if (!(o instanceof String s) || s.isBlank() || s.startsWith("0001-01-01")) {
                return null;
            }
            try {
                return Instant.parse(s);
            } catch (Exception ex) {
                return null;
            }
        }

        private static Instant parseInstantOrNow(Object o) {
            Instant parsed = parseInstant(o);
            return parsed != null ? parsed : Instant.now();
        }
    }
}
