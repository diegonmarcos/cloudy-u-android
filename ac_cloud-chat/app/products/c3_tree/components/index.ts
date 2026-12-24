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

type Pref = {name: string; value: string};

const pairs = (list: Array<{name: string; value: string}>): Pref[] => list.map((p) => ({name: p.name, value: p.value}));

const collapsedOf = (name: string) => (list: Pref[]) => [...parseCollapsed(list.find((p) => p.name === name)?.value)];

const pathsOf = (list: Pref[]) => treePaths((treeFromPreferences(list) || BUNDLED_TREE)?.nodes);

const labelPath = (nodeId: string) => (all: ReturnType<typeof treePaths>) => all.find((p) => p[p.length - 1].id === nodeId)?.map((n) => n.label).join(' › ') || '';

const nodeIds = (all: ReturnType<typeof treePaths>) => all.map((p) => p[p.length - 1].id);

const enhanced = withObservables(['nodeId'], ({database, nodeId}: WithDatabaseArgs & {nodeId: string}) => {
    const prefs = queryPreferencesByCategoryAndName(database, PREF_CATEGORY).observeWithColumns(['value']).pipe(map(pairs));
    const paths = prefs.pipe(map(pathsOf));
    const ids = (name: string) => prefs.pipe(map(collapsedOf(name)));

    return {
        currentUserId: observeCurrentUserId(database),
        collapsedIds: ids(PREF_COLLAPSED),
        sortIds: ids(PREF_SORT),
        errorIds: ids(PREF_ERRORS),
        path: paths.pipe(map(labelPath(nodeId))),
        folderIds: paths.pipe(map(nodeIds)),
    };
});

export {FOLDER_ROW_HEIGHT, INDENT_PX};
export default withDatabase(enhanced(TreeFolder));
