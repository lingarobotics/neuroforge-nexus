import { Routes } from '@angular/router';
import { authGuard } from './core/guards/auth.guard';
import { roleGuard } from './core/guards/role.guard';
import { AppRole } from './shared/models/role.model';

export const routes: Routes = [
  { path: '', redirectTo: '/dashboard', pathMatch: 'full' },
  { path: 'login', loadComponent: () => import('./features/authentication/login/login.component').then(m => m.LoginComponent) },
  { path: 'forgot-password', loadComponent: () => import('./features/authentication/forgot-password/forgot-password.component').then(m => m.ForgotPasswordComponent) },
  { path: 'register-admin', loadComponent: () => import('./features/registration/admin-registration/admin-registration.component').then(m => m.AdminRegistrationComponent) },
  { path: 'unauthorized', loadComponent: () => import('./features/authentication/unauthorized/unauthorized.component').then(m => m.UnauthorizedComponent) },
  { path: 'dashboard', loadComponent: () => import('./features/dashboard/dashboard.component').then(m => m.DashboardComponent), canActivate: [authGuard] },
  { path: 'profile', loadComponent: () => import('./features/profile/profile.component').then(m => m.ProfileComponent), canActivate: [authGuard] },
  { path: 'resignation-request', loadComponent: () => import('./features/employee/resignation-request/resignation-request.component').then(m => m.ResignationRequestComponent), canActivate: [authGuard] },
  {
    path: 'admin/employees',
    loadComponent: () => import('./features/admin/employee-management/employee-management.component').then(m => m.EmployeeManagementComponent),
    canActivate: [authGuard],
    canActivateChild: [roleGuard(['ADMIN'])],
    canMatch: [roleGuard(['ADMIN'])],
    children: []
  },
  { path: 'admin/projects', loadComponent: () => import('./features/projects/project-list/project-list.component').then(m => m.ProjectListComponent), canActivate: [authGuard], canMatch: [roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'sprints', loadComponent: () => import('./features/sprints/sprint-list/sprint-list.component').then(m => m.SprintListComponent), canActivate: [authGuard], canMatch: [roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'sprints/:sprintId', loadComponent: () => import('./features/sprints/sprint-detail/sprint-detail.component').then(m => m.SprintDetailComponent), canActivate: [authGuard], canMatch: [roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'sprints/:sprintId/kanban', loadComponent: () => import('./features/sprints/kanban-board/kanban-board.component').then(m => m.KanbanBoardComponent), canActivate: [authGuard], canMatch: [roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'sprints/:sprintId/dashboard', loadComponent: () => import('./features/sprints/sprint-dashboard/sprint-dashboard.component').then(m => m.SprintDashboardComponent), canActivate: [authGuard], canMatch: [roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'my-tasks', loadComponent: () => import('./features/sprints/my-tasks/my-tasks.component').then(m => m.MyTasksComponent), canActivate: [authGuard], canMatch: [roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'cicd', loadComponent: () => import('./features/cicd/cicd-dashboard/cicd-dashboard.component').then(m => m.CicdDashboardComponent), canActivate: [authGuard, roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'code-analysis', loadComponent: () => import('./features/code-analysis/code-analysis.component').then(m => m.CodeAnalysisComponent), canActivate: [authGuard, roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: 'containers', loadComponent: () => import('./features/containers/container-management.component').then(m => m.ContainerManagementComponent), canActivate: [authGuard, roleGuard(['ADMIN', 'PROJECT_MANAGER', 'DEVELOPER', 'TESTER', 'DEVOPS_ENGINEER'] as AppRole[])] },
  { path: '**', redirectTo: '/dashboard' }
];