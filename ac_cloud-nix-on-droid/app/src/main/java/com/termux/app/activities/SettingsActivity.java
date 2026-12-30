package com.termux.app.activities;

import android.content.Context;
import android.os.Bundle;
import android.os.Environment;

import androidx.appcompat.app.AppCompatActivity;

import android.util.TypedValue;
import android.view.ViewGroup;
import androidx.preference.PreferenceDataStore;
import com.diegonmarcos.fleet.terminalpages.AndroidSettingsKt;
import com.diegonmarcos.fleet.terminalpages.PrefStore;
import com.diegonmarcos.fleet.terminalpages.SettingsHost;
import com.termux.shared.logger.Logger;
import java.util.ArrayList;
import java.util.List;
import kotlin.Pair;
import com.termux.app.fragments.settings.termux.TerminalIOPreferencesDataStore;
import com.termux.app.fragments.settings.termux.TerminalViewPreferencesDataStore;
import com.termux.R;
import com.termux.shared.activities.ReportActivity;
import com.termux.shared.file.FileUtils;
import com.termux.shared.models.ReportInfo;
import com.termux.app.models.UserAction;
import com.termux.shared.interact.ShareUtils;
import com.termux.shared.android.PackageUtils;
import com.termux.shared.termux.settings.preferences.TermuxAPIAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxFloatAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxTaskerAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxWidgetAppSharedPreferences;
import com.termux.shared.android.AndroidUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxUtils;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.theme.NightMode;

public class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);

        setContentView(R.layout.activity_settings);
        // #2490 the pages are the shared Compose ones (ab_cloud-libs-shared/terminal-pages), the values the same stores as before
        TypedValue light = new TypedValue();
        boolean dark = getTheme().resolveAttribute(androidx.appcompat.R.attr.isLightTheme, light, true) && light.data == 0;
        AndroidSettingsKt.showTerminalSettings((ViewGroup) findViewById(R.id.settings), new Host(this), dark);

        AppCompatActivityUtils.setToolbar(this, com.termux.shared.R.id.toolbar);
        AppCompatActivityUtils.setShowBackButtonInActionBar(this, true);
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    /** What the shared pages need from this device: texts, stores, the hide rules of the former preference screen, and its actions. */
    private static final class Host implements SettingsHost {
        private final Context context;

        Host(Context context) {
            this.context = context;
        }

        @Override
        public String text(String name) {
            String pkg = context.getResources().getResourcePackageName(R.string.about_preference_title);
            return context.getString(context.getResources().getIdentifier(name, "string", pkg));
        }

        @Override
        public PrefStore store(String id) {
            return AndroidSettingsKt.asPrefStore(dataStore(id));
        }

        private PreferenceDataStore dataStore(String id) {
            switch (id) {
                case "debugging":
                    return com.termux.app.fragments.settings.termux.DebuggingPreferencesDataStore.getInstance(context);
                case "terminal_io":
                    return TerminalIOPreferencesDataStore.getInstance(context);
                case "terminal_view":
                    return TerminalViewPreferencesDataStore.getInstance(context);
                case "api.debugging":
                    return com.termux.app.fragments.settings.termux_api.DebuggingPreferencesDataStore.getInstance(context);
                case "float.debugging":
                    return com.termux.app.fragments.settings.termux_float.DebuggingPreferencesDataStore.getInstance(context);
                case "tasker.debugging":
                    return com.termux.app.fragments.settings.termux_tasker.DebuggingPreferencesDataStore.getInstance(context);
                case "widget.debugging":
                    return com.termux.app.fragments.settings.termux_widget.DebuggingPreferencesDataStore.getInstance(context);
                default:
                    throw new IllegalArgumentException("no preference store " + id);
            }
        }

        @Override
        public boolean shown(String key) {
            // If failed to get app preferences, then likely app is not installed, so do not show its preference
            switch (key) {
                case "termux_api":
                    return TermuxAPIAppSharedPreferences.build(context, false) != null;
                case "termux_float":
                    return TermuxFloatAppSharedPreferences.build(context, false) != null;
                case "termux_tasker":
                    return TermuxTaskerAppSharedPreferences.build(context, false) != null;
                case "termux_widget":
                    return TermuxWidgetAppSharedPreferences.build(context, false) != null;
                case "donate":
                    String signingCertificateSHA256Digest = PackageUtils.getSigningCertificateSHA256DigestForPackage(context);
                    if (signingCertificateSHA256Digest == null) return false;
                    // If APK is a Google Playstore release, then do not show the donation link
                    // since Termux isn't exempted from the playstore policy donation links restriction
                    // Check Fund solicitations: https://pay.google.com/intl/en_in/about/policy/
                    String apkRelease = TermuxUtils.getAPKRelease(signingCertificateSHA256Digest);
                    return !(apkRelease == null || apkRelease.equals(TermuxConstants.APK_RELEASE_GOOGLE_PLAYSTORE_SIGNING_CERTIFICATE_SHA256_DIGEST));
                default:
                    return false;
            }
        }

        @Override
        public List<Pair<String, String>> choices(String key) {
            List<Pair<String, String>> out = new ArrayList<>();
            if (!"log_level".equals(key)) return out;
            CharSequence[] logLevels = Logger.getLogLevelsArray();
            CharSequence[] logLevelLabels = Logger.getLogLevelLabelsArray(context, logLevels, true);
            for (int i = 0; i < logLevels.length; i++)
                out.add(new Pair<>(logLevels[i].toString(), logLevelLabels[i].toString()));
            return out;
        }

        @Override
        public void run(String key) {
            switch (key) {
                // #1512 Shell broker: opens the SuperApp's arm flow (the privileged channel is the SuperApp's, rish goes through its broker).
                case "adb_shell":
                    com.diegonmarcos.superapp.shellclient.ShellClient.Companion.openArmPage(context);
                    break;
                case "about":
                    new Thread() {
                        @Override
                        public void run() {
                            String title = "About";

                            StringBuilder aboutString = new StringBuilder();
                            aboutString.append(TermuxUtils.getAppInfoMarkdownString(context, TermuxUtils.AppInfoMode.TERMUX_AND_PLUGIN_PACKAGES));
                            aboutString.append("\n\n").append(AndroidUtils.getDeviceInfoMarkdownString(context, true));
                            aboutString.append("\n\n").append(TermuxUtils.getImportantLinksMarkdownString(context));

                            String userActionName = UserAction.ABOUT.getName();

                            ReportInfo reportInfo = new ReportInfo(userActionName,
                                TermuxConstants.TERMUX_APP.TERMUX_SETTINGS_ACTIVITY_NAME, title);
                            reportInfo.setReportString(aboutString.toString());
                            reportInfo.setReportSaveFileLabelAndPath(userActionName,
                                Environment.getExternalStorageDirectory() + "/" +
                                    FileUtils.sanitizeFileName(TermuxConstants.TERMUX_APP_NAME + "-" + userActionName + ".log", true, true));

                            ReportActivity.startReportActivity(context, reportInfo);
                        }
                    }.start();
                    break;
                case "donate":
                    ShareUtils.openUrl(context, TermuxConstants.TERMUX_DONATE_URL);
                    break;
                default:
                    break;
            }
        }
    }
}
