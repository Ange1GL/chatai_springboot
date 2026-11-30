import { ChangeDetectionStrategy, Component, effect, input, model, output, signal, untracked } from '@angular/core';
import { ButtonModule } from 'primeng/button';
import { DialogModule } from 'primeng/dialog';
import { CopyButtonComponent } from '@/shared/components/copy-button/copy-button.component';
import { generateTemporaryPassword } from '@/shared/utils/temporary-password.util';
import { UserDto } from '../../models/user.dto';

/** Proposes a fresh temporary password; once applied the superadmin copies it to hand it over. */
@Component({
  selector: 'app-reset-password-dialog',
  imports: [DialogModule, ButtonModule, CopyButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './reset-password-dialog.component.html',
})
export class ResetPasswordDialogComponent {
  readonly visible = model(false);
  readonly user = input<UserDto | null>(null);
  readonly saving = input(false);
  /** Set once the backend accepted `password`: the dialog then only shows it. */
  readonly applied = input(false);
  readonly confirmed = output<string>();

  protected readonly password = signal('');

  constructor() {
    effect(() => {
      if (this.visible()) {
        untracked(() => this.regenerate());
      }
    });
  }

  protected regenerate(): void {
    this.password.set(generateTemporaryPassword());
  }

  protected confirm(): void {
    this.confirmed.emit(this.password());
  }
}
