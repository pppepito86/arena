/** One field an admin changed, as stored in the details column. */
export interface IFieldChange {
    field: string;
    old: string;
    new: string;
}

/** The parsed contents of AdminAuditLog.details. */
export interface IAuditDetails {
    note?: string;
    changes?: IFieldChange[];
}

export function parseAuditDetails(details?: string): IAuditDetails {
    if (!details) {
        return {};
    }
    try {
        const parsed = JSON.parse(details);
        return parsed && typeof parsed === 'object' ? parsed : { note: details };
    } catch (e) {
        // A row written by an older version, or hand-edited in the database.
        return { note: details };
    }
}

export class AdminAuditLog {
    constructor(
        public id?: number,
        public adminId?: number,
        public adminLogin?: string,
        public action?: string,
        public entityType?: string,
        public entityId?: number,
        public entityLabel?: string,
        public details?: string,
        public performedDate?: string,
        public competitionId?: number,
        public competitionProblemId?: number
    ) {}
}
