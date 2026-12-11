// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {deleteCategory, storeCategories} from '@actions/local/category';
import {fetchChannelStats} from '@actions/remote/channel';
import {General} from '@constants';
import {MANAGED_LOCAL_CATEGORY_PREFIX} from '@constants/categories';
import DatabaseManager from '@database/manager';
import {computeManagedSortOrder} from '@helpers/sidebar/managed_categories_merge';
import NetworkManager from '@managers/network_manager';
import {prepareMyChannelsForTeam} from '@queries/servers/channel';
import {queryCategoriesByTeamIds} from '@queries/servers/categories';
import {getCommonSystemValues} from '@queries/servers/system';
import {getFullErrorMessage} from '@utils/errors';
import {logDebug} from '@utils/log';

import {desiredGroupCategories, diffGroupCategories, purposeWithMarker, type Group} from './group';

import type {Model} from '@nozbe/watermelondb';

/**
 * Creates one topic channel of a group: a public channel with the exact name <group>--<topic> (the stock
 * createChannel derives the name from the display name, a group needs its own) and the marker as its purpose.
 * The channel is stored locally like createChannel does; the sidebar category comes from syncGroupCategories.
 */
export async function createGroupChannel(serverUrl: string, channelName: string, displayName: string, marker: string, purposeText = '') {
    try {
        const purpose = purposeWithMarker(purposeText, marker);
        if (!purpose) {
            return {error: 'marker_too_long'};
        }
        const client = NetworkManager.getClient(serverUrl);
        const {database, operator} = DatabaseManager.getServerDatabaseAndOperator(serverUrl);
        const {currentUserId, currentTeamId} = await getCommonSystemValues(database);
        const channel = {
            creator_id: currentUserId, team_id: currentTeamId, display_name: displayName, header: '', name: channelName,
            purpose, type: General.OPEN_CHANNEL,
        } as Channel;
        const channelData = await client.createChannel(channel);
        const member = await client.getChannelMember(channelData.id, currentUserId);
        const models: Model[] = [];
        const channelModels = await prepareMyChannelsForTeam(operator, channelData.team_id, [channelData], [member]);
        if (channelModels.length) {
            models.push(...(await Promise.all(channelModels)).flat());
        }
        if (models.length) {
            await operator.batchRecords(models, 'createGroupChannel');
        }
        fetchChannelStats(serverUrl, channelData.id, false);
        return {channel: channelData};
    } catch (error) {
        logDebug('error on createGroupChannel', getFullErrorMessage(error));
        return {error: getFullErrorMessage(error)};
    }
}

/**
 * The sidebar side of Groups: one local (device only, never a server category) category per group holding the group's
 * topic channels in rail order. Idempotent: writes nothing when the local categories already match, so it is safe to run
 * on every change of the marked channels or of the categories (a server refresh that pruned them is repaired).
 */
export async function syncGroupCategories(serverUrl: string, teamId: string, groups: Group[]) {
    try {
        const {database} = DatabaseManager.getServerDatabaseAndOperator(serverUrl);
        const local = await queryCategoriesByTeamIds(database, [teamId]).fetch();
        const collapsed: Record<string, boolean> = {};
        const existing = [];
        for (const c of local) {
            collapsed[c.id] = c.collapsed;
            if (c.id.startsWith(MANAGED_LOCAL_CATEGORY_PREFIX)) {
                const cwc = await c.toCategoryWithChannels();
                existing.push({id: cwc.id, display_name: cwc.display_name, sort_order: cwc.sort_order, channel_ids: cwc.channel_ids});
            }
        }
        const wanted = desiredGroupCategories(groups, teamId, MANAGED_LOCAL_CATEGORY_PREFIX, collapsed, computeManagedSortOrder);
        const {upsert, remove} = diffGroupCategories(wanted, existing, teamId, MANAGED_LOCAL_CATEGORY_PREFIX);
        if (upsert.length) {
            await storeCategories(serverUrl, upsert);
        }
        for (const id of remove) {
            await deleteCategory(serverUrl, id);
        }
        return {written: upsert.length, removed: remove.length};
    } catch (error) {
        logDebug('error on syncGroupCategories', getFullErrorMessage(error));
        return {error};
    }
}
