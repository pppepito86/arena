import { Component, OnInit, OnDestroy } from '@angular/core';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Subscription } from 'rxjs';
import { JhiEventManager, JhiAlertService } from 'ng-jhipster';

import { ITag } from 'app/shared/model/tag.model';
import { matchesTag } from 'app/shared/util/tag-match';
import { AccountService } from 'app/core';
import { TagService } from './tag.service';

@Component({
    selector: 'jhi-tag',
    templateUrl: './tag.component.html'
})
export class TagComponent implements OnInit, OnDestroy {
    tags: ITag[];
    currentAccount: any;
    eventSubscriber: Subscription;
    searchText = '';

    constructor(
        protected tagService: TagService,
        protected jhiAlertService: JhiAlertService,
        protected eventManager: JhiEventManager,
        protected accountService: AccountService
    ) {}

    loadAll() {
        this.tagService.query().subscribe(
            (res: HttpResponse<ITag[]>) => {
                this.tags = res.body;
                // Sort by popularity
                this.tags.sort((a, b) => this.valueOr(b.popularity, 0) - this.valueOr(a.popularity, 0));
            },
            (res: HttpErrorResponse) => this.onError(res.message)
        );
    }

    ngOnInit() {
        this.loadAll();
        this.accountService.identity().then(account => {
            this.currentAccount = account;
        });
        this.registerChangeInTags();
    }

    ngOnDestroy() {
        this.eventManager.destroy(this.eventSubscriber);
    }

    trackId(index: number, item: ITag) {
        return item.id;
    }

    matchesSearch(tag: ITag): boolean {
        return matchesTag(this.searchText, tag);
    }

    registerChangeInTags() {
        this.eventSubscriber = this.eventManager.subscribe('tagListModification', response => this.loadAll());
    }

    valueOr(value, defaultValue) {
        if (value) {
            return value;
        }
        return defaultValue;
    }

    protected onError(errorMessage: string) {
        this.jhiAlertService.error(errorMessage, null, null);
    }
}
