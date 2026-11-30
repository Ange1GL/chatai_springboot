import { CurrencyPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { ServiceDto } from '../../models/price-catalog.dto';

@Component({
  selector: 'app-price-service-card',
  imports: [ButtonModule, CurrencyPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './price-service-card.component.html',
})
export class PriceServiceCardComponent {
  readonly service = input.required<ServiceDto>();
  readonly busy = input(false);
  readonly editRequested = output<ServiceDto>();
  readonly toggleRequested = output<ServiceDto>();
}
