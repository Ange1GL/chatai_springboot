import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { SkeletonModule } from 'primeng/skeleton';
import { SystemService } from '../../service/system.service';

const PERCENT = 100;

@Component({
  selector: 'app-ai-usage-section',
  imports: [DecimalPipe, SkeletonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './ai-usage-section.component.html',
})
export class AiUsageSectionComponent {
  private readonly system = inject(SystemService);

  protected readonly usage = rxResource({ stream: () => this.system.aiUsage() });

  /** Share of the daily budget spent in the last 24 hours, capped for the bar. */
  protected readonly budgetPercent = computed(() => {
    const usage = this.usage.value();
    if (!usage || usage.dailyTokenBudget <= 0) {
      return 0;
    }
    return Math.min(PERCENT, Math.round((usage.tokensLast24Hours / usage.dailyTokenBudget) * PERCENT));
  });

  /** Newest day first. */
  protected readonly rows = computed(() => [...(this.usage.value()?.perDay ?? [])].sort((a, b) => b.day.localeCompare(a.day)));
}
