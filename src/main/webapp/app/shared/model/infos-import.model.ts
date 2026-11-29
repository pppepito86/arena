export interface IInfosProblem {
    name?: string;
    title?: string;
    zipUrl?: string;
}

export interface IInfosGroup {
    label?: string;
    problems?: IInfosProblem[];
}

export interface IInfosAnnouncement {
    title?: string;
    materialsUrl?: string;
    year?: string;
    groups?: IInfosGroup[];
}

export interface IInfosImportProblemRequest {
    competitionId: number;
    subdirPath: string[];
    title: string;
    zipUrl: string;
}

export interface IInfosImportProblemResult {
    problemId?: number;
    competitionProblemId?: number;
    targetCompetitionId?: number;
    resolvedPath?: string;
}

export interface IInfosSubmitAuthorsResult {
    submittedCount?: number;
    skippedCount?: number;
    errors?: string[];
}
