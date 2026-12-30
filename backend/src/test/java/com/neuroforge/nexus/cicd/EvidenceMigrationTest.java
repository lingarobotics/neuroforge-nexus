package com.neuroforge.nexus.cicd;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "m3.postgres", matches = "true")
class EvidenceMigrationTest {
    @Test void migrateFreshAndUpgradeWithoutClaimingHistoricalEvidence() throws Exception {
        String url = "jdbc:tc:postgresql:16-alpine:///evidence";
        try (var db = DriverManager.getConnection(url, "test", "test"); var stmt = db.createStatement()) {
            var config = Flyway.configure().dataSource(url, "test", "test").schemas("neuroforge");
            config.target("16").load().migrate();
            stmt.execute("set search_path = neuroforge");
            stmt.execute("""
                    insert into users(user_id,keycloak_subject,name,email,role,employment_status)
                    values('DEV-9001','fixture','Fixture','fixture@example.test','DEVELOPER','ACTIVE')
                    """);
            stmt.execute("""
                    insert into cicd_provider_connections(name, provider_type, base_url, auth_type, created_by)
                    select 'test-server','SONARQUBE','https://example.test','TOKEN',id from users where user_id='DEV-9001'
                    """);
            stmt.execute("""
                    insert into projects(id,name,owner_id) select 9001,'Legacy',id from users where user_id='DEV-9001';
                    insert into sprints(id,project_id,name,goal,start_date,end_date,created_by)
                    select 9001,9001,'Legacy sprint','Preserve',current_date,current_date+14,owner_id from projects where id=9001;
                    insert into tasks(id,project_id,sprint_id,title,created_by,story_points)
                    select 9001,9001,9001,'Legacy task',owner_id,2 from projects where id=9001;
                    insert into repository_integrations(id,project_id,provider_type,external_repo_id,owner_name,repo_name,
                        full_name,html_url,registered_by,responsible_employee_id,pm_owner_id)
                    select 9001,9001,'GITHUB','123','fixture','app','fixture/app','https://example.test/app',
                        owner_id,owner_id,owner_id from projects where id=9001;
                    insert into pipeline_configurations(id,project_id,repository_integration_id,name,execution_provider,
                        workflow_or_job_identifier,branch,configured_by)
                    select 9001,9001,9001,'Legacy','GITHUB_ACTIONS','ci.yml','main',owner_id from projects where id=9001;
                    insert into cicd_builds(id,project_id,pipeline_id,build_number,branch,triggered_by)
                    select 9001,9001,9001,1,'main',owner_id from projects where id=9001;
                    insert into cicd_build_attempts(id,build_id,pipeline_id,attempt_number,correlation_uuid,execution_provider,triggered_by)
                    select 9001,9001,9001,1,'00000000-0000-4000-a000-000000009001','GITHUB_ACTIONS',owner_id from projects where id=9001;
                    insert into sonarqube_project_associations(id,connection_id,project_id,repository_integration_id,
                        sonar_project_key,sonar_project_name,associated_by)
                    select 9001,id,9001,9001,'legacy','legacy',created_by from cicd_provider_connections where name='test-server';
                    insert into code_analysis_runs(id,project_id,association_id,repository_integration_id,branch,initiated_by)
                    select 9001,9001,9001,9001,'main',owner_id from projects where id=9001;
                    insert into sonarqube_analyses(id,association_id,code_analysis_run_id,trigger_source,ce_task_id)
                    values (9001,9001,9001,'STANDALONE','legacy-task');
                    insert into cicd_provider_connections(name, provider_type, base_url, auth_type, created_by)
                    select 'test-registry','DOCKER_REGISTRY','https://registry.test','TOKEN',owner_id from projects where id=9001;
                    insert into container_image_repositories(id,registry_connection_id,project_id,image_repository,associated_by)
                    select 9001,id,9001,'fixture/app',created_by from cicd_provider_connections where name='test-registry';
                    insert into container_images(id,image_repository_id,project_id,build_attempt_id,digest,digest_verified)
                    values (9001,9001,9001,9001,'sha256:' || repeat('a',64),true);
                    """);
            var upgrade = config.target("17").load();
            assertEquals(1, upgrade.migrate().migrationsExecuted);
            upgrade.validate();
            assertTrue(stmt.executeQuery("select 1 from users where user_id='DEV-9001'").next());
            assertTrue(stmt.executeQuery("select 1 from cicd_provider_connections where name='test-server'").next());
            assertFalse(stmt.executeQuery("select 1 from cicd_publications").next());
            assertTrue(stmt.executeQuery("""
                    select 1 from tasks t join sprints s on s.id=t.sprint_id
                    join cicd_builds b on b.project_id=t.project_id join cicd_build_attempts a on a.build_id=b.id
                    join container_images i on i.build_attempt_id=a.id join code_analysis_runs r on r.project_id=t.project_id
                    join sonarqube_analyses q on q.code_analysis_run_id=r.id
                    where t.id=9001 and q.ce_task_id='legacy-task' and q.build_attempt_id is null
                    and q.evidence_server_id is null and r.execution_attempt_id is null
                    and a.evidence_context is null and i.digest_verified and i.manifest_verified_at is null
                    """).next());
            assertThrows(java.sql.SQLException.class, () -> stmt.execute(
                    "update sonarqube_analyses set build_attempt_id=9001 where id=9001"));
            assertEquals(0, upgrade.migrate().migrationsExecuted);
            Flyway.configure().dataSource(url,"test","test").schemas("fresh").load().migrate();
            assertFalse(stmt.executeQuery("select 1 from fresh.cicd_publications").next());
        }
    }
}
