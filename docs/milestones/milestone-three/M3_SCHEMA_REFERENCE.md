# M3 schema reference

Use this reference to trace a database row to its migration and, for V15, its entity. The [backend guide](M3_BACKEND_AND_DATABASE.md) explains how the services use these relationships. The SQL in [db/migration](../../../backend/src/main/resources/db/migration/) remains authoritative for types, lengths, defaults and nullability.

The inventory follows table creation order. Each foreign key points to the named table’s `id`. Unmarked delete actions use PostgreSQL’s default. Index lists cover explicit `CREATE INDEX` statements. Primary keys and unique constraints also have supporting indexes. Each check restricts a value to the listed set. The database does not infer legal transitions between those values.

## V15 current entity mappings

All 19 tables have a `BIGSERIAL` primary key named `id`. The [entities](../../../backend/src/main/java/com/neuroforge/nexus/cicd/domain/) use Java `Long` identities. Each trigger listed here runs `BEFORE UPDATE FOR EACH ROW` and calls `update_updated_at()`. No V15 foreign key targets a legacy M3 table.

### `cicd_provider_connections` · `ProviderConnection`

- **Foreign keys** — `host_approved_by` → `users` · `created_by` → `users` · `approved_by` → `users`
- **Unique** — `name`
- **Checks** — `provider_type` ∈ `GITHUB_APP, JENKINS, SONARQUBE, DOCKER_REGISTRY` · `status` ∈ `PENDING_APPROVAL, ACTIVE, REVOKED, UNAVAILABLE, FAILED` · `last_health_status` ∈ `HEALTHY, UNHEALTHY, UNKNOWN`
- **Indexes** — `idx_cicd_conn_provider_status (provider_type, status)`
- **Trigger** — `cicd_provider_connections_updated_at`

### `github_app_installations` · `GitHubAppInstallation`

- **Foreign keys** — `connection_id` → `cicd_provider_connections` · `initiated_by` → `users` · `approved_by` → `users` · `revoked_by` → `users`
- **Unique** — `installation_id` · `state_token`
- **Checks** — `lifecycle_status` ∈ `INITIATED, AUTHORIZED, PENDING_APPROVAL, APPROVED, ACTIVE, REVOKED, SUSPENDED`
- **Indexes** — `idx_github_inst_status (lifecycle_status)`
- **Trigger** — `github_app_installations_updated_at`

### `repository_integrations` · `RepositoryIntegration`

- **Foreign keys** — `project_id` → `projects` · `github_installation_id` → `github_app_installations` · `registered_by` → `users` · `responsible_employee_id` → `users` · `pm_owner_id` → `users` · `admin_supervisor_id` → `users`
- **Unique** — `uq_repo_integration_ext (provider_type, external_repo_id)`
- **Checks** — `provider_type` ∈ `GITHUB, JENKINS_SCM` · `status` ∈ `ACTIVE, UNAVAILABLE, REVOKED, TRANSFERRED`
- **Indexes** — `idx_repo_integration_project (project_id)` · `idx_repo_integration_status (status)`
- **Trigger** — `repository_integrations_updated_at`

### `repository_contributors` · `RepositoryContributor`

- **Foreign keys** — `repository_integration_id` → `repository_integrations` · `user_id` → `users` · `assigned_by` → `users`
- **Indexes** — `idx_repo_contrib_repo (repository_integration_id)`

### `sonarqube_project_associations` · `SonarQubeProjectAssociation`

- **Foreign keys** — `connection_id` → `cicd_provider_connections` · `project_id` → `projects` · `repository_integration_id` → `repository_integrations` · `associated_by` → `users`
- **Unique** — `uq_sonar_assoc (connection_id, sonar_project_key, repository_integration_id)`
- **Checks** — `discovery_mode` ∈ `AUTOMATIC, MANUAL_VERIFIED` · `status` ∈ `ACTIVE, REVOKED, UNAVAILABLE`
- **Indexes** — `idx_sonar_assoc_project (project_id)`
- **Trigger** — `sonarqube_project_associations_updated_at`

### `container_image_repositories` · `ContainerImageRepository`

