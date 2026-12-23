// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React, {useCallback, useMemo} from 'react';
import {useIntl} from 'react-intl';
import {Pressable, StyleSheet, Text, View} from 'react-native';

import {postActionWithCookie} from '@actions/remote/integrations';
import {useServerUrl} from '@context/server';
import {changeOpacity} from '@utils/theme';

import {canAdd, canMark, doneCount, parseC3CheckList} from '../checklist';

type Props = {
    postId: string;
    props: unknown;
    username: string;
    theme: Theme;
}

const styles = StyleSheet.create({
    box: {paddingVertical: 4},
    title: {fontSize: 16, fontWeight: '700'},
    caption: {fontSize: 12, marginTop: 2, marginBottom: 6},
    row: {flexDirection: 'row', alignItems: 'center', paddingVertical: 6},
    mark: {width: 40, alignItems: 'center'},
    square: {width: 20, height: 20, borderWidth: 2, borderRadius: 4, alignItems: 'center', justifyContent: 'center'},
    check: {fontSize: 13, fontWeight: '700'},
    body: {flex: 1},
    task: {fontSize: 15},
    who: {fontSize: 12, marginTop: 2},
    total: {fontSize: 12, marginTop: 6},
    add: {paddingVertical: 8},
});

const C3CheckList = ({postId, props, username, theme}: Props) => {
    const intl = useIntl();
    const serverUrl = useServerUrl();
    const list = useMemo(() => parseC3CheckList(props), [props]);

    // A task button (`task<id>`) toggles it; `addtask` makes the server open the Add a task dialog.
    const press = useCallback((action: string) => {
        postActionWithCookie(serverUrl, postId, action, '');
    }, [serverUrl, postId]);

    if (!list) {
        return null;
    }

    const text = theme.centerChannelColor;
    const muted = changeOpacity(text, 0.64);
    const accent = theme.buttonBg;
    const markable = canMark(list, username);

    return (
        <View
            style={styles.box}
            testID={`c3_checklist.${postId}`}
        >
            <Text style={[styles.title, {color: text}]}>{list.title}</Text>
            <Text style={[styles.caption, {color: muted}]}>
                {intl.formatMessage({id: 'c3_checklist.caption', defaultMessage: 'Check list by {name}'}, {name: list.createdBy})}
            </Text>
            {list.tasks.map((task) => (
                <Pressable
                    key={task.id}
                    disabled={!markable}
                    onPress={() => press(`task${task.id}`)}
                    style={styles.row}
                    testID={`c3_checklist.${postId}.task.${task.id}`}
                    accessibilityRole='checkbox'
                    accessibilityState={{checked: Boolean(task.doneBy), disabled: !markable}}
                >
                    <View style={styles.mark}>
                        <View style={[styles.square, {borderColor: accent, backgroundColor: task.doneBy ? accent : 'transparent'}]}>
                            {Boolean(task.doneBy) && <Text style={[styles.check, {color: theme.buttonColor}]}>{'✓'}</Text>}
                        </View>
                    </View>
                    <View style={styles.body}>
                        <Text style={[styles.task, {color: text}]}>{task.text}</Text>
                        {Boolean(task.doneBy) && (
                            <Text
                                style={[styles.who, {color: muted}]}
                                testID={`c3_checklist.${postId}.who.${task.id}`}
                            >
                                {task.doneBy}
                            </Text>
                        )}
                    </View>
                </Pressable>
            ))}
            {canAdd(list, username) && (
                <Pressable
                    onPress={() => press('addtask')}
                    style={styles.add}
                    testID={`c3_checklist.${postId}.add`}
                >
                    <Text style={{color: theme.linkColor, fontWeight: '600'}}>{intl.formatMessage({id: 'c3_checklist.add', defaultMessage: 'Add a task'})}</Text>
                </Pressable>
            )}
            <Text style={[styles.total, {color: muted}]}>
                {intl.formatMessage({id: 'c3_checklist.done', defaultMessage: '{done} of {total} completed'}, {done: doneCount(list), total: list.tasks.length})}
            </Text>
        </View>
    );
};

export default C3CheckList;
