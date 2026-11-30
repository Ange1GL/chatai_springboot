import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { ButtonModule } from 'primeng/button';
import { SkeletonModule } from 'primeng/skeleton';
import { BlocksSectionComponent } from '../../components/blocks-section/blocks-section.component';
import { HoursSectionComponent } from '../../components/hours-section/hours-section.component';
import { ProfileSectionComponent } from '../../components/profile-section/profile-section.component';
import { SettingsService } from '../../service/settings.service';

@Component({
  selector: 'app-settings-page',
  imports: [ButtonModule, SkeletonModule, BlocksSectionComponent, HoursSectionComponent, ProfileSectionComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './settings-page.component.html',
})
export class SettingsPageComponent {
  private readonly settingsService = inject(SettingsService);

  protected readonly resource = rxResource({ stream: () => this.settingsService.settings() });
  protected readonly settings = computed(() => (this.resource.hasValue() ? this.resource.value() : undefined));
  protected readonly failed = computed(() => this.resource.error() !== undefined);

  protected reload(): void {
    this.resource.reload();
  }
}
