// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import React from 'react';
import {Text, TouchableOpacity, View, ScrollView} from 'react-native';

import CompassIcon from '@components/compass_icon';
import FormattedText from '@components/formatted_text';
import {useTheme} from '@context/theme';
import {changeOpacity, makeStyleSheetFromTheme} from '@utils/theme';
import {typography} from '@utils/typography';

import {ALL_TOPIC_ID, type RailItem} from '../group';

export const RAIL_WIDTH = 76;

type Props = {
    groupName: string;
    items: RailItem[];
    selectedId: string;
    marginTop: number;
    onSelect: (id: string) => void;
    onNewTopic: () => void;
};

const getStyleSheet = makeStyleSheetFromTheme((theme: Theme) => ({
    rail: {
        width: RAIL_WIDTH,
        backgroundColor: theme.sidebarBg,
        borderRightWidth: 1,
        borderRightColor: changeOpacity(theme.sidebarText, 0.16),
    },
    groupName: {
        color: changeOpacity(theme.sidebarText, 0.72),
        textAlign: 'center',
        paddingVertical: 6,
        paddingHorizontal: 4,
        ...typography('Body', 50, 'SemiBold'),
    },
    item: {
        alignItems: 'center',
        paddingVertical: 8,
        paddingHorizontal: 4,
        marginHorizontal: 4,
        marginVertical: 2,
        borderRadius: 10,
    },
    itemSelected: {
        backgroundColor: changeOpacity(theme.sidebarText, 0.16),
    },
    iconBox: {
        width: 36,
        height: 36,
        borderRadius: 18,
        alignItems: 'center',
        justifyContent: 'center',
        backgroundColor: changeOpacity(theme.sidebarText, 0.12),
    },
    iconBoxSelected: {
        backgroundColor: theme.sidebarTextActiveBorder,
    },
    glyph: {
        fontSize: 18,
        color: theme.sidebarText,
    },
    label: {
        marginTop: 4,
        color: changeOpacity(theme.sidebarText, 0.72),
        textAlign: 'center',
        ...typography('Body', 50),
    },
    labelSelected: {
        color: theme.sidebarText,
        ...typography('Body', 50, 'SemiBold'),
    },
    pin: {
        position: 'absolute',
        top: 4,
        right: 6,
        color: changeOpacity(theme.sidebarText, 0.48),
    },
    dot: {
        position: 'absolute',
        top: 6,
        left: 12,
        width: 10,
        height: 10,
        borderRadius: 5,
        backgroundColor: theme.mentionBg,
    },
    badge: {
        position: 'absolute',
        top: 4,
        left: 8,
        minWidth: 18,
        height: 18,
        borderRadius: 9,
        paddingHorizontal: 4,
        alignItems: 'center',
        justifyContent: 'center',
        backgroundColor: theme.mentionBg,
    },
    badgeText: {
        color: theme.mentionColor,
        fontSize: 10,
        fontWeight: '700',
    },
}));

const GroupRail = ({groupName, items, selectedId, marginTop, onSelect, onNewTopic}: Props) => {
    const theme = useTheme();
    const styles = getStyleSheet(theme);

    return (
        <View
            style={[styles.rail, {marginTop}]}
            testID='c3_groups.rail'
        >
            <Text
                style={styles.groupName}
                numberOfLines={2}
                testID='c3_groups.rail.group_name'
            >
                {groupName}
            </Text>
            <ScrollView showsVerticalScrollIndicator={false}>
                {items.map((item) => {
                    const selected = item.id === selectedId;
                    return (
                        <TouchableOpacity
                            key={item.id}
                            onPress={() => onSelect(item.id)}
                            style={[styles.item, selected && styles.itemSelected]}
                            testID={`c3_groups.rail.item.${item.id}`}
                        >
                            <View style={[styles.iconBox, selected && styles.iconBoxSelected]}>
                                {item.id === ALL_TOPIC_ID ? (
                                    <CompassIcon
                                        name='message-text-outline'
                                        size={20}
                                        color={selected ? theme.buttonColor : theme.sidebarText}
                                    />
                                ) : (
                                    <Text style={styles.glyph}>{item.icon || '#'}</Text>
                                )}
                            </View>
                            {item.mentions > 0 ? (
                                <View style={styles.badge}>
                                    <Text style={styles.badgeText}>{item.mentions > 99 ? '99+' : item.mentions}</Text>
                                </View>
                            ) : item.unread && <View style={styles.dot}/>}
                            {item.pinned &&
                                <CompassIcon
                                    name='pin'
                                    size={11}
                                    style={styles.pin}
                                />
                            }
                            <Text
                                style={[styles.label, selected && styles.labelSelected]}
                                numberOfLines={1}
                            >
                                {item.label}
                            </Text>
                        </TouchableOpacity>
                    );
                })}
                <TouchableOpacity
                    onPress={onNewTopic}
                    style={styles.item}
                    testID='c3_groups.rail.new_topic'
                >
                    <View style={styles.iconBox}>
                        <CompassIcon
                            name='plus'
                            size={20}
                            color={theme.sidebarText}
                        />
                    </View>
                    <FormattedText
                        id='c3_groups.new_topic'
                        defaultMessage='New Topic'
                        style={styles.label}
                        numberOfLines={1}
                    />
                </TouchableOpacity>
            </ScrollView>
        </View>
    );
};

export default GroupRail;
