import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { CustomerRow } from '../../models/customer.dto';

const INITIALS_COUNT = 2;

@Component({
  selector: 'app-customer-card',
  imports: [ButtonModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './customer-card.component.html',
})
export class CustomerCardComponent {
  readonly customer = input.required<CustomerRow>();
  readonly busy = input(false);
  readonly blockRequested = output<CustomerRow>();
  readonly unblockRequested = output<CustomerRow>();
  readonly anonymizeRequested = output<CustomerRow>();

  protected readonly initials = computed(() =>
    this.customer()
      .name.split(/\s+/)
      .filter(Boolean)
      .slice(0, INITIALS_COUNT)
      .map((word) => word[0]?.toUpperCase())
      .join(''),
  );

  /** A blocked customer is unblocked from the blacklist view, where the entry id is known. */
  protected readonly canUnblock = computed(() => this.customer().blockId !== null);
  protected readonly canAnonymize = computed(() => this.customer().customerId !== null);
}
