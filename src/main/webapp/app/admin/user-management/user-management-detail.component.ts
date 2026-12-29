import { Component, OnInit, OnDestroy } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { Subscription } from 'rxjs';
import { JhiEventManager } from 'ng-jhipster';

import { User } from 'app/core';
import { ITEMS_PER_PAGE } from 'app/shared';
import { ISubmission } from 'app/shared/model/submission.model';
import { SubmissionService } from 'app/entities/submission/submission.service';

@Component({
    selector: 'jhi-user-mgmt-detail',
    templateUrl: './user-management-detail.component.html'
})
export class UserMgmtDetailComponent implements OnInit, OnDestroy {
    user: User;
    submissions: ISubmission[] = [];
    submissionsLoaded = false;
    itemsPerPage = ITEMS_PER_PAGE;
    page = 1;
    previousPage = 1;
    totalItems = 0;
    predicate = 'id';
    reverse = false;
    Math = Math;
    private eventSubscriber: Subscription;
    private submissionsSub: Subscription;

    constructor(private route: ActivatedRoute, private submissionService: SubmissionService, private eventManager: JhiEventManager) {}

    ngOnInit() {
        this.route.data.subscribe(({ user }) => {
            this.user = user.body ? user.body : user;
            this.page = 1;
            this.previousPage = 1;
            this.predicate = 'id';
            this.reverse = false;
            this.submissions = [];
            this.submissionsLoaded = false;
            this.totalItems = 0;
            this.loadSubmissions();
        });
        this.eventSubscriber = this.eventManager.subscribe('submissionListModification', () => this.loadSubmissions());
    }

    ngOnDestroy() {
        if (this.eventSubscriber) {
            this.eventManager.destroy(this.eventSubscriber);
        }
        if (this.submissionsSub) {
            this.submissionsSub.unsubscribe();
        }
    }

    loadSubmissions() {
        if (!this.user || !this.user.id) {
            return;
        }
        if (this.submissionsSub) {
            this.submissionsSub.unsubscribe();
        }
        this.submissionsSub = this.submissionService
            .queryForUser(this.user.id, {
                page: this.page - 1,
                size: this.itemsPerPage,
                sort: this.sort()
            })
            .subscribe(
                (res: HttpResponse<ISubmission[]>) => {
                    this.totalItems = parseInt(res.headers.get('X-Total-Count'), 10) || 0;
                    const data = res.body || [];
                    if (data.length === 0 && this.page > 1 && this.totalItems > 0) {
                        this.page = Math.max(1, Math.ceil(this.totalItems / this.itemsPerPage));
                        this.previousPage = this.page;
                        this.loadSubmissions();
                        return;
                    }
                    this.previousPage = this.page;
                    this.submissions = data;
                    this.submissionsLoaded = true;
                },
                () => {
                    this.page = this.previousPage;
                }
            );
    }

    loadPage(page: number) {
        if (page !== this.previousPage) {
            this.page = page;
            this.loadSubmissions();
        }
    }

    transition() {
        this.page = 1;
        this.loadSubmissions();
    }

    sort(): string[] {
        const result = [this.predicate + ',' + (this.reverse ? 'asc' : 'desc')];
        if (this.predicate !== 'id') {
            result.push('id');
        }
        return result;
    }

    trackId(index: number, item: ISubmission) {
        return item.id;
    }

    rejudge(submissionId: number) {
        this.submissionService.rejudge(submissionId).subscribe(() => this.loadSubmissions(), () => {});
    }
}
