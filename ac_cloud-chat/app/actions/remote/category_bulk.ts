// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {markChannelAsRead, updateChannelNotifyProps} from '@actions/remote/channel';
import {General} from '@constants';
import DatabaseManager from '@database/manager';
import {queryMyChannelSettingsByIds} from '@queries/servers/channel';

import type CategoryModel from '@typings/database/models/servers/category';

const channelIdsOf = async (category: CategoryModel) => {
    const channels = await category.channels.fetch();
    return channels.map((c) => c.id);
};

/** Mark these channels read, server-side (channel view API), then locally. */
export const markChannelsRead = async (serverUrl: string, ids: string[]) => {
    const results = await Promise.all(ids.map((id) => markChannelAsRead(serverUrl, id, true)));
    return {count: ids.length, failed: results.filter((r) => 'error' in r).length};
};

/** Mute (mark_unread=mention) or unmute (mark_unread=all) these channels, server-side, then locally. */
export const setChannelsMuted = async (serverUrl: string, ids: string[], mute: boolean) => {
    const mark_unread = mute ? General.MENTION : 'all' as const;
    const {database} = DatabaseManager.getServerDatabaseAndOperator(serverUrl);

    const results = await Promise.all(ids.map(async (id) => {
        const setting = (await queryMyChannelSettingsByIds(database, [id]).fetch())?.[0];
        const notifyProps = {...(setting?.notifyProps || {}), mark_unread} as Partial<ChannelNotifyProps>;
        const res = await updateChannelNotifyProps(serverUrl, id, notifyProps);
        if (!('error' in res) && setting) {
            await database.write(async () => {
                await setting.update((s) => {
                    s.notifyProps = notifyProps;
                });
            });
        }
        return res;
    }));
    return {count: ids.length, failed: results.filter((r) => 'error' in r).length};
};

/** Mark every channel of a category read. */
export const markCategoryRead = async (serverUrl: string, category: CategoryModel) => markChannelsRead(serverUrl, await channelIdsOf(category));

/** Mute or unmute every channel of a category. */
export const setCategoryMuted = async (serverUrl: string, category: CategoryModel, mute: boolean) => setChannelsMuted(serverUrl, await channelIdsOf(category), mute);
