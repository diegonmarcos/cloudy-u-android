// #2163 the Mattermost login the account door holds (Android native module CloudAccountLogin: SuperApp door first, old door second).
// An empty answer (no door, refused, not filed) is `undefined`; nothing here logs a value.

import {NativeModules, Platform} from 'react-native';

import type {DoorLogin} from '@init/self_heal';

type AccountLoginNative = {
    getLogin: () => Promise<{loginId?: string; password?: string}>;
};

export async function getDoorLogin(): Promise<DoorLogin | undefined> {
    const native = (NativeModules as {CloudAccountLogin?: AccountLoginNative}).CloudAccountLogin;
    if (Platform.OS !== 'android' || !native?.getLogin) {
        return undefined;
    }
    try {
        const r = await native.getLogin();
        return r?.loginId && r?.password ? {loginId: r.loginId, password: r.password} : undefined;
    } catch {
        return undefined;
    }
}
