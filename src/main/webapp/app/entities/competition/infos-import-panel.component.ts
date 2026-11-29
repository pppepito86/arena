import { Component, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Subject } from 'rxjs';
import { takeUntil } from 'rxjs/operators';

import { Competition } from 'app/shared/model/competition.model';
import {
    IInfosAnnouncement,
    IInfosGroup,
    IInfosImportProblemResult,
    IInfosProblem,
    IInfosSubmitAuthorsResult
} from 'app/shared/model/infos-import.model';
import { InfosImportService } from './infos-import.service';

interface SelectableProblem extends IInfosProblem {
    selected: boolean;
    imported: boolean;
    editTitle: string;
}

interface SelectableGroup {
    label: string;
    roundTitle: string;
    problems: SelectableProblem[];
}

interface SelectableAnnouncement {
    title: string;
    materialsUrl: string;
    year: string;
    expanded: boolean;
    loadingDetails: boolean;
    detailsLoaded: boolean;
    loadError: string;
    groups: SelectableGroup[];
}

interface ImportRow {
    subdirPath: string[];
    title: string;
    zipUrl: string;
    problemRef?: SelectableProblem;
    status: 'pending' | 'importing' | 'done' | 'error';
    errorMessage?: string;
    result?: IInfosImportProblemResult;
}

const INFOS_BASE_URL = 'https://infos.infosbg.com';
const YEAR_PATTERN = /^(?:19|20)\d{2}$/;
const GROUP_PATTERN = /^([A-E]|AB|CD|DE|Senior|Junior)$/i;

@Component({
    selector: 'jhi-infos-import-panel',
    templateUrl: './infos-import-panel.component.html'
})
export class InfosImportPanelComponent implements OnChanges, OnDestroy {
    @Input() competition: Competition;
    @Input() existingChildren: Competition[] = [];
    @Input() ensureCompetitionSaved: () => Promise<number>;
    @Output() importCompleted = new EventEmitter<void>();
    @Output() importingChange = new EventEmitter<boolean>();

    isOpen = false;
    isLoading = false;
    loadError: string = null;
    customUrl = '';
    announcements: SelectableAnnouncement[] = [];

    subdirPattern = '{group}';
    subdirPatternTouched = false;
    autoSubmitAuthors = true;

    selectedCount = 0;
    firstSelected: { groupLabel: string; problem: SelectableProblem } = null;
    failedRowsCount = 0;

    isImporting = false;
    importPhaseLabel = '';
    importRows: ImportRow[] = [];
    authorsSummary: IInfosSubmitAuthorsResult = null;
    authorsError: string = null;

    private destroyed = false;
    private destroy$ = new Subject<void>();

    constructor(protected infosImportService: InfosImportService) {}

    ngOnChanges(changes: SimpleChanges) {
        if (changes['existingChildren'] || changes['competition']) {
            this.updateSubdirPatternDefault();
        }
    }

    ngOnDestroy() {
        this.destroyed = true;
        this.destroy$.next();
        this.destroy$.complete();
    }

    togglePanel() {
        this.isOpen = !this.isOpen;
        if (this.isOpen && this.announcements.length === 0 && !this.isLoading) {
            this.loadAnnouncements();
        }
    }

    loadAnnouncements() {
        this.isOpen = true;
        this.isLoading = true;
        this.loadError = null;
        const trimmed = this.customUrl.trim();
        const url = trimmed.startsWith('/') ? INFOS_BASE_URL + trimmed : trimmed;
        this.infosImportService
            .getAnnouncements(url || undefined)
            .pipe(takeUntil(this.destroy$))
            .subscribe(
                data => {
                    this.isLoading = false;
                    this.announcements = (data || []).map(a => this.toSelectableAnnouncement(a));
                    if (this.announcements.length === 1 && this.announcements[0].groups.length > 0) {
                        this.announcements[0].expanded = true;
                    }
                    this.recomputeSelectionState();
                },
                (err: HttpErrorResponse) => {
                    this.isLoading = false;
                    this.loadError = this.extractError(err, 'Failed to fetch INFOS announcements.');
                }
            );
    }

