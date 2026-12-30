package com.neuroforge.nexus.cicd.security;

import com.neuroforge.nexus.cicd.domain.CicdDeployment;
import com.neuroforge.nexus.cicd.domain.CicdEnums.EnvironmentName;
import com.neuroforge.nexus.domain.AppRole;
import com.neuroforge.nexus.domain.Project;
import com.neuroforge.nexus.domain.UserAccount;
import com.neuroforge.nexus.repository.ProjectMembershipRepository;
import com.neuroforge.nexus.repository.ProjectRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Enforces M3 project-scoped and role-based authorization rules from the ADR.
 */
@Service
public class CicdAccessService {
    private final ProjectRepository projects;
    private final ProjectMembershipRepository memberships;

    public CicdAccessService(ProjectRepository projects, ProjectMembershipRepository memberships) {
        this.projects = projects;
        this.memberships = memberships;
    }

    public Project requireProjectAccess(UserAccount actor, Long projectId) {
        Project project = projects.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found"));
        if (!hasProjectAccess(actor, project)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this project");
        }
        return project;
    }

    public Project requireActiveProjectAccess(UserAccount actor, Long projectId) {
        Project project = requireProjectAccess(actor, projectId);
        if (!"ACTIVE".equals(project.status)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only ACTIVE projects may receive or execute CI/CD integrations");
        }
        return project;
    }

    public boolean hasProjectAccess(UserAccount actor, Project project) {
        return actor.role == AppRole.ADMIN
                || project.owner.id.equals(actor.id)
                || memberships.existsByProjectIdAndUserIdAndEndedAtIsNull(project.id, actor.id);
    }

    public void requireAdmin(UserAccount actor, String actionDescription) {
        if (actor.role != AppRole.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only Administrators may " + actionDescription);
        }
    }

    /**
     * ADR A.7-A.8: Repository registration is restricted to Administrators and authorized Project Managers.
     * DevOps personnel cannot register repositories.
     */
    public Project requireRepositoryRegistrationAuthority(UserAccount actor, Long projectId) {
        Project project = requireActiveProjectAccess(actor, projectId);
        if (actor.role == AppRole.ADMIN) {
            return project;
        }
        if (actor.role == AppRole.PROJECT_MANAGER) {
            return project;
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Only Administrators and authorized Project Managers may register repositories");
    }

    /**
     * ADR B.2: Administrators, DevOps personnel and authorized Project Managers may initiate a GitHub App installation.
     */
    public void requireGitHubInstallationInitiator(UserAccount actor) {
        if (actor.role != AppRole.ADMIN
                && actor.role != AppRole.PROJECT_MANAGER
                && actor.role != AppRole.DEVOPS_ENGINEER) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only Administrators, Project Managers, or DevOps Engineers may initiate GitHub App installation");
        }
    }

    /**
     * ADR D.6: DevOps personnel, Project Managers, and Administrators with project access may configure pipelines.
     */
    public Project requirePipelineConfigAuthority(UserAccount actor, Long projectId) {
        Project project = requireActiveProjectAccess(actor, projectId);
        if (actor.role == AppRole.ADMIN
                || actor.role == AppRole.PROJECT_MANAGER
                || actor.role == AppRole.DEVOPS_ENGINEER) {
            return project;
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Only Administrators, Project Managers, or DevOps Engineers may configure pipelines");
    }

    /**
     * ADR E.17: Administrators, authorized Project Managers and DevOps personnel may view, trigger, cancel and rerun.
     */
    public Project requireBuildOperationAuthority(UserAccount actor, Long projectId) {
        Project project = requireActiveProjectAccess(actor, projectId);
        if (actor.role == AppRole.ADMIN
                || actor.role == AppRole.PROJECT_MANAGER
                || actor.role == AppRole.DEVOPS_ENGINEER) {
            return project;
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Only Administrators, Project Managers, or DevOps Engineers may execute build operations");
    }

    /**
     * ADR E.18: Administrators and DevOps personnel may perform recovery; Project Managers may not.
     */
    public Project requireBuildRecoveryAuthority(UserAccount actor, Long projectId) {
        Project project = requireActiveProjectAccess(actor, projectId);
        if (actor.role == AppRole.ADMIN || actor.role == AppRole.DEVOPS_ENGINEER) {
            return project;
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Only Administrators and DevOps Engineers may perform build recovery");
    }

    /**
     * ADR G.4-G.6: Production approval is restricted to Administrators and eligible authorized Project Managers.
     * DevOps personnel cannot approve production deployment. The deployment initiator cannot approve their own request.
     */
    public void requireDeploymentApprovalAuthority(UserAccount actor, CicdDeployment deployment) {
        requireActiveProjectAccess(actor, deployment.project.id);
        if (deployment.initiatedBy != null && deployment.initiatedBy.id.equals(actor.id)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "The deployment initiator cannot approve their own deployment");
        }
        if (deployment.environment.name == EnvironmentName.PRODUCTION) {
            if (actor.role != AppRole.ADMIN && actor.role != AppRole.PROJECT_MANAGER) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Only Administrators and authorized Project Managers may approve Production deployments");
            }
        } else if (actor.role != AppRole.ADMIN
                && actor.role != AppRole.PROJECT_MANAGER
                && actor.role != AppRole.DEVOPS_ENGINEER) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Insufficient permissions to approve deployment");
        }
    }
}
