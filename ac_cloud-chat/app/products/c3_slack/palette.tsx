// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

// #2243 the Slack-style dark palette of the home sidebar, its sheets and Channel Info (the chat screens keep the user's theme).

import React, {useMemo} from 'react';

import {ThemeContext, useTheme} from '@context/theme';

export const SLACK = {
    side: '#1a1d21',
    side2: '#222529',
    key: '#1d2024',
    tile: '#2f3136',
    text: '#d1d2d3',
    bright: '#ffffff',
    muted: '#9a9b9d',
    faint: '#6e6f72',
    line: '#2f3135',
    soft: '#3a3d42',
    active: '#1164a3',
    mention: '#cd2553',
    logo: '#4a154b',
    link: '#1d9bd1',
    error: '#e8465b',
    warn: '#e8a33d',
    ok: '#2bac76',
    info: '#4a9fd8',
    quiet: '#4a4c50',
};

const sidebar = new WeakMap<Theme, Theme>();
const sheet = new WeakMap<Theme, Theme>();
const tabs = new WeakMap<Theme, Theme>();

// one derived object per base theme: the style caches are keyed by the theme reference
function derive(cache: WeakMap<Theme, Theme>, base: Theme, over: Partial<Theme>): Theme {
    let t = cache.get(base);
    if (!t) {
        t = {...base, ...over};
        cache.set(base, t);
    }
    return t;
}

export const slackTheme = (base: Theme): Theme => derive(sidebar, base, {
    sidebarBg: SLACK.side,
    sidebarText: SLACK.text,
    sidebarUnreadText: SLACK.bright,
    sidebarTextHoverBg: SLACK.side2,
    sidebarTextActiveBorder: SLACK.active,
    sidebarTextActiveColor: SLACK.bright,
    sidebarHeaderBg: SLACK.side,
    sidebarHeaderTextColor: SLACK.bright,
    sidebarTeamBarBg: SLACK.side,
    centerChannelBg: SLACK.side,
    centerChannelColor: SLACK.text,
    mentionBg: SLACK.mention,
    mentionColor: SLACK.bright,
    buttonBg: SLACK.active,
    buttonColor: SLACK.bright,
    linkColor: SLACK.link,
});

export const sheetTheme = (base: Theme): Theme => derive(sheet, slackTheme(base), {centerChannelBg: SLACK.side2, centerChannelColor: SLACK.bright});

export const tabTheme = (base: Theme): Theme => derive(tabs, slackTheme(base), {buttonBg: SLACK.bright, buttonColor: SLACK.side});

export const SlackThemeProvider = ({children}: {children: React.ReactNode}) => {
    const base = useTheme();
    const theme = useMemo(() => slackTheme(base), [base]);
    return <ThemeContext.Provider value={theme}>{children}</ThemeContext.Provider>;
};
