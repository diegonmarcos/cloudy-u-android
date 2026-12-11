// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {Q} from '@nozbe/watermelondb';
import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {combineLatest, of as of$} from 'rxjs';
import {map, switchMap} from 'rxjs/operators';

import {queryAllChannelsInfo, queryChannelsById, queryMyChannelsByChannelIds} from '@queries/servers/channel';

import {buildGroups, GROUP_MARKER, type ChannelState} from '../group';

import GroupLayout from './group_layout';

import type {WithDatabaseArgs} from '@typings/database/database';

type OwnProps = WithDatabaseArgs & {groupSlug: string};

/** Every channel whose purpose carries a group marker (the sieve; the exact parse is group.ts). */
export const queryMarkedChannelInfos = (database: WithDatabaseArgs['database']) => {
    return queryAllChannelsInfo(database).extend(Q.where('purpose', Q.like(`%${Q.sanitizeLikeString(GROUP_MARKER)}%`)));
};

const enhanced = withObservables(['groupSlug'], ({database, groupSlug}: OwnProps) => {
    const groups = queryMarkedChannelInfos(database).observeWithColumns(['purpose']).pipe(
        map((infos) => buildGroups(infos.map((i) => ({channelId: i.id, purpose: i.purpose})))),
        map((all) => all.find((g) => g.slug === groupSlug)),
    );
    const channelState = groups.pipe(
        switchMap((group) => {
            const ids = group ? group.topics.map((t) => t.channelId) : [];
            if (!ids.length) {
                return of$({} as Record<string, ChannelState | undefined>);
            }
            return combineLatest([
                queryMyChannelsByChannelIds(database, ids).observeWithColumns(['is_unread', 'mentions_count']),
                queryChannelsById(database, ids).observeWithColumns(['delete_at']),
            ]).pipe(
                map(([mine, channels]) => {
                    const state: Record<string, ChannelState | undefined> = {};
                    for (const c of channels) {
                        state[c.id] = {unread: false, mentions: 0, archived: c.deleteAt > 0};
                    }
                    for (const m of mine) {
                        const s = state[m.id] || {unread: false, mentions: 0, archived: false};
                        state[m.id] = {...s, unread: m.isUnread, mentions: m.mentionsCount};
                    }
                    return state;
                }),
            );
        }),
    );
    return {group: groups, channelState};
});

export default withDatabase(enhanced(GroupLayout));
