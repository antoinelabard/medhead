import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  provideApi,
  Recommendation,
  RecommendationReservationEnum,
  Specialty,
} from '../api/generated';
import { Session, sessionInterceptor } from '../session/session';
import { BrowserPosition, Coordinates, PositionFailure } from './browser-position';
import { formatKilometers, parseCoordinate, RecommendationSearch } from './recommendation-search';

const SPECIALTIES: Specialty[] = [
  { code: 'cardiology', group: 'Médecine générale', label: 'Cardiologie' },
  { code: 'immunology', group: 'Médecine générale', label: 'Immunologie' },
];

const FRED_BROOKS: Recommendation = {
  recommendationId: '0b7e7c3a-5a3e-4f7e-8f63-2c0f1f0e9d11',
  hospital: {
    hospitalId: '6f1c2c1e-1d4b-4a8e-9a39-3f7e5b8f0a01',
    name: 'Hôpital Fred Brooks',
    latitude: 51.5,
    longitude: -0.12,
    availableBeds: 2,
  },
  distanceMeters: 1234,
  degraded: false,
  reservation: RecommendationReservationEnum.Requested,
};

describe('RecommendationSearch', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<RecommendationSearch>;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideApi('')],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(RecommendationSearch);
    fixture.detectChanges();
    http.expectOne({ method: 'GET', url: '/api/v1/specialties' }).flush(SPECIALTIES);
    await fixture.whenStable();
    element = fixture.nativeElement;
  });

  afterEach(() => http.verify());

  function fill(specialty: string, latitude: string, longitude: string) {
    const select = element.querySelector<HTMLSelectElement>('select#specialty')!;
    select.value = specialty;
    select.dispatchEvent(new Event('change'));
    for (const [id, value] of [
      ['latitude', latitude],
      ['longitude', longitude],
    ]) {
      const input = element.querySelector<HTMLInputElement>(`input#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
  }

  async function search() {
    // Le bouton ne s'active qu'une fois la saisie valide rendue.
    await fixture.whenStable();
    element.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    await fixture.whenStable();
  }

  function respond(body: Recommendation) {
    return async () => {
      http.expectOne('/api/v1/recommendations').flush(body);
      await fixture.whenStable();
    };
  }

  it('propose les spécialités de la liste, regroupées', () => {
    const options = Array.from(element.querySelectorAll('optgroup option')).map((o) =>
      o.textContent?.trim(),
    );
    expect(element.querySelector('optgroup')?.getAttribute('label')).toBe('Médecine générale');
    expect(options).toEqual(['Cardiologie', 'Immunologie']);
  });

  it('envoie la spécialité et les coordonnées dans le corps, jamais dans l’URL', async () => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();

    const call = http.expectOne((r) => r.url.startsWith('/api/v1/recommendations'));
    expect(call.request.method).toBe('POST');
    expect(call.request.urlWithParams).toBe('/api/v1/recommendations');
    expect(call.request.body).toEqual({
      specialty: 'cardiology',
      latitude: 51.499,
      longitude: -0.119,
    });
    call.flush(FRED_BROOKS);
  });

  it("affiche l'hôpital recommandé, sa distance et ses lits", async () => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond(FRED_BROOKS)();

    const result = element.querySelector('section[aria-label="Hôpital recommandé"]')!;
    expect(result.querySelector('h2')?.textContent?.trim()).toBe('Hôpital Fred Brooks');
    expect(result.textContent).toContain('Distance : 1,2 km');
    expect(result.textContent).toContain('Lits disponibles : 2');
    expect(result.textContent).not.toContain("vol d'oiseau");
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });

  it("signale une distance estimée à vol d'oiseau quand la réponse est dégradée", async () => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond({ ...FRED_BROOKS, degraded: true })();

    expect(element.querySelector('section')?.textContent).toContain(
      "distance estimée à vol d'oiseau",
    );
  });

  it("signale qu'aucune réservation de lit n'a pu être demandée", async () => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond({ ...FRED_BROOKS, reservation: RecommendationReservationEnum.NotRequested })();

    expect(element.querySelector('section')?.textContent).toContain(
      "aucune réservation de lit n'a pu être demandée",
    );
  });

  it('masque le résultat précédent et désactive le bouton pendant une nouvelle recherche', async () => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond(FRED_BROOKS)();

    await search();

    expect(element.querySelector('section')).toBeNull();
    expect(element.querySelector('p[role="status"]')?.textContent?.trim()).toBe(
      'Recherche en cours…',
    );
    expect(element.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
    http.expectOne('/api/v1/recommendations').flush(FRED_BROOKS);
  });

  it('envoie le formulaire en POST, jamais en GET', () => {
    expect(element.querySelector('form')?.getAttribute('method')).toBe('post');
  });

  type Call = ReturnType<HttpTestingController['expectOne']>;
  const refuse = (body: object) => (r: Call) =>
    r.flush(body, {
      status: 422,
      statusText: 'Unprocessable Content',
      headers: { 'Content-Type': 'application/problem+json' },
    });
  const NO_HOSPITAL = {
    type: 'urn:medhead:problem:no-hospital-available',
    title: 'Aucun hôpital disponible',
    status: 422,
    detail: 'Aucun hôpital connu n’offre la spécialité demandée.',
  };

  /** Texte de l'alerte, ses paragraphes séparés par une espace. */
  const alertText = () => {
    const alert = element.querySelector('[role="alert"]');
    if (!alert) {
      return undefined;
    }
    const lines = alert.matches('p') ? [alert] : Array.from(alert.querySelectorAll('p'));
    return lines.map((p) => p.textContent?.trim()).join(' ');
  };

  async function failWith(fail: (r: Call) => void) {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    fail(http.expectOne('/api/v1/recommendations'));
    await fixture.whenStable();
  }

  it.each([
    [
      'spécialité non proposée',
      refuse({ ...NO_HOSPITAL, reason: 'specialty-not-offered' }),
      'Aucun hôpital disponible Motif : aucun hôpital ne propose cette spécialité',
    ],
    [
      'aucun lit',
      refuse({
        ...NO_HOSPITAL,
        detail: 'Les hôpitaux qui offrent la spécialité demandée n’ont aucun lit disponible.',
        reason: 'no-bed-available',
      }),
      'Aucun hôpital disponible Motif : aucun lit disponible',
    ],
    [
      'hors zone',
      refuse({
        type: 'urn:medhead:problem:location-out-of-area',
        title: 'Localisation hors zone',
        status: 422,
        detail: 'La position de l’urgence est hors de la zone couverte.',
      }),
      'Position hors de la zone couverte',
    ],
    [
      'spécialité inconnue',
      refuse({
        type: 'urn:medhead:problem:unknown-specialty',
        title: 'Spécialité inconnue',
        status: 422,
        detail: 'La spécialité demandée n’appartient pas au référentiel NHS.',
      }),
      'Spécialité inconnue',
    ],
    [
      'un motif inconnu',
      refuse({ ...NO_HOSPITAL, title: 'Hôpitaux fermés', reason: 'closed' }),
      'Aucun hôpital disponible Motif : Hôpitaux fermés',
    ],
    ['un motif absent', refuse(NO_HOSPITAL), 'Aucun hôpital disponible'],
    [
      'un type inconnu',
      refuse({ type: 'urn:medhead:problem:closed', title: 'Service fermé', status: 422 }),
      'Demande refusée Motif : Service fermé',
    ],
    [
      'un 503',
      (r: Call) => r.flush({ status: 503 }, { status: 503, statusText: 'Service Unavailable' }),
      'Service indisponible, réessayer.',
    ],
    [
      'un 500 en Problem Details',
      (r: Call) =>
        r.flush(
          { type: 'about:blank', title: 'Internal Server Error', status: 500 },
          { status: 500, statusText: 'Internal Server Error' },
        ),
      'Service indisponible, réessayer.',
    ],
    [
      'un 403',
      (r: Call) =>
        r.flush({ title: 'Forbidden', status: 403 }, { status: 403, statusText: 'Forbidden' }),
      'Service indisponible, réessayer.',
    ],
    [
      'une erreur réseau',
      (r: Call) => r.error(new ProgressEvent('error')),
      'Service indisponible, réessayer.',
    ],
    [
      'un corps illisible',
      (r: Call) =>
        r.flush('<html>Bad Gateway</html>', { status: 422, statusText: 'Unprocessable' }),
      'Service indisponible, réessayer.',
    ],
    ['un 422 sans type ni titre', refuse({ status: 422 }), 'Service indisponible, réessayer.'],
  ])('affiche « %s » sans le detail brut ni les coordonnées', async (_, fail, expected) => {
    await failWith(fail);

    expect(alertText()).toBe(expected);
    expect(element.textContent).not.toContain('51.49');
    expect(element.textContent).not.toContain('-0.119');
    expect(element.textContent).not.toMatch(/demandée|NHS|n’ont/);
    expect(element.querySelector('section')).toBeNull();
  });

  it('remplace un résultat par une erreur, puis l’erreur par un résultat', async () => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond(FRED_BROOKS)();
    expect(element.querySelector('section')).not.toBeNull();

    await search();
    refuse({ ...NO_HOSPITAL, reason: 'specialty-not-offered' })(
      http.expectOne('/api/v1/recommendations'),
    );
    await fixture.whenStable();
    expect(alertText()).toContain('Aucun hôpital disponible');
    expect(element.querySelector('section')).toBeNull();

    await search();
    expect(element.querySelector('[role="alert"]')).toBeNull();
    await respond(FRED_BROOKS)();
    expect(element.querySelector('section h2')?.textContent?.trim()).toBe('Hôpital Fred Brooks');
    expect(element.querySelector('[role="alert"]')).toBeNull();
  });

  it('remplace une erreur par une autre', async () => {
    await failWith((r) => r.error(new ProgressEvent('error')));
    expect(alertText()).toBe('Service indisponible, réessayer.');

    await search();
    refuse({ ...NO_HOSPITAL, reason: 'no-bed-available' })(
      http.expectOne('/api/v1/recommendations'),
    );
    await fixture.whenStable();
    expect(element.querySelectorAll('[role="alert"]').length).toBe(1);
    expect(alertText()).toBe('Aucun hôpital disponible Motif : aucun lit disponible');
  });

  it('n’écrit ni coordonnée ni recommandation dans le stockage du navigateur ni dans l’URL', async () => {
    const setItem = vi.spyOn(Storage.prototype, 'setItem');
    const url = window.location.href;
    const cookie = document.cookie;

    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond(FRED_BROOKS)();

    expect(setItem).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
    expect(document.cookie).toBe(cookie);
    expect(window.location.href).toBe(url);
    setItem.mockRestore();
  });
});

describe('RecommendationSearch, session refusée', () => {
  it('relance la connexion sur un 401 et n’affiche ni message ni résultat', async () => {
    const session = { lost: vi.fn(), confirmed: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sessionInterceptor])),
        provideHttpClientTesting(),
        provideApi(''),
        { provide: Session, useValue: session },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(RecommendationSearch);
    fixture.detectChanges();
    http.expectOne('/api/v1/specialties').flush(SPECIALTIES);
    await fixture.whenStable();
    const element: HTMLElement = fixture.nativeElement;
    const select = element.querySelector<HTMLSelectElement>('select#specialty')!;
    select.value = 'cardiology';
    select.dispatchEvent(new Event('change'));
    for (const [id, value] of [
      ['latitude', '51.4990'],
      ['longitude', '-0.1190'],
    ]) {
      const input = element.querySelector<HTMLInputElement>(`input#${id}`)!;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    await fixture.whenStable();
    element.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    await fixture.whenStable();

    http
      .expectOne('/api/v1/recommendations')
      .flush({ status: 401 }, { status: 401, statusText: 'Unauthorized' });
    await fixture.whenStable();

    expect(session.lost).toHaveBeenCalledOnce();
    expect(element.querySelector('[role="alert"]')).toBeNull();
    expect(element.querySelector('section')).toBeNull();
    expect(element.querySelector('p[role="status"]')).toBeNull();
    http.verify();
  });
});

