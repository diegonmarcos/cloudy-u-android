// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {map} from 'rxjs/operators';

import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {observeCurrentUserId} from '@queries/servers/system';

import {parseCollapsed, PREF_CATEGORY, PREF_COLLAPSED} from '../tree';

import TreeFolder, {FOLDER_ROW_HEIGHT, INDENT_PX} from './tree_folder';

import type {WithDatabaseArgs} from '@typings/database/database';

const enhanced = withObservables([], ({database}: WithDatabaseArgs) => ({
    currentUserId: observeCurrentUserId(database),
    collapsedIds: queryPreferencesByCategoryAndName(database, PREF_CATEGORY, PREF_COLLAPSED).observeWithColumns(['value']).pipe(
        map((prefs) => [...parseCollapsed(prefs[0]?.value)]),
    ),
}));

export {FOLDER_ROW_HEIGHT, INDENT_PX};
export default withDatabase(enhanced(TreeFolder));