    toggleAnnouncement(ann: SelectableAnnouncement) {
        ann.expanded = !ann.expanded;
        if (ann.expanded && !ann.detailsLoaded && ann.materialsUrl && !ann.loadingDetails) {
            ann.loadingDetails = true;
            ann.loadError = null;
            this.infosImportService
                .getContest(ann.materialsUrl, ann.title)
                .pipe(takeUntil(this.destroy$))
                .subscribe(
                    list => {
                        ann.loadingDetails = false;
                        ann.detailsLoaded = true;
                        const items = list || [];
                        const multiRound = items.length > 1;
                        const merged: SelectableGroup[] = [];
                        for (const item of items) {
                            if (!ann.year && item.year) {
                                ann.year = item.year;
                            }
                            const roundTitle = multiRound ? item.title || '' : '';
                            for (const g of item.groups || []) {
                                merged.push(this.toSelectableGroup(g, roundTitle));
                            }
                        }
                        ann.groups = merged;
                    },
                    (err: HttpErrorResponse) => {
                        ann.loadingDetails = false;
                        ann.loadError = this.extractError(err, 'Failed to load contest materials.');
                    }
                );
        }
    }

    countAnnouncementProblems(ann: SelectableAnnouncement): number {
        return ann.groups.reduce((sum, g) => sum + g.problems.length, 0);
    }

    isGroupAllSelected(group: SelectableGroup): boolean {
        const eligible = group.problems.filter(p => !p.imported);
        return eligible.length > 0 && eligible.every(p => p.selected);
    }

    toggleGroup(group: SelectableGroup, checked: boolean) {
        for (const p of group.problems) {
            p.selected = checked ? !p.imported : false;
        }
        this.recomputeSelectionState();
    }

    toggleAllInAnnouncement(ann: SelectableAnnouncement, checked: boolean) {
        for (const g of ann.groups) {
            for (const p of g.problems) {
                p.selected = checked ? !p.imported : false;
            }
        }
        this.recomputeSelectionState();
    }

    onProblemSelectionChanged() {
        this.recomputeSelectionState();
    }

    onSubdirPatternChanged() {
        this.subdirPatternTouched = true;
    }

    get canStartImport(): boolean {
        if (this.isImporting || this.selectedCount === 0 || !this.competition) {
            return false;
        }
        return this.competition.id !== undefined || !!(this.competition.label && this.competition.label.trim().length > 0);
    }

    get destinationPreview(): string {
        if (!this.firstSelected) {
            return '';
        }
        const root = (this.competition && this.competition.label ? this.competition.label : '').trim() || '(this directory)';
        const segments = this.computeSubdirPath(this.firstSelected.groupLabel);
        const title = this.resolveProblemTitle(this.firstSelected.problem);
        return [root, ...segments, title].join(' / ');
    }

    computeSubdirPath(groupLabel: string): string[] {
        return (this.subdirPattern || '')
            .replace(/\{group\}/gi, (groupLabel || '').trim())
            .split('/')
            .map(s => s.trim())
            .filter(s => s.length > 0);
    }

    async startImport() {
        const selected = this.collectSelectedItems();
        if (selected.length === 0 || this.isImporting) {
            return;
        }
        this.importRows = selected.map(s => ({
            subdirPath: this.computeSubdirPath(s.groupLabel),
            title: this.resolveProblemTitle(s.problem),
            zipUrl: s.problem.zipUrl,
            problemRef: s.problem,
            status: 'pending' as 'pending'
        }));
        this.authorsSummary = null;
        this.authorsError = null;
        this.failedRowsCount = 0;
        await this.runImportForRows(this.importRows);
    }

    async retryFailed() {
        if (this.isImporting) {
            return;
        }
        const failed = this.importRows.filter(r => r.status === 'error');
        if (failed.length === 0) {
            return;
        }
        for (const row of failed) {
            row.status = 'pending';
            row.errorMessage = undefined;
        }
        this.authorsSummary = null;
        this.authorsError = null;
        this.failedRowsCount = 0;
        await this.runImportForRows(failed);
    }

