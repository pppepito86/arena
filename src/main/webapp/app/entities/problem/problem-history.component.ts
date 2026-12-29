import { Component, OnInit } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { IProblem } from 'app/shared/model/problem.model';
import { AdminAuditLog, IFieldChange, parseAuditDetails } from 'app/admin/admin-audit-log/admin-audit-log.model';
import { AdminAuditLogService } from 'app/admin/admin-audit-log/admin-audit-log.service';

export interface IProblemHistoryEntry {
    entry: AdminAuditLog;
    changes: IFieldChange[];
    note?: string;
}

@Component({
    selector: 'jhi-problem-history',
    templateUrl: './problem-history.component.html'
})
export class ProblemHistoryComponent implements OnInit {
    problem: IProblem;
    history: IProblemHistoryEntry[] = [];
    historyLoaded = false;
    private requestSeq = 0;

    constructor(protected activatedRoute: ActivatedRoute, protected adminAuditLogService: AdminAuditLogService) {}

    ngOnInit() {
        this.activatedRoute.data.subscribe(({ problem }) => {
            this.problem = problem;
            this.history = [];
            this.historyLoaded = false;
            const reqSeq = ++this.requestSeq;
            if (this.problem && this.problem.id !== undefined) {
                this.adminAuditLogService.forProblem(this.problem.id).subscribe(entries => {
                    if (reqSeq !== this.requestSeq) {
                        return;
                    }
                    this.history = (entries || []).map(entry => {
                        const details = parseAuditDetails(entry.details);
                        return { entry, changes: details.changes || [], note: details.note };
                    });
                    this.historyLoaded = true;
                });
            }
        });
    }

    previousState() {
        window.history.back();
    }
}
