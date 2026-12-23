// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {channelDescription, channelFeeds, channelGroup, channelUrl} from './info';

const tree = {nodes: [{id: 'c3', label: 'C3', children: [{id: 's', label: 'C3-STORES', members: [{prefix: 'c3-stores-'}]}]}]};
const value = JSON.stringify({v: 1, feeds: {commits: ['https://a.atom', 'https://b.atom']}});

describe('c3 channel info', () => {
    it('reads the feeds preference, whole or split', () => {
        expect(channelFeeds([{name: 'channel_feeds', value}], 'commits')).toEqual(['https://a.atom', 'https://b.atom']);
        const split = [
            {name: 'channel_feeds', value: '{"v":1,"parts":2}'},
            {name: 'channel_feeds.1', value: value.slice(0, 20)},
            {name: 'channel_feeds.2', value: value.slice(20)},
        ];
        expect(channelFeeds(split, 'commits')).toHaveLength(2);
        expect(channelFeeds(split.slice(0, 2), 'commits')).toEqual([]);
        expect(channelFeeds([], 'commits')).toEqual([]);
    });

    it('gives the group path, the link and the description without marker lines', () => {
        expect(channelGroup(tree, 'c3-stores-1-src')).toBe('C3 / C3-STORES');
        expect(channelGroup(tree, 'town-square')).toBe('');
        expect(channelUrl('https://chat.test', 'team', 'x')).toBe('https://chat.test/team/channels/x');
        expect(channelDescription('Commits.\ncloud-chat-group:{}')).toBe('Commits.');
    });
});
