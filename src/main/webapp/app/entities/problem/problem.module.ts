import { NgModule, CUSTOM_ELEMENTS_SCHEMA } from '@angular/core';
import { RouterModule } from '@angular/router';

import { ArenaSharedModule } from 'app/shared';
import {
    ProblemComponent,
    ProblemDetailComponent,
    ProblemHistoryComponent,
    ProblemUpdateComponent,
    ProblemDeletePopupComponent,
    ProblemDeleteDialogComponent,
    problemRoute,
    problemPopupRoute
} from './';

const ENTITY_STATES = [...problemRoute, ...problemPopupRoute];

@NgModule({
    imports: [ArenaSharedModule, RouterModule.forChild(ENTITY_STATES)],
    declarations: [
        ProblemComponent,
        ProblemDetailComponent,
        ProblemHistoryComponent,
        ProblemUpdateComponent,
        ProblemDeleteDialogComponent,
        ProblemDeletePopupComponent
    ],
    entryComponents: [ProblemComponent, ProblemUpdateComponent, ProblemDeleteDialogComponent, ProblemDeletePopupComponent],
    schemas: [CUSTOM_ELEMENTS_SCHEMA]
})
export class ArenaProblemModule {}
