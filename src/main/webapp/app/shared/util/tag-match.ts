import { ITag } from 'app/shared/model/tag.model';

export const matchesTag = (query: string, target: ITag | string): boolean => {
    const needle = (query || '').trim().toLowerCase();
    if (!needle) {
        return true;
    }
    if (!target) {
        return false;
    }
    if (typeof target === 'string') {
        return target.toLowerCase().includes(needle);
    }
    const title = (target.title || '').toLowerCase();
    if (title.includes(needle)) {
        return true;
    }
    const keywords = (target.keywords || '').toLowerCase();
    return keywords.includes(needle);
};
