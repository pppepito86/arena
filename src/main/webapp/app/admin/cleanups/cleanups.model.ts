export interface IUnattachedProblem {
    id: number;
    title: string;
    submissionCount: number;
    userSubmissionCount: number;
    canDelete: boolean;
    lastActivityDate?: string;
}

export interface IDetachedCompetitionTree {
    id: number;
    label: string;
    playground: boolean;
    descendantCount: number;
    problemCount: number;
    canDelete: boolean;
    lastActivityDate?: string;
}

export interface IUnusedTag {
    id: number;
    title: string;
}

export interface IBrokenProblem {
    id: number;
    title: string;
    competitionId: number;
    competitionPath: string;
    reasons: string[];
    submissionCount: number;
    userSubmissionCount: number;
    canDelete: boolean;
    lastActivityDate?: string;
}

export interface IEmptyCompetition {
    id: number;
    label: string;
    path: string;
}

export interface IOrphanProblemDir {
    problemId: number;
    dirName: string;
    sizeBytes: number;
    lastModifiedDate?: string;
}

export interface IBadSubmission {
    id: number;
    uploadDate?: string;
    userLogin?: string;
    problemTitle?: string;
}

export interface ICleanupReport {
    unattachedProblems: IUnattachedProblem[];
    detachedCompetitionTrees: IDetachedCompetitionTree[];
    unusedHiddenTags: IUnusedTag[];
    brokenProblems: IBrokenProblem[];
    emptyLeafCompetitions: IEmptyCompetition[];
    orphanProblemDirs: IOrphanProblemDir[];
    badSubmissions: IBadSubmission[];
}

export interface IBulkDeleteResult {
    deletedCount: number;
    skippedCount: number;
}
