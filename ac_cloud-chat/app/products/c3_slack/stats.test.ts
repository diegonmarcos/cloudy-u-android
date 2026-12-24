// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {age, channelStats, previewLine, severityOf, worst} from './stats';

const now = 100 * 86400000;

describe('c3 slack stats', () => {
    it('reads the severity from the post text', () => {
        expect(severityOf('**ALERT**\n**disk**')).toBe('error');
        expect(severityOf('**backup_db FAILED**')).toBe('error');
        expect(severityOf('[RESOLVED] **backup_db FAILED**')).toBe('ok');
        expect(severityOf('cert expires in 9 d')).toBe('warn');
        expect(severityOf('hello')).toBe('info');
        expect(worst('ok', 'error')).toBe('error');
        expect(worst(undefined, 'quiet')).toBe('quiet');
    });

    it('counts the last 24 hours and marks a full page as a lower bound', () => {
        const posts = [
            {message: 'run failed', create_at: now - 60000},
            {message: 'ok', create_at: now - (5 * 3600000)},
            {message: 'joined', create_at: now - 1000, type: 'system_join_channel'},
            {message: 'old error', create_at: now - (2 * 86400000)},
        ];
        const s = channelStats(posts, now, 60);
        expect([s.posts24, s.errors24, s.errors1h, s.sev, s.capped]).toEqual([2, 1, 1, 'error', false]);
        expect(s.hours[23]).toBe(1);
        expect(channelStats(posts.slice(0, 2), now, 2).capped).toBe(true);
        expect(channelStats([], now, 60).sev).toBe('quiet');
    });

    it('formats ages and previews', () => {
        expect([age(undefined, now), age(now - 1000, now), age(now - 240000, now), age(now - 7200000, now), age(now - 172800000, now)]).
            toEqual(['-', 'now', '4m', '2h', '2d']);
        expect(previewLine('**ALERT**\n**disk full**\n_Tags: a_')).toBe('disk full');
    });
});
