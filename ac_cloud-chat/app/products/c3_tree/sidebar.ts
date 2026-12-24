// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2215 the sidebar glue of the channel tree (pure: categories in, rows out). The categories of the server's flat projection (named
// by the tree, C3-INFRA / HOSTS ...; the Cloud Chat group category of C3-BOT too) are replaced by ONE nested tree at the place of the
// first of them; Favorites, Unreads, direct messages and every category the user made stay exactly as they are.

import {buildTreeRows, treeCategories, type ChatTree, type TreeChannel} from './tree';

import type {CategoryData, FlattenedItem, TreeInsert} from '@screens/home/channel_list/categories_list/categories/helpers/flatten_categories';
import type ChannelModel from '@typings/database/models/servers/channel';

const DM_TYPES = new Set(['D', 'G']);

/** The categories that are not the tree's, and the tree's rows with the index they are drawn at; null tree = the flat list, unchanged. */
export function applyTree(categoriesData: CategoryData[], tree: ChatTree | null, collapsed: Set<string>): {rest: CategoryData[]; tree?: TreeInsert} {
    if (!tree) {
        return {rest: categoriesData};
    }
    const nodeOfCategory = new Map(treeCategories(tree).map(([nodeId, name]) => [name, nodeId]));
    const rest: CategoryData[] = [];
    const channels: Array<TreeChannel<{model: ChannelModel; categoryId: string; categoryType: string}>> = [];
    const seen = new Set<string>();
    let index = -1;
    for (const catData of categoriesData) {
        const nodeId = catData.category.type === 'custom' ? nodeOfCategory.get(catData.category.displayName) : undefined;
        if (!nodeId) {
            rest.push(catData);
            continue;
        }
        if (index < 0) {
            index = rest.length;
        }
        const movedUp = new Set((catData.movedUp || []).map((c) => c.id));
        for (const ch of [...catData.sortedChannels, ...(catData.movedUp || [])]) {
            if (seen.has(ch.id)) {
                continue;
            }
            seen.add(ch.id);
            channels.push({
                id: ch.id,
                name: ch.name,
                label: ch.displayName || ch.name,
                unread: catData.unreadIds.has(ch.id),
                mentions: catData.mentionCounts?.get(ch.id) || 0,
                unreadCount: catData.unreadCounts?.get(ch.id) || 0,
                hidden: movedUp.has(ch.id),
                fallbackNodeId: DM_TYPES.has(ch.type) ? nodeId : undefined,
                channel: {model: ch, categoryId: catData.category.id, categoryType: catData.category.type},
            });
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
