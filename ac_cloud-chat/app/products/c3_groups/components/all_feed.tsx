// Copyright (c) 2015-present Mattermost, Inc. All Rights Reserved.
// See LICENSE.txt for license information.

import {Q} from '@nozbe/watermelondb';
import {withDatabase, withObservables} from '@nozbe/watermelondb/react';
import React, {useEffect} from 'react';
import {StyleSheet, View} from 'react-native';
import {of as of$} from 'rxjs';
import {switchMap} from 'rxjs/operators';

import {fetchPosts} from '@actions/remote/post';
import FormattedText from '@components/formatted_text';
import PostList from '@components/post_list';
import {Screens} from '@constants';
import {MM_TABLES} from '@constants/database';
import {useServerUrl} from '@context/server';
import {useTheme} from '@context/theme';
import {observeIsCRTEnabled} from '@queries/servers/thread';
import {changeOpacity} from '@utils/theme';
import {typography} from '@utils/typography';

import type {WithDatabaseArgs} from '@typings/database/database';
import type PostModel from '@typings/database/models/servers/post';

const FEED_LIMIT = 200;

type Props = {
    channelIds: string[];
    marginTop: number;
    posts: PostModel[];
    isCRTEnabled: boolean;
};

const styles = StyleSheet.create({
    flex: {flex: 1},
    hint: {
        paddingVertical: 10,
        paddingHorizontal: 16,
        textAlign: 'center',
        ...typography('Body', 100),
    },
});

/**
 * The All view of a group: the posts of every topic merged by time, drawn by the stock PostList so every post type
 * (c3-bot reports, files, c3_poll polls) looks exactly as it does inside its own topic. Read only: a message is
 * written in a topic.
 */
const AllFeed = ({channelIds, marginTop, posts, isCRTEnabled}: Props) => {
    const serverUrl = useServerUrl();
    const theme = useTheme();
    const key = channelIds.join(',');

    useEffect(() => {
        for (const id of channelIds) {
            fetchPosts(serverUrl, id);
        }

        // the set of topics decides what is fetched
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [serverUrl, key]);

    return (
        <View style={[styles.flex, {marginTop}]}>
            <View style={styles.flex}>
                <PostList
                    channelId={channelIds[0] || ''}
                    isCRTEnabled={isCRTEnabled}
                    lastViewedAt={0}
                    location={Screens.CHANNEL}
                    posts={posts}
                    shouldShowJoinLeaveMessages={false}
                    showMoreMessages={false}
                    testID='c3_groups.all_feed.post_list'
                />
            </View>
            <FormattedText
                id='c3_groups.all_hint'
                defaultMessage='Pick a topic to write.'
                style={[styles.hint, {color: changeOpacity(theme.centerChannelColor, 0.64)}]}
            />
        </View>
    );
};

const enhanced = withObservables(['channelIds'], ({database, channelIds}: WithDatabaseArgs & {channelIds: string[]}) => {
    const isCRTEnabled = observeIsCRTEnabled(database);
    return {
        isCRTEnabled,
        posts: isCRTEnabled.pipe(
            switchMap((crt) => {
                if (!channelIds.length) {
                    return of$([] as PostModel[]);
                }
                const where = [Q.where('channel_id', Q.oneOf(channelIds)), Q.where('delete_at', 0)];
                if (crt) {
                    where.push(Q.where('root_id', ''));
                }
                return database.get<PostModel>(MM_TABLES.SERVER.POST).query(
                    Q.and(...where),
                    Q.sortBy('create_at', Q.desc),
                    Q.take(FEED_LIMIT),
                ).observe();
            }),
        ),
    };
});

export default withDatabase(enhanced(AllFeed));
