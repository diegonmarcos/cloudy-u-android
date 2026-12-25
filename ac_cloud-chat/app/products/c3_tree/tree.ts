// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// Cloud Chat channel tree (#2215): the pure part (the c3_groups pattern: nothing here touches the database or the network).
// Mattermost categories are flat, so the tree is a declaration (cloudy-t-infra notify-policy.json#chat_tree): membership by slug (the
// member rule with the longest matching prefix, plus suffix, wins), nesting by the tree, no depth constant anywhere. The server keeps a
// flat projection (one category per node with members, named by its label path below the top-level folder); this module turns the
// channels of those categories back into the nested rows the sidebar draws. Same rules as mm-provision.py and the shared fixture
// (tree_fixture.json, generated with the declaration): a test fails when any of the three drifts.

export const PREF_CATEGORY = 'cloud_chat';
export const PREF_TREE = 'channel_tree';
export const PREF_COLLAPSED = 'tree_collapsed';
export const PREF_MOVE = 'mv.';
export const UNFILED_NODE_ID = '__unfiled__';

/** Rows deeper than this are not indented further; a folder below it shows its breadcrumb instead. */
export const INDENT_BUDGET = 5;

export type TreeRule = {
    prefix?: string;
    suffix?: string;
    display?: string;
    order?: 'slug' | 'label';
    upper?: string[];
    source?: string;
    dm_username?: string;
    dm_username_prefix?: string;
    key?: string;
    label?: string;
};

export type TreeNode = {id: string; label: string; children?: TreeNode[]; members?: TreeRule[]};

export type ChatTree = {
    version?: number;
    separator?: string;
    nodes: TreeNode[];
    unfiled?: {id: string; label: string};
    outside?: string[];
    projection?: {category_name?: string; category_max_len?: number};
};

export type Placement = {path: TreeNode[]; rule: TreeRule};

const isObj = (x: unknown): x is Record<string, unknown> => Boolean(x) && typeof x === 'object' && !Array.isArray(x);

function validNodes(nodes: unknown): nodes is TreeNode[] {
    return Array.isArray(nodes) && nodes.every((n) => isObj(n) && typeof n.id === 'string' && n.id !== '' && typeof n.label === 'string' &&
        (n.children === undefined || validNodes(n.children)) && (n.members === undefined || Array.isArray(n.members)));
}

/** A tree from its JSON text, or null when the text is not a tree (a broken value is no tree: the sidebar stays flat). */
export function parseTree(text?: string | null): ChatTree | null {
    if (!text) {
        return null;
    }
    try {
        const t = JSON.parse(text);
        return isObj(t) && validNodes(t.nodes) ? (t as ChatTree) : null;
    } catch {
        return null;
    }
}

/** The live tree of the cloud_chat/channel_tree preference: the value itself, or its head {"parts": n} and the parts channel_tree.1..n
 *  joined in order (the server splits a value over its length limit). Null when absent, incomplete or not a tree. */
export function treeFromPreferences(prefs: Array<{name: string; value: string}>): ChatTree | null {
    const byName = new Map(prefs.map((p) => [p.name, p.value]));
    const head = byName.get(PREF_TREE);
    if (!head) {
        return null;
    }
    let parts: number | undefined;
    try {
        const h = JSON.parse(head);
        parts = isObj(h) && typeof h.parts === 'number' ? h.parts : undefined;
    } catch {
        return null;
    }
    if (parts === undefined) {
        return parseTree(head);
    }
    const chunks: string[] = [];
    for (let i = 1; i <= parts; i++) {
        const c = byName.get(`${PREF_TREE}.${i}`);
        if (c === undefined) {
            return null;
        }
        chunks.push(c);
    }
    return parseTree(chunks.join(''));
}

/** Every node as its path of nodes, depth first, in declared order. */
export function treePaths(nodes: TreeNode[] | undefined, path: TreeNode[] = []): TreeNode[][] {
    const out: TreeNode[][] = [];
    for (const n of nodes || []) {
        const p = [...path, n];
        out.push(p);
        out.push(...treePaths(n.children, p));
    }
    return out;
}

/** The node path and rule of a channel slug; null when no rule matches or two rules tie (UNFILED). */
export function placeSlug(slug: string, tree: ChatTree): Placement | null {
    let best: Placement | null = null;
    let key = -1;
    let tie = false;
    for (const p of treePaths(tree.nodes)) {
        for (const r of p[p.length - 1].members || []) {
            const pre = r.prefix;
            const suf = r.suffix || '';
            if (pre === undefined || !slug.startsWith(pre) || !slug.endsWith(suf) || slug.length <= pre.length + suf.length) {
                continue;
            }
            const k = pre.length + suf.length;
            if (k > key) {
                best = {path: p, rule: r};
                key = k;
                tie = false;
            } else if (k === key) {
                tie = true;
            }
        }
    }
    return tie ? null : best;
}

