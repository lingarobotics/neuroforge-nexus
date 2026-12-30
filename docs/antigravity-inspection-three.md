Ran fetch all SonarQube issues for neuroforge-nexus
Ran locate all 10 target Java files
Analyzed JenkinsApiClient.java:L185-203
Analyzed EmailTemplateService.java:L1-30
Analyzed AdminTransferService.java:L65-90
Analyzed EmployeeService.java:L80-110
Analyzed IdentityService.java:L35-65
Analyzed InitialAdminBootstrapService.java:L45-70
Analyzed KeycloakAdminClient.java:L20-45
Analyzed OutboundConnectionGuard.java:L1-60
Analyzed BuildExecutionService.java:L605-640
Analyzed AdminTransferService.java:L145-185
Analyzed TaskKafkaOutboxWorker.java:L75-125
Analyzed SprintAndTaskWorkflowTest.java:L170-200
Ran locate SprintDashboardService
Ran find burndown calculation in SprintDashboardService
Analyzed SprintDashboardService.java:L85-135

### Read-Only Investigation & Remediation Plan

---

#### A. Initial Git State
- **Branch:** `feature/milestone-three-implementation`
- **HEAD:** `c0476ddb27af2f2c78a9f113e05eaa7b1d96aa69`
- **Working tree:** 11 modified files and 15 untracked files/directories preserved untouched.

---

#### B. Finding-by-Finding Analysis

1. **`JenkinsApiClient.java:194`**
   - **Rule IDs:** `java:S8786` (MAJOR), `java:S5850` (MAJOR)
   - **Code:** `jobPath.replaceAll("^/+|/+$", "")`
   - **Root cause:** Unanchored `/+$` causes $O(N^2)$ backtracking on trailing slashes; `^/+|/+$` has ambiguous alternation precedence.
   - **Trust boundary:** Untrusted/semi-trusted `jobPath` from pipeline configuration.
   - **Impact:** Minor ReDoS risk on malformed `jobPath` with many `/` characters.
   - **Classification:** **Genuine.**
   - **Recommended fix:** Replace with linear `while` / index-based leading & trailing `/` stripping.
   - **Required tests:** Unit tests for `toJenkinsJobUriPath` with leading/trailing/multiple slashes, empty string, and long slash-heavy input.

