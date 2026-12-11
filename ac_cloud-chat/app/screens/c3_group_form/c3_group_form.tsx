// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {useIntl} from 'react-intl';
import {Keyboard, ScrollView, StyleSheet, View} from 'react-native';

import {switchToChannelById} from '@actions/remote/channel';
import {createGroupChannel} from '@c3_groups/actions';
import {
    checkGroupName, checkTopicLabel, GROUP_NAME_MAX, newGroupTopic, newTopicOfGroup, TOPIC_LABEL_MAX,
    type FormCheck, type Group,
} from '@c3_groups/group';
import CompassIcon from '@components/compass_icon';
import ErrorText from '@components/error_text';
import FloatingTextInput from '@components/floating_input/floating_text_input_label';
import FormattedText from '@components/formatted_text';
import {useServerUrl} from '@context/server';
import {useTheme} from '@context/theme';
import useAndroidHardwareBackHandler from '@hooks/android_back_handler';
import useNavButtonPressed from '@hooks/navigation_button_pressed';
import SecurityManager from '@managers/security_manager';
import {buildNavigationButton, dismissModal, setButtons} from '@screens/navigation';
import {changeOpacity} from '@utils/theme';
import {typography} from '@utils/typography';

import type {AvailableScreens} from '@typings/screens/navigation';

type Props = {
    componentId: AvailableScreens;
    groups: Group[];

    // New Topic: the group the topic joins (its topics give the next order and the taken names); absent = Add a Group
    groupSlug?: string;
    groupName?: string;
    topics?: Array<{t: string; l: string; o: number}>;
};

const CLOSE_BUTTON_ID = 'close-c3-group-form';
const CREATE_BUTTON_ID = 'create-c3-group-form';

const styles = StyleSheet.create({
    flex: {flex: 1},
    scroll: {padding: 20},
    hint: {marginBottom: 20, ...typography('Body', 100)},
    field: {marginBottom: 24},
});

const reasonId = (c: FormCheck) => (c.ok ? '' : c.reason);

