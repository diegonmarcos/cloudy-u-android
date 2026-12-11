// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {Q} from '@nozbe/watermelondb';
import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import {useEffect} from 'react';
import {map, switchMap} from 'rxjs/operators';

import {useServerUrl} from '@context/server';
import {queryAllChannelsInfoForTeam} from '@queries/servers/channel';
import {queryCategoriesByTeamIds} from '@queries/servers/categories';
import {observeCurrentTeamId} from '@queries/servers/system';

import {syncGroupCategories} from '../actions';
import {buildGroups, GROUP_MARKER, type Group} from '../group';

import type {WithDatabaseArgs} from '@typings/database/database';

type Props = {
    teamId: string;
    groups: Group[];
    categoriesKey: string;
};

/** Renders nothing: keeps the sidebar's local group categories equal to the groups the marked channels declare. */
const GroupsSync = ({teamId, groups, categoriesKey}: Props) => {
    const serverUrl = useServerUrl();
    const groupsKey = JSON.stringify(groups.map((g) => [g.slug, g.name, g.topics.map((t) => t.channelId)]));

    useEffect(() => {
        if (teamId) {
            syncGroupCategories(serverUrl, teamId, groups);
        }

        // groupsKey and categoriesKey stand for groups and the stored categories (a pruned category is written back)
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [serverUrl, teamId, groupsKey, categoriesKey]);

    return null;
};

const enhanced = withObservables([], ({database}: WithDatabaseArgs) => {
    const teamId = observeCurrentTeamId(database);
    const groups = teamId.pipe(
        switchMap((id) => queryAllChannelsInfoForTeam(database, id).extend(Q.where('purpose', Q.like(`%${Q.sanitizeLikeString(GROUP_MARKER)}%`))).observeWithColumns(['purpose'])),
        map((infos) => buildGroups(infos.map((i) => ({channelId: i.id, purpose: i.purpose})))),
    );
    const categoriesKey = teamId.pipe(
        switchMap((id) => queryCategoriesByTeamIds(database, [id]).observeWithColumns(['display_name', 'sort_order'])),
        map((cats) => cats.map((c) => `${c.id}|${c.displayName}|${c.sortOrder}`).sort().join(';')),
    );
    return {teamId, groups, categoriesKey: categoriesKey};
});

export default withDatabase(enhanced(GroupsSync));