describe('formatKilometers', () => {
  it('arrondit la distance au dixième de kilomètre', () => {
    expect(formatKilometers(1234)).toBe('1,2 km');
    expect(formatKilometers(1250)).toBe('1,3 km');
    expect(formatKilometers(800)).toBe('0,8 km');
  });
});

describe('parseCoordinate', () => {
  it.each([
    ['', 'latitude', 'latitude requise'],
    ['  ', 'longitude', 'longitude requise'],
    ['91', 'latitude', 'latitude entre -90 et 90'],
    ['-90.5', 'latitude', 'latitude entre -90 et 90'],
    ['180.01', 'longitude', 'longitude entre -180 et 180'],
    ['abc', 'latitude', 'nombre décimal attendu'],
    ['1e2', 'latitude', 'nombre décimal attendu'],
    ['51.4.9', 'latitude', 'nombre décimal attendu'],
  ] as const)('refuse « %s » en %s : %s', (raw, axis, error) => {
    expect(parseCoordinate(raw, axis)).toEqual({ error });
  });

  it.each([
    ['51,499', 'latitude', 51.499],
    ['51.499', 'latitude', 51.499],
    ['-0,1190', 'longitude', -0.119],
    ['90', 'latitude', 90],
    ['-180', 'longitude', -180],
  ] as const)('accepte « %s » en %s', (raw, axis, value) => {
    expect(parseCoordinate(raw, axis)).toEqual({ value });
  });
});

