// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {useIntl} from 'react-intl';
import {Pressable, StyleSheet, Text, View} from 'react-native';

import {postActionWithCookie} from '@actions/remote/integrations';
import {useServerUrl} from '@context/server';
import {changeOpacity} from '@utils/theme';

import {barFraction, myChoices, parseC3Poll, percent, pollActionIds, showResults, tally, totalVoters, votePresses, withMyVote} from '../poll';

type Props = {
    postId: string;
    props: unknown;
    username: string;
    theme: Theme;
}

const styles = StyleSheet.create({
    box: {paddingVertical: 4},
    question: {fontSize: 16, fontWeight: '700'},
    caption: {fontSize: 12, marginTop: 2, marginBottom: 6},
    row: {flexDirection: 'row', alignItems: 'center', paddingVertical: 6},
    mark: {width: 40, alignItems: 'center'},
    percent: {fontSize: 13, fontWeight: '700'},
    body: {flex: 1},
    option: {fontSize: 15},
    track: {height: 6, borderRadius: 3, marginTop: 4, overflow: 'hidden'},
    fill: {height: 6, borderRadius: 3},
    check: {width: 22, textAlign: 'center', fontSize: 15, fontWeight: '700'},
    circle: {width: 20, height: 20, borderWidth: 2, alignItems: 'center', justifyContent: 'center'},
    dot: {width: 10, height: 10},
    voters: {fontSize: 12, marginTop: 3},
    total: {fontSize: 12, marginTop: 6},
    button: {marginTop: 8, borderRadius: 4, paddingVertical: 8, alignItems: 'center'},
});

const C3Poll = ({postId, props, username, theme}: Props) => {
    const intl = useIntl();
    const serverUrl = useServerUrl();
    const parsed = useMemo(() => parseC3Poll(props), [props]);
    const actionIds = useMemo(() => pollActionIds(props), [props]);

    // What I voted before the server's edit comes back; the edit (a new props object) replaces it.
    const [mine, setMine] = useState<number[] | null>(null);
    const [tickedLocal, setTicked] = useState<number[] | null>(null);
    useEffect(() => {
        setMine(null);
        setTicked(null);
    }, [props]);

    const poll = useMemo(() => (parsed && mine ? withMyVote(parsed, username, mine) : parsed), [parsed, mine, username]);

    // The bridge toggles per press, so only the changed options are pressed (see votePresses).
    const send = useCallback(async (choices: number[]) => {
        if (!parsed) {
            return;
        }
        const before = mine;
        const presses = votePresses(parsed, username, choices);
        setMine(choices);
        setTicked(null);
        const results = await Promise.all(presses.map((i) => (actionIds[i] ? postActionWithCookie(serverUrl, postId, actionIds[i], '') : Promise.resolve({error: true}))));
        if (results.some((r) => 'error' in r && r.error)) {
            setMine(before);
        }
    }, [parsed, mine, username, actionIds, serverUrl, postId]);

    if (!poll) {
        return null;
    }

    const counts = tally(poll);
    const total = totalVoters(poll);
    const results = showResults(poll, username);
    const mineNow = myChoices(poll, username);
    const ticked = tickedLocal || mineNow;
    const text = theme.centerChannelColor;
    const muted = changeOpacity(text, 0.64);
    const accent = theme.buttonBg;

    const onTap = (i: number) => {
        if (poll.closed) {
            return;
        }
        if (poll.multiple) {
            setTicked(ticked.includes(i) ? ticked.filter((x) => x !== i) : [...ticked, i]);
        } else {
            send(mineNow.includes(i) ? [] : [i]);   // my own option again retracts
        }
    };

    return (
        <View
            style={styles.box}
            testID={`c3_poll.${postId}`}
        >
            <Text style={[styles.question, {color: text}]}>{poll.question}</Text>
            <Text style={[styles.caption, {color: muted}]}>
                {poll.multiple ? intl.formatMessage({id: 'c3_poll.caption_multiple', defaultMessage: 'Multiple-choice poll'}) : intl.formatMessage({id: 'c3_poll.caption', defaultMessage: 'Poll'})}
                {poll.closed ? ` · ${intl.formatMessage({id: 'c3_poll.closed', defaultMessage: 'Closed'})}` : ''}
            </Text>
            {poll.options.map((option, i) => {
                const picked = poll.multiple && ticked.includes(i);
                return (
                    <Pressable
                        key={`${i}-${option}`}
                        disabled={poll.closed}
                        onPress={() => onTap(i)}
                        style={styles.row}
                        testID={`c3_poll.${postId}.option.${i}`}
                    >
                        <View style={styles.mark}>
                            {results ? (
                                <Text style={[styles.percent, {color: text}]}>{`${percent(counts[i], total)}%`}</Text>
                            ) : (
                                <View style={[styles.circle, {borderColor: accent, borderRadius: poll.multiple ? 4 : 10}]}>
                                    {picked && <View style={[styles.dot, {backgroundColor: accent, borderRadius: poll.multiple ? 2 : 5}]}/>}
                                </View>
                            )}
                        </View>
                        <View style={styles.body}>
                            <Text style={[styles.option, {color: text}]}>{option}</Text>
                            {results && (
                                <View style={[styles.track, {backgroundColor: changeOpacity(text, 0.08)}]}>
                                    <View
                                        style={[styles.fill, {backgroundColor: accent, width: `${Math.round(barFraction(counts[i], counts) * 100)}%`}]}
                                        testID={`c3_poll.${postId}.bar.${i}`}
                                    />
                                </View>
                            )}
                            {results && counts[i] > 0 && (
                                <Text
                                    style={[styles.voters, {color: muted}]}
                                    testID={`c3_poll.${postId}.voters.${i}`}
                                >
                                    {(poll.votes[String(i)] || []).join(', ')}
                                </Text>
                            )}
                        </View>
                        <Text style={[styles.check, {color: accent}]}>{results && (poll.multiple ? ticked : mineNow).includes(i) ? '✓' : ''}</Text>
                    </Pressable>
                );
            })}
            {poll.multiple && !poll.closed && [...ticked].sort((a, b) => a - b).join() !== mineNow.join() && (
                <Pressable
                    disabled={ticked.length === 0 && mineNow.length === 0}
                    onPress={() => send([...ticked].sort((a, b) => a - b))}
                    style={[styles.button, {backgroundColor: ticked.length || mineNow.length ? accent : changeOpacity(accent, 0.3)}]}
                    testID={`c3_poll.${postId}.vote`}
                >
                    <Text style={{color: theme.buttonColor, fontWeight: '600'}}>{intl.formatMessage({id: 'c3_poll.vote', defaultMessage: 'Vote'})}</Text>
                </Pressable>
            )}
            <Text style={[styles.total, {color: muted}]}>
                {intl.formatMessage({id: 'c3_poll.votes', defaultMessage: '{count, plural, =0 {No votes} one {# vote} other {# votes}}'}, {count: total})}
            </Text>
        </View>
    );
};

export default C3Poll;
