import { BrowserPosition, POSITION_TIMEOUT_MS } from './browser-position';

describe('BrowserPosition', () => {
  const original = Object.getOwnPropertyDescriptor(navigator, 'geolocation');

  function stubGeolocation(geolocation: unknown) {
    Object.defineProperty(navigator, 'geolocation', { value: geolocation, configurable: true });
  }

  afterEach(() => {
    if (original) {
      Object.defineProperty(navigator, 'geolocation', original);
    } else {
      delete (navigator as { geolocation?: unknown }).geolocation;
    }
  });

  it('demande une position sans haute précision, avec un délai de 10 s', async () => {
    const getCurrentPosition = vi.fn(
      (success: PositionCallback, _error?: PositionErrorCallback, _options?: PositionOptions) =>
        success({ coords: { latitude: 51.49903, longitude: -0.11861 } } as GeolocationPosition),
    );
    stubGeolocation({ getCurrentPosition });

    await expect(new BrowserPosition().locate()).resolves.toEqual({
      latitude: 51.49903,
      longitude: -0.11861,
    });
    expect(POSITION_TIMEOUT_MS).toBe(10_000);
    expect(getCurrentPosition.mock.calls[0][2]).toMatchObject({
      enableHighAccuracy: false,
      timeout: 10_000,
    });
  });

  it.each([
    [1, 'denied'],
    [2, 'unavailable'],
    [3, 'timeout'],
  ])('traduit le code d’erreur %i en « %s »', async (code, failure) => {
    stubGeolocation({
      getCurrentPosition: (_: PositionCallback, error: PositionErrorCallback) =>
        error({
          code,
          PERMISSION_DENIED: 1,
          POSITION_UNAVAILABLE: 2,
          TIMEOUT: 3,
        } as GeolocationPositionError),
    });

    await expect(new BrowserPosition().locate()).rejects.toBe(failure);
  });

  it('signale un navigateur sans géolocalisation', async () => {
    stubGeolocation(undefined);
    const position = new BrowserPosition();

    expect(position.available).toBe(false);
    await expect(position.locate()).rejects.toBe('unsupported');
  });
});
