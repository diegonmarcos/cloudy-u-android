// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2215 the sidebar glue: only the categories of the tree's flat projection (and the C3-BOT group category) become the tree, drawn at
// the place of the first of them; Favorites, the direct messages and every category the user made stay as they are; nothing is dropped.

import {flattenCategories, type CategoryData} from '@screens/home/channel_list/categories_list/categories/helpers/flatten_categories';
import TestHelper from '@test/test_helper';

import {applyTree} from './sidebar';
import fixture from './tree_fixture.json';

import type {ChatTree} from './tree';

const TREE = fixture.tree as unknown as ChatTree;

const cat = (displayName: string, type: string, channels: Array<{name: string; type?: string; unread?: boolean; mentions?: number}>): CategoryData => {
    const models = channels.map((c) => TestHelper.fakeChannelModel({id: `id-${c.name}`, name: c.name, displayName: c.name, type: (c.type || 'O') as ChannelType}));
    return {
        category: TestHelper.fakeCategoryModel({id: `cat-${displayName}`, displayName, type: type as CategoryType}),
        sortedChannels: models,
        unreadIds: new Set(channels.filter((c) => c.unread).map((c) => `id-${c.name}`)),
        allUnreadChannels: models.filter((m, i) => channels[i].unread),
        mentionCounts: new Map(channels.map((c) => [`id-${c.name}`, c.mentions || 0])),
    };
};

describe('c3_tree sidebar', () => {
    const data = [
        cat('Favorites', 'favorites', [{name: 'my-fav'}]),
        cat('C3-OBSV / ALERTS', 'custom', [{name: 'c3-obsv-alerts-critical', unread: true, mentions: 2}]),
        cat('Mine', 'custom', [{name: 'my-notes'}]),
        cat('C3-STORES', 'custom', [{name: 'c3-stores-2-build-gha'}, {name: 'c3-stores-1-src-commits', unread: true}]),
        cat('AGENTS', 'custom', [{name: 'agent-claude-group'}, {name: 'u1__u2', type: 'D', mentions: 1}]),
        cat('Direct Messages', 'direct_messages', [{name: 'u1__u3', type: 'D'}]),
    ];

    it('replaces only the projection categories, at the place of the first one', () => {
        const {rest, tree} = applyTree(data, TREE, new Set());
        expect(rest.map((c) => c.category.displayName)).toEqual(['Favorites', 'Mine', 'Direct Messages']);
        expect(tree?.index).toBe(1);
        const items = flattenCategories(rest, false, tree);
        const kindOf = (i: typeof items[number]) => {
            if (i.type === 'folder') {
                return `F:${i.nodeId}:${i.depth}`;
            }
            if (i.type === 'channel') {
                return `C:${i.channel.name}:${i.depth || 0}`;
            }
            if (i.type === 'header') {
                return `H:${i.category.displayName}`;
            }
            return i.type;
        };
        const kinds = items.map(kindOf);
        expect(kinds).toEqual([
            'H:Favorites', 'C:my-fav:0',
            'F:agents:0', 'C:agent-claude-group:1', 'C:u1__u2:1',
            'F:c3:0', 'F:c3-obsv:1', 'F:c3-obsv-alerts:2', 'C:c3-obsv-alerts-critical:3',
            'F:c3-stores:1', 'C:c3-stores-1-src-commits:2', 'C:c3-stores-2-build-gha:2',
            'H:Mine', 'C:my-notes:0',
            'H:Direct Messages', 'C:u1__u3:0',
        ]);
        expect(items.find((i) => i.type === 'folder' && i.nodeId === 'c3')).toMatchObject({unread: true, mentions: 2, count: 3});
        expect(items.find((i) => i.type === 'folder' && i.nodeId === 'agents')).toMatchObject({mentions: 1, count: 2});
    });

    it('every channel of the input is still drawn (no channel lost by the tree)', () => {
        const {rest, tree} = applyTree(data, TREE, new Set());
        const drawn = flattenCategories(rest, false, tree).filter((i) => i.type === 'channel').map((i) => (i.type === 'channel' ? i.channelId : '')).sort();
        expect(drawn).toEqual(data.flatMap((d) => d.sortedChannels.map((c) => c.id)).sort());
    });

    it('draws a moved channel in its new folder; a starred one stays in Favorites', () => {
        const moves = new Map([['id-my-notes', 'c3-stores'], ['id-c3-stores-2-build-gha', 'agents'], ['id-my-fav', 'agents'], ['id-c3-stores-1-src-commits', 'gone']]);
        const {rest, tree} = applyTree(data, TREE, new Set(), moves);
        const items = flattenCategories(rest, false, tree);
        const names = items.map((i) => (i.type === 'channel' ? i.channel.name : ''));
        const folder = (id: string) => items.find((i) => i.type === 'folder' && i.nodeId === id);
        expect(folder('c3-stores')).toMatchObject({count: 2, channelIds: expect.arrayContaining(['id-my-notes', 'id-c3-stores-1-src-commits'])});
        expect(folder('agents')).toMatchObject({count: 3});
        expect(rest.find((c) => c.category.displayName === 'Mine')?.sortedChannels).toEqual([]);
        expect(names.filter(Boolean).sort()).toEqual(data.flatMap((d) => d.sortedChannels.map((c) => c.name)).sort());
        expect(rest[0].sortedChannels.map((c) => c.name)).toEqual(['my-fav']);
    });

    it('a collapsed folder hides its channels and keeps the roll-up', () => {
        const {rest, tree} = applyTree(data, TREE, new Set(['c3']));
        const items = flattenCategories(rest, false, tree);
        expect(items.some((i) => i.type === 'channel' && i.channel.name.startsWith('c3-'))).toBe(false);
        expect(items.find((i) => i.type === 'folder' && i.nodeId === 'c3')).toMatchObject({collapsed: true, unread: true, mentions: 2});
    });

    it('without a tree the sidebar is the flat list it was', () => {
        expect(applyTree(data, null, new Set())).toEqual({rest: data});
        expect(flattenCategories(data, false).filter((i) => i.type === 'header').length).toBe(6);
    });

    it('a folder counts the unread messages below it, also of the channels the Unreads section took, and knows its channels', () => {
        const stores = cat('C3-STORES', 'custom', [{name: 'c3-stores-2-build-gha'}]);
        const commits = cat('x', 'custom', [{name: 'c3-stores-1-src-commits', unread: true}]).sortedChannels;
        const {tree} = applyTree([{...stores, movedUp: commits, unreadCounts: new Map([['id-c3-stores-1-src-commits', 4]])}], TREE, new Set());
        const folder = tree?.items.find((i) => i.type === 'folder' && i.nodeId === 'c3');
        expect(folder).toMatchObject({unreadCount: 4, count: 2, channelIds: ['id-c3-stores-2-build-gha', 'id-c3-stores-1-src-commits']});
        expect(tree?.items.filter((i) => i.type === 'channel').map((i) => (i.type === 'channel' ? i.channelId : ''))).toEqual(['id-c3-stores-2-build-gha']);
    });
});