2. **6× Trailing-Slash Regexes (`java:S8786`, MAJOR)**
   - **Files & Lines:**
     - [EmailTemplateService.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/email/EmailTemplateService.java#L12): `frontendUrl.replaceAll("/+$", "")`
     - [AdminTransferService.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/service/AdminTransferService.java#L75): `frontendUrl.replaceAll("/+$", "")`
     - [EmployeeService.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/service/EmployeeService.java#L93): `frontendUrl.replaceAll("/+$", "")`
     - [IdentityService.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/service/IdentityService.java#L50): `frontendUrl.replaceAll("/+$", "")`
     - [InitialAdminBootstrapService.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/service/InitialAdminBootstrapService.java#L58): `frontendUrl.replaceAll("/+$", "")`
     - [KeycloakAdminClient.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/service/KeycloakAdminClient.java#L33): `baseUrl.replaceAll("/+$", "")`
   - **Root cause:** Unanchored `/+$` has $O(N^2)$ worst-case backtracking.
   - **Trust boundary:** Trusted Spring `@Value` configuration properties, evaluated once at bean construction.
   - **Impact:** Negligible in practice (startup-only, trusted config), but trivial to make $O(N)$.
   - **Classification:** **Genuine (low practical risk).**
   - **Recommended fix:** Use a shared linear helper (e.g., `while (url.endsWith("/")) url = url.substring(0, url.length() - 1);`).
   - **Required tests:** Unit test verifying trailing slashes are stripped without altering valid URLs.

3. **`BuildExecutionService.java:623`**
   - **Rule ID:** `java:S8700` (MAJOR)
   - **Code:** `Duration.between(start, end).getSeconds()` where `start` and `end` are `LocalDateTime`.
   - **Root cause:** `LocalDateTime` has no timezone/offset; `Duration.between` assumes a fixed 24-hour day and can be off by 1 hour across DST transitions if the JVM timezone observes DST.
   - **Trust boundary:** Internal/persisted timestamps.
   - **Impact:** Potential 1-hour skew in build duration if server timezone has DST; no security impact.
   - **Classification:** **Genuine.**
   - **Recommended fix:** Convert via `atZone(ZoneOffset.UTC)` (or `clock.getZone()`) before `Duration.between(...)`, preserving `LocalDateTime` persistence mappings.
   - **Required tests:** Unit test for `computeDuration(start, end)` (nulls, normal range, negative clamped to `0`).

4. **`AdminTransferService.java:166`**
   - **Rule ID:** `java:S8700` (MAJOR)
   - **Code:** `Duration.between(LocalDateTime.now(clock), transfer.expiresAt).getSeconds()`
   - **Root cause:** Same as above (`LocalDateTime` lacks timezone).
   - **Trust boundary:** Internal `clock` and persisted `expiresAt`.
   - **Impact:** Potential 1-hour skew on invitation expiry calculation across DST.
   - **Classification:** **Genuine.**
   - **Recommended fix:** Convert both to `ZonedDateTime` using `clock.getZone()` (or `ZoneOffset.UTC` if `expiresAt` is stored in UTC) before `Duration.between(...)`.
   - **Required tests:** Existing `AdminTransferService` tests + expiry boundary test.

5. **`TaskKafkaOutboxWorker.java:101`**
   - **Rule ID:** `java:S2142` (MAJOR)
   - **Code:** `catch (Exception exception)` around `kafkaTemplate.send(...).get(10, TimeUnit.SECONDS)` (which throws `InterruptedException`).
   - **Root cause:** Catching `Exception` swallows `InterruptedException` without restoring the thread's interrupt flag, preventing graceful scheduler/executor shutdown.
   - **Trust boundary:** Internal worker/executor lifecycle.
   - **Impact:** Delayed or hung application shutdown if interrupted during Kafka publish.
   - **Classification:** **Genuine.**
   - **Recommended fix:** Add `if (exception instanceof InterruptedException) { Thread.currentThread().interrupt(); }` inside the `catch (Exception exception)` block (or catch `InterruptedException` explicitly, restore interrupt flag, and record failure/retry).
   - **Required tests:** Unit test verifying `Thread.currentThread().isInterrupted()` is `true` when `kafkaTemplate.send(...).get(...)` throws `InterruptedException`.

6. **`OutboundConnectionGuard.java:24`**
   - **Rule ID:** `java:S1313` (MINOR)
   - **Code:** `METADATA_HOSTS = Set.of("169.254.169.254", "metadata.google.internal", "metadata.goog");`
   - **Root cause:** Intentional SSRF blocklist for cloud instance metadata IP (`169.254.169.254`).
   - **Trust boundary:** SSRF defense against untrusted provider URLs.
   - **Impact:** Removing it would weaken SSRF protection.
   - **Classification:** **Justified / False positive.**
   - **Recommended fix:** **None.** Keep as-is.

---

#### C. Failed Maven Test (`SprintAndTaskWorkflowTest`)
- **Location:** [SprintAndTaskWorkflowTest.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/test/java/com/neuroforge/nexus/service/SprintAndTaskWorkflowTest.java#L228) (`dashboardCalculatesMetricsSafelyForEmptyAndPopulatedSprints`)
- **Root cause:** `emptySprint` is created with hardcoded dates `LocalDate.of(2026, 12, 1)` to `LocalDate.of(2026, 12, 14)` (lines 190–191). Because the current date is `2026-12-25`, `SprintDashboardService.computeBurndown` ([SprintDashboardService.java](file:///C:/Users/Ramalingam/neuroforge-nexus/backend/src/main/java/com/neuroforge/nexus/service/SprintDashboardService.java#L114)) caps `lastObservedDay` at `2026-12-14`. Meanwhile, `task_status_history` events are recorded at `2026-12-25`, so none fall on or before `2026-12-14`, resulting in `actualRemaining = 0` instead of `5`.
- **Recommended correction:** Update `emptySprint` in `SprintAndTaskWorkflowTest.java` to use relative dates (e.g., `LocalDate.now().minusDays(3)` to `LocalDate.now().plusDays(10)`).

---

#### D. Cross-Cutting Concerns
- **Shared regexes:** 6 services duplicate `.replaceAll("/+$", "")` on `frontendUrl`/`baseUrl`.
- **Date/Time:** `LocalDateTime` is used consistently for persistence; converting at `Duration.between` call sites with `clock.getZone()`/`ZoneOffset.UTC` avoids schema/migration changes.
- **Security:** Do not weaken `OutboundConnectionGuard` or `CicdWebhookSecurityConfig`.

---

#### E. Prioritized Implementation Order
1. **Fix `SprintAndTaskWorkflowTest.java`** (relative sprint dates) so `mvn clean verify` passes.
2. **Fix `DockerEngineTlsMaterialBuilder.java` (`java:S8786`)** and **`JenkinsApiClient.java` (`java:S8786`, `java:S5850`)** (untrusted inputs).
3. **Fix `TaskKafkaOutboxWorker.java` (`java:S2142`)** (graceful shutdown).
4. **Fix `BuildExecutionService.java` & `AdminTransferService.java` (`java:S8700`)** (timezone-aware duration).
5. **Fix 6× `.replaceAll("/+$", "")` (`java:S8786`)** (startup config URLs).
6. **Add missing regression tests** (including `CicdWebhookSecurityConfig` MockMvc test and `DockerEngineMtlsTest` adversarial PEM tests).

---

#### F. Final Git Status
- No files were modified, created, or deleted.
- No commits, pushes, or resets were performed.
- All existing uncommitted work remains untouched.