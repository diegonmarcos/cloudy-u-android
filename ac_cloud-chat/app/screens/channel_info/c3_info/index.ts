// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {combineLatest, of as of$} from 'rxjs';
import {distinctUntilChanged, map, switchMap} from 'rxjs/operators';

import {withServerUrl} from '@context/server';
import {observeChannel, observeChannelInfo} from '@queries/servers/channel';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {observeCurrentTeam} from '@queries/servers/team';

import {BUNDLED_TREE} from '../../../products/c3_tree/bundled';
import {channelDescription, channelFeeds, channelGroup, channelUrl} from '../../../products/c3_tree/info';
import {PREF_CATEGORY, treeFromPreferences} from '../../../products/c3_tree/tree';

import C3Info from './c3_info';

import type {WithDatabaseArgs} from '@typings/database/database';
import type PreferenceModel from '@typings/database/models/servers/preference';

type Props = WithDatabaseArgs & {
    channelId: string;
    serverUrl: string;
}

const pairs = (list: PreferenceModel[]) => list.map((p) => ({name: p.name, value: p.value}));

const enhanced = withObservables(['channelId', 'serverUrl'], ({channelId, database, serverUrl}: Props) => {
    const channel = observeChannel(database, channelId);
    const info = observeChannelInfo(database, channelId);
    const team = observeCurrentTeam(database);
    const prefs = queryPreferencesByCategoryAndName(database, PREF_CATEGORY).observeWithColumns(['value']).pipe(map(pairs));

    return {
        name: channel.pipe(switchMap((c) => of$(c?.displayName || '')), distinctUntilChanged()),
        createdAt: channel.pipe(switchMap((c) => of$(c?.createAt || 0)), distinctUntilChanged()),
        group: combineLatest([channel, prefs]).pipe(map(([c, p]) => (c ? channelGroup(treeFromPreferences(p) || BUNDLED_TREE, c.name) : ''))),
        feeds: combineLatest([channel, prefs]).pipe(map(([c, p]) => (c ? channelFeeds(p, c.name) : []))),
        chatUrl: combineLatest([channel, team]).pipe(map(([c, t]) => (c && t ? channelUrl(serverUrl, t.name, c.name) : ''))),
        description: info.pipe(switchMap((i) => of$(channelDescription(i?.purpose))), distinctUntilChanged()),
        subscribers: info.pipe(switchMap((i) => of$(i?.memberCount || 0)), distinctUntilChanged()),
    };
});

export default withDatabase(withServerUrl(enhanced(C3Info)));
