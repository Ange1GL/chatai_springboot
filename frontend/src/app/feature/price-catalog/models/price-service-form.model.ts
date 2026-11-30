import { FormControl } from '@angular/forms';

export interface PriceServiceForm {
  code: FormControl<string>;
  name: FormControl<string>;
  price: FormControl<number | null>;
  durationMinutes: FormControl<number | null>;
}
