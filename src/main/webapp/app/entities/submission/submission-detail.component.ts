import { Component, OnDestroy, OnInit } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Subscription } from 'rxjs';

import { HttpResponse, HttpErrorResponse } from '@angular/common/http';
import { AccountService } from 'app/core';
import { ISubmission } from 'app/shared/model/submission.model';
import { launchConfetti } from 'app/shared/util/confetti';
import { SubmissionService } from './submission.service';
import { CompetitionProblemService } from '../competition-problem';
import { ICompetitionProblem } from '../../shared/model/competition-problem.model';
import { JhiAlertService } from 'ng-jhipster';
import { ITag } from '../../shared/model/tag.model';
import { TagService } from '../tag';
import { matchesTag } from 'app/shared/util/tag-match';

@Component({
    styleUrls: ['./submission-detail.css'],
    selector: 'jhi-submission-detail',
    templateUrl: './submission-detail.component.html'
})
export class SubmissionDetailComponent implements OnInit, OnDestroy {
    currentAccount: any;
    submission: ISubmission;
    refreshIntervalMs = 2000;
    refreshInterval: any;
    private pollSub: Subscription;
    confettiFired = false;
    destroyed = false;
    cancelConfetti?: () => void;
    submissionId: number;
    competitionProblem: ICompetitionProblem;
    securityKey: string;
    testDetails: any;
    submissionDetails: any;
    isZip = false;
    tags = [];
    autocompleteTags: ITag[] = [];
    tagMatchingFn = matchesTag;
    tagStatus = 0;
    tagStatusTimeout;
    hasReason = false;
    isRejudging = false;
    Math = Math; // Make the Math library visible in html

    constructor(
        protected activatedRoute: ActivatedRoute,
        private accountService: AccountService,
        private submissionService: SubmissionService,
        private tagService: TagService,
        private competitionProblemService: CompetitionProblemService,
        protected jhiAlertService: JhiAlertService
    ) {}

    ngOnInit() {
        this.accountService.identity().then(account => {
            this.currentAccount = account;
        });

        this.securityKey = this.activatedRoute.snapshot.queryParams['securityKey'];
        if (this.securityKey === undefined) {
            this.securityKey = '';
        }
        this.submissionId = this.activatedRoute.snapshot.params['id'];

        this.submissionService.find(this.submissionId, this.securityKey).subscribe(
            res => {
                if (this.destroyed) {
                    return;
                }
                this.submission = res.body;

                if (res.body.details) {
                    this.submissionDetails = JSON.parse(res.body.details);
                }
                this.parseTestDetails();
                this.submissionId = this.submission.id;
                this.isZip = res.body.isZip;

                if (!this.isJudged(this.submission)) {
                    this.startPolling();
                }
            },
            (res: HttpErrorResponse) => {
                this.submission = null;
                this.jhiAlertService.error(res.message, null, null);
            }
        );

        this.tagService
            .query(true)
            .subscribe(
                (res: HttpResponse<ITag[]>) => (this.autocompleteTags = res.body),
                error => this.jhiAlertService.error(error.message, null, null)
            );

        this.submissionService
            .getTags(this.submissionId, this.securityKey)
            .subscribe(
                (res: HttpResponse<ITag[]>) => (this.tags = res.body),
                error => this.jhiAlertService.error(error.message, null, null)
            );
    }

    ngOnDestroy() {
        this.destroyed = true;
        this.stopPolling();
        if (this.cancelConfetti) {
            this.cancelConfetti();
            this.cancelConfetti = null;
        }
    }

    rejudge() {
        if (this.isRejudging || !this.submissionId) {
            return;
        }
        this.isRejudging = true;
        this.stopPolling();
        this.submissionService.rejudge(this.submissionId).subscribe(
            () => {
                if (this.destroyed) {
                    return;
                }
                this.isRejudging = false;
                this.submission.verdict = 'waiting';
                this.startPolling();
            },
            () => {
                this.isRejudging = false;
            }
        );
    }

    private stopPolling() {
        if (this.refreshInterval) {
            clearTimeout(this.refreshInterval);
            this.refreshInterval = null;
        }
        if (this.pollSub) {
            this.pollSub.unsubscribe();
            this.pollSub = null;
        }
    }

