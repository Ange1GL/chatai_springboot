import { ChangeDetectionStrategy, Component } from '@angular/core';
import { AiUsageSectionComponent } from '../../components/ai-usage-section/ai-usage-section.component';
import { AuditSectionComponent } from '../../components/audit-section/audit-section.component';
import { HealthSectionComponent } from '../../components/health-section/health-section.component';
import { TechnicalSettingsSectionComponent } from '../../components/technical-settings-section/technical-settings-section.component';

@Component({
  selector: 'app-system-page',
  imports: [HealthSectionComponent, AiUsageSectionComponent, TechnicalSettingsSectionComponent, AuditSectionComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="mx-auto flex w-full max-w-3xl flex-col gap-4 md:gap-6">
      <header>
        <h1 class="m-0 text-2xl font-bold tracking-tight">Sistema</h1>
        <p class="m-0 text-sm text-muted-color">Estado de la plataforma, consumo de IA, reglas de reserva y registro de actividad.</p>
      </header>
      <app-health-section />
      <app-ai-usage-section />
      <app-technical-settings-section />
      <app-audit-section />
    </div>
  `,
})
export class SystemPageComponent {}
