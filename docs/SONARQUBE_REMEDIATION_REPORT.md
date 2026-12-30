# M3 SonarQube remediation report (2026-12-25)

## Baseline and sources

Branch `feature/milestone-three-implementation`, HEAD `c0476ddb27af2f2c78a9f113e05eaa7b1d96aa69`. Before edits, `git status --short` showed 11 modified tracked files and 15 untracked files/directories, including the M3 Docker implementation and all four investigation documents. All were retained. Reviewed `docs/SONARQUBE_ISSUES.md` and `docs/antigravity-inspection-{one,two,three}.md` in full. The export reported 15 open issues.

## Changes

- Replaced Docker certificate and PKCS#8 extraction regexes with bounded marker scans and strict Base64 body validation. CA bundles, certificate validity, key matching, and trust/hostname behavior remain covered by tests.
- Replaced Jenkins boundary slash regex with index-based trimming, preserving segment encoding and internal slash behavior.
- Restored the interrupt flag on interrupted Kafka publish, recorded the existing retry/failure state, and stopped the current worker batch.
- Used the JVM zone for build wall-clock timestamps and the configured UTC application clock for admin transfer expiry duration. The `LocalDateTime` schema and API representation were unchanged. A repeated local time during a fall DST overlap remains inherently ambiguous in the existing timestamp model.
- Replaced six trailing-slash regexes with the `TrailingSlash` scan helper without changing null or empty behavior.
- Anchored the dashboard test's sprint dates to its fixed test clock so Hibernate creation timestamps fall within the sprint.
- Added real Spring Security filter-chain HTTP tests for signed and invalid GitHub webhook POSTs, invalid Jenkins and SonarQube POSTs, GET denial, OPTIONS, and unauthenticated/authenticated normal-route JWT behavior. The webhook CSRF configuration remains unchanged.
- Kept the cloud metadata address blocklist. Existing SSRF tests reject that destination even with private-host approval.
- Configured JaCoCo 0.8.16 XML output and Sonar import. The separate main CI Sonar job now runs verification before analysis; both workflows use the scanner coordinate observed locally and pass the token through the environment.

### File inventory for this work

Modified tracked files:

- `.github/workflows/neuroforge-ci.yml`, `.github/workflows/neuroforge-m3-cicd.yml`, `backend/pom.xml`
- `backend/src/main/java/com/neuroforge/nexus/cicd/integration/jenkins/JenkinsApiClient.java`
- `backend/src/main/java/com/neuroforge/nexus/cicd/service/BuildExecutionService.java`
- `backend/src/main/java/com/neuroforge/nexus/email/EmailTemplateService.java`
- `backend/src/main/java/com/neuroforge/nexus/service/AdminTransferService.java`
- `backend/src/main/java/com/neuroforge/nexus/service/EmployeeService.java`
- `backend/src/main/java/com/neuroforge/nexus/service/IdentityService.java`
- `backend/src/main/java/com/neuroforge/nexus/service/InitialAdminBootstrapService.java`
- `backend/src/main/java/com/neuroforge/nexus/service/KeycloakAdminClient.java`
- `backend/src/main/java/com/neuroforge/nexus/service/TaskKafkaOutboxWorker.java`
- `backend/src/test/java/com/neuroforge/nexus/service/AdminTransferServiceTest.java`
- `backend/src/test/java/com/neuroforge/nexus/service/SprintAndTaskWorkflowTest.java`
- `backend/src/test/java/com/neuroforge/nexus/service/TaskKafkaOutboxWorkerTest.java`

Edited files that were already untracked at baseline:

- `backend/src/main/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineTlsMaterialBuilder.java`
- `backend/src/test/java/com/neuroforge/nexus/cicd/integration/docker/DockerEngineMtlsTest.java`

New files:

- `backend/src/main/java/com/neuroforge/nexus/util/TrailingSlash.java`
- `backend/src/test/java/com/neuroforge/nexus/cicd/CicdWebhookFilterChainTest.java`
- `backend/src/test/java/com/neuroforge/nexus/cicd/integration/jenkins/JenkinsApiClientPathTest.java`
- `backend/src/test/java/com/neuroforge/nexus/cicd/service/BuildDurationTest.java`
- `backend/src/test/java/com/neuroforge/nexus/util/TrailingSlashTest.java`
- `docs/SONARQUBE_REMEDIATION_REPORT.md`

## Original issue register

The original path and line are from the export. Status and resolution are from the final fresh analysis `6c3921e4-cd3c-438f-a6ba-9202650845e7` after Compute Engine task `18b9f084-d691-4313-9b21-660601dde9e3` returned `SUCCESS`.

