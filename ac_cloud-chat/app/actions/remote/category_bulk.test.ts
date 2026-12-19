// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {markChannelAsRead, updateChannelNotifyProps} from '@actions/remote/channel';
import DatabaseManager from '@database/manager';
import {queryMyChannelSettingsByIds} from '@queries/servers/channel';

import {markCategoryRead, setCategoryMuted} from './category_bulk';

jest.mock('@actions/remote/channel', () => ({
    markChannelAsRead: jest.fn(),
    updateChannelNotifyProps: jest.fn(),
}));
jest.mock('@database/manager', () => ({
    getServerDatabaseAndOperator: jest.fn(),
}));
jest.mock('@queries/servers/channel', () => ({
    queryMyChannelSettingsByIds: jest.fn(),
}));

const category = {channels: {fetch: async () => [{id: 'c1'}, {id: 'c2'}]}} as any;
const update = jest.fn(async (fn: (s: any) => void) => fn({}));
const write = jest.fn(async (fn: () => Promise<void>) => fn());

describe('category bulk actions', () => {
    beforeEach(() => {
        jest.clearAllMocks();
        (DatabaseManager.getServerDatabaseAndOperator as jest.Mock).mockReturnValue({database: {write}});
        (queryMyChannelSettingsByIds as jest.Mock).mockReturnValue({fetch: async () => [{notifyProps: {desktop: 'all'}, update}]});
        (markChannelAsRead as jest.Mock).mockResolvedValue({});
        (updateChannelNotifyProps as jest.Mock).mockResolvedValue({notifyProps: {}});
    });

    it('Mark all read views every channel of the category', async () => {
        const res = await markCategoryRead('s', category);
        expect(markChannelAsRead).toHaveBeenCalledWith('s', 'c1', true);
        expect(markChannelAsRead).toHaveBeenCalledWith('s', 'c2', true);
        expect(res).toEqual({count: 2, failed: 0});
    });

    it('Mark all read counts failures', async () => {
        (markChannelAsRead as jest.Mock).mockResolvedValueOnce({error: 'x'});
        expect((await markCategoryRead('s', category)).failed).toBe(1);
    });

    it('All Mute sets mark_unread=mention on every channel', async () => {
        await setCategoryMuted('s', category, true);
        expect(updateChannelNotifyProps).toHaveBeenCalledTimes(2);
        expect(updateChannelNotifyProps).toHaveBeenCalledWith('s', 'c1', {desktop: 'all', mark_unread: 'mention'});
        expect(updateChannelNotifyProps).toHaveBeenCalledWith('s', 'c2', {desktop: 'all', mark_unread: 'mention'});
    });

    it('All Unmute sets mark_unread=all on every channel', async () => {
        await setCategoryMuted('s', category, false);
        expect(updateChannelNotifyProps).toHaveBeenCalledWith('s', 'c1', {desktop: 'all', mark_unread: 'all'});
        expect(updateChannelNotifyProps).toHaveBeenCalledWith('s', 'c2', {desktop: 'all', mark_unread: 'all'});
    });
});
