import { Routes } from '@angular/router';

import {
    adminAuditLogRoute,
    auditsRoute,
    cleanupsRoute,
    configurationRoute,
    docsRoute,
    healthRoute,
    logsRoute,
    metricsRoute,
    userMgmtRoute
} from './';

import { UserRouteAccessService } from 'app/core';

const ADMIN_ROUTES = [
    adminAuditLogRoute,
    auditsRoute,
    cleanupsRoute,
    configurationRoute,
    docsRoute,
    healthRoute,
    logsRoute,
    ...userMgmtRoute,
    metricsRoute
];

export const adminState: Routes = [
    {
        path: '',
        data: {
            authorities: ['ROLE_ADMIN']
        },
        canActivate: [UserRouteAccessService],
        children: ADMIN_ROUTES
    }
];