    private async runImportForRows(rows: ImportRow[]) {
        this.isImporting = true;
        this.importingChange.emit(true);
        this.importPhaseLabel = 'Preparing destination directory...';

        let importedAny = false;
        try {
            let targetCompetitionId: number;
            try {
                targetCompetitionId = await this.ensureCompetitionSaved();
            } catch (err) {
                this.loadError = this.extractError(err, 'Failed to save new competition directory before importing.');
                return;
            }

            const importedCpIds: number[] = [];
            for (let i = 0; i < rows.length; i++) {
                if (this.destroyed) {
                    break;
                }
                const row = rows[i];
                row.status = 'importing';
                this.importPhaseLabel = `Importing ${i + 1} / ${rows.length}: ${row.title}...`;
                try {
                    const res = await this.infosImportService
                        .importProblem({
                            competitionId: targetCompetitionId,
                            subdirPath: row.subdirPath,
                            title: row.title,
                            zipUrl: row.zipUrl
                        })
                        .toPromise();
                    row.status = 'done';
                    row.result = res;
                    importedAny = true;
                    if (row.problemRef) {
                        row.problemRef.selected = false;
                        row.problemRef.imported = true;
                    }
                    if (res && res.competitionProblemId != null) {
                        importedCpIds.push(res.competitionProblemId);
                    }
                } catch (err) {
                    row.status = 'error';
                    row.errorMessage = this.extractError(err, 'Import failed.');
                }
                this.recomputeSelectionState();
                this.failedRowsCount = this.importRows.filter(r => r.status === 'error').length;
            }

            if (!this.destroyed && this.autoSubmitAuthors && importedCpIds.length > 0) {
                this.importPhaseLabel = `Submitting author solutions for ${importedCpIds.length} problem(s)...`;
                try {
                    this.authorsSummary = await this.infosImportService.submitAuthors(importedCpIds).toPromise();
                } catch (err) {
                    this.authorsError = this.extractError(err, 'Failed to trigger batch author submissions.');
                }
            }
        } finally {
            this.isImporting = false;
            this.importingChange.emit(false);
            if (!this.destroyed) {
                this.importPhaseLabel = 'Import finished.';
                if (importedAny) {
                    this.importCompleted.emit();
                }
            }
        }
    }

    private collectSelectedItems(): { year: string; groupLabel: string; problem: SelectableProblem }[] {
        const result: { year: string; groupLabel: string; problem: SelectableProblem }[] = [];
        for (const ann of this.announcements) {
            for (const g of ann.groups) {
                for (const p of g.problems) {
                    if (p.selected) {
                        result.push({ year: ann.year || '', groupLabel: g.label, problem: p });
                    }
                }
            }
        }
        return result;
    }

    private recomputeSelectionState() {
        const selected = this.collectSelectedItems();
        this.selectedCount = selected.length;
        this.firstSelected = selected.length > 0 ? { groupLabel: selected[0].groupLabel, problem: selected[0].problem } : null;
        this.updateSubdirPatternDefault(selected);
    }

    private updateSubdirPatternDefault(selectedItems?: { year: string; groupLabel: string; problem: SelectableProblem }[]) {
        if (this.subdirPatternTouched) {
            return;
        }
        const selected = selectedItems || this.collectSelectedItems();
        const yearItem = selected.find(s => s.year.length > 0);
        const year = yearItem ? yearItem.year : '';
        const existingLabels = (this.existingChildren || []).map(c => (c.label || '').trim());
        const currentLabel = (this.competition && this.competition.label ? this.competition.label : '').trim();

        if (existingLabels.some(l => GROUP_PATTERN.test(l))) {
            this.subdirPattern = year ? `{group}/${year}` : '{group}';
        } else if (existingLabels.some(l => YEAR_PATTERN.test(l))) {
            this.subdirPattern = year ? `${year}/{group}` : '{group}';
        } else if (YEAR_PATTERN.test(currentLabel) || (year && currentLabel.includes(year))) {
            this.subdirPattern = '{group}';
        } else if (GROUP_PATTERN.test(currentLabel)) {
            this.subdirPattern = year;
        } else {
            this.subdirPattern = year ? `{group}/${year}` : '{group}';
        }
    }

    private resolveProblemTitle(p: SelectableProblem): string {
        return (p.editTitle || '').trim() || p.title || p.name || '';
    }

    private toSelectableAnnouncement(a: IInfosAnnouncement): SelectableAnnouncement {
        const groups = (a.groups || []).map(g => this.toSelectableGroup(g, ''));
        return {
            title: a.title || 'INFOS Competition',
            materialsUrl: a.materialsUrl || null,
            year: a.year || '',
            expanded: false,
            loadingDetails: false,
            detailsLoaded: groups.length > 0 || !a.materialsUrl,
            loadError: null,
            groups
        };
    }

    private toSelectableGroup(g: IInfosGroup, roundTitle: string): SelectableGroup {
        return {
            label: g.label || '',
            roundTitle,
            problems: (g.problems || []).map(p => ({
                ...p,
                selected: false,
                imported: false,
                editTitle: p.title || p.name || ''
            }))
        };
    }

    private extractError(err: any, fallback: string): string {
        const body = err && err.error;
        if (typeof body === 'string') {
            return body;
        }
        return (body && (body.detail || body.title || body.message)) || (err && err.message) || fallback;
    }
}
