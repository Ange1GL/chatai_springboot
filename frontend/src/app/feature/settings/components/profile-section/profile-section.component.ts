import { ChangeDetectionStrategy, Component, DestroyRef, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize } from 'rxjs';
import { MessageService } from 'primeng/api';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';
import { TextareaModule } from 'primeng/textarea';
import { BLOCKED_MESSAGE_MAX_LENGTH, SHOP_NAME_MAX_LENGTH, ShopSettingsDto } from '../../models/settings.dto';
import { SettingsService } from '../../service/settings.service';

interface ProfileForm {
  name: FormControl<string>;
  blockedMessage: FormControl<string>;
}

const TOAST_LIFE_MS = 3000;

/** The shop's name and the message a blocked customer gets (the only settings the owner edits). */
@Component({
  selector: 'app-profile-section',
  imports: [ReactiveFormsModule, ButtonModule, InputTextModule, TextareaModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './profile-section.component.html',
})
export class ProfileSectionComponent {
  private readonly fb = inject(NonNullableFormBuilder);
  private readonly settingsService = inject(SettingsService);
  private readonly messages = inject(MessageService);
  private readonly destroyRef = inject(DestroyRef);

  readonly settings = input.required<ShopSettingsDto>();
  readonly saved = output<ShopSettingsDto>();

  protected readonly nameMaxLength = SHOP_NAME_MAX_LENGTH;
  protected readonly messageMaxLength = BLOCKED_MESSAGE_MAX_LENGTH;
  protected readonly saving = signal(false);
  protected readonly form: FormGroup<ProfileForm> = this.fb.group({
    name: this.fb.control('', [Validators.required, Validators.maxLength(SHOP_NAME_MAX_LENGTH)]),
    blockedMessage: this.fb.control('', [Validators.required, Validators.maxLength(BLOCKED_MESSAGE_MAX_LENGTH)]),
  });

  constructor() {
    effect(() => {
      const { name, blockedMessage } = this.settings();
      untracked(() => this.form.reset({ name, blockedMessage }));
    });
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { name, blockedMessage } = this.form.getRawValue();
    this.saving.set(true);
    this.settingsService
      .updateProfile({ name: name.trim(), blockedMessage: blockedMessage.trim() })
      .pipe(
        finalize(() => this.saving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (updated) => {
          this.messages.add({ severity: 'success', summary: 'Listo', detail: 'Perfil guardado', life: TOAST_LIFE_MS });
          this.saved.emit(updated);
        },
        // errorInterceptor already shows the toast.
        error: () => undefined,
      });
  }
}
