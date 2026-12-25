// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2321 the long-press sheet of a channel row: every action it offered before stays (parity), in groups, with the state shown;
// move to folder writes the user's own folder of the channel, leave asks first.

import {act, fireEvent, render, waitFor} from '@testing-library/react-native';

import {savePreference} from '@actions/remote/preference';
import {confirmLeaveChannel} from '@components/channel_actions/leave_channel_label/confirm_leave';
import {Preferences} from '@constants';
import DatabaseManager from '@database/manager';
import {getIsChannelFavorited} from '@queries/servers/categories';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {getCurrentTeam} from '@queries/servers/team';
import {bottomSheet} from '@screens/navigation';

import {openChannelMenu} from './channel_menu';

import type {ServerDatabase} from '@typings/database/database';
import type ChannelModel from '@typings/database/models/servers/channel';
import type TeamModel from '@typings/database/models/servers/team';
import type {ReactElement} from 'react';
import type {IntlShape} from 'react-intl';

jest.mock('@queries/servers/preference', () => ({queryPreferencesByCategoryAndName: jest.fn()}));
jest.mock('@actions/remote/category', () => ({toggleFavoriteChannel: jest.fn()}));
jest.mock('@actions/remote/channel', () => ({markChannelAsRead: jest.fn(), toggleMuteChannel: jest.fn()}));
jest.mock('@actions/remote/preference', () => ({savePreference: jest.fn()}));
jest.mock('@components/channel_actions/leave_channel_label/confirm_leave', () => ({confirmLeaveChannel: jest.fn()}));
jest.mock('@queries/servers/categories', () => ({getIsChannelFavorited: jest.fn()}));
jest.mock('@queries/servers/channel', () => ({getMyChannel: jest.fn()}));
jest.mock('@queries/servers/system', () => ({getCurrentUserId: jest.fn(() => Promise.resolve('me'))}));
jest.mock('@queries/servers/team', () => ({getCurrentTeam: jest.fn()}));
jest.mock('@queries/servers/user', () => ({getCurrentUser: jest.fn()}));
jest.mock('@screens/navigation', () => ({bottomSheet: jest.fn(), dismissBottomSheet: jest.fn()}));

const intl = {
    formatMessage: ({defaultMessage}: {defaultMessage: string}, values?: {folder?: string}) => defaultMessage.replace('{folder}', values?.folder || ''),
} as unknown as IntlShape;

const channel = {id: 'c1', name: 'c3-stores-2-build-gha', displayName: 'C3-Stores: 2-Build-GHA', type: 'O'} as unknown as ChannelModel;

const lastSheet = () => render(jest.mocked(bottomSheet).mock.calls.at(-1)![0].renderContent() as ReactElement);

const open = async (feeds: string, isMuted: boolean, starred = false) => {
    const prefs = [{name: 'channel_feeds', value: feeds}];
    jest.mocked(queryPreferencesByCategoryAndName).mockReturnValue({fetch: () => Promise.resolve(prefs)} as unknown as ReturnType<typeof queryPreferencesByCategoryAndName>);
    jest.mocked(getCurrentTeam).mockResolvedValue({id: 't1', name: 'team'} as unknown as TeamModel);
    jest.mocked(getIsChannelFavorited).mockResolvedValue(starred);
    await openChannelMenu('https://chat.test', channel, isMuted, intl, Preferences.THEMES.denim);
    return lastSheet();
};

const actions = (sheet: ReturnType<typeof render>) => sheet.getAllByTestId(/^channel_menu\./).
    map((e) => String(e.props.testID).slice('channel_menu.'.length)).
    filter((id, i, all) => !['stats', 'subtitle', 'state'].includes(id) && all.indexOf(id) === i);

const FEEDS = '{"v":1,"feeds":{"c3-stores-2-build-gha":["https://rss.test/ci_gha"]}}';

describe('channel long-press menu', () => {
    beforeAll(() => {
        DatabaseManager.serverDatabases['https://chat.test'] = {database: {}} as unknown as ServerDatabase;
    });

    it('keeps every action it had and adds move to folder and leave, in groups', async () => {
        const sheet = await open(FEEDS, false);
        expect(actions(sheet)).toEqual(['mark_read', 'mute', 'star', 'move_folder', 'copy_url', 'copy_rss', 'details', 'leave']);
        for (const label of ['Mark as read', 'Mute', 'Star', 'Move to folder', 'Copy link', 'Copy RSS 1', 'Details', 'Leave channel']) {
            expect(sheet.getByText(label)).toBeTruthy();
        }
        for (const label of ['unread', 'posts 24h', 'errors 24h', 'last post', 'public', 'read', 'notifications on']) {
            expect(sheet.getByText(label)).toBeTruthy();
        }
    });

    it('shows the muted and starred state, and no RSS entry without a feed', async () => {
        const sheet = await open('{"v":1,"feeds":{}}', true, true);
        expect(actions(sheet)).toEqual(['mark_read', 'mute', 'star', 'move_folder', 'copy_url', 'details', 'leave']);
        for (const label of ['Unmute', 'Unstar', 'muted', 'starred']) {
            expect(sheet.getByText(label)).toBeTruthy();
        }
    });

    it('asks before leaving', async () => {
        const sheet = await open(FEEDS, false);
        await act(async () => fireEvent.press(sheet.getByTestId('channel_menu.leave')));
        expect(confirmLeaveChannel).toHaveBeenCalledWith(intl, 'https://chat.test', 'c1', 'O', 'C3-Stores: 2-Build-GHA', expect.any(Function));
    });

    it('moves the channel to the chosen folder of the tree', async () => {
        const sheet = await open(FEEDS, false);
        await act(async () => fireEvent.press(sheet.getByTestId('channel_menu.move_folder')));
        const picker = lastSheet();
        expect(picker.getByTestId('channel_menu.folder_declared')).toBeTruthy();
        await act(async () => fireEvent.press(picker.getByTestId('channel_menu.folder_agents')));
        await waitFor(() => expect(savePreference).toHaveBeenCalledWith('https://chat.test', [{category: 'cloud_chat', name: 'mv.c1', user_id: 'me', value: 'agents'}]));
    });
});
