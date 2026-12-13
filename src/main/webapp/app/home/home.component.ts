import { Component, OnDestroy, OnInit } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { NgbModalRef } from '@ng-bootstrap/ng-bootstrap';
import { JhiEventManager } from 'ng-jhipster';
import { Subject, Subscription } from 'rxjs';
import { takeUntil } from 'rxjs/operators';

import { LoginModalService, AccountService, Account } from 'app/core';
import { CompetitionService } from 'app/entities/competition/competition.service';
import { IUserPoints } from 'app/shared/model/user-points.model';

export interface GroupStandings {
    group: string;
    translateKey: string;
    loading: boolean;
    error: boolean;
    entries: IUserPoints[];
}

@Component({
    selector: 'jhi-home',
    templateUrl: './home.component.html',
    styleUrls: ['home.scss']
})
export class HomeComponent implements OnInit, OnDestroy {
    static readonly ROOT_COMPETITION_ID = 1;
    static readonly PAST_MONTH_WEEKS = 4;
    static readonly TOP_COUNT = 10;
    static readonly GROUPS = ['A', 'B', 'C', 'D', 'E'];

    account: Account;
    modalRef: NgbModalRef;
    groupStandings: GroupStandings[] = [];
    readonly topCount = HomeComponent.TOP_COUNT;
    readonly weeks = HomeComponent.PAST_MONTH_WEEKS;

    private authSubscription?: Subscription;
    private destroy$ = new Subject<void>();

    constructor(
        private accountService: AccountService,
        private loginModalService: LoginModalService,
        private eventManager: JhiEventManager,
        private competitionService: CompetitionService
    ) {}

    ngOnInit() {
        this.accountService.identity().then(account => {
            this.account = account;
        });
        this.registerAuthenticationSuccess();
        this.loadMonthlyStandings();
    }

    ngOnDestroy() {
        if (this.authSubscription) {
            this.eventManager.destroy(this.authSubscription);
        }
        this.destroy$.next();
        this.destroy$.complete();
    }

    registerAuthenticationSuccess() {
        this.authSubscription = this.eventManager.subscribe('authenticationSuccess', () => {
            this.accountService.identity().then(account => {
                this.account = account;
            });
        });
    }

    isAuthenticated() {
        return this.accountService.isAuthenticated();
    }

    login() {
        this.modalRef = this.loginModalService.open();
    }

    getDisplayName(entry: IUserPoints): string {
        const parts = [entry.firstName, entry.lastName].filter(Boolean);
        return parts.join(' ').trim();
    }

    private loadMonthlyStandings() {
        this.groupStandings = HomeComponent.GROUPS.map(group => ({
            group,
            translateKey: `global.menu.standings.group${group}`,
            loading: true,
            error: false,
            entries: []
        }));

        for (const groupStanding of this.groupStandings) {
            this.competitionService
                .getStandings(HomeComponent.ROOT_COMPETITION_ID, {
                    page: 0,
                    size: this.topCount,
                    w: this.weeks,
                    f: groupStanding.group
                })
                .pipe(takeUntil(this.destroy$))
                .subscribe(
                    (res: HttpResponse<IUserPoints[]>) => {
                        groupStanding.entries = (res.body || []).filter(entry => entry.points > 0);
                        groupStanding.loading = false;
                    },
                    () => {
                        groupStanding.error = true;
                        groupStanding.loading = false;
                    }
                );
        }
    }
}
