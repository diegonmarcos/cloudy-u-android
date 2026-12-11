// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {map} from 'rxjs/operators';

import {queryMarkedChannelInfos} from '@c3_groups/components';
import {buildGroups} from '@c3_groups/group';

import C3GroupForm from './c3_group_form';

import type {WithDatabaseArgs} from '@typings/database/database';

const enhanced = withObservables([], ({database}: WithDatabaseArgs) => ({
    groups: queryMarkedChannelInfos(database).observeWithColumns(['purpose']).pipe(
        map((infos) => buildGroups(infos.map((i) => ({channelId: i.id, purpose: i.purpose})))),
    ),
}));

export default withDatabase(enhanced(C3GroupForm));
