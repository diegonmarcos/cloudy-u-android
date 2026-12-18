// #2163 the real dependencies of the self-healing sign-in (see self_heal.ts for the logic and its tests).

import {storeGlobal} from '@actions/app/global';
import {terminateSession} from '@actions/local/session';
import {doPing} from '@actions/remote/general';
import {login} from '@actions/remote/session';
import {fetchConfigAndLicense} from '@actions/remote/systems';
import {GLOBAL_IDENTIFIERS} from '@constants/database';
import DatabaseManager from '@database/manager';
import {getActiveServerUrl, getServerCredentials} from '@init/credentials';
import {healSession, type HealDeps, type HealOutcome} from '@init/self_heal';
import NetworkManager from '@managers/network_manager';
import {queryGlobalValue} from '@queries/app/global';
import {getServerDisplayName} from '@queries/app/servers';
import {getFleetSetup} from '@utils/fleet_setup';
import {getDoorLogin} from '@utils/fleet_account_login';
import {isErrorWithStatusCode} from '@utils/errors';
import {logWarning} from '@utils/log';

export const realDeps = (): HealDeps => ({
    getServerUrl: async () => (await getActiveServerUrl()) || (await getFleetSetup()).serverUrl,

    hasCredentials: async (serverUrl) => Boolean(await getServerCredentials(serverUrl)),

    checkSession: async (serverUrl) => {
        const credentials = await getServerCredentials(serverUrl);
        if (!credentials) {
            return 'invalid';
        }
        try {
            let client;
            try {
                client = NetworkManager.getClient(serverUrl);
            } catch {
                client = await NetworkManager.createClient(serverUrl, credentials.token, credentials.preauthSecret);
            }
            await client.getMe();
            return 'valid';
        } catch (error) {
            return isErrorWithStatusCode(error) && error.status_code === 401 ? 'invalid' : 'unreachable';
        }
    },

    isSignedOutOnPurpose: async () => {
        const records = await queryGlobalValue(GLOBAL_IDENTIFIERS.SIGNED_OUT_ON_PURPOSE)?.fetch();
        return Boolean(records?.[0]?.value);
    },

    getDoorLogin,

    // The stale cache: keychain entry, push notifications, clients, database, cookies and file caches of the server.
    wipeLocal: async (serverUrl) => {
        const result = await terminateSession(serverUrl, false);
        if ('error' in result && result.error) {
            logWarning('self-heal: wipe reported errors', serverUrl);
        }
    },

    signIn: async (serverUrl, {loginId, password}) => {
        try {
            const ping = await doPing(serverUrl, true);
            if ('error' in ping && ping.error) {
                return false;
            }
            const data = await fetchConfigAndLicense(serverUrl, true);
            if (!data.config?.DiagnosticId) {
                return false;
            }
            const serverDisplayName = (await getServerDisplayName(serverUrl)) || serverUrl;
            const result = await login(serverUrl, {serverDisplayName, loginId: loginId.toLowerCase(), password, config: data.config, license: data.license!});
            if (result.failed) {
                return false;
            }
            await storeGlobal(GLOBAL_IDENTIFIERS.SIGNED_OUT_ON_PURPOSE, false);
            return true;
        } catch {
            return false;
        }
    },
});

/** Run at launch. Never throws: a failure of the heal itself means the normal launch continues. */
export const healAtLaunch = async (): Promise<HealOutcome | undefined> => {
    try {
        if (!DatabaseManager.appDatabase) {
            return undefined;
        }
        return await healSession(realDeps());
    } catch (error) {
        logWarning('self-heal failed', error);
        return undefined;
    }
};
