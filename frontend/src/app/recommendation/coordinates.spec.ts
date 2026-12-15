import { parseCoordinate } from './coordinates';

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