/** The node of a direct message, by the other user's username (dm_username exact, dm_username_prefix); null when no rule names it. */
export function placeDm(username: string, tree: ChatTree): Placement | null {
    let best: Placement | null = null;
    let key = -1;
    for (const p of treePaths(tree.nodes)) {
        for (const r of p[p.length - 1].members || []) {
            if (r.dm_username === username && username.length > key) {
                best = {path: p, rule: r};
                key = username.length;
            } else if (r.dm_username_prefix && username.startsWith(r.dm_username_prefix) && r.dm_username_prefix.length > key) {
                best = {path: p, rule: r};
                key = r.dm_username_prefix.length;
            }
        }
    }
    return best;
}

/** [node id, Mattermost category name] of every node with members, in tree order: the label path without the top-level folder (the
 *  folder itself when top-level), joined by the separator; over the length limit leading segments are dropped, a clash is numbered. */
export function treeCategories(tree: ChatTree): Array<[string, string]> {
    const sep = tree.separator || ' / ';
    const mx = tree.projection?.category_max_len || 64;
    const out: Array<[string, string]> = [];
    const used = new Set<string>();
    for (const p of treePaths(tree.nodes)) {
        if (!p[p.length - 1].members?.length) {
            continue;
        }
        let labels = p.map((n) => n.label);
        labels = labels.length > 1 ? labels.slice(1) : labels;
        while (labels.join(sep).length > mx && labels.length > 1) {
            labels = labels.slice(1);
        }
        let name = labels.join(sep).slice(0, mx);
        for (let n = 2; used.has(name.toLowerCase()); n++) {
            name = `${labels.join(sep).slice(0, mx - 4)} ~${n}`;
        }
        used.add(name.toLowerCase());
        out.push([p[p.length - 1].id, name]);
    }
    return out;
}

function capitalFirstWord(rest: string, upper: string[] = []): string {
    const parts = rest.split('-');
    for (let i = 0; i < parts.length; i++) {
        if ((/^\d+$/).test(parts[i])) {
            continue;
        }
        parts[i] = upper.includes(parts[i]) ? parts[i].toUpperCase() : parts[i].slice(0, 1).toUpperCase() + parts[i].slice(1);
        break;
    }
    return parts.join('-');
}

/** The declared display name of a slug ({rest}, {Rest}, {label}; upper words in capitals), or null when the tree does not place it. */
export function treeDisplay(slug: string, tree: ChatTree, label?: string): string | null {
    const hit = placeSlug(slug, tree);
    if (!hit || hit.rule.prefix === undefined) {
        return null;
    }
    const r = hit.rule;
    const rest = slug.slice(r.prefix!.length, slug.length - (r.suffix || '').length);
    return (r.display || '{rest}').
        replace('{Rest}', capitalFirstWord(rest, r.upper)).
        replace('{rest}', rest).
        replace('{label}', label || rest).
        slice(0, 64);
}

// ── the rows ──────────────────────────────────────────────────────────────────────────────────────────────────────────────────

export type TreeChannel<C> = {
    id: string;
    name: string; // the slug
    label: string; // what the sidebar shows (sorting)
    unread: boolean;
    mentions: number;
    dmUsername?: string; // the other user of a direct message (placeDm)
    fallbackNodeId?: string; // a direct message no rule names stays in the folder of the category it came from
    unreadCount?: number; // unread messages, summed into every folder above the channel
    hidden?: boolean; // drawn elsewhere (the Unreads section): counted by its folders, not listed in them
    moveTo?: string; // the folder the user moved it to (movesFromPreferences); it wins over the declared one
    channel: C;
};

export type FolderRow = {
    kind: 'folder';
    nodeId: string;
    label: string;
    depth: number;
    indent: number;
    breadcrumb: string;
    collapsed: boolean;
    unread: boolean;
    mentions: number;
    count: number;
    unreadCount: number;
    channelIds: string[]; // every channel below the folder (the folder's long-press acts on them)
};

export type ChannelRow<C> = {kind: 'channel'; nodeId: string; name: string; depth: number; indent: number; channelId: string; channel: C};

export type TreeRow<C> = FolderRow | ChannelRow<C>;

/** The nested rows of the channels: depth first in declared order; a folder with nothing below it is not drawn; child folders first,
 *  then the node's own channels (rule order 'slug' by slug, else by label); a collapsed folder hides everything below it and shows
 *  the roll-up (unread = anything below unread, mentions = the sum below), so an error deep in the tree is visible at every level.
 *  Channels no rule places are drawn last under UNFILED: nothing is ever hidden by the tree. */
