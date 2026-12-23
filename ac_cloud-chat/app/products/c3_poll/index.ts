// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {map} from 'rxjs/operators';

import {observeCurrentUser} from '@queries/servers/user';

import C3CheckList from './components/c3_checklist';
import C3Poll from './components/c3_poll';

import type {WithDatabaseArgs} from '@typings/database/database';

const enhance = withObservables([], ({database}: WithDatabaseArgs) => ({
    username: observeCurrentUser(database).pipe(map((u) => u?.username || '')),
}));

export default withDatabase(enhance(C3Poll));

export const CheckList = withDatabase(enhance(C3CheckList));
