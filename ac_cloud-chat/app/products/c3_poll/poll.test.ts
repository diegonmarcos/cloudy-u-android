// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {barFraction, hasC3Poll, myChoices, parseC3Poll, percent, pollActionIds, showResults, tally, totalVoters, votePresses, withMyVote} from './poll';

const props = (over: Record<string, unknown> = {}) => ({
    c3_poll: {v: 1, poll_id: 'p1', telegram_poll_id: null, question: 'Lunch?', options: ['Pizza', 'Sushi', 'Soup'], multiple: false, closed: false, votes: {0: ['ann', 'bob'], 1: ['cy']}, ...over},
    attachments: [{actions: [{id: 'a0'}, {id: 'a1'}, {id: 'a2'}]}],
});

describe('parseC3Poll', () => {
    it('parses a v1 poll', () => {
        const p = parseC3Poll(props())!;
        expect(p.question).toBe('Lunch?');
        expect(p.options).toEqual(['Pizza', 'Sushi', 'Soup']);
        expect(p.pollId).toBe('p1');
        expect(p.telegramPollId).toBeNull();
        expect(p.multiple).toBe(false);
        expect(p.closed).toBe(false);
        expect(p.votes).toEqual({0: ['ann', 'bob'], 1: ['cy']});
    });

    it('keeps the telegram id and the flags', () => {
        const p = parseC3Poll(props({telegram_poll_id: 't9', multiple: true, closed: true}))!;
        expect(p.telegramPollId).toBe('t9');
        expect(p.multiple).toBe(true);
        expect(p.closed).toBe(true);
    });

    it('returns null for an unknown version, a malformed prop or none', () => {
        expect(parseC3Poll(props({v: 2}))).toBeNull();
        expect(parseC3Poll(props({v: undefined}))).toBeNull();
        expect(parseC3Poll(props({options: []}))).toBeNull();
        expect(parseC3Poll(props({options: [1, 2]}))).toBeNull();
        expect(parseC3Poll(props({question: 5}))).toBeNull();
        expect(parseC3Poll({c3_poll: 'x'})).toBeNull();
        expect(parseC3Poll({})).toBeNull();
        expect(parseC3Poll(undefined)).toBeNull();
        expect(parseC3Poll(null)).toBeNull();
    });

    it('drops votes for options that do not exist and tolerates a missing votes map', () => {
        expect(parseC3Poll(props({votes: {9: ['x'], '-1': ['y'], a: ['z']}}))!.votes).toEqual({});
        expect(parseC3Poll(props({votes: undefined}))!.votes).toEqual({});
    });

    it('hasC3Poll is true for any version, so an unknown one is never drawn as stock buttons', () => {
        expect(hasC3Poll(props({v: 2}))).toBe(true);
        expect(hasC3Poll({attachments: []})).toBe(false);
        expect(hasC3Poll(undefined)).toBe(false);
    });
});

describe('pollActionIds', () => {
    it('lists the first attachment actions in option order', () => {
        expect(pollActionIds(props())).toEqual(['a0', 'a1', 'a2']);
    });
    it('is empty when there is none', () => {
        expect(pollActionIds({})).toEqual([]);
        expect(pollActionIds({attachments: [{}]})).toEqual([]);
        expect(pollActionIds(undefined)).toEqual([]);
    });
});

describe('tallies', () => {
    const poll = parseC3Poll(props())!;
    it('counts votes per option, in option order', () => {
        expect(tally(poll)).toEqual([2, 1, 0]);
    });
    it('counts distinct voters', () => {
        expect(totalVoters(poll)).toBe(3);
        expect(totalVoters(parseC3Poll(props({multiple: true, votes: {0: ['ann'], 1: ['ann', 'bob']}}))!)).toBe(2);
        expect(totalVoters(parseC3Poll(props({votes: {}}))!)).toBe(0);
    });
    it('rounds percentages and is 0 with no votes', () => {
        expect(percent(2, 3)).toBe(67);
        expect(percent(1, 3)).toBe(33);
        expect(percent(0, 3)).toBe(0);
        expect(percent(0, 0)).toBe(0);
    });
    it('scales the bar against the leading option', () => {
        expect(barFraction(2, [2, 1, 0])).toBe(1);
        expect(barFraction(1, [2, 1, 0])).toBe(0.5);
        expect(barFraction(0, [0, 0])).toBe(0);
    });
});

describe('my vote', () => {
    const poll = parseC3Poll(props({multiple: true, votes: {0: ['ann'], 2: ['ann', 'bob']}}))!;
    it('finds my choices', () => {
        expect(myChoices(poll, 'ann')).toEqual([0, 2]);
        expect(myChoices(poll, 'bob')).toEqual([2]);
        expect(myChoices(poll, 'zed')).toEqual([]);
        expect(myChoices(poll, '')).toEqual([]);
    });
    it('shows results after I voted or when closed, not before', () => {
        expect(showResults(poll, 'zed')).toBe(false);
        expect(showResults(poll, 'ann')).toBe(true);
        expect(showResults({...poll, closed: true}, 'zed')).toBe(true);
    });
    it('withMyVote replaces my previous choices and leaves the others alone', () => {
        const next = withMyVote(poll, 'ann', [1]);
        expect(myChoices(next, 'ann')).toEqual([1]);
        expect(myChoices(next, 'bob')).toEqual([2]);
        expect(tally(next)).toEqual([0, 1, 1]);
        expect(tally(poll)).toEqual([1, 0, 2]);
    });
    it('a single-choice poll keeps only one choice', () => {
        const single = parseC3Poll(props())!;
        expect(myChoices(withMyVote(single, 'zed', [0, 1]), 'zed')).toEqual([1]);
    });
});

describe('votePresses', () => {
    const poll = parseC3Poll(props())!; // ann holds option 0
    it('presses a new option, moves a single vote, retracts by pressing my own option', () => {
        expect(votePresses(poll, 'zed', [2])).toEqual([2]);
        expect(votePresses(poll, 'ann', [1])).toEqual([1]);
        expect(votePresses(poll, 'ann', [])).toEqual([0]);
        expect(votePresses(poll, 'ann', [0])).toEqual([]);
    });
    it('presses each changed option of a multiple-choice poll once', () => {
        const m = {...poll, multiple: true};
        expect(votePresses(m, 'ann', [2])).toEqual([0, 2]);
        expect(votePresses(m, 'ann', [0, 1, 2])).toEqual([1, 2]);
        expect(votePresses(m, 'ann', [0])).toEqual([]);
    });
});

describe('closed poll', () => {
    it('has no attachment actions, and a missing votes key counts 0', () => {
        const p = parseC3Poll({c3_poll: {v: 1, question: 'q', options: ['a', 'b'], closed: true, votes: {1: ['x']}, chat_id: '9', thread_id: '2'}, attachments: []})!;
        expect(pollActionIds({attachments: []})).toEqual([]);
        expect(tally(p)).toEqual([0, 1]);
        expect(p.closed).toBe(true);
    });
});
