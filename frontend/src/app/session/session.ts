import {
  HttpErrorResponse,
  HttpEventType,
  HttpInterceptorFn,
  HttpRequest,
} from '@angular/common/http';
import { computed, DOCUMENT, inject, Injectable, signal } from '@angular/core';
import { EventTypes, OidcSecurityService, PublicEventsService } from 'angular-auth-oidc-client';
import { filter, tap } from 'rxjs';

/** Seuls les appels à l'API, servie par la même origine, portent le jeton. */
export const API_PREFIX = '/api/';

/**
 * - `checking` : vérification de la session, ou départ vers la connexion ;
 * - `authenticated` : session valide, la recherche est offerte ;
 * - `leaving` : déconnexion en cours ;
 * - `failed` : connexion impossible, l'utilisateur relance lui-même.
 */
export type SessionStatus = 'checking' | 'authenticated' | 'leaving' | 'failed';

/** Paramètres d'un retour de connexion : la page n'en relance jamais une seule depuis une telle URL. */
const CALLBACK_PARAMETERS = ['code', 'state', 'error'];

/**
 * Posé quand la session est perdue et que la page renvoie vers la connexion ; retiré au premier appel à l'API
 * accepté. S'il est encore là à la perte suivante, la reconnexion n'a rien réglé : la page s'arrête sur
 * « connexion impossible » au lieu de boucler. Ne contient aucune donnée.
 */
const RECONNECTING = 'medhead.reconnecting';

interface Claims {
  readonly given_name?: string;
  readonly family_name?: string;
  readonly preferred_username?: string;
}

/** Nom affiché : prénom et nom, sinon l'identifiant de connexion. */
export function displayName(claims: Claims | null | undefined): string {
  const fullName = [claims?.given_name, claims?.family_name]
    .map((part) => part?.trim())
    .filter(Boolean)
    .join(' ');
  return fullName || claims?.preferred_username?.trim() || '';
}

/**
 * Vie de la session Keycloak sur la page (R3) : vérification au démarrage, connexion, renouvellement silencieux
 * par jeton de rafraîchissement (configuré dans `app.config.ts`), session perdue, déconnexion.
 */
@Injectable({ providedIn: 'root' })
export class Session {
  private readonly oidc = inject(OidcSecurityService);
  private readonly events = inject(PublicEventsService);
  private readonly window = inject(DOCUMENT).defaultView!;

  private readonly current = signal<SessionStatus>('checking');
  readonly status = this.current.asReadonly();
  readonly userName = computed(() => displayName(this.oidc.userData()?.userData));

  /** Vérifie la session au démarrage de la page (retour de connexion compris), sinon renvoie vers la connexion. */
  start(): void {
    // Keycloak injoignable : la bibliothèque n'en dit rien à `authorize()`, seulement par cet événement.
    this.events
      .registerForEvents()
      .pipe(filter(({ type }) => type === EventTypes.ConfigLoadingFailed))
      .subscribe(() => {
        if (this.current() === 'checking') {
          this.fail();
        }
      });
    // Renouvellement en échec (réseau, délai) : la bibliothèque n'efface rien et ne réessaie plus ; retour à la
    // connexion tout de suite plutôt qu'au prochain 401, formulaire perdu.
    this.events
      .registerForEvents()
      .pipe(filter(({ type }) => type === EventTypes.SilentRenewFailed))
      .subscribe(() => this.lost());
    // Renouvellement refusé par Keycloak : la bibliothèque vient d'effacer la session locale.
    this.oidc.isAuthenticated$.subscribe(({ isAuthenticated }) => {
      if (!isAuthenticated) {
        this.lost();
      }
    });
    this.oidc.checkAuth().subscribe({
      next: ({ isAuthenticated, errorMessage }) => {
        if (isAuthenticated) {
          this.current.set('authenticated');
        } else if (errorMessage || this.isCallback()) {
          // Retour de connexion en erreur, périmé ou rejoué : un message, jamais une nouvelle redirection.
          this.fail();
        } else {
          this.login();
        }
      },
      error: () => this.fail(),
    });
  }

  /** « Réessayer » : nouvelle connexion, sans rejouer le retour de connexion en échec. */
  retry(): void {
    this.window.sessionStorage.removeItem(RECONNECTING);
    this.login();
  }

  /**
   * Session perdue (401 de l'API, renouvellement impossible) : la session locale est effacée, avec le formulaire,
   * et l'utilisateur part vers la connexion ; il revient sur une page vide.
   */
  lost(): void {
    if (this.current() !== 'authenticated') {
      return;
    }
    if (this.window.sessionStorage.getItem(RECONNECTING)) {
      this.fail();
      this.oidc.logoffLocal();
      return;
    }
    this.window.sessionStorage.setItem(RECONNECTING, 'true');
    this.current.set('checking');
    this.oidc.logoffLocal();
    this.login();
  }

  /** Un appel à l'API a été accepté : la session fonctionne. */
  confirmed(): void {
    this.window.sessionStorage.removeItem(RECONNECTING);
  }

  /** Ferme la session Keycloak, efface la session locale ; Keycloak ramène sur la page, qui redemande la connexion. */
  logout(): void {
    this.current.set('leaving');
    this.oidc.getEndSessionUrl().subscribe({
      next: (endSessionUrl) => {
        if (endSessionUrl) {
          // La bibliothèque part vers Keycloak, puis efface la session locale.
          this.oidc.logoff().subscribe({ error: () => this.fail() });
        } else {
          // Sans point de fin de session connu, la bibliothèque ne ferait rien : la page se déconnecte seule.
          this.oidc.logoffLocal();
          this.login();
        }
      },
      error: () => this.fail(),
    });
  }

  private login(): void {
    this.current.set('checking');
    this.oidc.authorize();
  }

  private fail(): void {
    this.current.set('failed');
    // L'adresse ne garde pas le retour de connexion : recharger la page ne le rejoue pas.
    if (this.isCallback()) {
      this.window.history.replaceState(
        this.window.history.state,
        '',
        this.window.location.pathname,
      );
    }
  }

  private isCallback(): boolean {
    const parameters = new URLSearchParams(this.window.location.search);
    return CALLBACK_PARAMETERS.some((name) => parameters.has(name));
  }
}

function isApi(request: HttpRequest<unknown>): boolean {
  return request.url.startsWith(API_PREFIX);
}

/** 401 sur l'API : session perdue, retour à la connexion. Toute autre réponse de l'API confirme la session. */
export const sessionInterceptor: HttpInterceptorFn = (request, next) => {
  if (!isApi(request)) {
    return next(request);
  }
  const session = inject(Session);
  return next(request).pipe(
    tap({
      next: (event) => {
        if (event.type === HttpEventType.Response) {
          session.confirmed();
        }
      },
      error: (error: unknown) => {
        if (error instanceof HttpErrorResponse && error.status === 401) {
          session.lost();
        } else if (error instanceof HttpErrorResponse && error.status !== 0) {
          session.confirmed();
        }
      },
    }),
  );
};
