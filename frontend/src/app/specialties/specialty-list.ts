import { Component, inject, model, signal } from '@angular/core';
import { Specialty, SpecialtiesService } from '../api/generated';

export interface SpecialtyGroup {
  readonly name: string;
  readonly specialties: readonly Specialty[];
}

type State =
  | { readonly status: 'loading' }
  | { readonly status: 'loaded'; readonly groups: readonly SpecialtyGroup[] }
  | { readonly status: 'error' };

/** Regroupe les spécialités par groupe, dans l'ordre du référentiel. */
export function groupSpecialties(specialties: readonly Specialty[]): SpecialtyGroup[] {
  const groups = new Map<string, Specialty[]>();
  for (const specialty of specialties) {
    const group = groups.get(specialty.group) ?? [];
    group.push(specialty);
    groups.set(specialty.group, group);
  }
  return [...groups].map(([name, items]) => ({ name, specialties: items }));
}

/** Choix de la spécialité, regroupé selon le référentiel servi par l'API (`GET /api/v1/specialties`). */
@Component({
  selector: 'app-specialty-list',
  template: `
    @switch (state().status) {
      @case ('loading') {
        <p>Chargement des spécialités…</p>
      }
      @case ('error') {
        <p role="alert">Impossible de charger les spécialités</p>
      }
      @case ('loaded') {
        <label for="specialty">Spécialité</label>
        <select id="specialty" name="specialty" (change)="select($event)">
          <option value="" disabled [selected]="!selected()">Choisir une spécialité</option>
          @for (group of groups(); track group.name) {
            <optgroup [label]="group.name">
              @for (specialty of group.specialties; track specialty.code) {
                <option [value]="specialty.code" [selected]="specialty.code === selected()">
                  {{ specialty.label }}
                </option>
              }
            </optgroup>
          }
        </select>
      }
    }
  `,
})
export class SpecialtyList {
  /** Code de la spécialité choisie, vide tant qu'aucune ne l'est. */
  readonly selected = model('');

  protected readonly state = signal<State>({ status: 'loading' });

  constructor() {
    inject(SpecialtiesService)
      .listSpecialties()
      .subscribe({
        next: (specialties) =>
          this.state.set({ status: 'loaded', groups: groupSpecialties(specialties) }),
        error: () => this.state.set({ status: 'error' }),
      });
  }

  protected groups(): readonly SpecialtyGroup[] {
    const state = this.state();
    return state.status === 'loaded' ? state.groups : [];
  }

  protected select(event: Event): void {
    this.selected.set((event.target as HTMLSelectElement).value);
  }
}