export function buildTreeRows<C>(tree: ChatTree, channels: Array<TreeChannel<C>>, collapsed: Set<string>, budget = INDENT_BUDGET): Array<TreeRow<C>> {
    const byId = new Map(treePaths(tree.nodes).map((p) => [p[p.length - 1].id, p]));
    const at = new Map<string, Array<TreeChannel<C>>>();
    for (const c of channels) {
        const hit = placeSlug(c.name, tree) || (c.dmUsername ? placeDm(c.dmUsername, tree) : null);
        let nodeId = hit ? hit.path[hit.path.length - 1].id : UNFILED_NODE_ID;
        if (!hit && c.fallbackNodeId && byId.has(c.fallbackNodeId)) {
            nodeId = c.fallbackNodeId;
        }
        if (c.moveTo && byId.has(c.moveTo)) {
            nodeId = c.moveTo;
        }
        const list = at.get(nodeId) || [];
        list.push(c);
        at.set(nodeId, list);
    }

    type Stats = {count: number; unread: boolean; mentions: number; unreadCount: number; channelIds: string[]};
    const ownStats = (own: Array<TreeChannel<C>>): Stats => ({
        count: own.length,
        unread: own.some((c) => c.unread),
        mentions: own.reduce((sum, c) => sum + (c.mentions || 0), 0),
        unreadCount: own.reduce((sum, c) => sum + (c.unreadCount || 0), 0),
        channelIds: own.map((c) => c.id),
    });
    const memo = new Map<string, Stats>();
    const stats = (n: TreeNode): Stats => {
        const cached = memo.get(n.id);
        if (cached) {
            return cached;
        }
        const s = ownStats(at.get(n.id) || []);
        for (const ch of n.children || []) {
            const cs = stats(ch);
            s.count += cs.count;
            s.unread = s.unread || cs.unread;
            s.mentions += cs.mentions;
            s.unreadCount += cs.unreadCount;
            s.channelIds = [...s.channelIds, ...cs.channelIds];
        }
        memo.set(n.id, s);
        return s;
    };
    const bySlug = (a: TreeChannel<C>, b: TreeChannel<C>) => (a.name < b.name ? -1 : Number(a.name > b.name));
    const byLabel = (a: TreeChannel<C>, b: TreeChannel<C>) => {
        const la = a.label.toLowerCase();
        const lb = b.label.toLowerCase();
        if (la !== lb) {
            return la < lb ? -1 : 1;
        }
        return bySlug(a, b);
    };
    const sortOwn = (n: TreeNode, list: Array<TreeChannel<C>>) => [...list].sort(n.members?.[0]?.order === 'slug' ? bySlug : byLabel);

    const out: Array<TreeRow<C>> = [];
    const emit = (n: TreeNode, depth: number, labels: string[]) => {
        const s = stats(n);
        if (!s.count) {
            return;
        }
        const lab = [...labels, n.label];
        const isCollapsed = collapsed.has(n.id);
        out.push({
            kind: 'folder',
            nodeId: n.id,
            label: n.label,
            depth,
            indent: Math.min(depth, budget),
            breadcrumb: depth > budget ? lab.slice(budget).join(' / ') : '',
            collapsed: isCollapsed,
            unread: s.unread,
            mentions: s.mentions,
            count: s.count,
            unreadCount: s.unreadCount,
            channelIds: s.channelIds,
        });
        if (isCollapsed) {
            return;
        }
        for (const ch of n.children || []) {
            emit(ch, depth + 1, lab);
        }
        for (const c of sortOwn(n, at.get(n.id) || []).filter((x) => !x.hidden)) {
            out.push({kind: 'channel', nodeId: n.id, name: c.name, depth: depth + 1, indent: Math.min(depth + 1, budget), channelId: c.id, channel: c.channel});
        }
    };
    for (const n of tree.nodes) {
        emit(n, 0, []);
    }
    const lost = at.get(UNFILED_NODE_ID) || [];
    if (lost.length) {
        const isCollapsed = collapsed.has(UNFILED_NODE_ID);
        out.push({
            kind: 'folder',
            nodeId: UNFILED_NODE_ID,
            label: tree.unfiled?.label || 'UNFILED',
            depth: 0,
            indent: 0,
            breadcrumb: '',
            collapsed: isCollapsed,
            ...ownStats(lost),
        });
        if (!isCollapsed) {
            for (const c of lost.filter((x) => !x.hidden).sort(byLabel)) {
                out.push({kind: 'channel', nodeId: UNFILED_NODE_ID, name: c.name, depth: 1, indent: 1, channelId: c.id, channel: c.channel});
            }
        }
    }
    return out;
}

// ── the moved channels (cloud_chat/mv.<channel id>: a node id, kept per user on the server; '-' is the declared folder) ─────────

export function movesFromPreferences(prefs: Array<{name: string; value: string}>): Map<string, string> {
    return new Map(prefs.filter((p) => p.name.startsWith(PREF_MOVE) && p.value !== '-').map((p) => [p.name.slice(PREF_MOVE.length), p.value]));
}

// ── the collapsed folders (cloud_chat/tree_collapsed: a JSON array of node ids, kept per user on the server) ────────────────────

export function parseCollapsed(value?: string | null): Set<string> {
    if (!value) {
        return new Set();
    }
    try {
        const a = JSON.parse(value);
        return new Set(Array.isArray(a) ? a.filter((x): x is string => typeof x === 'string') : []);
    } catch {
        return new Set();
    }
}

/** The preference value after one folder was tapped (sorted, so the same set is always the same value). */
export function toggledCollapsed(current: Set<string>, nodeId: string): string {
    const next = new Set(current);
    if (next.has(nodeId)) {
        next.delete(nodeId);
    } else {
        next.add(nodeId);
    }
    return JSON.stringify([...next].sort());
}
