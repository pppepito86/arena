import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';

import { SERVER_API_URL } from 'app/app.constants';
import {
    IInfosAnnouncement,
    IInfosImportProblemRequest,
    IInfosImportProblemResult,
    IInfosSubmitAuthorsResult
} from 'app/shared/model/infos-import.model';

@Injectable({ providedIn: 'root' })
export class InfosImportService {
    private resourceUrl = SERVER_API_URL + 'api/admin/infos';

    constructor(protected http: HttpClient) {}

    getAnnouncements(customUrl?: string): Observable<IInfosAnnouncement[]> {
        let params = new HttpParams();
        if (customUrl && customUrl.trim().length > 0) {
            params = params.set('url', customUrl.trim());
        }
        return this.http.get<IInfosAnnouncement[]>(`${this.resourceUrl}/announcements`, { params });
    }

    getContest(url: string, title?: string): Observable<IInfosAnnouncement[]> {
        let params = new HttpParams().set('url', url);
        if (title && title.trim().length > 0) {
            params = params.set('title', title.trim());
        }
        return this.http.get<IInfosAnnouncement[]>(`${this.resourceUrl}/contest`, { params });
    }

    importProblem(request: IInfosImportProblemRequest): Observable<IInfosImportProblemResult> {
        return this.http.post<IInfosImportProblemResult>(`${this.resourceUrl}/import-problem`, request);
    }

    submitAuthors(competitionProblemIds: number[]): Observable<IInfosSubmitAuthorsResult> {
        return this.http.post<IInfosSubmitAuthorsResult>(`${this.resourceUrl}/submit-authors`, competitionProblemIds);
    }
}
