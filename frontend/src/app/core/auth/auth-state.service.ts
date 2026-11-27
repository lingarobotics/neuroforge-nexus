import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { SessionContext } from '../../shared/models/auth.model';

@Injectable({
  providedIn: 'root'
})
export class AuthStateService {
  private sessionSubject = new BehaviorSubject<SessionContext | null>(null);
  private initializationErrorSubject = new BehaviorSubject<string | null>(null);

  readonly session$ = this.sessionSubject.asObservable();
  readonly initializationError$ = this.initializationErrorSubject.asObservable();

  constructor() {}

  setSession(session: SessionContext): void {
    this.sessionSubject.next(session);
  }

  clearSession(): void {
    this.sessionSubject.next(null as SessionContext | null);
  }

  getSession(): SessionContext | null {
    return this.sessionSubject.value;
  }

  isAuthenticated(): boolean {
    return this.sessionSubject.value !== null;
  }

  getRoles(): string[] {
    return this.sessionSubject.value?.roles ?? [];
  }

  isSelectedRoleMatch(): boolean {
    return this.sessionSubject.value?.selectedRoleMatch ?? false;
  }

  setInitializationError(message: string | null): void {
    this.initializationErrorSubject.next(message);
  }
}