- **Foreign keys** — `registry_connection_id` → `cicd_provider_connections` · `project_id` → `projects` · `repository_integration_id` → `repository_integrations` · `associated_by` → `users`
- **Unique** — `uq_container_repo (registry_connection_id, image_repository, project_id)`
- **Checks** — `discovery_mode` ∈ `AUTOMATIC, MANUAL_VERIFIED` · `status` ∈ `ACTIVE, UNAVAILABLE, REVOKED`
- **Indexes** — `idx_container_repo_project (project_id)`
- **Trigger** — `container_image_repositories_updated_at`

### `pipeline_configurations` · `PipelineConfiguration`

- **Foreign keys** — `project_id` → `projects` · `repository_integration_id` → `repository_integrations` · `provider_connection_id` → `cicd_provider_connections` · `sonarqube_association_id` → `sonarqube_project_associations` · `image_repository_id` → `container_image_repositories` · `configured_by` → `users` · `approved_by` → `users`
- **Checks** — `execution_provider` ∈ `GITHUB_ACTIONS, JENKINS` · `discovery_mode` ∈ `AUTOMATIC, MANUAL_FALLBACK` · `quality_gate_policy` ∈ `DISABLED, WARN_ONLY, BLOCK_ON_FAIL, BLOCK_ON_FAIL_OR_ERROR` · `approval_status` ∈ `DRAFT, PENDING_APPROVAL, APPROVED, REJECTED`
- **Indexes** — `idx_pipeline_project (project_id)` · `idx_pipeline_repo (repository_integration_id)`
- **Trigger** — `pipeline_configurations_updated_at`

### `pipeline_revisions` · `PipelineRevision`

- **Foreign keys** — `pipeline_id` → `pipeline_configurations` · `changed_by` → `users` · `approved_by` → `users`
- **Indexes** — `idx_pipeline_rev_pipeline (pipeline_id, revision_number)`

### `cicd_builds` · `CicdBuild`

- **Foreign keys** — `project_id` → `projects` · `pipeline_id` → `pipeline_configurations` · `triggered_by` → `users`
- **Unique** — `uq_cicd_builds_pipeline_num (pipeline_id, build_number)`
- **Checks** — `status` ∈ `QUEUED, IN_PROGRESS, SUCCEEDED, FAILED, CANCELLED, OUTCOME_UNKNOWN`
- **Indexes** — `idx_cicd_builds_project (project_id)` · `idx_cicd_builds_status (status)`
- **Trigger** — `cicd_builds_updated_at`

### `cicd_build_attempts` · `CicdBuildAttempt`

- **Foreign keys** — `build_id` → `cicd_builds` · `pipeline_id` → `pipeline_configurations` · `triggered_by` → `users` · `recovered_by` → `users`
- **Unique** — `correlation_uuid` · `uq_build_attempt_num (build_id, attempt_number)`
- **Checks** — `execution_provider` ∈ `GITHUB_ACTIONS, JENKINS` · `dispatch_status` ∈ `PENDING_DISPATCH, DISPATCHED, DISPATCH_UNCERTAIN, DISPATCH_FAILED` · `status` ∈ `QUEUED, IN_PROGRESS, SUCCEEDED, FAILED, CANCELLED, OUTCOME_UNKNOWN`
- **Indexes** — `idx_build_attempts_build (build_id)` · `idx_build_attempts_status (status)` · `idx_build_attempts_gh_run (github_run_id)` · `idx_build_attempts_jk_queue (jenkins_queue_id)`
- **Trigger** — `cicd_build_attempts_updated_at`

### `cicd_pipeline_stages` · `CicdPipelineStage`

- **Foreign keys** — `build_attempt_id` → `cicd_build_attempts`
- **Checks** — `status` ∈ `PENDING, IN_PROGRESS, SUCCEEDED, FAILED, SKIPPED, CANCELLED, UNKNOWN`
- **Indexes** — `idx_cicd_stages_attempt (build_attempt_id)`

### `cicd_webhook_events` · `CicdWebhookEvent`

- **Foreign keys** — `build_attempt_id` → `cicd_build_attempts`
- **Unique** — `uq_cicd_webhook_delivery (provider_type, delivery_id)`
- **Checks** — `provider_type` ∈ `GITHUB_ACTIONS, JENKINS, SONARQUBE, DOCKER_REGISTRY` · `processing_status` ∈ `RECEIVED, PROCESSED, IGNORED, REJECTED, FAILED`
- **Indexes** — `idx_cicd_webhook_status (processing_status)`

