// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {map} from 'rxjs/operators';

import {observeChannelInfo} from '@queries/servers/channel';

import GroupFrame from './components/group_frame';

import type {WithDatabaseArgs} from '@typings/database/database';

const enhanced = withObservables(['channelId'], ({database, channelId}: WithDatabaseArgs & {channelId: string}) => ({
    purpose: observeChannelInfo(database, channelId).pipe(map((i) => i?.purpose || '')),
}));

export default withDatabase(enhanced(GroupFrame));
