// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {map} from 'rxjs/operators';

import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {observeCurrentUserId} from '@queries/servers/system';

import {PREF_ERRORS, PREF_SORT} from '../../c3_slack/rows';
import {BUNDLED_TREE} from '../bundled';
import {parseCollapsed, treeFromPreferences, treePaths, PREF_CATEGORY, PREF_COLLAPSED} from '../tree';

import TreeFolder, {FOLDER_ROW_HEIGHT, INDENT_PX} from './tree_folder';

import type {WithDatabaseArgs} from '@typings/database/database';

const enhanced = withObservables(['nodeId'], ({database, nodeId}: WithDatabaseArgs & {nodeId: string}) => {
    const prefs = queryPreferencesByCategoryAndName(database, PREF_CATEGORY).observeWithColumns(['value']).pipe(
        map((list) => list.map((p) => ({name: p.name, value: p.value}))),
    );
    const paths = prefs.pipe(map((list) => treePaths((treeFromPreferences(list) || BUNDLED_TREE)?.nodes)));
    const ids = (name: string) => prefs.pipe(map((list) => [...parseCollapsed(list.find((p) => p.name === name)?.value)]));

    return {
        currentUserId: observeCurrentUserId(database),
        collapsedIds: ids(PREF_COLLAPSED),
        sortIds: ids(PREF_SORT),
        errorIds: ids(PREF_ERRORS),
        path: paths.pipe(map((all) => all.find((p) => p[p.length - 1].id === nodeId)?.map((n) => n.label).join(' › ') || '')),
        folderIds: paths.pipe(map((all) => all.map((p) => p[p.length - 1].id))),
    };
});

export {FOLDER_ROW_HEIGHT, INDENT_PX};
export default withDatabase(enhanced(TreeFolder));