    private startPolling() {
        this.stopPolling();
        this.refreshInterval = setTimeout(() => {
            this.refreshInterval = null;
            this.pollSub = this.submissionService.find(this.submissionId, this.securityKey).subscribe(
                refreshRes => {
                    if (this.destroyed) {
                        return;
                    }
                    this.submission = refreshRes.body;
                    try {
                        this.submissionDetails = refreshRes.body.details ? JSON.parse(refreshRes.body.details) : null;
                    } catch {
                        this.submissionDetails = null;
                    }
                    this.testDetails = [];
                    this.hasReason = false;
                    this.parseTestDetails();
                    if (this.isJudged(this.submission)) {
                        if (this.submission.points === 100 && !this.confettiFired) {
                            this.confettiFired = true;
                            this.cancelConfetti = launchConfetti();
                        }
                    } else {
                        this.startPolling();
                    }
                },
                () => {
                    this.stopPolling();
                }
            );
        }, this.refreshIntervalMs);
    }

    downloadZip() {
        this.submissionService.downloadZip(this.submissionId, this.securityKey).subscribe(
            res => {
                const url = window.URL.createObjectURL(res.body);
                const link = document.createElement('a');
                link.href = url;
                link.download = `submission-${this.submissionId}.zip`;
                link.click();
                window.URL.revokeObjectURL(url);
            },
            (res: HttpErrorResponse) => this.jhiAlertService.error(res.message, null, null)
        );
    }

    parseTestDetails() {
        if (!this.submission || !this.submissionDetails || !this.submissionDetails['scoreSteps']) {
            return;
        }

        this.testDetails = [];
        for (let i = 1; ; i++) {
            const property = `Test${i}`;
            if (this.submissionDetails['scoreSteps'].hasOwnProperty(property)) {
                const val = this.submissionDetails['scoreSteps'][property];
                if (!val.output) {
                    val.output = '';
                }
                if (val.output.length > 70) {
                    val.output = val.output.substring(0, 70) + '...';
                }
                this.testDetails.push({
                    key: property,
                    value: val
                });
            } else {
                break;
            }
        }

        this.checkReason();
    }

    isJudged(submission: ISubmission): boolean {
        return (
            submission.verdict != null && submission.verdict.toLowerCase() !== 'waiting' && submission.verdict.toLowerCase() !== 'judging'
        );
    }

    previousState() {
        window.history.back();
    }

    canEditTags(): boolean {
        if (!this.submission || this.submission.points !== 100) {
            return false;
        }
        if (this.accountService.hasAnyAuthority(['ROLE_ADMIN'])) {
            return true;
        }
        return this.currentAccount != null && this.currentAccount.id != null && this.currentAccount.id === this.submission.userId;
    }

    onTagsChanged() {
        clearTimeout(this.tagStatusTimeout);
        this.tagStatus = 1;

        this.submissionService.updateTags(this.submissionId, this.tags).subscribe(
            res => {
                this.tagStatus = 2;
                this.tagStatusTimeout = setTimeout(() => (this.tagStatus = 0), 3000);
            },
            err => (this.tagStatus = 3)
        );
    }

    getColor(ratio) {
        return ratio === 1
            ? '#4E9A05'
            : ratio > 0.9
            ? '#639B04'
            : ratio > 0.8
            ? '#789C03'
            : ratio > 0.7
            ? '#8E9D02'
            : ratio > 0.6
            ? '#A39E01'
            : ratio > 0.5
            ? '#B99F00'
            : ratio > 0.4
            ? '#C89100'
            : ratio > 0.3
            ? '#D17400'
            : ratio > 0.2
            ? '#D95700'
            : ratio > 0.1
            ? '#E23A00'
            : ratio > 0
            ? '#EB1D00'
            : ratio === 0
            ? '#F40000'
            : '#FFFFFF';
    }

    getTextColor(ratio) {
        return ratio < 0.4 ? '#FFFFFF' : '#000000';
    }

    getFontWeight(ratio) {
        return ratio < 0.3 ? 'bold' : 'normal';
    }

    checkReason() {
        this.hasReason = this.testDetails.some(step => step.value.reason && step.value.reason.length > 0);
    }
}