describe('RecommendationSearch, saisie et géolocalisation', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<RecommendationSearch>;
  let element: HTMLElement;
  let position: { available: boolean; locate: () => Promise<Coordinates> };

  async function create() {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideApi(''),
        { provide: BrowserPosition, useValue: position },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(RecommendationSearch);
    fixture.detectChanges();
    http.expectOne({ method: 'GET', url: '/api/v1/specialties' }).flush(SPECIALTIES);
    await fixture.whenStable();
    element = fixture.nativeElement;
  }

  beforeEach(() => {
    position = { available: true, locate: () => Promise.reject('unavailable') };
  });

  afterEach(() => http.verify());

  async function type(id: 'latitude' | 'longitude', value: string) {
    const input = element.querySelector<HTMLInputElement>(`input#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('blur'));
    await fixture.whenStable();
  }

  async function chooseCardiology() {
    const select = element.querySelector<HTMLSelectElement>('select#specialty')!;
    select.value = 'cardiology';
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
  }

  const submit = () => element.querySelector<HTMLButtonElement>('button[type="submit"]')!;
  const locateButton = () =>
    Array.from(element.querySelectorAll('button')).find(
      (b) => b.textContent?.trim() === 'Ma position',
    )!;
  const errorOf = (id: string) => element.querySelector(`#${id}-error`)?.textContent?.trim();

  it.each([
    ['', 'latitude requise'],
    ['91', 'latitude entre -90 et 90'],
    ['abc', 'nombre décimal attendu'],
  ])('latitude « %s » : « %s », bouton inactif, aucun appel', async (latitude, message) => {
    await create();
    await chooseCardiology();
    await type('longitude', '-0.1190');
    await type('latitude', latitude);

    expect(errorOf('latitude')).toBe(message);
    expect(element.querySelector('#latitude')?.getAttribute('aria-invalid')).toBe('true');
    expect(submit().disabled).toBe(true);
    element.querySelector('form')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
    http.expectNone('/api/v1/recommendations');
  });

  it("n'affiche aucun message avant que le champ soit saisi", async () => {
    await create();
    expect(errorOf('latitude')).toBeUndefined();
    expect(submit().disabled).toBe(true);
  });

  it('reste inactif sans spécialité choisie', async () => {
    await create();
    await type('latitude', '51.4990');
    await type('longitude', '-0.1190');
    expect(submit().disabled).toBe(true);
    expect(element.textContent).toContain('spécialité requise');
  });

  it('accepte la virgule décimale et envoie le nombre', async () => {
    await create();
    await chooseCardiology();
    await type('latitude', '51,499');
    await type('longitude', '-0,119');
    expect(errorOf('latitude')).toBeUndefined();
    submit().click();
    await fixture.whenStable();
    const request = http.expectOne('/api/v1/recommendations');
    expect(request.request.body).toEqual({
      specialty: 'cardiology',
      latitude: 51.499,
      longitude: -0.119,
    });
    request.flush(FRED_BROOKS);
  });

  it('remplit les champs à 4 décimales avec « Ma position », sans lancer la recherche', async () => {
    position.locate = () => Promise.resolve({ latitude: 51.49903, longitude: -0.11861 });
    await create();
    locateButton().click();
    await fixture.whenStable();

    expect(element.querySelector<HTMLInputElement>('#latitude')!.value).toBe('51.4990');
    expect(element.querySelector<HTMLInputElement>('#longitude')!.value).toBe('-0.1186');
    http.expectNone('/api/v1/recommendations');
  });

  it.each([
    ['denied', 'Géolocalisation refusée, saisissez les coordonnées.'],
    ['unavailable', 'Position indisponible, saisissez les coordonnées.'],
    ['timeout', 'Position non obtenue dans les 10 secondes, saisissez les coordonnées.'],
  ] as [PositionFailure, string][])(
    'signale l’échec « %s » et laisse la saisie manuelle',
    async (failure, message) => {
      position.locate = () => Promise.reject(failure);
      await create();
      locateButton().click();
      await fixture.whenStable();

      expect(element.textContent).toContain(message);
      expect(element.querySelector<HTMLInputElement>('#latitude')!.disabled).toBe(false);
      await chooseCardiology();
      await type('latitude', '51.4990');
      await type('longitude', '-0.1190');
      expect(submit().disabled).toBe(false);
    },
  );

  it('désactive « Ma position » et explique pourquoi sans géolocalisation dans le navigateur', async () => {
    position.available = false;
    await create();
    expect(locateButton().disabled).toBe(true);
    expect(element.textContent).toContain('Géolocalisation non prise en charge par ce navigateur');
  });

  it('ne demande jamais la position au chargement', async () => {
    let calls = 0;
    position.locate = () => {
      calls++;
      return Promise.reject('unavailable');
    };
    await create();
    expect(calls).toBe(0);
  });
});