const C3GroupForm = ({componentId, groups, groupSlug, groupName, topics}: Props) => {
    const intl = useIntl();
    const theme = useTheme();
    const serverUrl = useServerUrl();
    const isTopic = Boolean(groupSlug);
    const [name, setName] = useState('');
    const [icon, setIcon] = useState('');
    const [error, setError] = useState('');
    const [saving, setSaving] = useState(false);

    const check = useMemo(() => {
        if (isTopic) {
            return checkTopicLabel(name, (topics || []).map((t) => t.l));
        }
        return checkGroupName(name, groups.map((g) => g.name));
    }, [isTopic, name, topics, groups]);
    const canSave = check.ok && !saving;

    const reasons: Record<string, string> = {
        empty: '',
        too_long: intl.formatMessage({id: 'c3_groups.form.too_long', defaultMessage: 'The name is too long.'}),
        taken: intl.formatMessage({id: 'c3_groups.form.taken', defaultMessage: 'That name is already used.'}),
        marker_too_long: intl.formatMessage({id: 'c3_groups.form.marker_too_long', defaultMessage: 'The name does not fit.'}),
    };
    const shownReason = name.trim() ? reasons[reasonId(check)] : '';

    const rightButton = useMemo(() => {
        const base = buildNavigationButton(
            CREATE_BUTTON_ID,
            'c3_group_form.create.button',
            undefined,
            intl.formatMessage({id: 'mobile.create_channel', defaultMessage: 'Create'}),
        );
        base.enabled = canSave;
        base.showAsAction = 'always';
        base.color = theme.sidebarHeaderTextColor;
        return base;
    }, [canSave, intl, theme.sidebarHeaderTextColor]);

    useEffect(() => {
        setButtons(componentId, {rightButtons: [rightButton]});
    }, [rightButton, componentId]);

    useEffect(() => {
        const closeIcon = CompassIcon.getImageSourceSync('close', 24, theme.sidebarHeaderTextColor);
        setButtons(componentId, {leftButtons: [buildNavigationButton(CLOSE_BUTTON_ID, 'c3_group_form.close.button', closeIcon)]});
    }, [componentId, theme.sidebarHeaderTextColor]);

    const close = useCallback(() => {
        Keyboard.dismiss();
        dismissModal({componentId});
    }, [componentId]);

    const onCreate = useCallback(async () => {
        if (!check.ok || saving) {
            return;
        }
        Keyboard.dismiss();
        setSaving(true);
        setError('');
        const made = isTopic ? newTopicOfGroup({slug: groupSlug!, name: groupName || groupSlug!, topics: topics || []}, name, icon) : newGroupTopic(name, groups.map((g) => g.slug));
        const result = await createGroupChannel(serverUrl, made.channelName, made.displayName, made.marker);
        if ('error' in result) {
            setSaving(false);
            setError(String(result.error));
            return;
        }
        close();
        switchToChannelById(serverUrl, result.channel!.id, result.channel!.team_id);
    }, [check, saving, isTopic, groupSlug, groupName, topics, name, icon, groups, serverUrl, close]);

    useNavButtonPressed(CLOSE_BUTTON_ID, componentId, close, [close]);
    useNavButtonPressed(CREATE_BUTTON_ID, componentId, onCreate, [onCreate]);
    useAndroidHardwareBackHandler(componentId, close);

    return (
        <View
            nativeID={SecurityManager.getShieldScreenId(componentId)}
            style={styles.flex}
            testID='c3_group_form'
        >
            <ScrollView
                style={styles.flex}
                contentContainerStyle={styles.scroll}
                keyboardShouldPersistTaps='handled'
            >
                {isTopic ? (
                    <FormattedText
                        id='c3_groups.form.topic_hint'
                        defaultMessage='A new topic of {group}: its own chat in the left rail.'
                        values={{group: groupName || groupSlug}}
                        style={[styles.hint, {color: changeOpacity(theme.centerChannelColor, 0.72)}]}
                    />
                ) : (
                    <FormattedText
                        id='c3_groups.form.group_hint'
                        defaultMessage='A group has topics in a left rail, like a Telegram group. It starts with a General topic; add more with New Topic.'
                        style={[styles.hint, {color: changeOpacity(theme.centerChannelColor, 0.72)}]}
                    />
                )}
                <View style={styles.field}>
                    <FloatingTextInput
                        autoFocus={true}
                        blurOnSubmit={false}
                        disableFullscreenUI={true}
                        enablesReturnKeyAutomatically={true}
                        label={isTopic ? intl.formatMessage({id: 'c3_groups.form.topic_label', defaultMessage: 'Topic name'}) : intl.formatMessage({id: 'c3_groups.form.group_label', defaultMessage: 'Group name'})}
                        maxLength={isTopic ? TOPIC_LABEL_MAX : GROUP_NAME_MAX}
                        onChangeText={setName}
                        returnKeyType='done'
                        testID='c3_group_form.name.input'
                        theme={theme}
                        value={name}
                    />
                </View>
                {isTopic &&
                    <View style={styles.field}>
                        <FloatingTextInput
                            blurOnSubmit={false}
                            disableFullscreenUI={true}
                            label={intl.formatMessage({id: 'c3_groups.form.icon_label', defaultMessage: 'Icon (an emoji, optional)'})}
                            maxLength={4}
                            onChangeText={setIcon}
                            returnKeyType='done'
                            testID='c3_group_form.icon.input'
                            theme={theme}
                            value={icon}
                        />
                    </View>
                }
                {Boolean(shownReason) &&
                    <ErrorText
                        error={shownReason}
                        testID='c3_group_form.reason'
                    />
                }
                {Boolean(error) &&
                    <ErrorText
                        error={error}
                        testID='c3_group_form.error'
                    />
                }
            </ScrollView>
        </View>
    );
};

export default C3GroupForm;