### `sonarqube_analyses` · `SonarQubeAnalysis`

- **Foreign keys** — `association_id` → `sonarqube_project_associations` · `build_attempt_id` → `cicd_build_attempts`
- **Checks** — `lifecycle_status` ∈ `NOT_STARTED, PENDING, COMPLETED, FAILED, ERRORED, UNKNOWN` · `quality_gate_status` ∈ `PASSED, FAILED, ERROR, UNKNOWN`
- **Indexes** — `idx_sonar_analyses_attempt (build_attempt_id)` · `idx_sonar_analyses_assoc (association_id)`
- **Trigger** — `sonarqube_analyses_updated_at`

### `container_images` · `ContainerImage`

- **Foreign keys** — `image_repository_id` → `container_image_repositories` · `build_attempt_id` → `cicd_build_attempts` · `pipeline_id` → `pipeline_configurations` · `project_id` → `projects`
- **Unique** — `uq_container_image_digest (image_repository_id, digest)`
- **Checks** — `availability_status` ∈ `AVAILABLE, UNAVAILABLE, UNVERIFIED`
- **Indexes** — `idx_container_images_project (project_id)` · `idx_container_images_attempt (build_attempt_id)`

### `cicd_environments` · `CicdEnvironment`

- **Foreign keys** — `project_id` → `projects`
- **Unique** — `uq_cicd_env_project_name (project_id, name)`
- **Checks** — `name` ∈ `DEVELOPMENT, TESTING, STAGING, PRODUCTION` · `deployment_mechanism` ∈ `GITHUB_ACTIONS, JENKINS, PIPELINE_DISPATCH, MANUAL_VERIFIED`
- **Trigger** — `cicd_environments_updated_at`

### `cicd_deployments` · `CicdDeployment`

- **Foreign keys** — `project_id` → `projects` · `environment_id` → `cicd_environments` · `pipeline_id` → `pipeline_configurations` · `build_attempt_id` → `cicd_build_attempts` · `container_image_id` → `container_images` · `initiated_by` → `users`
- **Checks** — `status` ∈ `PENDING_APPROVAL, APPROVED, IN_PROGRESS, SUCCEEDED, FAILED, UNVERIFIED, CANCELLED, ROLLED_BACK`
- **Indexes** — `idx_cicd_deployments_project (project_id)` · `idx_cicd_deployments_env (environment_id)`
- **Trigger** — `cicd_deployments_updated_at`

### `deployment_approvals` · `DeploymentApproval`

- **Foreign keys** — `deployment_id` → `cicd_deployments` · `approver_id` → `users`
- **Checks** — `decision` ∈ `PENDING, APPROVED, REJECTED, EXPIRED, CANCELLED, SUPERSEDED`
- **Indexes** — `idx_deploy_approvals_deployment (deployment_id)`

### `cicd_releases` · `CicdRelease`

- **Foreign keys** — `project_id` → `projects` · `pipeline_id` → `pipeline_configurations` · `build_id` → `cicd_builds` · `build_attempt_id` → `cicd_build_attempts` · `sonarqube_analysis_id` → `sonarqube_analyses` · `container_image_id` → `container_images` · `deployment_id` → `cicd_deployments` · `released_by` → `users`
- **Unique** — `uq_cicd_release_project_version (project_id, version)`
- **Checks** — `status` ∈ `RELEASED, ROLLED_BACK, FAILED, SUPERSEDED`
- **Indexes** — `idx_cicd_releases_project (project_id)`

### `cicd_rollbacks` · `CicdRollback`

- **Foreign keys** — `project_id` → `projects` · `environment_id` → `cicd_environments` · `failed_deployment_id` → `cicd_deployments` · `target_release_id` → `cicd_releases` · `target_deployment_id` → `cicd_deployments` · `restored_image_id` → `container_images` · `initiated_by` → `users` · `authorized_by` → `users`
- **Checks** — `status` ∈ `INITIATED, IN_PROGRESS, SUCCEEDED, FAILED, UNVERIFIED`
- **Indexes** — `idx_cicd_rollbacks_project (project_id)`

## Historical UUID model

