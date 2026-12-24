// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {combineLatest, of as of$} from 'rxjs';
import {distinctUntilChanged, map, switchMap} from 'rxjs/operators';

import {fetchChannelStats} from '@actions/remote/channel';
import {withServerUrl} from '@context/server';
import {observeChannel, observeChannelInfo, observeChannelSettings} from '@queries/servers/channel';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {observeCurrentTeam} from '@queries/servers/team';
import {observeUser} from '@queries/servers/user';

import {shortName} from '../../../products/c3_slack/rows';
import {ensureStats, known$} from '../../../products/c3_slack/store';
import {BUNDLED_TREE} from '../../../products/c3_tree/bundled';
import {channelDescription, channelFeeds, channelGroup, channelUrl} from '../../../products/c3_tree/info';
import {PREF_CATEGORY, treeFromPreferences} from '../../../products/c3_tree/tree';

import C3Head from './c3_head';
import C3Info from './c3_info';

import type {WithDatabaseArgs} from '@typings/database/database';
import type PreferenceModel from '@typings/database/models/servers/preference';

type Props = WithDatabaseArgs & {
    channelId: string;
    serverUrl: string;
}

const pairs = (list: PreferenceModel[]) => list.map((p) => ({name: p.name, value: p.value}));

const observeAll = ({channelId, database, serverUrl}: Props) => {
    const channel = observeChannel(database, channelId);
    const info = observeChannelInfo(database, channelId);
    const team = observeCurrentTeam(database);
    const prefs = queryPreferencesByCategoryAndName(database, PREF_CATEGORY).observeWithColumns(['value']).pipe(map(pairs));
    const group = combineLatest([channel, prefs]).pipe(map(([c, p]) => {
        const tree = treeFromPreferences(p) || BUNDLED_TREE;
        return c && tree ? channelGroup(tree, c.name) : '';
    }));
    const stats = known$.pipe(map((k) => k.channels.get(channelId)?.stats));

    // the sidebar may not have read this channel yet
    ensureStats(serverUrl, [{id: channelId, lastPostAt: known$.value.channels.get(channelId)?.at ?? -1}]);

    return {
        channel,
        info,
        team,
        prefs,
        group,
        stats,
        feeds: combineLatest([channel, prefs]).pipe(map(([c, p]) => (c ? channelFeeds(p, c.name) : []))),
        subscribers: info.pipe(switchMap((i) => of$(i?.memberCount || 0)), distinctUntilChanged()),
    };
};

const enhancedInfo = withObservables(['channelId', 'serverUrl'], (props: Props) => {
    const {channel, info, team, group, stats, feeds, subscribers} = observeAll(props);
    const {database, serverUrl, channelId} = props;

    return {
        name: channel.pipe(switchMap((c) => of$(c?.name || ''))),
        display: channel.pipe(switchMap((c) => of$(c?.displayName || ''))),
        createdAt: channel.pipe(switchMap((c) => of$(c?.createAt || 0)), distinctUntilChanged()),
        createdBy: channel.pipe(
            switchMap((c) => (c?.creatorId ? observeUser(database, c.creatorId) : of$(undefined))),
            switchMap((u) => of$(u?.username || '')),
        ),

        // the project is the top folder of the group path
        group: group.pipe(map((g) => (g ? `${g} (project ${g.split(' › ')[0]})` : ''))),
        feeds,
        chatUrl: combineLatest([channel, team]).pipe(map(([c, t]) => (c && t ? channelUrl(serverUrl, t.name, c.name) : ''))),
        description: info.pipe(switchMap((i) => of$(channelDescription(i?.purpose))), distinctUntilChanged()),
        subscribers,

        // where errors and successes go is the server's routing, which the app is not told
        routing: of$(''),
        notify: observeChannelSettings(database, channelId).pipe(
            switchMap((s) => of$(s ? `mobile ${s.notifyProps?.push || 'default'} · muted ${s.notifyProps?.mark_unread === 'mention' ? 'yes' : 'no'}` : '')),
        ),
        stats,
    };
});

const enhancedHead = withObservables(['channelId', 'serverUrl'], (props: Props) => {
    const {channel, info, group, stats, feeds, subscribers} = observeAll(props);

    // member, pinned and file counts of a channel opened from the sidebar are not in the database yet
    fetchChannelStats(props.serverUrl, props.channelId);

    return {
        name: channel.pipe(switchMap((c) => of$(shortName(c?.displayName || '')))),
        group,
        sev: stats.pipe(map((s) => s?.sev)),
        members: subscribers,
        feeds: feeds.pipe(map((f) => f.length)),
        pinned: info.pipe(switchMap((i) => of$(i?.pinnedPostCount || 0))),
        files: info.pipe(switchMap((i) => of$(i?.filesCount || 0))),
    };
});

export const Head = withDatabase(withServerUrl(enhancedHead(C3Head)));
export default withDatabase(withServerUrl(enhancedInfo(C3Info)));
