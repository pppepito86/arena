import { Component, OnInit, OnDestroy, AfterViewInit, Renderer, ElementRef } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { NgbModalRef } from '@ng-bootstrap/ng-bootstrap';
import { JhiLanguageService } from 'ng-jhipster';
import { Subscription } from 'rxjs';

import { EMAIL_ALREADY_USED_TYPE, LOGIN_ALREADY_USED_TYPE } from 'app/shared';
import { LoginModalService } from 'app/core';
import { Register } from './register.service';

@Component({
    selector: 'jhi-register',
    templateUrl: './register.component.html'
})
export class RegisterComponent implements OnInit, OnDestroy, AfterViewInit {
    confirmPassword: string;
    doNotMatch: string;
    error: string;
    errorEmailExists: string;
    errorUserExists: string;
    registerAccount: any;
    success: boolean;
    submitting: boolean;
    resending: boolean;
    resendSuccess: boolean;
    resendError: boolean;
    resendThrottled: boolean;
    showResendForm: boolean;
    resendEmail: string;
    modalRef: NgbModalRef;
    private resendSubscription: Subscription;

    constructor(
        private languageService: JhiLanguageService,
        private loginModalService: LoginModalService,
        private registerService: Register,
        private elementRef: ElementRef,
        private renderer: Renderer
    ) {}

    ngOnInit() {
        this.success = false;
        this.submitting = false;
        this.resending = false;
        this.resendSuccess = false;
        this.resendError = false;
        this.resendThrottled = false;
        this.showResendForm = false;
        this.resendEmail = '';
        this.registerAccount = {};
    }

    ngOnDestroy() {
        this.cancelResend();
    }

    ngAfterViewInit() {
        this.renderer.invokeElementMethod(this.elementRef.nativeElement.querySelector('#login'), 'focus', []);
    }

    register() {
        if (this.submitting) {
            return;
        }
        if (this.registerAccount.password !== this.confirmPassword) {
            this.doNotMatch = 'ERROR';
        } else {
            this.doNotMatch = null;
            this.error = null;
            this.errorUserExists = null;
            this.errorEmailExists = null;
            this.cancelResend();
            this.resendSuccess = false;
            this.resendError = false;
            this.resendThrottled = false;
            this.submitting = true;
            this.languageService
                .getCurrent()
                .then(key => {
                    this.registerAccount.langKey = key;
                    this.registerService.save(this.registerAccount).subscribe(
                        () => {
                            this.submitting = false;
                            this.success = true;
                        },
                        response => {
                            this.submitting = false;
                            this.processError(response);
                        }
                    );
                })
                .catch(() => {
                    this.submitting = false;
                    this.error = 'ERROR';
                });
        }
    }

    resendActivation(email?: string) {
        const rawEmail = email !== undefined ? email : this.registerAccount.email;
        const targetEmail = (rawEmail || '').trim();
        if (!targetEmail || this.resending) {
            return;
        }
        this.resending = true;
        this.resendSuccess = false;
        this.resendError = false;
        this.resendThrottled = false;
        this.resendSubscription = this.registerService.resendActivation(targetEmail).subscribe(
            () => {
                this.resending = false;
                this.resendSuccess = true;
            },
            (response: HttpErrorResponse) => {
                this.resending = false;
                if (response.status === 429) {
                    this.resendThrottled = true;
                } else {
                    this.resendError = true;
                }
            }
        );
    }

    toggleResendForm() {
        this.cancelResend();
        this.showResendForm = !this.showResendForm;
        this.resendSuccess = false;
        this.resendError = false;
        this.resendThrottled = false;
    }

    private cancelResend() {
        if (this.resendSubscription) {
            this.resendSubscription.unsubscribe();
            this.resendSubscription = null;
        }
        this.resending = false;
    }

    openLogin() {
        this.modalRef = this.loginModalService.open();
    }

    private processError(response: HttpErrorResponse) {
        this.success = null;
        if (response.status === 400 && response.error.type === LOGIN_ALREADY_USED_TYPE) {
            this.errorUserExists = 'ERROR';
        } else if (response.status === 400 && response.error.type === EMAIL_ALREADY_USED_TYPE) {
            this.errorEmailExists = 'ERROR';
        } else {
            this.error = 'ERROR';
        }
    }
}
