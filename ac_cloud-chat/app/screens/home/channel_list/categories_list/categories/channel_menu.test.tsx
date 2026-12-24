// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {Preferences} from '@constants';
import DatabaseManager from '@database/manager';
import {queryPreferencesByCategoryAndName} from '@queries/servers/preference';
import {getCurrentTeam} from '@queries/servers/team';
import {bottomSheet} from '@screens/navigation';

import {openChannelMenu} from './channel_menu';

import type {ServerDatabase} from '@typings/database/database';
import type ChannelModel from '@typings/database/models/servers/channel';
import type TeamModel from '@typings/database/models/servers/team';
import type {IntlShape} from 'react-intl';

jest.mock('@queries/servers/preference', () => ({queryPreferencesByCategoryAndName: jest.fn()}));
jest.mock('@actions/remote/category', () => ({toggleFavoriteChannel: jest.fn()}));
jest.mock('@actions/remote/channel', () => ({markChannelAsRead: jest.fn(), toggleMuteChannel: jest.fn()}));
jest.mock('@queries/servers/channel', () => ({getMyChannel: jest.fn()}));
jest.mock('@queries/servers/team', () => ({getCurrentTeam: jest.fn()}));
jest.mock('@screens/navigation', () => ({bottomSheet: jest.fn(), dismissBottomSheet: jest.fn()}));

const intl = {formatMessage: ({defaultMessage}: {defaultMessage: string}) => defaultMessage} as unknown as IntlShape;

const channel = {id: 'c1', name: 'commits', displayName: 'Commits'} as unknown as ChannelModel;

type Item = {props: {children: [unknown, {props: {children: string}}]}};

const textOf = (e: Item) => e.props.children[1].props.children;

const items = async (feeds: string, isMuted: boolean) => {
    const prefs = [{name: 'channel_feeds', value: feeds}];
    jest.mocked(queryPreferencesByCategoryAndName).mockReturnValue({fetch: () => Promise.resolve(prefs)} as unknown as ReturnType<typeof queryPreferencesByCategoryAndName>);
    jest.mocked(getCurrentTeam).mockResolvedValue({name: 'team'} as unknown as TeamModel);
    await openChannelMenu('https://chat.test', channel, isMuted, intl, Preferences.THEMES.denim);
    const {renderContent} = jest.mocked(bottomSheet).mock.calls.at(-1)![0];
    const sheet = renderContent() as unknown as {props: {children: [unknown, unknown, {props: {children: Item[]}}]}};
    return sheet.props.children[2].props.children.map(textOf);
};

describe('channel long-press menu', () => {
    beforeAll(() => {
        DatabaseManager.serverDatabases['https://chat.test'] = {database: {}} as unknown as ServerDatabase;
    });

    it('offers mark as read, mute, copy link, copy RSS 1, star and details', async () => {
        expect(await items('{"v":1,"feeds":{"commits":["https://a.atom"]}}', false)).toEqual(['Mark as read', 'Mute', 'Copy link', 'Copy RSS 1', 'Star', 'Details']);
    });

    it('offers Unmute on a muted channel and no RSS entry without a feed', async () => {
        expect(await items('{"v":1,"feeds":{}}', true)).toEqual(['Mark as read', 'Unmute', 'Copy link', 'Star', 'Details']);
    });
});