The following tables are separate from the V15 entity mappings. Each has a UUID primary key named `id`. The entries include later changes through V14. V11 has no SQL. None of V9–V14 creates an update trigger.

### `ci_provider_connections` · V9

- **Foreign keys** — `created_by_user_id` → `users`
- **Unique** — `name`
- **Checks** — `provider_type` ∈ `GITHUB, JENKINS, SONARQUBE, DOCKER_REGISTRY` · `health_status` ∈ `CONNECTED, NOT_CONFIGURED, UNAVAILABLE, AUTH_FAILED, PERMISSION_INSUFFICIENT, INCOMPLETE`

### `project_repositories` · V9

- **Foreign keys** — `project_id` → `projects` ON DELETE CASCADE · `provider_connection_id` → `ci_provider_connections` · `sonarqube_connection_id` → `ci_provider_connections` · `registry_connection_id` → `ci_provider_connections`
- **Unique** — `repository_url` · `uq_repo_provider_identity (ci_provider, owner_name, repo_name)`
- **Checks** — `ci_provider` ∈ `JENKINS, GITHUB_ACTIONS` · `integration_health` ∈ `CONNECTED, NOT_CONFIGURED, UNAVAILABLE, AUTH_FAILED, PERMISSION_INSUFFICIENT, INCOMPLETE`
- **Indexes** — `idx_project_repositories_project (project_id)`
- V14 adds `archived` and `archived_at`.

### `ci_pipelines` · V9

- **Foreign keys** — `repository_id` → `project_repositories` ON DELETE CASCADE
- **Unique** — `uq_pipeline_repo_ref (repository_id, external_pipeline_ref)`
- **Checks** — `provider` ∈ `JENKINS, GITHUB_ACTIONS`
- **Indexes** — `idx_ci_pipelines_repo (repository_id)`

### `ci_builds` · V9

- **Foreign keys** — `project_id` → `projects` ON DELETE CASCADE · `repository_id` → `project_repositories` ON DELETE CASCADE · `pipeline_id` → `ci_pipelines` ON DELETE CASCADE · `triggered_by_user_id` → `users`
- **Unique** — `uq_build_provider_exec (repository_id, provider, provider_execution_id)`
- **Checks** — `provider` ∈ `JENKINS, GITHUB_ACTIONS` · `trigger_type` ∈ `MANUAL, WEBHOOK, RECONCILIATION, ROLLBACK` · `status` ∈ `QUEUED, PENDING, RUNNING, SUCCESS, FAILED, CANCELLED, TIMED_OUT, UNKNOWN`
- **Indexes** — `idx_ci_builds_project (project_id)` · `idx_ci_builds_repo (repository_id)` · `idx_ci_builds_status (status)` · `uq_ci_builds_correlation_id (correlation_id)`, unique from V13
- V12 allows a null `provider_execution_id`. V13 backfills `correlation_id` from `id` and requires it.

### `ci_pipeline_stages` · V9

- **Foreign keys** — `build_id` → `ci_builds` ON DELETE CASCADE
- **Checks** — `status` ∈ `QUEUED, PENDING, RUNNING, SUCCESS, FAILED, CANCELLED, TIMED_OUT, SKIPPED, UNKNOWN`
- **Indexes** — `idx_ci_stages_build (build_id)`

### `ci_test_results` · V9

- **Foreign keys** — `build_id` → `ci_builds` ON DELETE CASCADE
- **Unique** — `build_id`
- **Checks** — `status` ∈ `PASSED, FAILED, UNAVAILABLE`

### `ci_quality_analyses` · V9

- **Foreign keys** — `repository_id` → `project_repositories` ON DELETE CASCADE · `build_id` → `ci_builds` ON DELETE SET NULL
- **Checks** — `quality_gate_status` ∈ `OK, WARN, ERROR, NONE, UNAVAILABLE`
- **Indexes** — `idx_ci_quality_repo (repository_id)`

### `ci_container_images` · V9

- **Foreign keys** — `repository_id` → `project_repositories` ON DELETE CASCADE · `build_id` → `ci_builds` ON DELETE SET NULL
- **Unique** — `uq_image_ref (registry_url, image_name, image_tag, image_digest)`
- **Indexes** — `idx_ci_images_repo (repository_id)`

