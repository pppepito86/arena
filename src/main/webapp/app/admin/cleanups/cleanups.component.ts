import { Component, OnInit } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Observable } from 'rxjs';

import { ICleanupReport } from './cleanups.model';
import { CleanupsService } from './cleanups.service';

@Component({
    selector: 'jhi-cleanups',
    templateUrl: './cleanups.component.html'
})
export class CleanupsComponent implements OnInit {
    report: ICleanupReport = null;
    isLoading = false;
    isWorking = false;
    errorMessage: string = null;
    statusMessage: string = null;

    selectedTagIds = new Set<number>();
    selectedDirIds = new Set<number>();

    constructor(private cleanupsService: CleanupsService) {}

    ngOnInit() {
        this.loadReport();
    }

    get isBusy(): boolean {
        return this.isLoading || this.isWorking;
    }

    onRefresh() {
        this.statusMessage = null;
        this.loadReport();
    }

    loadReport() {
        this.isLoading = true;
        this.errorMessage = null;
        this.cleanupsService.getReport().subscribe(
            data => {
                this.report = data;
                this.selectedTagIds.clear();
                this.selectedDirIds.clear();
                this.isLoading = false;
            },
            (err: HttpErrorResponse) => {
                this.isLoading = false;
                this.errorMessage = this.extractError(err, 'Failed to load cleanup report.');
            }
        );
    }

    deleteProblem(id: number, title: string) {
        const label = title ? `"${title}" (#${id})` : `#${id}`;
        if (!window.confirm(`Delete problem ${label}? This removes its DB records and files from disk.`)) {
            return;
        }
        this.runAction(this.cleanupsService.deleteProblem(id), () => `Deleted problem ${label}.`, 'Failed to delete problem.');
    }

    deleteCompetition(id: number, label: string, descendantCount = 0) {
        const extra = descendantCount > 0 ? ` and its ${descendantCount} empty sub-folder(s)` : '';
        if (!window.confirm(`Delete competition "${label || '#' + id}" (#${id})${extra}?`)) {
            return;
        }
        this.runAction(this.cleanupsService.deleteCompetition(id), () => `Deleted competition #${id}.`, 'Failed to delete competition.');
    }

    toggleTag(id: number, checked: boolean) {
        if (checked) {
            this.selectedTagIds.add(id);
        } else {
            this.selectedTagIds.delete(id);
        }
    }

    toggleAllTags(checked: boolean) {
        this.selectedTagIds.clear();
        if (checked && this.report) {
            for (const tag of this.report.unusedHiddenTags) {
                this.selectedTagIds.add(tag.id);
            }
        }
    }

    get allTagsSelected(): boolean {
        return !!(
            this.report &&
            this.report.unusedHiddenTags.length > 0 &&
            this.selectedTagIds.size === this.report.unusedHiddenTags.length
        );
    }

    bulkDeleteSelectedTags() {
        const ids = Array.from(this.selectedTagIds);
        if (ids.length === 0 || !window.confirm(`Delete ${ids.length} unused hidden tag(s)?`)) {
            return;
        }
        this.runAction(
            this.cleanupsService.bulkDeleteTags(ids),
            res => `Deleted ${res.deletedCount} unused hidden tag(s)${res.skippedCount > 0 ? ` (${res.skippedCount} skipped)` : ''}.`,
            'Failed to delete selected tags.'
        );
    }

    toggleDir(id: number, checked: boolean) {
        if (checked) {
            this.selectedDirIds.add(id);
        } else {
            this.selectedDirIds.delete(id);
        }
    }

    toggleAllDirs(checked: boolean) {
        this.selectedDirIds.clear();
        if (checked && this.report) {
            for (const dir of this.report.orphanProblemDirs) {
                this.selectedDirIds.add(dir.problemId);
            }
        }
    }

    get allDirsSelected(): boolean {
        return !!(
            this.report &&
            this.report.orphanProblemDirs.length > 0 &&
            this.selectedDirIds.size === this.report.orphanProblemDirs.length
        );
    }

    get selectedDirsTotalBytes(): number {
        if (!this.report || this.selectedDirIds.size === 0) {
            return 0;
        }
        return this.report.orphanProblemDirs
            .filter(d => this.selectedDirIds.has(d.problemId))
            .reduce((sum, d) => sum + (d.sizeBytes || 0), 0);
    }

    bulkDeleteSelectedDirs() {
        const ids = Array.from(this.selectedDirIds);
        const sizeLabel = this.formatBytes(this.selectedDirsTotalBytes);
        if (ids.length === 0 || !window.confirm(`Permanently delete ${ids.length} orphan disk folder(s) (${sizeLabel})?`)) {
            return;
        }
        this.runAction(
            this.cleanupsService.bulkDeleteOrphanDirs(ids),
            res => `Deleted ${res.deletedCount} orphan folder(s)${res.skippedCount > 0 ? ` (${res.skippedCount} skipped)` : ''}.`,
            'Failed to delete selected folders.'
        );
    }

    formatBytes(bytes: number): string {
        if (!bytes || bytes <= 0) {
            return '0 B';
        }
        const units = ['B', 'KB', 'MB', 'GB'];
        let val = bytes;
        let idx = 0;
        while (val >= 1024 && idx < units.length - 1) {
            val /= 1024;
            idx++;
        }
        return `${val >= 10 || idx === 0 ? Math.round(val) : val.toFixed(1)} ${units[idx]}`;
    }

    formatAge(isoDate?: string): string {
        if (!isoDate) {
            return '';
        }
        const ms = Date.now() - Date.parse(isoDate);
        if (isNaN(ms) || ms < 0) {
            return 'just now';
        }
        const mins = Math.floor(ms / 60000);
        if (mins < 60) {
            return `${mins}m ago`;
        }
        const hours = Math.floor(mins / 60);
        if (hours < 48) {
            return `${hours}h ago`;
        }
        const days = Math.floor(hours / 24);
        if (days < 365) {
            return `${days}d ago`;
        }
        return `${Math.floor(days / 365)}y ago`;
    }

    private runAction<T>(obs: Observable<T>, formatSuccess: (res: T) => string, errorFallback: string) {
        this.isWorking = true;
        this.errorMessage = null;
        this.statusMessage = null;
        obs.subscribe(
            res => {
                this.isWorking = false;
                this.statusMessage = formatSuccess(res);
                this.loadReport();
            },
            (err: HttpErrorResponse) => {
                this.isWorking = false;
                this.errorMessage = this.extractError(err, errorFallback);
            }
        );
    }

    private extractError(err: any, fallback: string): string {
        const body = err && err.error;
        if (typeof body === 'string') {
            return body;
        }
        return (body && (body.detail || body.title || body.message)) || (err && err.message) || fallback;
    }
}
