package com.neuroforge.nexus.cicd.service;

import com.neuroforge.nexus.cicd.domain.*;
import com.neuroforge.nexus.cicd.domain.CicdEnums.*;
import com.neuroforge.nexus.cicd.domain.CodeAnalysisRun.RunStatus;
import com.neuroforge.nexus.cicd.integration.docker.ContainerRegistryClient;
import com.neuroforge.nexus.cicd.integration.jenkins.JenkinsApiClient.ArtifactHttpException;
import com.neuroforge.nexus.cicd.integration.sonarqube.SonarQubeService;
import com.neuroforge.nexus.cicd.repository.*;
import com.neuroforge.nexus.cicd.security.CicdAuditService;
import java.time.LocalDateTime;
import java.util.Map;
import org.hibernate.Hibernate;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Poll independently of the build scheduler: provider completion precedes CE processing. */
@Service
public class EvidenceReconciler {
    private final TransactionTemplate transactions;
    private final CicdBuildAttemptRepository attempts;
    private final CodeAnalysisRunRepository runs;
    private final ExecutionEvidence provider;
    private final SonarQubeAnalysisRepository analyses;
    private final SonarQubeService sonar;
    private final ContainerRegistryClient registry;
    private final ContainerImageRepositoryJpa images;
    private final CicdPublicationRepository publications;
    private final CicdAuditService audit;

    public EvidenceReconciler(TransactionTemplate transactions, CicdBuildAttemptRepository attempts,
            CodeAnalysisRunRepository runs, ExecutionEvidence provider, SonarQubeAnalysisRepository analyses,
            SonarQubeService sonar, ContainerRegistryClient registry, ContainerImageRepositoryJpa images,
            CicdPublicationRepository publications, CicdAuditService audit) {
        this.transactions = transactions;
        this.attempts = attempts;
        this.runs = runs;
        this.provider = provider;
        this.analyses = analyses;
        this.sonar = sonar;
        this.registry = registry;
        this.images = images;
        this.publications = publications;
        this.audit = audit;
    }

    @Scheduled(fixedDelayString = "${cicd.reconciliation-poll-interval-ms:30000}")
    public void reconcile() {
        for (Long id : attempts.pendingEvidence()) {
            reconcile(id, true);
            reconcile(id, false);
        }
    }

    private void reconcile(Long id, boolean scan) {
        try {
            transactions.executeWithoutResult(tx -> process(id, scan));
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("{} evidence pending for attempt {} ({})",
                    scan ? "Sonar" : "OCI", id, ex.getClass().getSimpleName());
        }
    }

    void process(Long id, boolean scan) {
        if (attempts.lockEvidence(id).isEmpty()) return;
        var a = attempts.findById(id).orElseThrow();
        if (scan ? a.sonarEvidenceClosed : a.ociEvidenceClosed) return;
        var run = runs.findByExecutionAttemptId(id).orElse(null);
        if (a.status == BuildStatus.CANCELLED || a.status == BuildStatus.FAILED || a.evidenceUntil.isBefore(LocalDateTime.now())) {
            RunStatus state = a.status == BuildStatus.CANCELLED ? RunStatus.CANCELLED
                    : a.status == BuildStatus.FAILED ? RunStatus.FAILED : RunStatus.TIMED_OUT;
            a.evidenceUntil = null;
            if (!a.ociEvidenceClosed) {
                publications.findById(id).filter(pub -> !"VERIFIED".equals(pub.state))
                        .ifPresent(pub -> pub.state = "FAILED");
            }
            finish(a, run, state, state == RunStatus.TIMED_OUT ? "EVIDENCE_TIMEOUT" : "PROVIDER_" + state);
            return;
        }
        if (a.status != BuildStatus.SUCCEEDED) {
            if (run != null && a.status == BuildStatus.IN_PROGRESS) run.status = RunStatus.RUNNING;
            return;
        }
        try {
            ExecutionEvidence.require(ExecutionEvidence.context(a.pipeline, a.build.commitSha).equals(a.evidenceContext));
            ExecutionEvidence.require(BuildExecutionService.analysisOnly(a.pipeline) == (run != null));
            if (scan) a.sonarEvidenceClosed = analysis(a, run);
            else a.ociEvidenceClosed = publication(a);
        } catch (ArtifactHttpException ex) {
            // Only the standalone job guarantees its archive is present before SUCCESS.
            boolean terminal = scan && run != null && ex.permanent();
            LoggerFactory.getLogger(getClass()).warn("Jenkins {} artifact attempt {} build {} HTTP {} ({})",
                    scan ? "Sonar" : "OCI", id, a.jenkinsBuildNumber, ex.status, terminal ? "rejected" : "retry");
            if (!terminal) return;
            a.sonarEvidenceClosed = true;
            finish(a, run, RunStatus.FAILED, "JENKINS_ARTIFACT_HTTP_" + ex.status);
        } catch (IllegalArgumentException ex) {
            if (scan) a.sonarEvidenceClosed = true;
            else {
                a.ociEvidenceClosed = true;
                publications.findById(id).filter(pub -> !"VERIFIED".equals(pub.state))
                        .ifPresent(pub -> pub.state = "FAILED");
            }
            finish(a, run, RunStatus.FAILED, scan ? "SONAR_EVIDENCE_MISMATCH" : "OCI_EVIDENCE_MISMATCH");
        }
        if (a.sonarEvidenceClosed && a.ociEvidenceClosed) a.evidenceUntil = null;
    }

