package com.neuroforge.nexus.cicd.integration.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.neuroforge.nexus.cicd.domain.CicdBuild;
import com.neuroforge.nexus.cicd.domain.CicdBuildAttempt;
import com.neuroforge.nexus.cicd.domain.CicdEnums.ImageAvailabilityStatus;
import com.neuroforge.nexus.cicd.domain.CicdPublication;
import com.neuroforge.nexus.cicd.domain.ContainerImage;
import com.neuroforge.nexus.cicd.domain.DockerContainer;
import com.neuroforge.nexus.cicd.domain.DockerContainerExecution;
import com.neuroforge.nexus.cicd.domain.DockerContainerMetricSample.SampleQuality;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink.MatchMethod;
import com.neuroforge.nexus.cicd.domain.DockerImageArtifactLink.VerificationStatus;
import com.neuroforge.nexus.cicd.domain.DockerLocalImage;
import com.neuroforge.nexus.cicd.integration.docker.DockerObservationDtos.ContainerStatistics;
import com.neuroforge.nexus.cicd.repository.CicdBuildAttemptRepository;
import com.neuroforge.nexus.cicd.repository.CicdImageBuildEvidenceRepository;
import com.neuroforge.nexus.cicd.repository.CicdPublicationRepository;
import com.neuroforge.nexus.cicd.repository.ContainerImageRepositoryJpa;
import com.neuroforge.nexus.cicd.repository.DockerContainerExecutionRepository;
import com.neuroforge.nexus.cicd.repository.DockerContainerMetricSampleRepository;
import com.neuroforge.nexus.cicd.repository.DockerImageArtifactLinkRepository;
import com.neuroforge.nexus.cicd.repository.DockerLocalImageRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DockerObservabilityTest {

    @Test
    void calculatesCpuMemoryAndIoRatesSafelyAcrossNormalMultiCoreAndResetCases() {
        Double cpu = DockerMetricsService.calculateCpuPercent(
                1_000_000_000L, 10_000_000_000L,
                4_000_000_000L, 34_000_000_000L,
                16);
        assertNotNull(cpu);
        assertEquals(200.0, cpu, 0.01);

        assertNull(DockerMetricsService.calculateCpuPercent(
                5_000_000_000L, 20_000_000_000L,
                1_000_000_000L, 30_000_000_000L,
                8));
        assertNull(DockerMetricsService.calculateCpuPercent(100L, 500L, 200L, 500L, 4));

        assertEquals(300L, DockerMetricsService.calculateWorkingSetBytes(500L, 200L));
        assertEquals(50.0, DockerMetricsService.calculateMemoryPercent(512L, 1024L), 0.01);
        assertNull(DockerMetricsService.calculateMemoryPercent(512L, 0L));
        assertNull(DockerMetricsService.calculateMemoryPercent(512L, null));

        assertEquals(100.0, DockerMetricsService.calculateRatePerSecond(1000L, 2000L, 10.0), 0.01);
        assertNull(DockerMetricsService.calculateRatePerSecond(2000L, 1000L, 10.0));
        assertNull(DockerMetricsService.calculateRatePerSecond(1000L, 2000L, 0.0));
    }

    @Test
    void provenanceLinksByImmutableDigestAndPreservesMultipleProducers() {
        DockerLocalImageRepository localRepo = mock(DockerLocalImageRepository.class);
        ContainerImageRepositoryJpa regRepo = mock(ContainerImageRepositoryJpa.class);
        DockerImageArtifactLinkRepository linkRepo = mock(DockerImageArtifactLinkRepository.class);
        CicdPublicationRepository pubRepo = mock(CicdPublicationRepository.class);
        CicdBuildAttemptRepository attemptRepo = mock(CicdBuildAttemptRepository.class);
        CicdImageBuildEvidenceRepository evRepo = mock(CicdImageBuildEvidenceRepository.class);

        DockerProvenanceService service = new DockerProvenanceService(
                localRepo, regRepo, linkRepo, pubRepo, attemptRepo, evRepo);

        DockerLocalImage local = new DockerLocalImage();
        local.id = 10L;
        local.dockerImageId = "sha256:localconfig123";
        local.lastSeenAt = Instant.now();

        String digest = "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        ContainerImage regImg = new ContainerImage();
        regImg.id = 20L;
        regImg.digest = digest;
        regImg.digestVerified = true;
        regImg.availabilityStatus = ImageAvailabilityStatus.AVAILABLE;
        regImg.retentionStatus = ContainerImage.RetentionStatus.PROTECTED;

        when(localRepo.findById(10L)).thenReturn(Optional.of(local));
        when(regRepo.findByDigest(digest)).thenReturn(List.of(regImg));
        when(linkRepo.findByLocalImageIdAndContainerImageIdAndMatchMethod(10L, 20L, MatchMethod.REPO_DIGEST))
                .thenReturn(Optional.empty());
        when(linkRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        List<DockerImageArtifactLink> created = service.correlateByDigest(10L, List.of("ghcr.io/org/app@" + digest));
        assertEquals(1, created.size());
        assertEquals(VerificationStatus.VERIFIED, created.get(0).verificationStatus);

        DockerImageArtifactLink link = created.get(0);
        when(linkRepo.findByLocalImageId(10L)).thenReturn(List.of(link));

        CicdBuild build1 = new CicdBuild();
        build1.id = 101L;
        build1.commitSha = "1111111";
        build1.branch = "main";
        CicdBuildAttempt a1 = new CicdBuildAttempt();
        a1.id = 201L;
        a1.build = build1;
        CicdPublication p1 = new CicdPublication();
        p1.attemptId = 201L;
        p1.imageId = 20L;
        p1.state = "VERIFIED";

        CicdBuildAttempt a2 = new CicdBuildAttempt();
        a2.id = 202L;
        a2.build = build1;
        CicdPublication p2 = new CicdPublication();
        p2.attemptId = 202L;
        p2.imageId = 20L;
        p2.state = "VERIFIED";

        when(pubRepo.findByImageId(20L)).thenReturn(List.of(p1, p2));
        when(attemptRepo.findById(201L)).thenReturn(Optional.of(a1));
        when(attemptRepo.findById(202L)).thenReturn(Optional.of(a2));
        when(evRepo.findByImageId(20L)).thenReturn(List.of());

        var report = service.getProvenance(10L);
        assertEquals("VERIFIED", report.verificationStatus());
        assertEquals(2, report.producers().size());

        var avail = service.getAvailability(10L);
        assertTrue(avail.locallyPresent());
        assertEquals("AVAILABLE", avail.registryAvailability());
        assertEquals("PROTECTED", avail.retentionStatus());
    }

    @Test
    void startsNewExecutionBaselineOnContainerRestartAndPurgesExpiredSamples() {
        DockerContainerExecutionRepository execRepo = mock(DockerContainerExecutionRepository.class);
        DockerContainerMetricSampleRepository sampleRepo = mock(DockerContainerMetricSampleRepository.class);
        DockerMetricsService metrics = new DockerMetricsService(execRepo, sampleRepo);

        DockerContainer container = new DockerContainer();
        container.id = 55L;
        container.startedAt = Instant.parse("2026-12-29T12:00:00Z");
        container.restartCount = 1;

        DockerContainerExecution oldExec = new DockerContainerExecution();
        oldExec.id = 77L;
        oldExec.executionSequence = 1;
        oldExec.startedAt = Instant.parse("2026-12-29T10:00:00Z");

        when(execRepo.findFirstByContainerIdOrderByExecutionSequenceDesc(55L)).thenReturn(Optional.of(oldExec));
        when(execRepo.save(any())).thenAnswer(inv -> {
            DockerContainerExecution e = inv.getArgument(0);
            e.id = 78L;
            return e;
        });
        when(sampleRepo.findFirstByExecutionIdOrderBySampledAtDesc(78L)).thenReturn(Optional.empty());
        when(sampleRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ContainerStatistics stats = new ContainerStatistics(
                "c1", Instant.parse("2026-12-29T12:01:00Z"),
                1000L, 10000L, 4, 2048L, 512L, 4096L, 100L, 200L, 50L, 25L);
        var saved = metrics.recordSample(container, stats, 99L);

        assertEquals(2, saved.execution.executionSequence);
        assertEquals(SampleQuality.PARTIAL, saved.sampleQuality);
        assertEquals(1536L, saved.memoryWorkingSetBytes);

        Instant cutoff = Instant.now().minusSeconds(7L * 24L * 3600L);
        when(sampleRepo.deleteOlderThan(cutoff)).thenReturn(42);
        assertEquals(42, metrics.purgeOlderThan(cutoff));
    }
}
