// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2087 c3-bot polls: a poll is an ordinary post whose props carry `c3_poll` (contract v1) next to a standard interactive
// attachment with one button per option. Everything here is pure: the props parse, the tallies, the percentages, my vote.

export const C3_POLL_VERSION = 1;

export type C3Poll = {
    v: number;
    pollId: string;
    telegramPollId: string | null;
    question: string;
    options: string[];
    multiple: boolean;
    closed: boolean;

    // option index (as a string, the way JSON keys come) to the usernames that voted for it
    votes: Record<string, string[]>;
};

const isRecord = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);

/** True when the post carries a `c3_poll` prop at all, whatever its version (the post is then a poll post, never a stock attachment). */
export function hasC3Poll(props: unknown): boolean {
    return isRecord(props) && props.c3_poll != null;
}

/** The poll of `props.c3_poll`, or null for a missing, malformed or unknown-version prop (the caller then shows plain text). */
export function parseC3Poll(props: unknown): C3Poll | null {
    if (!isRecord(props) || !isRecord(props.c3_poll)) {
        return null;
    }
    const p = props.c3_poll;
    if (p.v !== C3_POLL_VERSION || typeof p.question !== 'string' || !Array.isArray(p.options) || !p.options.every((o) => typeof o === 'string') || p.options.length === 0) {
        return null;
    }
    const votes: Record<string, string[]> = {};
    if (isRecord(p.votes)) {
        for (const [k, list] of Object.entries(p.votes)) {
            const i = Number(k);
            if (Number.isInteger(i) && i >= 0 && i < p.options.length && Array.isArray(list)) {
                votes[String(i)] = list.filter((u): u is string => typeof u === 'string');
            }
        }
    }
    return {
        v: C3_POLL_VERSION,
        pollId: typeof p.poll_id === 'string' ? p.poll_id : '',
        telegramPollId: typeof p.telegram_poll_id === 'string' ? p.telegram_poll_id : null,
        question: p.question,
        options: p.options as string[],
        multiple: p.multiple === true,
        closed: p.closed === true,
        votes,
    };
}

/** The action ids of `props.attachments[0].actions`, in option order. */
export function pollActionIds(props: unknown): string[] {
    if (!isRecord(props) || !Array.isArray(props.attachments) || !isRecord(props.attachments[0]) || !Array.isArray(props.attachments[0].actions)) {
        return [];
    }
    return props.attachments[0].actions.map((a) => (isRecord(a) && typeof a.id === 'string' ? a.id : ''));
}

/** Votes per option, in option order. */
export function tally(poll: C3Poll): number[] {
    return poll.options.map((_, i) => (poll.votes[String(i)] || []).length);
}

/** Distinct people who voted (a multiple-choice voter counts once). */
export function totalVoters(poll: C3Poll): number {
    const who = new Set<string>();
    Object.values(poll.votes).forEach((list) => list.forEach((u) => who.add(u)));
    return who.size;
}

/** Whole percent of the voters that chose this option (0 when nobody voted). */
export function percent(count: number, total: number): number {
    return total > 0 ? Math.round((count * 100) / total) : 0;
}

/** The bar's fill, 0..1: the option's votes against the leading option's (Telegram's bar). */
export function barFraction(count: number, counts: number[]): number {
    const max = Math.max(0, ...counts);
    return max > 0 ? count / max : 0;
}

/** The option indexes this user voted for. */
export function myChoices(poll: C3Poll, username: string): number[] {
    if (!username) {
        return [];
    }
    return poll.options.map((_, i) => i).filter((i) => (poll.votes[String(i)] || []).includes(username));
}

/** Results show once I voted or the poll is closed. */
export function showResults(poll: C3Poll, username: string): boolean {
    return poll.closed || myChoices(poll, username).length > 0;
}

/** The poll as it will read once the bridge records my choices (shown at once, the server's edit then replaces it). */
export function withMyVote(poll: C3Poll, username: string, choices: number[]): C3Poll {
    const picked = poll.multiple ? choices : choices.slice(-1);
    const votes: Record<string, string[]> = {};
    poll.options.forEach((_, i) => {
        const others = (poll.votes[String(i)] || []).filter((u) => u !== username);
        votes[String(i)] = picked.includes(i) ? [...others, username] : others;
    });
    return {...poll, votes};
}

/**
 * The options to press so that my votes become `desired`: the bridge toggles per press (single choice: another option moves the vote,
 * my own option again retracts it; multiple: each press toggles that option).
 */
export function votePresses(poll: C3Poll, username: string, desired: number[]): number[] {
    const now = myChoices(poll, username);
    if (poll.multiple) {
        return [...now.filter((i) => !desired.includes(i)), ...desired.filter((i) => !now.includes(i))].sort((a, b) => a - b);
    }
    if (desired.length === 0) {
        return now;
    }
    const want = desired[desired.length - 1];
    return now.includes(want) ? [] : [want];
}
