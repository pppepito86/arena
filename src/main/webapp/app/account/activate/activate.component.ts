import { Component, OnInit, OnDestroy } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { NgbModalRef } from '@ng-bootstrap/ng-bootstrap';
import { ActivatedRoute } from '@angular/router';
import { Subscription } from 'rxjs';

import { LoginModalService } from 'app/core';
import { ActivateService } from './activate.service';

@Component({
    selector: 'jhi-activate',
    templateUrl: './activate.component.html'
})
export class ActivateComponent implements OnInit, OnDestroy {
    error: string;
    transientError: boolean;
    success: string;
    key: string;
    activating: boolean;
    modalRef: NgbModalRef;
    private queryParamsSubscription: Subscription;
    private activateSubscription: Subscription;

    constructor(private activateService: ActivateService, private loginModalService: LoginModalService, private route: ActivatedRoute) {}

    ngOnInit() {
        this.activating = false;
        this.transientError = false;
        this.queryParamsSubscription = this.route.queryParams.subscribe(params => {
            this.cancelActivation();
            const rawKey = params['key'];
            const trimmedKey = typeof rawKey === 'string' ? rawKey.trim() : '';
            this.key = trimmedKey ? trimmedKey : null;
            this.success = null;
            this.transientError = false;
            this.error = this.key ? null : 'ERROR';
        });
    }

    ngOnDestroy() {
        this.cancelActivation();
        if (this.queryParamsSubscription) {
            this.queryParamsSubscription.unsubscribe();
            this.queryParamsSubscription = null;
        }
    }

    activate() {
        if (!this.key || this.activating) {
            return;
        }
        this.activating = true;
        this.error = null;
        this.transientError = false;
        this.activateSubscription = this.activateService.activate(this.key).subscribe(
            () => {
                this.activating = false;
                this.error = null;
                this.transientError = false;
                this.success = 'OK';
            },
            (response: HttpErrorResponse) => {
                this.activating = false;
                this.success = null;
                if (response && response.status === 400) {
                    this.error = 'ERROR';
                } else {
                    this.transientError = true;
                }
            }
        );
    }

    login() {
        this.modalRef = this.loginModalService.open();
    }

    private cancelActivation() {
        if (this.activateSubscription) {
            this.activateSubscription.unsubscribe();
            this.activateSubscription = null;
        }
        this.activating = false;
    }
}
