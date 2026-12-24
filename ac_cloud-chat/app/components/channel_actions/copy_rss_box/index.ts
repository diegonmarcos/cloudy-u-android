// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {combineLatest} from 'rxjs';
import {map} from 'rxjs/operators';

import {observeChannel} from '@queries/servers/channel';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';

import {channelFeeds} from '../../../products/c3_tree/info';
import {PREF_CATEGORY} from '../../../products/c3_tree/tree';

import CopyRssBox from './copy_rss_box';

import type {WithDatabaseArgs} from '@typings/database/database';

const firstFeed = (name: string, prefs: Array<{name: string; value: string}>) => channelFeeds(prefs.map((x) => ({name: x.name, value: x.value})), name)[0] || '';

const enhanced = withObservables(['channelId'], ({channelId, database}: WithDatabaseArgs & {channelId: string}) => ({
    feed: combineLatest([
        observeChannel(database, channelId),
        queryPreferencesByCategoryAndName(database, PREF_CATEGORY).observeWithColumns(['value']),
    ]).pipe(map(([c, p]) => (c ? firstFeed(c.name, p) : ''))),
}));

export default withDatabase(enhanced(CopyRssBox));
