// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2215 the tree rules against the ONE shared fixture (tree_fixture.json, generated in cloudy-t-infra with the declaration and checked there
// against mm-provision.py): placement, display names, the flat projection's category names, the folder rows with their unread and mention
// roll-up, collapsed folders, and a seven-level tree with its breadcrumb (unlimited nesting is a test, not a claim).

import bundledJson from './chat_tree.json';
import {
    buildTreeRows, movesFromPreferences, parseCollapsed, parseTree, placeDm, placeSlug, toggledCollapsed, treeCategories, treeDisplay, treeFromPreferences,
    PREF_TREE, UNFILED_NODE_ID, type ChatTree, type TreeChannel, type TreeRow,
} from './tree';
import fixture from './tree_fixture.json';

type FxChannel = {name: string; label: string; unread: boolean; mentions: number; dm_username?: string};

const TREE = fixture.tree as unknown as ChatTree;
const SEVEN = fixture.seven_level.tree as unknown as ChatTree;

const asChannels = (list: FxChannel[]): Array<TreeChannel<string>> => list.map((c) => ({
    id: `id-${c.name}`, name: c.name, label: c.label, unread: c.unread, mentions: c.mentions, dmUsername: c.dm_username, channel: c.name,
}));

const shape = (rows: Array<TreeRow<string>>) => rows.map((r) => (r.kind === 'folder' ? {
    kind: r.kind,
    node: r.nodeId,
    label: r.label,
    depth: r.depth,
    indent: r.indent,
    breadcrumb: r.breadcrumb,
    collapsed: r.collapsed,
    unread: r.unread,
    mentions: r.mentions,
    count: r.count,
} : {kind: r.kind, node: r.nodeId, name: r.name, depth: r.depth, indent: r.indent}));

describe('c3_tree: the tree rules equal the shared fixture', () => {
    it('the bundled tree is the declared tree of the fixture', () => {
        const {_comment, ...bundled} = bundledJson as Record<string, unknown>;
        expect(_comment).toContain('GENERATED');
        expect(bundled).toEqual(fixture.tree);
    });

    it('projects one category per node with members, in tree order', () => {
        expect(treeCategories(TREE)).toEqual(fixture.categories);
        expect(treeCategories(SEVEN)).toEqual(fixture.seven_level.categories);
    });

    it('places and titles every case as the provisioner does', () => {
        for (const c of fixture.cases) {
            const hit = placeSlug(c.slug, TREE);
            expect([c.slug, hit ? hit.path.map((n) => n.id) : null]).toEqual([c.slug, c.path]);
            expect([c.slug, treeDisplay(c.slug, TREE, (c as {label?: string}).label)]).toEqual([c.slug, c.display]);
        }
        for (const c of fixture.seven_level.cases) {
            const hit = placeSlug(c.slug, SEVEN);
            expect([c.slug, hit ? hit.path.map((n) => n.id) : null]).toEqual([c.slug, c.path]);
            expect([c.slug, treeDisplay(c.slug, SEVEN)]).toEqual([c.slug, c.display]);
        }
    });

    it('places a direct message by the other user', () => {
        for (const d of fixture.dms) {
            const hit = placeDm(d.dm_username, TREE);
            expect([d.dm_username, hit ? hit.path.map((n) => n.id) : null]).toEqual([d.dm_username, d.path]);
        }
    });

    it('draws the folder rows with the unread and mention roll-up', () => {
        expect(shape(buildTreeRows(TREE, asChannels(fixture.rollup.channels), new Set(fixture.rollup.collapsed)))).toEqual(fixture.rollup.rows);
    });

    it('a collapsed folder hides everything below it and still shows the sum of what is below', () => {
        const rows = buildTreeRows(TREE, asChannels(fixture.rollup_collapsed.channels), new Set(fixture.rollup_collapsed.collapsed));
        expect(shape(rows)).toEqual(fixture.rollup_collapsed.rows);
        const obsv = rows.find((r) => r.kind === 'folder' && r.nodeId === 'c3-obsv');
        expect(obsv).toMatchObject({collapsed: true, unread: true, mentions: 2});
    });

    it('nests seven levels: indentation stops at the budget and the deeper folder shows its breadcrumb', () => {
        expect(shape(buildTreeRows(SEVEN, asChannels(fixture.seven_level.channels), new Set()))).toEqual(fixture.seven_level.rows);
        expect(shape(buildTreeRows(SEVEN, asChannels(fixture.seven_level.channels), new Set(['l3'])))).toEqual(fixture.seven_level.rows_collapsed_l3);
        const deepest = buildTreeRows(SEVEN, asChannels(fixture.seven_level.channels), new Set()).find((r) => r.kind === 'folder' && r.nodeId === 'l7');
        expect(deepest).toMatchObject({depth: 6, indent: fixture.indent_budget, breadcrumb: 'L6 / L7'});
    });

    it('nothing is hidden: a channel no rule places is drawn under UNFILED, a direct message stays in the folder it came from', () => {
        const rows = buildTreeRows(TREE, [
            {id: 'a', name: 'zz-nobody', label: 'zz', unread: true, mentions: 1, channel: 'a'},
            {id: 'b', name: 'u1__u9', label: 'someone', unread: false, mentions: 0, fallbackNodeId: 'agents', channel: 'b'},
        ], new Set());
        expect(rows.map((r) => [r.kind, r.nodeId])).toEqual([['folder', 'agents'], ['channel', 'agents'], ['folder', UNFILED_NODE_ID], ['channel', UNFILED_NODE_ID]]);
        expect(rows[2]).toMatchObject({label: 'UNFILED', unread: true, mentions: 1});
    });
});

describe('c3_tree: the live tree and the collapsed folders come from preferences', () => {
    const text = JSON.stringify(TREE);

    it('reads the tree from one value or from its parts', () => {
        expect(treeFromPreferences([{name: PREF_TREE, value: text}])).toEqual(TREE);
        const parts = [text.slice(0, 700), text.slice(700, 1400), text.slice(1400)];
        const prefs = [{name: PREF_TREE, value: JSON.stringify({v: 1, parts: 3, sha256: 'x'})}, ...parts.map((p, i) => ({name: `${PREF_TREE}.${i + 1}`, value: p}))];
        expect(treeFromPreferences(prefs)).toEqual(TREE);
    });

    it('an absent, incomplete or broken tree is no tree (the sidebar stays flat, nothing is lost)', () => {
        expect(treeFromPreferences([])).toBeNull();
        expect(treeFromPreferences([{name: PREF_TREE, value: JSON.stringify({v: 1, parts: 2})}, {name: `${PREF_TREE}.1`, value: text}])).toBeNull();
        expect(treeFromPreferences([{name: PREF_TREE, value: '{"nodes": [{"label": "no id"}]}'}])).toBeNull();
        expect(parseTree('not json')).toBeNull();
    });

    it('toggles a folder in a stable value', () => {
        const once = toggledCollapsed(new Set(['b']), 'a');
        expect(once).toBe('["a","b"]');
        expect(parseCollapsed(once)).toEqual(new Set(['a', 'b']));
        expect(toggledCollapsed(parseCollapsed(once), 'a')).toBe('["b"]');
        expect(parseCollapsed('broken')).toEqual(new Set());
    });
});

describe('c3_tree: the moved channels come from preferences', () => {
    it('reads one preference per channel and drops the reset ones', () => {
        const prefs = [{name: 'mv.c1', value: 'agents'}, {name: 'mv.c2', value: '-'}, {name: 'tree_collapsed', value: '[]'}];
        expect([...movesFromPreferences(prefs)]).toEqual([['c1', 'agents']]);
    });
});
