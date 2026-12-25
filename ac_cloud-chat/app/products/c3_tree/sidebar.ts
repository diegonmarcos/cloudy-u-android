// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2215 the sidebar glue of the channel tree (pure: categories in, rows out). The categories of the server's flat projection (named
// by the tree, C3-INFRA / HOSTS ...; the Cloud Chat group category of C3-BOT too) are replaced by ONE nested tree at the place of the
// first of them; Favorites, Unreads, direct messages and every category the user made stay exactly as they are, except for a channel
// the user moved to a folder (#2321): it is drawn there (a starred one stays in Favorites).

import {buildTreeRows, treeCategories, treePaths, type ChatTree, type TreeChannel} from './tree';

import type {CategoryData, FlattenedItem, TreeInsert} from '@screens/home/channel_list/categories_list/categories/helpers/flatten_categories';
import type ChannelModel from '@typings/database/models/servers/channel';

const DM_TYPES = new Set(['D', 'G']);

/** The categories that are not the tree's, and the tree's rows with the index they are drawn at; null tree = the flat list, unchanged. */
export function applyTree(categoriesData: CategoryData[], tree: ChatTree | null, collapsed: Set<string>, moves = new Map<string, string>()): {rest: CategoryData[]; tree?: TreeInsert} {
    if (!tree) {
        return {rest: categoriesData};
    }
    const nodeOfCategory = new Map(treeCategories(tree).map(([nodeId, name]) => [name, nodeId]));
    const rest: CategoryData[] = [];
    const channels: Array<TreeChannel<{model: ChannelModel; categoryId: string; categoryType: string}>> = [];
    const seen = new Set<string>();
    let index = -1;
    const nodes = new Set(treePaths(tree.nodes).map((p) => p[p.length - 1].id));
    const isMoved = (ch: ChannelModel) => nodes.has(moves.get(ch.id) || '');
    const add = (ch: ChannelModel, catData: CategoryData, hidden: boolean, nodeId?: string) => {
        if (seen.has(ch.id)) {
            return;
        }
        seen.add(ch.id);
        channels.push({
            id: ch.id,
            name: ch.name,
            label: ch.displayName || ch.name,
            unread: catData.unreadIds.has(ch.id),
            mentions: catData.mentionCounts?.get(ch.id) || 0,
            unreadCount: catData.unreadCounts?.get(ch.id) || 0,
            hidden,
            fallbackNodeId: DM_TYPES.has(ch.type) ? nodeId : undefined,
            moveTo: moves.get(ch.id),
            channel: {model: ch, categoryId: catData.category.id, categoryType: catData.category.type},
        });
    };
    for (const catData of categoriesData) {
        const nodeId = catData.category.type === 'custom' ? nodeOfCategory.get(catData.category.displayName) : undefined;
        if (!nodeId) {
            const out = catData.category.type === 'favorites' ? [] : [...catData.sortedChannels, ...(catData.movedUp || [])].filter(isMoved);
            if (!out.length) {
                rest.push(catData);
                continue;
            }
            const movedUp = new Set((catData.movedUp || []).map((c) => c.id));
            out.forEach((ch) => add(ch, catData, movedUp.has(ch.id)));
            const kept = catData.sortedChannels.filter((ch) => !isMoved(ch));
            if (kept.length || catData.category.type !== 'channels') {
                rest.push({...catData, sortedChannels: kept, movedUp: catData.movedUp?.filter((ch) => !isMoved(ch))});
            }
            continue;
        }
        if (index < 0) {
            index = rest.length;
        }
        const movedUp = new Set((catData.movedUp || []).map((c) => c.id));
        for (const ch of [...catData.sortedChannels, ...(catData.movedUp || [])]) {
            add(ch, catData, movedUp.has(ch.id), nodeId);
        }
    }
    if (index < 0) {
        return {rest: categoriesData};
    }
    const items: FlattenedItem[] = buildTreeRows(tree, channels, collapsed).map((r) => (r.kind === 'folder' ? {
        type: 'folder',
        nodeId: r.nodeId,
        label: r.label,
        depth: r.depth,
        indent: r.indent,
        breadcrumb: r.breadcrumb,
        collapsed: r.collapsed,
        unread: r.unread,
        mentions: r.mentions,
        count: r.count,
        unreadCount: r.unreadCount,
        channelIds: r.channelIds,
    } : {
        type: 'channel',
        categoryId: r.channel.categoryId,
        categoryType: r.channel.categoryType,
        channelId: r.channelId,
        channel: r.channel.model,
        depth: r.depth,
        indent: r.indent,
    }));
    return {rest, tree: {index, items}};
}
