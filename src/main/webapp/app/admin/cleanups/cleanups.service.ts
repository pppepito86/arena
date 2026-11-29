import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

import { SERVER_API_URL } from 'app/app.constants';
import { IBulkDeleteResult, ICleanupReport } from './cleanups.model';

@Injectable({ providedIn: 'root' })
export class CleanupsService {
    private resourceUrl = SERVER_API_URL + 'api/admin/cleanups';

    constructor(private http: HttpClient) {}

    getReport(): Observable<ICleanupReport> {
        return this.http.get<ICleanupReport>(this.resourceUrl);
    }

    deleteProblem(id: number): Observable<void> {
        return this.http.delete<void>(`${this.resourceUrl}/problems/${id}`);
    }

    deleteCompetition(id: number): Observable<void> {
        return this.http.delete<void>(`${this.resourceUrl}/competitions/${id}`);
    }

    bulkDeleteTags(tagIds: number[]): Observable<IBulkDeleteResult> {
        return this.http.post<IBulkDeleteResult>(`${this.resourceUrl}/tags/bulk-delete`, tagIds);
    }

    bulkDeleteOrphanDirs(problemIds: number[]): Observable<IBulkDeleteResult> {
        return this.http.post<IBulkDeleteResult>(`${this.resourceUrl}/orphan-dirs/bulk-delete`, problemIds);
    }
}
