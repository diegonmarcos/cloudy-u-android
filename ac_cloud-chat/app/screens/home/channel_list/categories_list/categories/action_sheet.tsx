// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the one long-press menu of the sidebar (channel row, folder, category header): a bottom sheet titled with what was
// pressed; a tap outside it, a swipe down or Back closes it.

import React from 'react';
import {Text, View} from 'react-native';

import SlideUpPanelItem, {ITEM_HEIGHT} from '@components/slide_up_panel_item';
import {bottomSheet, dismissBottomSheet} from '@screens/navigation';
import {bottomSheetSnapPoint} from '@utils/helpers';
import {makeStyleSheetFromTheme} from '@utils/theme';
import {typography} from '@utils/typography';

export type ActionSheetItem = {id: string; icon: string; text: string; action: () => void};

const getStyleSheet = makeStyleSheetFromTheme((theme: Theme) => ({
    title: {
        color: theme.centerChannelColor,
        marginBottom: 8,
        ...typography('Heading', 200),
    },
}));

export function openActionSheet(title: string, items: ActionSheetItem[], theme: Theme) {
    const styles = getStyleSheet(theme);
    const run = async (action: () => void) => {
        await dismissBottomSheet();
        action();
    };

    const renderContent = () => (
        <View testID='channel_menu'>
            <Text
                style={styles.title}
                numberOfLines={1}
            >
                {title}
            </Text>
            {items.map((item) => (
                <SlideUpPanelItem
                    key={item.id}
                    leftIcon={item.icon}
                    onPress={() => run(item.action)}
                    testID={`channel_menu.${item.id}`}
                    text={item.text}
                />
            ))}
        </View>
    );

    bottomSheet({
        closeButtonId: 'close-channel-menu',
        renderContent,
        snapPoints: [1, bottomSheetSnapPoint(items.length + 1, ITEM_HEIGHT)],
        title,
        theme,
    });
}
