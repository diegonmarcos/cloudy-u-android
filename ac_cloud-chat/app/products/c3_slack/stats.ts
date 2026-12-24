// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the figures of the dense sidebar, computed from the posts of a channel (pure). Unknown stays undefined and is drawn as '-'.

export type Severity = 'error' | 'warn' | 'ok' | 'info' | 'quiet';

export type StatPost = {message: string; create_at: number; type?: string; delete_at?: number};

export type ChannelStats = {
    sev: Severity;
    lastMessage: string;
    lastAt: number;
    posts24: number;
    errors24: number;
    errors1h: number;
    hours: number[]; // posts per hour of the last 24 h, oldest first
    errorHours: number[];
    capped: boolean; // the fetched page was full and all of it is inside 24 h: the counts are lower bounds
};

const HOUR = 3600000;
const DAY = 24 * HOUR;
const RANK: Record<Severity, number> = {quiet: 0, ok: 1, info: 2, warn: 3, error: 4};

/** The severity the text of one post says: the notify bridge marks priority 4 and up with **ALERT**, a recovery with [RESOLVED]. */
export function severityOf(message: string): Severity {
    const text = message.toLowerCase();
    if (text.startsWith('[resolved]')) {
        return 'ok';
    }
    const head = text.split('\n').slice(0, 3).join(' ');
    if (text.startsWith('**alert**') || (/\b(fail(ed|ure|s)?|error|critical|down|unreachable)\b/).test(head)) {
        return 'error';
    }
    if ((/\bwarn(ing)?\b|expir(es|ing|ed)\b|degraded/).test(head)) {
        return 'warn';
    }
    if ((/\b(ok|success(ful|fully)?|succeeded|recovered|healthy|passed)\b/).test(head)) {
        return 'ok';
    }
    return 'info';
}

export const worst = (a?: Severity, b?: Severity): Severity | undefined => {
    if (!a) {
        return b;
    }
    return b && RANK[b] > RANK[a] ? b : a;
};

/** One line of a post for the preview: markdown marks and the tag line removed. */
export const previewLine = (message: string) => message.split('\n').
    filter((l) => l.trim() && !l.startsWith('_Tags:') && l.trim() !== '**ALERT**').
    join(' · ').
    replace(/\*\*|`|^#+\s*/g, '').
    slice(0, 120);

export function channelStats(posts: StatPost[], now: number, pageSize: number): ChannelStats {
    const real = posts.filter((p) => !p.delete_at && !p.type?.startsWith('system_')).sort((a, b) => b.create_at - a.create_at);
    const hours = new Array<number>(24).fill(0);
    const errorHours = new Array<number>(24).fill(0);
    let errors1h = 0;
    for (const p of real) {
        const old = Math.max(0, now - p.create_at);
        if (old >= DAY) {
            continue;
        }
        const at = 23 - Math.floor(old / HOUR);
        hours[at]++;
        if (severityOf(p.message) === 'error') {
            errorHours[at]++;
            errors1h += old < HOUR ? 1 : 0;
        }
    }
    const last = real[0];
    const sum = (l: number[]) => l.reduce((a, b) => a + b, 0);
    return {
        sev: last && now - last.create_at < DAY ? severityOf(last.message) : 'quiet',
        lastMessage: last ? previewLine(last.message) : '',
        lastAt: last?.create_at || 0,
        posts24: sum(hours),
        errors24: sum(errorHours),
        errors1h,
        hours,
        errorHours,
        capped: posts.length >= pageSize && posts.every((p) => now - p.create_at < DAY),
    };
}

/** "now", "4m", "2h", "3d"; '-' when there is no time. */
export function age(at: number | undefined, now: number): string {
    if (!at) {
        return '-';
    }
    const m = Math.floor(Math.max(0, now - at) / 60000);
    if (m < 1) {
        return 'now';
    }
    if (m < 60) {
        return `${m}m`;
    }
    return m < 1440 ? `${Math.floor(m / 60)}h` : `${Math.floor(m / 1440)}d`;
}
