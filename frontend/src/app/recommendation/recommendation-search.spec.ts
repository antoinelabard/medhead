import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  provideApi,
  Recommendation,
  RecommendationReservationEnum,
  Specialty,
} from '../api/generated';
import { formatKilometers, RecommendationSearch } from './recommendation-search';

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
    expect(element.querySelector('[role="status"]')?.textContent?.trim()).toBe(
      'Recherche en cours…',
    );
    expect(element.querySelector<HTMLButtonElement>('button[type="submit"]')!.disabled).toBe(true);
    http.expectOne('/api/v1/recommendations').flush(FRED_BROOKS);
  });

  it('envoie le formulaire en POST, jamais en GET', () => {
    expect(element.querySelector('form')?.getAttribute('method')).toBe('post');
  });

  it.each([
    [
      'une erreur HTTP',
      (r: ReturnType<HttpTestingController['expectOne']>) =>
        r.flush({ status: 503 }, { status: 503, statusText: 'Service Unavailable' }),
    ],
    [
      'une erreur réseau',
      (r: ReturnType<HttpTestingController['expectOne']>) => r.error(new ProgressEvent('error')),
    ],
  ])('affiche un message générique sans résultat périmé après %s', async (_, fail) => {
    fill('cardiology', '51.4990', '-0.1190');
    await search();
    await respond(FRED_BROOKS)();
    expect(element.querySelector('section')).not.toBeNull();

    await search();
    fail(http.expectOne('/api/v1/recommendations'));
    await fixture.whenStable();

    expect(element.querySelector('[role="alert"]')?.textContent?.trim()).toBe(
      'La recherche a échoué. Réessayez.',
    );
    expect(element.querySelector('section')).toBeNull();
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

describe('formatKilometers', () => {
  it('arrondit la distance au dixième de kilomètre', () => {
    expect(formatKilometers(1234)).toBe('1,2 km');
    expect(formatKilometers(1250)).toBe('1,3 km');
    expect(formatKilometers(800)).toBe('0,8 km');
  });
});