### `ci_deployment_environments` · V9

- **Unique** — `environment_name`
- **Checks** — `environment_name` ∈ `DEVELOPMENT, TESTING, STAGING, PRODUCTION`
- V9 seeds all four environment names. Only production requires approval in this historical seed.

### `ci_deployments` · V9

- **Foreign keys** — `project_id` → `projects` ON DELETE CASCADE · `repository_id` → `project_repositories` ON DELETE CASCADE · `pipeline_id` → `ci_pipelines` ON DELETE CASCADE · `build_id` → `ci_builds` ON DELETE SET NULL · `image_id` → `ci_container_images` ON DELETE SET NULL · `triggered_by_user_id` → `users`
- **Checks** — `environment_name` ∈ `DEVELOPMENT, TESTING, STAGING, PRODUCTION` · `deployment_provider` ∈ `JENKINS, GITHUB_ACTIONS` · `status` ∈ `QUEUED, IN_PROGRESS, SUCCESS, FAILED, CANCELLED, ROLLED_BACK`
- **Indexes** — `idx_ci_deployments_project (project_id)` · `idx_ci_deployments_env (environment_name)`
- V14 adds `deployment_build_id` and `deployment_execution_url`.

### `ci_releases` · V9

- **Foreign keys** — `project_id` → `projects` ON DELETE CASCADE · `repository_id` → `project_repositories` ON DELETE CASCADE · `build_id` → `ci_builds` ON DELETE SET NULL · `deployment_id` → `ci_deployments` ON DELETE SET NULL · `created_by_user_id` → `users`
- **Unique** — `uq_release_deployment (deployment_id)`
- **Checks** — `environment_name` ∈ `DEVELOPMENT, TESTING, STAGING, PRODUCTION` · `status` ∈ `PENDING, RELEASED, FAILED, ROLLED_BACK`

### `ci_rollback_history` · V9

- **Foreign keys** — `project_id` → `projects` ON DELETE CASCADE · `repository_id` → `project_repositories` ON DELETE CASCADE · `source_deployment_id` → `ci_deployments` ON DELETE SET NULL · `target_deployment_id` → `ci_deployments` ON DELETE SET NULL · `triggered_build_id` → `ci_builds` ON DELETE SET NULL · `actor_user_id` → `users`
- **Checks** — `rollback_type` ∈ `DOCKER_DEPLOYMENT, GIT_REVERT` · `environment_name` ∈ `DEVELOPMENT, TESTING, STAGING, PRODUCTION` · `status` ∈ `INITIATED, IN_PROGRESS, SUCCESS, FAILED`
- V10 adds `branch_name` and `pull_request_url`. V14 adds `pull_request_number`, `lifecycle_state`, `merged_at` and `deployment_id`.

### `ci_webhook_events` · V9

- **Unique** — `uq_webhook_provider_event (provider, provider_event_id)`
- **Checks** — `provider` ∈ `GITHUB, JENKINS` · `status` ∈ `PENDING, PROCESSING, PROCESSED, FAILED`
- **Indexes** — `idx_ci_webhook_status (status)`
- V14 adds `reconciliation_status`.

### `ci_production_approvals` · V10

- **Foreign keys** — `project_id` → `projects` ON DELETE CASCADE · `repository_id` → `project_repositories` ON DELETE CASCADE · `build_id` → `ci_builds` ON DELETE CASCADE · `image_id` → `ci_container_images` ON DELETE SET NULL · `approved_by_user_id` → `users`
- **Checks** — `environment_name` ∈ `PRODUCTION` · `decision` ∈ `APPROVED, REJECTED` · `reservation_state` ∈ `AVAILABLE, RESERVED, DISPATCHED, FAILED, REQUIRES_RECONCILIATION` (V13)
- **Indexes** — `idx_ci_prod_approvals_project (project_id)` · `idx_ci_prod_approvals_build (build_id)` · `uq_ci_production_approval_idempotency (idempotency_key)`, unique for non-null values from V13
- V13 adds reservation state, `dispatch_attempts`, `last_dispatch_error` and `idempotency_key`. V14 adds `image_digest`, `deployment_id`, `consumed`, `consumed_at`, `consumed_by_deployment_id`, `expires_at` and `revoked`.
