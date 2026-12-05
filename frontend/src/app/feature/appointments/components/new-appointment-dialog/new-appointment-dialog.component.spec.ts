import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { NewAppointmentDialogComponent, NewAppointmentSubmission } from './new-appointment-dialog.component';

type DialogInternals = {
  form: NewAppointmentDialogComponent['form'];
  submit: () => void;
};

describe('NewAppointmentDialogComponent', () => {
  let fixture: ComponentFixture<NewAppointmentDialogComponent>;
  let http: HttpTestingController;
  let submissions: NewAppointmentSubmission[];

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()], imports: [NoopAnimationsModule] });
    fixture = TestBed.createComponent(NewAppointmentDialogComponent);
    http = TestBed.inject(HttpTestingController);
    submissions = [];
    fixture.componentRef.setInput('initialDate', new Date(2026, 11, 7));
    fixture.componentInstance.submitted.subscribe((value) => submissions.push(value));
    fixture.componentRef.setInput('visible', true);
    fixture.detectChanges();
  });

  const internals = (): DialogInternals => fixture.componentInstance as unknown as DialogInternals;

  const fillSchedule = (): void => {
    internals().form.patchValue({ serviceCode: 'HAIRCUT', startsAt: '2026-12-07T16:00:00Z' });
  };

  it('asks for the customers as soon as it opens', () => {
    const req = http.expectOne((r) => r.url.endsWith('/customers/search'));
    expect(req.request.params.get('q')).toBe('');
  });

  it('books for the picked customer with their phone and name', () => {
    fillSchedule();
    internals().form.controls.customer.setValue({ id: 3, name: 'Ana López', phone: '5215510000001' });

    internals().submit();

    expect(submissions[0]?.request).toEqual({ phone: '5215510000001', name: 'Ana López', serviceCode: 'HAIRCUT', startsAt: '2026-12-07T16:00:00Z' });
  });

  it('does not book until a customer is picked', () => {
    fillSchedule();

    internals().submit();

    expect(submissions).toEqual([]);
    expect(internals().form.controls.customer.invalid).toBe(true);
  });

  it('books a new customer from the typed phone and name', () => {
    fillSchedule();
    internals().form.controls.mode.setValue('new');
    internals().form.patchValue({ phone: ' +52 55 1234 5678 ', name: ' Beto ' });

    internals().submit();

    expect(submissions[0]?.request).toEqual({ phone: '+52 55 1234 5678', name: 'Beto', serviceCode: 'HAIRCUT', startsAt: '2026-12-07T16:00:00Z' });
  });

  it('asks for the country code of a new customer instead of guessing it', () => {
    fillSchedule();
    internals().form.controls.mode.setValue('new');
    internals().form.patchValue({ phone: '55 1234 5678', name: 'Beto' });

    internals().submit();

    expect(submissions).toEqual([]);
    expect(internals().form.controls.phone.hasError('phoneCountryCode')).toBe(true);
  });
});
