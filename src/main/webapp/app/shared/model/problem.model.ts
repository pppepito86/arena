export interface IProblem {
    id?: number;
    title?: string;
    directory?: string;
    version?: number;
    disabledReason?: string;
    time?: number;
    memory?: number;
    competitionId?: number;
    extension?: string;
}

export class Problem implements IProblem {
    constructor(
        public id?: number,
        public title?: string,
        public directory?: string,
        public version?: number,
        public time?: number,
        public memory?: number,
        public extension?: string,
        public disabledReason?: string
    ) {}
}
