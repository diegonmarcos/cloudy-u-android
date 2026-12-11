// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React, {useCallback, useEffect, useMemo, useState} from 'react';
import {useIntl} from 'react-intl';
import {StyleSheet, View} from 'react-native';

import {switchToChannelById} from '@actions/remote/channel';
import CompassIcon from '@components/compass_icon';
import {Screens} from '@constants';
import {useServerUrl} from '@context/server';
import {useTheme} from '@context/theme';
import {showModal} from '@screens/navigation';

import {ALL_TOPIC_ID, railItems, type ChannelState, type Group} from '../group';

import AllFeed from './all_feed';
import GroupRail from './group_rail';

type Props = {
    group?: Group;
    channelState: Record<string, ChannelState | undefined>;
    channelId: string;
    marginTop: number;
    children: React.ReactNode;
};

const styles = StyleSheet.create({
    row: {flex: 1, flexDirection: 'row'},
    content: {flex: 1},
});

/**
 * Telegram's group layout: the left topic rail (All, the pinned topic, one entry per topic, New Topic) and the selected
 * topic's own chat on the right (the stock channel content passed as children); All shows every topic merged.
 */
const GroupLayout = ({group, channelState, channelId, marginTop, children}: Props) => {
    if (!group) {
        return <>{children}</>;
    }
    return (
        <GroupLayoutBody
            group={group}
            channelState={channelState}
            channelId={channelId}
            marginTop={marginTop}
        >
            {children}
        </GroupLayoutBody>
    );
};

const GroupLayoutBody = ({group, channelState, channelId, marginTop, children}: Omit<Props, 'group'> & {group: Group}) => {
    const intl = useIntl();
    const theme = useTheme();
    const serverUrl = useServerUrl();
    const [showAll, setShowAll] = useState(false);

    // opening a topic from anywhere (sidebar, notification) leaves the All view
    useEffect(() => {
        setShowAll(false);
    }, [channelId]);

    const items = useMemo(() => railItems(group, channelState, intl.formatMessage({id: 'c3_groups.all', defaultMessage: 'All'})), [group, channelState, intl]);
    const topicIds = useMemo(() => group.topics.map((t) => t.channelId).filter((id) => !channelState[id]?.archived), [group, channelState]);

    const onSelect = useCallback((id: string) => {
        if (id === ALL_TOPIC_ID) {
            setShowAll(true);
            return;
        }
        setShowAll(false);
        if (id !== channelId) {
            switchToChannelById(serverUrl, id);
        }
    }, [channelId, serverUrl]);

    const onNewTopic = useCallback(() => {
        const title = intl.formatMessage({id: 'c3_groups.new_topic', defaultMessage: 'New Topic'});
        const closeButton = CompassIcon.getImageSourceSync('close', 24, theme.sidebarHeaderTextColor);
        showModal(Screens.C3_GROUP_FORM, title, {
            closeButton,
            groupSlug: group.slug,
            groupName: group.name,
            topics: group.topics.map((t) => ({t: t.t, l: t.l, o: t.o})),
        });
    }, [group, intl, theme.sidebarHeaderTextColor]);

    return (
        <View
            style={styles.row}
            testID='c3_groups.layout'
        >
            <GroupRail
                groupName={group.name}
                items={items}
                selectedId={showAll ? ALL_TOPIC_ID : channelId}
                marginTop={marginTop}
                onSelect={onSelect}
                onNewTopic={onNewTopic}
            />
            <View style={styles.content}>
                {showAll ? (
                    <AllFeed
                        channelIds={topicIds}
                        marginTop={marginTop}
                    />
                ) : children}
            </View>
        </View>
    );
};

export default GroupLayout;