    private void finish(CicdBuildAttempt a, CodeAnalysisRun run, RunStatus status, String reason) {
        if (run != null) {
            run.status = status;
            run.completedAt = LocalDateTime.now();
            run.failureCategory = reason;
            run.failureMessage = reason == null ? null : reason.replace('_', ' ');
        }
        if (reason != null) {
            audit.record("CI_EVIDENCE_REJECTED", a.triggeredBy, "BUILD_ATTEMPT", a.id.toString(), Map.of("reason", reason));
        }
    }

    private boolean analysis(CicdBuildAttempt a, CodeAnalysisRun run) {
        var association = Hibernate.unproxy(a.pipeline.sonarqubeAssociation, SonarQubeProjectAssociation.class);
        Long server = association.connection.id;
        var analysis = (run == null ? analyses.findByBuildAttemptIdAndEvidenceServerIdIsNotNull(a.id)
                : analyses.findByCodeAnalysisRunIdAndEvidenceServerIdIsNotNull(run.id)).orElse(null);
        if (analysis == null) {
            String task = provider.retrieve(a, "sonar").path("task").asString();
            ExecutionEvidence.require(analyses.findByEvidenceServerIdAndCeTaskId(server, task).isEmpty());
            analysis = new SonarQubeAnalysis();
            analysis.association = association;
            analysis.evidenceServerId = server;
            analysis.ceTaskId = task;
            analysis.buildAttempt = run == null ? a : null;
            analysis.codeAnalysisRun = run;
            analysis.triggerSource = run == null ? "CICD_BUILD" : "STANDALONE";
            analysis.lifecycleStatus = AnalysisLifecycleStatus.PENDING;
            analyses.save(analysis);
            if (run != null) {
                run.ceTaskId = task;
                run.status = RunStatus.SUBMITTED;
            }
            return false; // Commit the submission before calling SonarQube on the next pass.
        }
        ExecutionEvidence.require(Hibernate.unproxy(analysis.association, SonarQubeProjectAssociation.class).id.equals(association.id)
                && (run == null ? analysis.buildAttempt != null && analysis.buildAttempt.id.equals(a.id)
                : analysis.codeAnalysisRun != null && analysis.codeAnalysisRun.id.equals(run.id)));
        if (analysis.lifecycleStatus != AnalysisLifecycleStatus.COMPLETED
                && analysis.lifecycleStatus != AnalysisLifecycleStatus.FAILED) {
            sonar.pollSonarQubeInternal(analysis);
        }
        if (analysis.lifecycleStatus == AnalysisLifecycleStatus.COMPLETED) {
            if (run != null) {
                run.analysisId = analysis.analysisId;
                finish(a, run, RunStatus.COMPLETED, null);
            }
            return true;
        }
        if (analysis.lifecycleStatus == AnalysisLifecycleStatus.FAILED) {
            if (run != null) {
                boolean cancelled = "Compute Engine CANCELED".equals(analysis.errorMessage);
                finish(a, run, cancelled ? RunStatus.CANCELLED : RunStatus.FAILED, cancelled ? "CE_CANCELLED" : "CE_FAILED");
            }
            return true;
        }
        return false;
    }

    private boolean publication(CicdBuildAttempt a) {
        var repo = Hibernate.unproxy(a.pipeline.imageRepository, ContainerImageRepository.class);
        var pub = publications.findById(a.id).orElse(null);
        if (pub != null && ("VERIFIED".equals(pub.state) || "FAILED".equals(pub.state))) return true;
        String digest = pub == null ? provider.retrieve(a, "oci").path("digest").asString() : pub.digest;
        if (pub == null) {
            pub = new CicdPublication();
            pub.attemptId = a.id;
            pub.repositoryId = repo.id;
            pub.digest = digest;
            pub.reportedAt = LocalDateTime.now();
            pub.state = "REPORTED";
            publications.save(pub);
            return false;
        }
        ExecutionEvidence.require(pub.repositoryId.equals(repo.id));
        ContainerRegistryClient.ManifestResult manifest;
        try {
            manifest = registry.fetchManifest(repo.registryConnection, repo.imageRepository, digest);
            ExecutionEvidence.require(digest.equals(manifest.digest()));
        } catch (IllegalArgumentException ex) {
            pub.state = "FAILED";
            throw ex;
        } catch (RuntimeException unavailable) {
            pub.state = "UNAVAILABLE";
            return false;
        }
        var image = images.findByImageRepositoryIdAndDigest(repo.id, digest).orElseGet(ContainerImage::new);
        if (image.id == null) {
            image.imageRepository = repo;
            image.project = repo.project;
            image.buildAttempt = a;
            image.pipeline = a.pipeline;
            image.digest = digest;
        }
        image.mediaType = manifest.mediaType();
        image.sizeBytes = manifest.sizeBytes();
        image.manifestVerifiedAt = LocalDateTime.now();
        image.digestVerified = true;
        image.availabilityStatus = ImageAvailabilityStatus.AVAILABLE;
        pub.imageId = images.save(image).id;
        pub.state = "VERIFIED";
        pub.verifiedAt = image.manifestVerifiedAt;
        audit.record("OCI_PUBLICATION_VERIFIED", a.triggeredBy, "BUILD_ATTEMPT", a.id.toString(), Map.of("digest", digest));
        return true;
    }
}
