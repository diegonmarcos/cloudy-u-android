// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 check lists (Telegram's): a post whose props carry `c3_checklist` (contract v1) next to one interactive button per task.
// The bridge applies every tick and new task to the post, so all clients see the same state. Pure.

export const C3_CHECKLIST_VERSION = 1;

export type C3Task = {
    id: number;
    text: string;
    doneBy: string | null;
};

export type C3CheckList = {
    title: string;
    createdBy: string;
    othersAdd: boolean;
    othersMark: boolean;
    tasks: C3Task[];
};

/** The most tasks one list holds (the bridge's limit, Telegram's too). */
export const C3_CHECKLIST_MAX_TASKS = 30;

const isRecord = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);

/** The check list of `props.c3_checklist`, or null for a missing, malformed or unknown-version prop (the caller then shows plain text). */
export function parseC3CheckList(props: unknown): C3CheckList | null {
    if (!isRecord(props) || !isRecord(props.c3_checklist)) {
        return null;
    }
    const c = props.c3_checklist;
    if (c.v !== C3_CHECKLIST_VERSION || typeof c.title !== 'string' || !Array.isArray(c.tasks) || !c.tasks.every((t) => isRecord(t) && typeof t.id === 'number' && typeof t.text === 'string')) {
        return null;
    }
    return {
        title: c.title,
        createdBy: typeof c.created_by === 'string' ? c.created_by : '',
        othersAdd: c.others_add === true,
        othersMark: c.others_mark === true,
        tasks: (c.tasks as Array<Record<string, unknown>>).map((t) => ({
            id: t.id as number,
            text: t.text as string,
            doneBy: typeof t.done_by === 'string' && t.done_by ? t.done_by : null,
        })),
    };
}

export const doneCount = (list: C3CheckList) => list.tasks.filter((t) => t.doneBy).length;

export const canMark = (list: C3CheckList, username: string) => Boolean(username) && (list.othersMark || list.createdBy === username);

export const canAdd = (list: C3CheckList, username: string) => Boolean(username) && (list.othersAdd || list.createdBy === username) && list.tasks.length < C3_CHECKLIST_MAX_TASKS;
