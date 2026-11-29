import { Route } from '@angular/router';

import { CleanupsComponent } from './cleanups.component';

export const cleanupsRoute: Route = {
    path: 'cleanups',
    component: CleanupsComponent,
    data: {
        pageTitle: 'global.menu.admin.cleanups'
    }
};
