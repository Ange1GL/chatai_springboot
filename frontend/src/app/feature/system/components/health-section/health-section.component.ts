import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { SystemService } from '../../service/system.service';

interface StatusRow {
  label: string;
  ok: boolean;
  detail: string;
}

interface QueueRow {
  queue: string;
  statuses: { status: string; count: number }[];
}

@Component({
  selector: 'app-health-section',
  imports: [ButtonModule, SkeletonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './health-section.component.html',
})
export class HealthSectionComponent {
  private readonly system = inject(SystemService);

  protected readonly health = rxResource({ stream: () => this.system.health() });

  protected readonly rows = computed<StatusRow[]>(() => {
    const health = this.health.value();
    if (!health) {
      return [];
    }
    return [
      { label: 'Base de datos', ok: health.database, detail: health.database ? 'Responde' : 'Sin respuesta' },
      { label: 'WhatsApp', ok: health.whatsappConfigured, detail: health.whatsappConfigured ? 'Configurado' : 'Sin configurar' },
      { label: 'Asistente de IA', ok: health.aiEnabled, detail: health.aiEnabled ? health.aiModel : 'Apagado' },
    ];
  });

  protected readonly queues = computed<QueueRow[]>(() => {
    const jobs = this.health.value()?.jobsByQueueAndStatus ?? {};
    return Object.entries(jobs).map(([queue, byStatus]) => ({
      queue,
      statuses: Object.entries(byStatus).map(([status, count]) => ({ status, count })),
    }));
  });
}
