import { Component, OnInit, OnDestroy } from '@angular/core';
import { HttpErrorResponse, HttpHeaders, HttpResponse } from '@angular/common/http';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { Title } from '@angular/platform-browser';
import { Subject, Subscription } from 'rxjs';
import { takeUntil } from 'rxjs/operators';
import { JhiAlertService } from 'ng-jhipster';

import { AccountService } from 'app/core';
import { ITEMS_PER_PAGE } from 'app/shared';
import { IUserPoints } from 'app/shared/model/user-points.model';
import { IProblem } from 'app/shared/model/problem.model';
import { getPointsColor } from 'app/shared/util/points-color';
import { CompetitionService } from './competition.service';

interface StandingsRow {
    rank: number | string;
    entry: IUserPoints;
}

@Component({
    selector: 'jhi-problem-standings',
    templateUrl: './problem-standings.component.html'
})
export class ProblemStandingsComponent implements OnInit, OnDestroy {
    competitionId: number;
    competitionProblemId: number;
    problem: IProblem;
    scores: IUserPoints[] = [];
    rows: StandingsRow[] = [];
    myPoints?: IUserPoints;
    loading = false;
    totalItems = 0;
    itemsPerPage = ITEMS_PER_PAGE;
    page = 1;
    previousPage = 1;
    getPointsColor = getPointsColor;
    Math = Math;

    private destroy$ = new Subject<void>();
    private destroyed = false;
    private standingsSub?: Subscription;

    constructor(
        protected competitionService: CompetitionService,
        protected jhiAlertService: JhiAlertService,
        protected accountService: AccountService,
        protected activatedRoute: ActivatedRoute,
        protected router: Router,
        private titleService: Title
    ) {}

    ngOnInit() {
        const params = this.activatedRoute.snapshot.paramMap;
        this.competitionId = Number(params.get('id'));
        this.competitionProblemId = Number(params.get('compProb'));

        this.competitionService
            .findProblem(this.competitionId, this.competitionProblemId)
            .pipe(takeUntil(this.destroy$))
            .subscribe(
                (res: HttpResponse<IProblem>) => {
                    this.problem = res.body;
                    if (this.problem && this.problem.title) {
                        this.titleService.setTitle(this.problem.title);
                    }
                },
                (res: HttpErrorResponse) => this.jhiAlertService.error(res.message, null, null)
            );

        this.activatedRoute.queryParams.pipe(takeUntil(this.destroy$)).subscribe((queryParams: Params) => {
            const parsedPage = parseInt(queryParams['page'], 10);
            this.page = !isNaN(parsedPage) && parsedPage > 0 ? parsedPage : 1;
            this.previousPage = this.page;
            this.loadAll();
        });

        this.accountService.identity().then(account => {
            if (!this.destroyed && account) {
                this.competitionService
                    .getProblemMyPoints(this.competitionId, this.competitionProblemId)
                    .pipe(takeUntil(this.destroy$))
                    .subscribe(
                        (res: HttpResponse<IUserPoints>) => {
                            this.myPoints = res.body;
                            this.updateRows();
                        },
                        (res: HttpErrorResponse) => this.jhiAlertService.error(res.message, null, null)
                    );
            }
        });
    }

    ngOnDestroy() {
        this.destroyed = true;
        this.destroy$.next();
        this.destroy$.complete();
    }

    loadAll() {
        if (this.standingsSub) {
            this.standingsSub.unsubscribe();
        }
        this.loading = true;
        this.standingsSub = this.competitionService
            .getProblemStandings(this.competitionId, this.competitionProblemId, {
                page: this.page - 1,
                size: this.itemsPerPage
            })
            .pipe(takeUntil(this.destroy$))
            .subscribe(
                (res: HttpResponse<IUserPoints[]>) => this.paginateStandings(res.body, res.headers),
                (res: HttpErrorResponse) => this.onError(res.message)
            );
    }

    loadPage(page: number) {
        this.page = page;
        if (page !== this.previousPage) {
            this.previousPage = page;
            this.router.navigate(['/catalog', this.competitionId, 'problem', this.competitionProblemId, 'standings'], {
                queryParams: { page: this.page, size: this.itemsPerPage }
            });
        }
    }

    protected paginateStandings(data: IUserPoints[], headers: HttpHeaders) {
        this.totalItems = parseInt(headers.get('X-Total-Count'), 10) || 0;
        this.scores = data || [];
        this.loading = false;
        this.updateRows();
    }

    protected updateRows() {
        this.rows = this.scores.map((entry, i) => ({
            rank: i + 1 + (this.page - 1) * this.itemsPerPage,
            entry
        }));
        if (this.scores.length > 0 && this.myPoints && !this.scores.some(row => row.userId === this.myPoints.userId)) {
            this.rows.push({ rank: '?', entry: this.myPoints });
        }
    }

    protected onError(errorMessage: string) {
        this.jhiAlertService.error(errorMessage, null, null);
        this.loading = false;
    }
}