| Issue key | Rule | Original file:line (under `backend/src/main/java/com/neuroforge/nexus/`) | Fresh status |
|---|---|---|---|
| d070e891-e7b3-457e-ab1e-857efce7f7b6 | java:S8786 | cicd/integration/docker/DockerEngineTlsMaterialBuilder.java:37 | CLOSED / FIXED |
| c15dac8d-eaf0-4105-b32d-2b7b31e13f63 | java:S8786 | cicd/integration/docker/DockerEngineTlsMaterialBuilder.java:39 | CLOSED / FIXED |
| 089cb482-0451-4681-9565-4b16e6ab4c60 | java:S8786 | cicd/integration/jenkins/JenkinsApiClient.java:194 | CLOSED / FIXED |
| cc851aa9-62d9-45d7-89ac-7aedb976d748 | java:S5850 | cicd/integration/jenkins/JenkinsApiClient.java:194 | CLOSED / FIXED |
| 5151706a-dedd-462c-98fe-7b8a5a552c64 | java:S1313 | cicd/security/OutboundConnectionGuard.java:24 | OPEN; intentional SSRF blocklist, human review needed |
| 28fb96f4-24c7-4c5e-bb88-ebdcfa6ff442 | java:S8700 | cicd/service/BuildExecutionService.java:623 | CLOSED / FIXED |
| 96dec9d5-e317-49fe-ab9d-5c2405d2fe97 | java:S4502 | cicd/security/CicdWebhookSecurityConfig.java:25 | OPEN; stateless signed webhooks, human security review needed |
| 04766339-e651-4c35-b4d2-2253b185adf5 | java:S2142 | service/TaskKafkaOutboxWorker.java:101 | CLOSED / FIXED |
| 26c61b72-f3e5-4971-aeb8-9f822767a62d | java:S8786 | service/KeycloakAdminClient.java:33 | CLOSED / FIXED |
| 5f226e2d-dbf6-4764-9242-52d8d6a01ffb | java:S8786 | service/AdminTransferService.java:75 | CLOSED / FIXED |
| 8dc4ca8f-9c5e-49dc-8087-6e3afb3c7e4a | java:S8700 | service/AdminTransferService.java:166 | CLOSED / FIXED |
| 0a80fc3f-ed88-4859-8164-aeeb20c456fa | java:S8786 | service/EmployeeService.java:93 | CLOSED / FIXED |
| 9c488783-6a80-4ad3-b89c-d1c28a6e0518 | java:S8786 | service/IdentityService.java:50 | CLOSED / FIXED |
| 4cc389b8-5866-4251-9e44-25ad8aaa97ee | java:S8786 | service/InitialAdminBootstrapService.java:58 | CLOSED / FIXED |
| 89868f53-16d3-4ec6-9c45-7546f017a3eb | java:S8786 | email/EmailTemplateService.java:12 | CLOSED / FIXED |

Original unresolved: 15. Fresh unresolved: 2. Resolved: 13. New unresolved issues: 0. No issue status was changed manually.

## Verification and limits

- Focused commands actually run successfully: `mvn -f backend/pom.xml '-Dtest=DockerEngineMtlsTest,JenkinsApiClientPathTest,TrailingSlashTest,TaskKafkaOutboxWorkerTest,SprintAndTaskWorkflowTest,AdminTransferServiceTest' test`, `mvn -f backend/pom.xml '-Dtest=CicdWebhookFilterChainTest,BuildDurationTest,AdminTransferServiceTest,CicdSecurityAndGuardTest' test`, `mvn -f backend/pom.xml '-Dtest=DockerEngineMtlsTest' test`, and `mvn -f backend/pom.xml '-Dtest=CicdWebhookFilterChainTest' test`.
- Targeted Maven suites passed: 25 tests for TLS, Jenkins, slash normalization, Kafka, dashboard, and admin transfer; 12 tests for webhook filter chain, durations, admin transfer, and SSRF guard; 14 TLS tests after adding EC and Ed25519 key coverage.
- Final `mvn -f backend/pom.xml clean verify`: `BUILD SUCCESS`, 135 tests run, 0 failures, 0 errors, 1 skipped. The one skipped test predated this work.
- `backend/target/site/jacoco/jacoco.xml` exists (782,100 bytes) with 3,158 covered and 2,494 missed lines. Sonar imported one JaCoCo report and reported 51.8% coverage across 5,652 lines to cover.
- Final pinned Maven Sonar scanner run succeeded; Compute Engine task returned `SUCCESS`. Sonar indexed 194 files, including 155 production Java and 38 test Java files. Sonar warned of missing blame information on uncommitted changes.
- Final scan command: `mvn -f backend/pom.xml org.sonarsource.scanner.maven:sonar-maven-plugin:5.9.0.7382:sonar '-Dsonar.host.url=http://localhost:9000' '-Dsonar.projectKey=neuroforge-nexus'`, with the configured token passed only as the temporary `SONAR_TOKEN` environment variable.
- `git diff --check` exited 0. Final `git status --short` showed 24 modified tracked entries and 26 untracked entries, including all baseline M3 work and the files listed above. The tracked diff summary was 24 files, 492 insertions, and 50 deletions, including pre-existing user edits. No tracked historical migrations changed; the pre-existing untracked V16 migration was not edited. No commit or push was made.
- The local Sonar token can read issues but receives HTTP 403 from the separate Security Hotspots API, so hotspot review status was not verified.
- Angular has 11 Jasmine spec files and a Karma ChromeHeadless test target, but the Maven scan uses `backend` as its base directory and has no frontend LCOV report. Including frontend analysis and coverage in the same project requires a root-level scan and frontend coverage/CI configuration. That broader tooling change was deferred; no second project or project key was created.
- GitHub Actions workflows were edited but not executed here. Their Sonar jobs still depend on configured `SONAR_HOST_URL`, `SONAR_PROJECT_KEY`, and `SONAR_TOKEN` secrets/variables in GitHub.

## Human review

Review `java:S1313` as an intentional cloud metadata blocklist and `java:S4502` against the stateless webhook authentication design. No Sonar disposition was applied. The security filter-chain test covers a valid GitHub webhook and invalid signatures/secrets for all three webhook types; valid Jenkins and SonarQube HTTP POSTs were not exercised by that test.
