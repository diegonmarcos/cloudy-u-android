/*
 * Copyright (C) 2008 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */

package helium314.keyboard.latin;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Message;
import android.os.Process;
import android.util.PrintWriterPrinter;
import android.util.Printer;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InlineSuggestion;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.view.inputmethod.InputMethodSubtype;

import helium314.keyboard.accessibility.AccessibilityUtils;
import helium314.keyboard.compat.ConfigurationCompatKt;
import helium314.keyboard.compat.EditorInfoCompatUtils;
import helium314.keyboard.compat.ImeCompat;
import helium314.keyboard.event.HapticEvent;
import helium314.keyboard.keyboard.KeyboardActionListener;
import helium314.keyboard.keyboard.KeyboardActionListenerImpl;
import helium314.keyboard.keyboard.emoji.EmojiPalettesView;
import helium314.keyboard.keyboard.emoji.EmojiSearchActivity;
import helium314.keyboard.keyboard.internal.KeyboardIconsSet;
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode;
import helium314.keyboard.latin.common.InsetsOutlineProvider;
import helium314.keyboard.dictionarypack.DictionaryPackConstants;
import helium314.keyboard.event.Event;
import helium314.keyboard.event.InputTransaction;
import helium314.keyboard.keyboard.Keyboard;
import helium314.keyboard.keyboard.KeyboardId;
import helium314.keyboard.keyboard.KeyboardLayoutSet;
import helium314.keyboard.keyboard.KeyboardSwitcher;
import helium314.keyboard.keyboard.MainKeyboardView;
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo;
import helium314.keyboard.latin.common.ColorType;
import helium314.keyboard.latin.common.Constants;
import helium314.keyboard.latin.common.CoordinateUtils;
import helium314.keyboard.latin.common.InputPointers;
import helium314.keyboard.latin.common.ViewOutlineProviderUtilsKt;
import helium314.keyboard.latin.define.DebugFlags;
import helium314.keyboard.latin.inputlogic.InputLogic;
import helium314.keyboard.latin.personalization.PersonalizationHelper;
import helium314.keyboard.latin.settings.Settings;
import helium314.keyboard.latin.settings.SettingsValues;
import helium314.keyboard.latin.suggestions.SuggestionStripView;
import helium314.keyboard.latin.suggestions.SuggestionStripViewAccessor;
import helium314.keyboard.latin.touchinputconsumer.GestureConsumer;
import helium314.keyboard.latin.utils.ColorUtilKt;
import helium314.keyboard.latin.utils.FloatingKeyboardUtils;
import helium314.keyboard.latin.utils.FoldableUtils;
import helium314.keyboard.latin.utils.GestureDataGatheringKt;
import helium314.keyboard.latin.utils.GestureDataGatheringSettings;
import helium314.keyboard.latin.utils.InlineAutofillUtils;
import helium314.keyboard.latin.utils.JniUtils;
import helium314.keyboard.latin.utils.KtxKt;
import helium314.keyboard.latin.utils.LeakGuardHandlerWrapper;
import helium314.keyboard.latin.utils.Log;
import helium314.keyboard.latin.utils.LogTakeout;
import helium314.keyboard.latin.utils.BackgroundGatheringCache;
import helium314.keyboard.latin.utils.RecapitalizeMode;
import helium314.keyboard.latin.utils.StatsUtils;
import helium314.keyboard.latin.utils.StatsUtilsManager;
import helium314.keyboard.latin.utils.SubtypeLocaleUtils;
import helium314.keyboard.latin.utils.SubtypeSettings;
import helium314.keyboard.latin.utils.SubtypeState;
import helium314.keyboard.latin.utils.ToolbarMode;
import helium314.keyboard.settings.SettingsActivity2;
import kotlin.Unit;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;

/**
 * Input method implementation for Qwerty'ish keyboard.
 */
public class LatinIME extends InputMethodService implements
        SuggestionStripView.Listener, SuggestionStripViewAccessor,
        DictionaryFacilitator.DictionaryInitializationListener {
    static final String TAG = LatinIME.class.getSimpleName();
    private static final boolean TRACE = false;

    private static final int EXTENDED_TOUCHABLE_REGION_HEIGHT = 100;
    private static final int PERIOD_FOR_AUDIO_AND_HAPTIC_FEEDBACK_IN_KEY_REPEAT = 2;
    private static final int PENDING_IMS_CALLBACK_DURATION_MILLIS = 800;
    static final long DELAY_WAIT_FOR_DICTIONARY_LOAD_MILLIS = TimeUnit.SECONDS.toMillis(2);
    static final long DELAY_DEALLOCATE_MEMORY_MILLIS = TimeUnit.SECONDS.toMillis(10);

    /**
     * The name of the scheme used by the Package Manager to warn of a new package installation,
     * replacement or removal.
     */
    private static final String SCHEME_PACKAGE = "package";

    final Settings mSettings;
    public final KeyboardActionListener mKeyboardActionListener;
    private int mOriginalNavBarColor = 0;
    private int mOriginalNavBarFlags = 0;

    // UIHandler is needed when creating InputLogic
    public final UIHandler mHandler = new UIHandler(this);
    private DictionaryFacilitator mDictionaryFacilitator = // non-final for active gesture data gathering, revert when data gathering phase is done (end of 2026 latest)
            DictionaryFacilitatorProvider.getDictionaryFacilitator(false);
    private final DictionaryFacilitator mOriginalDictionaryFacilitator = mDictionaryFacilitator;
    final InputLogic mInputLogic = new InputLogic(this, this, mDictionaryFacilitator);
    // Tier 3 of the fleet autofill (a0_docs/eng-specs/autofill-3-tier.md): Suppression Mode, the two
    // suggestion rows (row 1 = Vault inline only, row 2 = our own), and Cloud Account SOT candidates.
    final ImeAutofillController mImeAutofill = new ImeAutofillController(this);

    // TODO: Move these {@link View}s to {@link KeyboardSwitcher}.
    private View mInputView;
    private InsetsOutlineProvider mInsetsUpdater;
    private SuggestionStripView mSuggestionStripView;
    // SuperApp addition (patch 0001): Gboard-style live translate bar, hosted at
    // the top of the keyboard frame. Toggled by long-pressing the TRANSLATE key.
    private com.diegonmarcos.superapp.translate.TranslateBarView mTranslateBar;
    // SuperApp addition (patch 0005): offline Vosk voice dictation bar, hosted at
    // the top of the keyboard frame like the translate bar. Toggled by the mic key.
    private com.diegonmarcos.superapp.voice.VoiceBarView mVoiceBar;
    // SuperApp addition (patch 0011): toggle-able emoji/sticker/GIF search bar,
    // hosted the same way as the translate bar. Replaces the old always-visible
    // in-panel emoji-only search field.
    private helium314.keyboard.keyboard.emoji.EmojiSearchBarView mEmojiSearchBar;
    @Nullable private helium314.keyboard.latin.debug.KeyboardDebugReceiver mDebugReceiver;

    // SuperApp: the Text Enhancements bar (ENHANCE toolbar key, short tap).
    private EnhanceBarView mEnhanceBar;

    private RichInputMethodManager mRichImm;
    final KeyboardSwitcher mKeyboardSwitcher;
    private final SubtypeState mSubtypeState = new SubtypeState((InputMethodSubtype subtype) -> { switchToSubtype(subtype); return Unit.INSTANCE; });
    private final StatsUtilsManager mStatsUtilsManager;
    // Working variable for {@link #startShowingInputView()} and
    // {@link #onEvaluateInputViewShown()}.
    private boolean mIsExecutingStartShowingInputView;

    // Used for re-initialize keyboard layout after onConfigurationChange.
    @Nullable
    private Context mDisplayContext;

    // Object for reacting to adding/removing a dictionary pack.
    private final BroadcastReceiver mDictionaryPackInstallReceiver =
            new DictionaryPackInstallBroadcastReceiver(this);

    private final BroadcastReceiver mDictionaryDumpBroadcastReceiver =
            new DictionaryDumpBroadcastReceiver(this);

    FoldableUtils.FoldableObserver foldableObserver;

    final static class RestartAfterDeviceUnlockReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            // Restart the keyboard if credential encrypted storage is unlocked. This reloads the
            // dictionary and other data from credential-encrypted storage (with the onCreate()
            // method).
            if (Intent.ACTION_USER_UNLOCKED.equals(action)) {
                final int myPid = Process.myPid();
                Log.i(TAG, "Killing my process: pid=" + myPid);
                Process.killProcess(myPid);
            } else {
                Log.e(TAG, "Unexpected intent " + intent);
            }
        }
    }
    final RestartAfterDeviceUnlockReceiver mRestartAfterDeviceUnlockReceiver = new RestartAfterDeviceUnlockReceiver();

    private helium314.keyboard.latin.utils.InputMethodPickerView mInputPicker;

    private final boolean mIsHardwareAcceleratedDrawingEnabled;

    private GestureConsumer mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;

    private final ClipboardHistoryManager mClipboardHistoryManager = new ClipboardHistoryManager(this);

    public static final class UIHandler extends LeakGuardHandlerWrapper<LatinIME> {
        private static final int MSG_UPDATE_SHIFT_STATE = 0;
        private static final int MSG_PENDING_IMS_CALLBACK = 1;
        private static final int MSG_UPDATE_SUGGESTION_STRIP = 2;
        private static final int MSG_SHOW_GESTURE_PREVIEW_AND_SET_SUGGESTIONS = 3;
        private static final int MSG_RESUME_SUGGESTIONS = 4;
        private static final int MSG_REOPEN_DICTIONARIES = 5;
        private static final int MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED = 6;
        private static final int MSG_RESET_CACHES = 7;
        private static final int MSG_WAIT_FOR_DICTIONARY_LOAD = 8;
        private static final int MSG_DEALLOCATE_MEMORY = 9;
        private static final int MSG_SWITCH_LANGUAGE_AUTOMATICALLY = 10;
        // Update this when adding new messages
        private static final int MSG_LAST = MSG_SWITCH_LANGUAGE_AUTOMATICALLY;

        private static final int ARG1_NOT_GESTURE_INPUT = 0;
        private static final int ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT = 1;
        private static final int ARG1_SHOW_GESTURE_FLOATING_PREVIEW_TEXT = 2;
        private static final int ARG2_UNUSED = 0;
        private static final int ARG1_TRUE = 1;

        private int mDelayInMillisecondsToUpdateSuggestions;
        private int mDelayInMillisecondsToUpdateShiftState;

        public UIHandler(@NonNull final LatinIME ownerInstance) {
            super(ownerInstance);
        }

        public void onCreate() {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            final Resources res = latinIme.getResources();
            mDelayInMillisecondsToUpdateSuggestions = res.getInteger(
                    R.integer.config_delay_in_milliseconds_to_update_suggestions);
            mDelayInMillisecondsToUpdateShiftState = res.getInteger(
                    R.integer.config_delay_in_milliseconds_to_update_shift_state);
        }

        @Override
        public void handleMessage(@NonNull final Message msg) {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            switch (msg.what) {
                case MSG_UPDATE_SUGGESTION_STRIP:
                    cancelUpdateSuggestionStrip();
                    latinIme.mInputLogic.performUpdateSuggestionStripSync(
                            latinIme.mSettings.getCurrent(), msg.arg1 /* inputStyle */);
                    break;
                case MSG_UPDATE_SHIFT_STATE:
                    latinIme.mKeyboardSwitcher.requestUpdatingShiftState(latinIme.getCurrentAutoCapsState(),
                            latinIme.getCurrentRecapitalizeState());
                    break;
                case MSG_SHOW_GESTURE_PREVIEW_AND_SET_SUGGESTIONS:
                    if (msg.arg1 == ARG1_NOT_GESTURE_INPUT) {
                        final SuggestedWords suggestedWords = (SuggestedWords) msg.obj;
                        latinIme.setSuggestedWords(suggestedWords);
                    } else {
                        latinIme.showGesturePreviewAndSetSuggestions((SuggestedWords) msg.obj,
                                msg.arg1 == ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT);
                    }
                    break;
                case MSG_RESUME_SUGGESTIONS:
                    latinIme.mInputLogic.restartSuggestionsOnWordTouchedByCursor(
                            latinIme.mSettings.getCurrent(),
                            latinIme.mKeyboardSwitcher.getCurrentKeyboardScript());
                    break;
                case MSG_REOPEN_DICTIONARIES:
                    // We need to re-evaluate the currently composing word in case the script has
                    // changed.
                    postWaitForDictionaryLoad();
                    latinIme.resetDictionaryFacilitatorIfNecessary();
                    break;
                case MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED:
                    final SuggestedWords suggestedWords = (SuggestedWords) msg.obj;
                    latinIme.mInputLogic.onUpdateTailBatchInputCompleted(
                            latinIme.mSettings.getCurrent(),
                            suggestedWords, latinIme.mKeyboardSwitcher);
                    latinIme.onTailBatchInputResultShown(suggestedWords);
                    break;
                case MSG_RESET_CACHES:
                    final SettingsValues settingsValues = latinIme.mSettings.getCurrent();
                    if (latinIme.mInputLogic.retryResetCachesAndReturnSuccess(
                            msg.arg1 == ARG1_TRUE /* tryResumeSuggestions */,
                            msg.arg2 /* remainingTries */, this /* handler */)) {
                        // If we were able to reset the caches, then we can reload the keyboard.
                        // Otherwise, we'll do it when we can.
                        latinIme.mKeyboardSwitcher.reloadMainKeyboard();
                        // the deferred reload resets the layout to letters: reopen the remembered panel (#1779)
                        final EditorInfo resetEditorInfo = latinIme.getCurrentInputEditorInfo();
                        if (resetEditorInfo != null)
                            latinIme.mKeyboardSwitcher.restoreLastPanel(resetEditorInfo,
                                    latinIme.getCurrentAutoCapsState(), latinIme.getCurrentRecapitalizeState());
                    }
                    break;
                case MSG_WAIT_FOR_DICTIONARY_LOAD:
                    Log.i(TAG, "Timeout waiting for dictionary load");
                    break;
                case MSG_DEALLOCATE_MEMORY:
                    latinIme.deallocateMemory();
                    break;
                case MSG_SWITCH_LANGUAGE_AUTOMATICALLY:
                    latinIme.switchToSubtype((InputMethodSubtype) msg.obj);
                    break;
            }
        }

        public void postUpdateSuggestionStrip(final int inputStyle) {
            sendMessageDelayed(obtainMessage(MSG_UPDATE_SUGGESTION_STRIP, inputStyle,
                    0 /* ignored */), mDelayInMillisecondsToUpdateSuggestions);
        }

        public void postReopenDictionaries() {
            sendMessage(obtainMessage(MSG_REOPEN_DICTIONARIES));
        }

        public void postResumeSuggestions(final boolean shouldDelay) {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            if (!latinIme.mSettings.getCurrent().needsToLookupSuggestions()) {
                return;
            }
            removeMessages(MSG_RESUME_SUGGESTIONS);
            final int message = MSG_RESUME_SUGGESTIONS;
            if (shouldDelay) {
                sendMessageDelayed(obtainMessage(message),
                        mDelayInMillisecondsToUpdateSuggestions);
            } else {
                sendMessage(obtainMessage(message));
            }
        }

        public void postResetCaches(final boolean tryResumeSuggestions, final int remainingTries) {
            removeMessages(MSG_RESET_CACHES);
            sendMessage(obtainMessage(MSG_RESET_CACHES, tryResumeSuggestions ? 1 : 0,
                    remainingTries, null));
        }

        public void postWaitForDictionaryLoad() {
            sendMessageDelayed(obtainMessage(MSG_WAIT_FOR_DICTIONARY_LOAD),
                    DELAY_WAIT_FOR_DICTIONARY_LOAD_MILLIS);
        }

        public void cancelWaitForDictionaryLoad() {
            removeMessages(MSG_WAIT_FOR_DICTIONARY_LOAD);
        }

        public boolean hasPendingWaitForDictionaryLoad() {
            return hasMessages(MSG_WAIT_FOR_DICTIONARY_LOAD);
        }

        public void cancelUpdateSuggestionStrip() {
            removeMessages(MSG_UPDATE_SUGGESTION_STRIP);
        }

        public void cancelResumeSuggestions() {
            removeMessages(MSG_RESUME_SUGGESTIONS);
        }

        public boolean hasPendingUpdateSuggestions() {
            return hasMessages(MSG_UPDATE_SUGGESTION_STRIP);
        }

        public boolean hasPendingResumeSuggestions() {
            return hasMessages(MSG_RESUME_SUGGESTIONS);
        }

        public boolean hasPendingReopenDictionaries() {
            return hasMessages(MSG_REOPEN_DICTIONARIES);
        }

        public void postUpdateShiftState() {
            removeMessages(MSG_UPDATE_SHIFT_STATE);
            sendMessageDelayed(obtainMessage(MSG_UPDATE_SHIFT_STATE),
                    mDelayInMillisecondsToUpdateShiftState);
        }

        public void postDeallocateMemory() {
            sendMessageDelayed(obtainMessage(MSG_DEALLOCATE_MEMORY),
                    DELAY_DEALLOCATE_MEMORY_MILLIS);
        }

        public void cancelDeallocateMemory() {
            removeMessages(MSG_DEALLOCATE_MEMORY);
        }

        public boolean hasPendingDeallocateMemory() {
            return hasMessages(MSG_DEALLOCATE_MEMORY);
        }

        public void removeAllMessages() {
            for (int i = 0; i <= MSG_LAST; ++i) {
                removeMessages(i);
            }
        }

        public void showGesturePreviewAndSetSuggestions(final SuggestedWords suggestedWords,
                                                        final boolean dismissGestureFloatingPreviewText) {
            removeMessages(MSG_SHOW_GESTURE_PREVIEW_AND_SET_SUGGESTIONS);
            final int arg1 = dismissGestureFloatingPreviewText
                    ? ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT
                    : ARG1_SHOW_GESTURE_FLOATING_PREVIEW_TEXT;
            obtainMessage(MSG_SHOW_GESTURE_PREVIEW_AND_SET_SUGGESTIONS, arg1,
                    ARG2_UNUSED, suggestedWords).sendToTarget();
        }

        public void setSuggestions(final SuggestedWords suggestedWords) {
            removeMessages(MSG_SHOW_GESTURE_PREVIEW_AND_SET_SUGGESTIONS);
            obtainMessage(MSG_SHOW_GESTURE_PREVIEW_AND_SET_SUGGESTIONS,
                    ARG1_NOT_GESTURE_INPUT, ARG2_UNUSED, suggestedWords).sendToTarget();
        }

        public void showTailBatchInputResult(final SuggestedWords suggestedWords) {
            obtainMessage(MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED, suggestedWords).sendToTarget();
        }

        public void postSwitchLanguage(final InputMethodSubtype subtype) {
            obtainMessage(MSG_SWITCH_LANGUAGE_AUTOMATICALLY, subtype).sendToTarget();
        }

        // Working variables for the following methods.
        private boolean mIsOrientationChanging;
        private boolean mPendingSuccessiveImsCallback;
        private boolean mHasPendingStartInput;
        private boolean mHasPendingFinishInputView;
        private boolean mHasPendingFinishInput;
        private EditorInfo mAppliedEditorInfo;

        public void startOrientationChanging() {
            removeMessages(MSG_PENDING_IMS_CALLBACK);
            resetPendingImsCallback();
            mIsOrientationChanging = true;
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            if (latinIme.isInputViewShown()) {
                latinIme.mKeyboardSwitcher.saveKeyboardState();
            }
        }

        private void resetPendingImsCallback() {
            mHasPendingFinishInputView = false;
            mHasPendingFinishInput = false;
            mHasPendingStartInput = false;
        }

        private void executePendingImsCallback(final LatinIME latinIme, final EditorInfo editorInfo,
                                               boolean restarting) {
            if (mHasPendingFinishInputView) {
                latinIme.onFinishInputViewInternal(mHasPendingFinishInput);
            }
            if (mHasPendingFinishInput) {
                latinIme.onFinishInputInternal();
            }
            if (mHasPendingStartInput) {
                latinIme.onStartInputInternal(editorInfo, restarting);
            }
            resetPendingImsCallback();
        }

        public void onStartInput(final EditorInfo editorInfo, final boolean restarting) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the second onStartInput after orientation changed.
                mHasPendingStartInput = true;
            } else {
                if (mIsOrientationChanging && restarting) {
                    // This is the first onStartInput after orientation changed.
                    mIsOrientationChanging = false;
                    mPendingSuccessiveImsCallback = true;
                }
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, editorInfo, restarting);
                    latinIme.onStartInputInternal(editorInfo, restarting);
                }
            }
        }

        public void onStartInputView(final EditorInfo editorInfo, final boolean restarting) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)
                    && KeyboardId.equivalentEditorInfoForKeyboard(editorInfo, mAppliedEditorInfo)) {
                // Typically this is the second onStartInputView after orientation changed.
                resetPendingImsCallback();
            } else {
                if (mPendingSuccessiveImsCallback) {
                    // This is the first onStartInputView after orientation changed.
                    mPendingSuccessiveImsCallback = false;
                    resetPendingImsCallback();
                    sendMessageDelayed(obtainMessage(MSG_PENDING_IMS_CALLBACK),
                            PENDING_IMS_CALLBACK_DURATION_MILLIS);
                }
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, editorInfo, restarting);
                    latinIme.onStartInputViewInternal(editorInfo, restarting);
                    mAppliedEditorInfo = editorInfo;
                }
                cancelDeallocateMemory();
            }
        }

        public void onFinishInputView(final boolean finishingInput) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the first onFinishInputView after orientation changed.
                mHasPendingFinishInputView = true;
            } else {
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    latinIme.onFinishInputViewInternal(finishingInput);
                    mAppliedEditorInfo = null;
                }
                if (!hasPendingDeallocateMemory()) {
                    postDeallocateMemory();
                }
            }
        }

        public void onFinishInput() {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the first onFinishInput after orientation changed.
                mHasPendingFinishInput = true;
            } else {
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, null, false);
                    latinIme.onFinishInputInternal();
                }
            }
        }
    }

    // Loading the native library eagerly to avoid unexpected UnsatisfiedLinkError at the initial
    // JNI call as much as possible.
    static {
        JniUtils.loadNativeLibrary();
    }

    public LatinIME() {
        super();
        mSettings = Settings.getInstance();
        mKeyboardSwitcher = KeyboardSwitcher.getInstance();
        mStatsUtilsManager = StatsUtilsManager.getInstance();
        mKeyboardActionListener = new KeyboardActionListenerImpl(this, mInputLogic);
        mIsHardwareAcceleratedDrawingEnabled = this.enableHardwareAcceleration();
        Log.i(TAG, "Hardware accelerated drawing: " + mIsHardwareAcceleratedDrawingEnabled);
    }

    @Override
    public void onCreate() {
        mSettings.startListener();
        helium314.keyboard.latin.keylogger.Keylogger.INSTANCE.purgeNow(this); // #1991 the 7-day purge runs whenever the keyboard starts
        KeyboardIconsSet.Companion.getInstance().loadIcons(this);
        mRichImm = RichInputMethodManager.getInstance();
        AudioAndHapticFeedbackManager.init(this);
        AccessibilityUtils.init(this);
        mStatsUtilsManager.onCreate(this, mDictionaryFacilitator);
        mDisplayContext = KtxKt.getDisplayContext(this);
        KeyboardSwitcher.init(this);
        super.onCreate();

        loadSettings();
        mClipboardHistoryManager.onCreate();
        mHandler.onCreate();
        if (FoldableUtils.INSTANCE.isFoldable())
            foldableObserver = new FoldableUtils.FoldableObserver(this);

        // Register to receive ringer mode change.
        final IntentFilter filter = new IntentFilter();
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        registerReceiver(mRingerModeChangeReceiver, filter);

        // Register to receive installation and removal of a dictionary pack.
        final IntentFilter packageFilter = new IntentFilter();
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addDataScheme(SCHEME_PACKAGE);
        registerReceiver(mDictionaryPackInstallReceiver, packageFilter);

        final IntentFilter newDictFilter = new IntentFilter();
        newDictFilter.addAction(DictionaryPackConstants.NEW_DICTIONARY_INTENT_ACTION);
        // RECEIVER_EXPORTED is necessary because apparently Android 15 (and others?) don't recognize if the sender and receiver are the same app, see https://github.com/HeliBorg/HeliBoard/pull/1756
        ContextCompat.registerReceiver(this, mDictionaryPackInstallReceiver, newDictFilter, ContextCompat.RECEIVER_EXPORTED);

        final IntentFilter dictDumpFilter = new IntentFilter();
        dictDumpFilter.addAction(DictionaryDumpBroadcastReceiver.DICTIONARY_DUMP_INTENT_ACTION);
        ContextCompat.registerReceiver(this, mDictionaryDumpBroadcastReceiver, dictDumpFilter, ContextCompat.RECEIVER_NOT_EXPORTED);

        final IntentFilter restartAfterUnlockFilter = new IntentFilter();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            restartAfterUnlockFilter.addAction(Intent.ACTION_USER_UNLOCKED);
        registerReceiver(mRestartAfterDeviceUnlockReceiver, restartAfterUnlockFilter);

        // the CI screenshot job's hands: only in a debuggable build, only for the adb shell (android.permission.DUMP)
        mDebugReceiver = helium314.keyboard.latin.debug.KeyboardDebugReceiver.registerIfDebuggable(this);
        // Configs ▸ Translation ▸ Routing: ML libs vs OpenRouter, around the client the app registered.
        RoutedTranslateEngineClient.install(this);

        StatsUtils.onCreate(mSettings.getCurrent(), mRichImm);
    }

    private void loadSettings() {
        final Locale locale = mRichImm.getCurrentSubtypeLocale();
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        final InputAttributes inputAttributes = new InputAttributes(
                editorInfo, isFullscreenMode(), getPackageName());
        mSettings.loadSettings(this, locale, inputAttributes);
        final SettingsValues currentSettingsValues = mSettings.getCurrent();
        AudioAndHapticFeedbackManager.getInstance().onSettingsChanged(currentSettingsValues);
        // This method is called on startup and language switch, before the new layout has
        // been displayed. Opening dictionaries never affects responsivity as dictionaries are
        // asynchronously loaded.
        if (!mHandler.hasPendingReopenDictionaries()) {
            resetDictionaryFacilitatorIfNecessary();
        }
        refreshPersonalizationDictionarySession(currentSettingsValues);
        mInputLogic.mSuggest.clearNextWordSuggestionsCache();
        mInputLogic.updateEmojiDictionary(locale);
        mStatsUtilsManager.onLoadSettings(this, currentSettingsValues);
    }

    private void refreshPersonalizationDictionarySession(
            final SettingsValues currentSettingsValues) {
        if (!currentSettingsValues.mUsePersonalizedDicts) {
            // Remove user history dictionaries.
            PersonalizationHelper.removeAllUserHistoryDictionaries(this);
            mDictionaryFacilitator.clearUserHistoryDictionary(this);
        }
    }

    // Note that this method is called from a non-UI thread.
    @Override
    public void onUpdateMainDictionaryAvailability(final boolean isMainDictionaryAvailable) {
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.setMainDictionaryAvailability(isMainDictionaryAvailable);
        }
        if (mHandler.hasPendingWaitForDictionaryLoad()) {
            mHandler.cancelWaitForDictionaryLoad();
            mHandler.postResumeSuggestions(false /* shouldDelay */);
        }
    }

    void resetDictionaryFacilitatorIfNecessary() {
        final Locale subtypeSwitcherLocale = mRichImm.getCurrentSubtypeLocale();
        final Locale subtypeLocale;
        if (subtypeSwitcherLocale == null) {
            // This happens in very rare corner cases - for example, immediately after a switch
            // to LatinIME has been requested, about a frame later another switch happens. In this
            // case, we are about to go down but we still don't know it, however the system tells
            // us there is no current subtype.
            Log.e(TAG, "System is reporting no current subtype.");
            subtypeLocale = ConfigurationCompatKt.locale(getResources().getConfiguration());
        } else {
            subtypeLocale = subtypeSwitcherLocale;
        }
        final ArrayList<Locale> locales = new ArrayList<>();
        locales.add(subtypeLocale);
        locales.addAll(mSettings.getCurrent().mSecondaryLocales);
        if (mDictionaryFacilitator.usesSameSettings(
                locales,
                mSettings.getCurrent().mUseContactsDictionary,
                mSettings.getCurrent().mUseAppsDictionary,
                mSettings.getCurrent().mUsePersonalizedDicts
        )) {
            return;
        }
        resetDictionaryFacilitator(subtypeLocale);
    }

    /**
     * Reset the facilitator by loading dictionaries for the given locale and
     * the current settings values.
     *
     * @param locale the locale
     */
    // TODO: make sure the current settings always have the right locales, and read from them.
    private void resetDictionaryFacilitator(@NonNull final Locale locale) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        try {
            mDictionaryFacilitator.resetDictionaries(this, locale,
                settingsValues.mUseContactsDictionary, settingsValues.mUseAppsDictionary,
                settingsValues.mUsePersonalizedDicts, false, "", this);
        } catch (Throwable e) {
            // this should not happen, but in case it does we at least want to show a keyboard
            Log.e(TAG, "Could not reset dictionary facilitator, please fix ASAP", e);
        }
        mInputLogic.mSuggest.setAutoCorrectionThreshold(settingsValues.mAutoCorrectionThreshold);
    }

    /**
     * Reset suggest by loading the main dictionary of the current locale.
     */
    /* package private */ void resetSuggestMainDict() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this, mDictionaryFacilitator.getMainLocale(),
                settingsValues.mUseContactsDictionary, settingsValues.mUseAppsDictionary,
                settingsValues.mUsePersonalizedDicts, true, "", this);
        mKeyboardSwitcher.setThemeNeedsReload(); // necessary for emoji search
        EmojiPalettesView.closeDictionaryFacilitator();
        EmojiSearchActivity.Companion.closeDictionaryFacilitator();
        if (mEmojiSearchBar != null) mEmojiSearchBar.closeDictionaryFacilitator();
    }

    // used for debug
    public String getLocaleAndConfidenceInfo() {
        return mDictionaryFacilitator.localesAndConfidences();
    }

    @Override
    public void onDestroy() {
        try { LogTakeout.INSTANCE.dump(this, "cloud-keyboard-log.log"); } catch (Throwable ignored) { }
        mClipboardHistoryManager.onDestroy();
        mDictionaryFacilitator.closeDictionaries();
        mSettings.onDestroy();
        if (foldableObserver != null)
            foldableObserver.unregister(this);
        unregisterReceiver(mRingerModeChangeReceiver);
        unregisterReceiver(mDictionaryPackInstallReceiver);
        unregisterReceiver(mDictionaryDumpBroadcastReceiver);
        unregisterReceiver(mRestartAfterDeviceUnlockReceiver);
        if (mDebugReceiver != null) unregisterReceiver(mDebugReceiver);
        mStatsUtilsManager.onDestroy(this /* context */);
        super.onDestroy();
        mHandler.removeCallbacksAndMessages(null);
        deallocateMemory();
    }

    private boolean isImeSuppressedByHardwareKeyboard() {
        final KeyboardSwitcher switcher = KeyboardSwitcher.getInstance();
        return !onEvaluateInputViewShown() && switcher.isImeSuppressedByHardwareKeyboard(
                mSettings.getCurrent(), switcher.getKeyboardSwitchState());
    }

    @Override
    public void onConfigurationChanged(final Configuration conf) {
        SettingsValues settingsValues = mSettings.getCurrent();
        Log.i(TAG, "onConfigurationChanged");
        SubtypeSettings.INSTANCE.reloadSystemLocales(this);
        if (settingsValues.mDisplayOrientation != conf.orientation) {
            mHandler.startOrientationChanging();
            mInputLogic.onOrientationChange(mSettings.getCurrent());
        }
        if (settingsValues.mHasHardwareKeyboard != Settings.readHasHardwareKeyboard(conf)) {
            // If the state of having a hardware keyboard changed, then we want to reload the
            // settings to adjust for that.
            // TODO: we should probably do this unconditionally here, rather than only when we
            // have a change in hardware keyboard configuration.
            loadSettings();
            if (isImeSuppressedByHardwareKeyboard()) {
                // We call cleanupInternalStateForFinishInput() because it's the right thing to do;
                // however, it seems at the moment the framework is passing us a seemingly valid
                // but actually non-functional InputConnection object. So if this bug ever gets
                // fixed we'll be able to remove the composition, but until it is this code is
                // actually not doing much.
                cleanupInternalStateForFinishInput();
            }
        }
        // KeyboardSwitcher will check by itself if theme update is necessary
        mKeyboardSwitcher.updateKeyboardTheme(KtxKt.getDisplayContext(this));
        super.onConfigurationChanged(conf);
    }

    @Override
    public void onInitializeInterface() {
        mDisplayContext = KtxKt.getDisplayContext(this);
        Log.d(TAG, "onInitializeInterface");
        mKeyboardSwitcher.updateKeyboardTheme(mDisplayContext);
    }

    @Override
    public View onCreateInputView() {
        Log.i(TAG, "onCreateInputView (locked=" + mSettings.getCurrent().mIsLocked + ")");
        StatsUtils.onCreateInputView();
        return mKeyboardSwitcher.onCreateInputView(KtxKt.getDisplayContext(this), mIsHardwareAcceleratedDrawingEnabled);
    }

    @Override
    public void setInputView(final View view) {
        super.setInputView(view);
        mInputView = view;
        mInsetsUpdater = ViewOutlineProviderUtilsKt.setInsetsOutlineProvider(view);
        KtxKt.updateSoftInputWindowLayoutParameters(this, mInputView);
        updateSuggestionStripView(view);
        rehostPanels();
    }

    /**
     * The vertical LinearLayout of the CURRENT input view that the bars are hosted in
     * (the parent of strip_container), or null before there is one.
     */
    @Nullable
    private android.widget.LinearLayout panelFrame() {
        if (mInputView == null) return null;
        final View strip = mInputView.findViewById(R.id.strip_container);
        return strip != null && strip.getParent() instanceof android.widget.LinearLayout
                ? (android.widget.LinearLayout) strip.getParent() : null;
    }

    /**
     * Make [panel] the first child of the CURRENT keyboard frame.
     *
     * THE BLACK TRANSLATE BOX. The bars are created once and kept, but the input view
     * they live in is not: a day/night switch, a keyboard theme change, a rotation and
     * the locked-config re-inflation of #776 all build a NEW input view and hand it to
     * setInputView. The toggles used to add a bar to the frame only when they created
     * it, so after any of those the bar stayed a child of the OLD, detached frame.
     * Tapping Translate then made an invisible view VISIBLE; onComputeInsets still
     * subtracted its remembered height, so the app was pushed up over an empty strip
     * of IME window that nothing draws in - a black box - and every key went into a
     * text box nobody could see, with no close button to get out. Every bar is now
     * re-parented here, on each open and on each new input view.
     */
    private static void hostPanel(@Nullable final View panel, @Nullable final android.widget.LinearLayout frame) {
        if (panel == null || frame == null || panel.getParent() == frame) return;
        if (panel.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup) panel.getParent()).removeView(panel);
        frame.addView(panel, 0);
    }

    /** A bar counts as up only while it is visible INSIDE the current frame - never a stale one. */
    private boolean isPanelUp(@Nullable final View panel) {
        return panel != null && panel.getVisibility() == View.VISIBLE && panel.getParent() != null
                && panel.getParent() == panelFrame();
    }

    /** setInputView: carry every bar, open or not, into the new input view, re-themed. */
    private void rehostPanels() {
        final android.widget.LinearLayout frame = panelFrame();
        hostPanel(mTranslateBar, frame);
        hostPanel(mVoiceBar, frame);
        hostPanel(mEmojiSearchBar, frame);
        hostPanel(mEnhanceBar, frame);
        hostPanel(mInputPicker, frame);
        if (mTranslateBar != null) {
            mTranslateBar.setPalette(translatePalette());
            mTranslateBar.setMaxHeight(translateBarMaxHeight());
        }
    }

    /** The translate bar's colours, from the keyboard theme in force right now. */
    private com.diegonmarcos.superapp.translate.TranslatePalette translatePalette() {
        final helium314.keyboard.latin.common.Colors colors = mSettings.getCurrent().mColors;
        if (colors == null) return com.diegonmarcos.superapp.translate.TranslatePalette.Companion.getDARK();
        return com.diegonmarcos.superapp.translate.TranslatePalette.Companion.fromKeyboard(
                colors.get(ColorType.MAIN_BACKGROUND),
                colors.get(ColorType.KEY_TEXT),
                colors.get(ColorType.KEY_BACKGROUND),
                colors.get(ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND));
    }

    /**
     * The translate bar may be as tall as the keys under it and no taller, so the
     * keyboard and the bar together never cover more than twice the keyboard. Before
     * the keys have been laid out, 40% of the screen stands in.
     */
    private int translateBarMaxHeight() {
        final View keys = mKeyboardSwitcher.getWrapperView();
        final int h = keys != null ? keys.getHeight() : 0;
        return h > 0 ? h : (int) (getResources().getDisplayMetrics().heightPixels * 0.4f);
    }

    public void updateSuggestionStripView(View view) {
        mSuggestionStripView = mSettings.getCurrent().mToolbarMode == ToolbarMode.HIDDEN || isEmojiSearch()?
                        null : view.findViewById(R.id.suggestion_strip_view);
        if (hasSuggestionStripView()) {
            mSuggestionStripView.setRtl(mRichImm.getCurrentSubtype().isRtlSubtype());
            mSuggestionStripView.setListener(this, view);
            // #776: the strip being (re-)attached is where a row built for another mode
            // (HIDDEN while the keyguard was locked) used to survive the unlock.
            mKeyboardSwitcher.requestToolbarCheck("strip attached");
        }
    }

    /**
     * SuperApp addition (patch 0001): toggle the live translate bar. Hosted as
     * the first child of the keyboard frame (the vertical LinearLayout that owns
     * strip_container), so it sits above the suggestion strip and pushes the
     * keys down — Gboard-style. Field-observe model: it reads + live-translates
     * the field on each onUpdateSelection while visible.
     */
    public void toggleTranslateBar() {
        if (mInputView == null) return;
        final View strip = mInputView.findViewById(R.id.strip_container);
        if (strip == null || !(strip.getParent() instanceof android.widget.LinearLayout)) return;
        final android.widget.LinearLayout frame = (android.widget.LinearLayout) strip.getParent();
        final boolean opening = !isPanelUp(mTranslateBar);
        if (opening) { hideEmojiSearchBar(); hideVoiceBar(); hideEnhanceBar(); }
        if (mTranslateBar == null)
            mTranslateBar = new com.diegonmarcos.superapp.translate.TranslateBarView(this);
        hostPanel(mTranslateBar, frame);
        if (!opening) {
            hideTranslateBar();
        } else {
            mTranslateBar.setPalette(translatePalette());
            mTranslateBar.setMaxHeight(translateBarMaxHeight());
            // Commit whatever word was mid-compose in the field before the bar opens.
            // The bar composes its own text there, and setComposingText would otherwise
            // REPLACE the user's half-typed word with a translation of something else.
            mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
            // Re-bind on EVERY open: the active subtype language is the bar's
            // detection fallback + default target, and the user may have switched
            // language since the bar was first created.
            final java.util.Locale loc = mRichImm.getCurrentSubtypeLocale();
            final String kbLang = (loc != null && !loc.getLanguage().isEmpty()) ? loc.getLanguage() : "en";
            mTranslateBar.bind(this::getCurrentInputConnection, kbLang, this::hideTranslateBar);
            mTranslateBar.setVisibility(View.VISIBLE);
            mTranslateBar.onShown();
        }
    }

    public void hideTranslateBar() {
        if (mTranslateBar == null) return;
        // Before it goes: a composing region left behind would leave the app's own text
        // provisional and underlined with nothing watching it any more.
        mTranslateBar.onHidden();
        mTranslateBar.setVisibility(View.GONE);
    }

    /**
     * SuperApp addition (patch 0011): toggle the emoji/sticker/GIF search bar.
     * Hosted identically to the translate bar (first child of the keyboard
     * frame) so the keyboard itself stays visible underneath it.
     */
    public void toggleEmojiSearchBar() {
        if (mInputView == null) return;
        final View strip = mInputView.findViewById(R.id.strip_container);
        if (strip == null || !(strip.getParent() instanceof android.widget.LinearLayout)) return;
        final android.widget.LinearLayout frame = (android.widget.LinearLayout) strip.getParent();
        final boolean opening = !isPanelUp(mEmojiSearchBar);
        if (opening) { hideTranslateBar(); hideVoiceBar(); hideEnhanceBar(); }
        if (mEmojiSearchBar == null) {
            mEmojiSearchBar = new helium314.keyboard.keyboard.emoji.EmojiSearchBarView(this);
            final java.util.Locale loc = mRichImm.getCurrentSubtypeLocale();
            mEmojiSearchBar.bind(this::getCurrentInputConnection,
                    info -> mKeyboardActionListener.onContent(info),
                    loc != null ? loc : java.util.Locale.getDefault(),
                    this::hideEmojiSearchBar);
        }
        hostPanel(mEmojiSearchBar, frame);
        if (!opening) {
            hideEmojiSearchBar();
        } else {
            mEmojiSearchBar.setVisibility(View.VISIBLE);
            mEmojiSearchBar.onShown();
        }
    }

    public void hideEmojiSearchBar() {
        if (mEmojiSearchBar != null) mEmojiSearchBar.setVisibility(View.GONE);
    }

    /** SuperApp (patch 0011): true while the emoji search bar is shown — LatinIME
     *  routes key presses into it instead of the app field. */
    public boolean isEmojiSearchBarActive() {
        return isPanelUp(mEmojiSearchBar);
    }

    /** #1103: the height in px of the emoji search results box while it is up, 0 otherwise (the CI state check reads it). */
    public int getEmojiSearchBarHeightPx() {
        return isPanelUp(mEmojiSearchBar) ? mEmojiSearchBar.getHeight() : 0;
    }

    /** SuperApp (patch 0001): true while the translate bar is shown — LatinIME
     *  routes key presses into it instead of the app field. */
    public boolean isTranslateBarActive() {
        return isPanelUp(mTranslateBar);
    }

    /**
     * SuperApp: toggle the Text Enhancements bar, hosted exactly like the translate
     * bar (first child of the keyboard frame, above the suggestion strip). A short
     * tap on the ENHANCE toolbar key opens it — the options, the rewrite and the
     * Generate/Copy/Paste/Replace buttons all live in the bar, so nothing reaches
     * the app's field until the user asks for it. Long-pressing that key keeps the
     * old one-shot "rewrite in place" behaviour.
     */
    public void toggleEnhanceBar() { toggleEnhancePanel(false); }

    /** #1384 Draft Answer: the same panel in reply mode; its input is the newest clipboard item. */
    public void toggleAnswerBar() { toggleEnhancePanel(true); }

    /** The Enhance panel, for the debug receiver (CI screenshots). Null until it was first opened. */
    @Nullable public EnhanceBarView getEnhanceBar() { return mEnhanceBar; }

    /** Clipboard items for Draft Answer: the keyboard's clipboard history, plus the system clip as the oldest fallback. */
    private java.util.List<DraftAnswer.Clip> answerClips() {
        final java.util.ArrayList<DraftAnswer.Clip> clips = new java.util.ArrayList<>();
        for (int i = 0; i < mClipboardHistoryManager.getHistorySize(); i++) {
            final ClipboardHistoryEntry e = mClipboardHistoryManager.getHistoryEntry(i);
            if (e != null) clips.add(new DraftAnswer.Clip(e.getTimeStamp(), e.getText()));
        }
        try {
            final android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            final android.content.ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0)
                clips.add(new DraftAnswer.Clip(0L, String.valueOf(clip.getItemAt(0).coerceToText(this))));
        } catch (RuntimeException ignored) { /* a clip the keyboard may not read */ }
        return clips;
    }

    private void toggleEnhancePanel(final boolean answer) {
        if (mInputView == null) return;
        final View strip = mInputView.findViewById(R.id.strip_container);
        if (strip == null || !(strip.getParent() instanceof android.widget.LinearLayout)) return;
        final android.widget.LinearLayout frame = (android.widget.LinearLayout) strip.getParent();
        // Tapping the OTHER mode's key while the panel is up switches mode rather than closing it.
        final boolean opening = !isPanelUp(mEnhanceBar) || mEnhanceBar.isAnswerMode() != answer;
        if (opening) { hideTranslateBar(); hideVoiceBar(); hideEmojiSearchBar(); }
        if (mEnhanceBar == null) {
            mEnhanceBar = new EnhanceBarView(this);
            mEnhanceBar.bind(this::getRichInputConnection, this::hideEnhanceBar);
            mEnhanceBar.setClipSource(this::answerClips);
        }
        hostPanel(mEnhanceBar, frame);
        if (!opening) {
            hideEnhanceBar();
        } else {
            mEnhanceBar.setVisibility(View.VISIBLE);
            mEnhanceBar.onShown(answer);
        }
    }

    public void hideEnhanceBar() {
        if (mEnhanceBar != null) mEnhanceBar.setVisibility(View.GONE);
    }

    /** SuperApp: true while the Text Enhancements bar is shown — LatinIME routes key
     *  presses into its output box instead of the app field. */
    public boolean isEnhanceBarActive() {
        return isPanelUp(mEnhanceBar);
    }

    /**
     * The IME's connection as the enhancer sees the field: RichInputConnection is what
     * knows the expected cursor position, and the whole scope/range logic in
     * TextEnhancer is written against it — same object the ENHANCE key already uses.
     */
    private RichInputConnection getRichInputConnection() {
        return mInputLogic.mConnection;
    }

    /**
     * SuperApp (patch 0005): toggle the offline voice dictation bar. Hosted as the
     * first child of the keyboard frame (above strip_container), so it sits right
     * above the keys and the keyboard stays usable below. Tap the mic key once to
     * open, again to close — closing stops + releases the mic (onHidden).
     */
    public void toggleVoiceBar() {
        if (mInputView == null) return;
        final View strip = mInputView.findViewById(R.id.strip_container);
        if (strip == null || !(strip.getParent() instanceof android.widget.LinearLayout)) return;
        final android.widget.LinearLayout frame = (android.widget.LinearLayout) strip.getParent();
        final boolean opening = !isPanelUp(mVoiceBar);
        if (opening) { hideTranslateBar(); hideEmojiSearchBar(); hideEnhanceBar(); }
        if (mVoiceBar == null) {
            mVoiceBar = new com.diegonmarcos.superapp.voice.VoiceBarView(this);
            final java.util.Locale loc = mRichImm.getCurrentSubtypeLocale();
            final String tag = (loc != null) ? loc.toLanguageTag() : "en-us";
            mVoiceBar.bind(this::getCurrentInputConnection, tag, this::hideVoiceBar);
        }
        hostPanel(mVoiceBar, frame);
        if (!opening) {
            hideVoiceBar();
        } else {
            mVoiceBar.setVisibility(View.VISIBLE);
            mVoiceBar.onShown();
        }
    }

    public void hideVoiceBar() {
        if (mVoiceBar != null && mVoiceBar.getVisibility() == View.VISIBLE) {
            mVoiceBar.setVisibility(View.GONE);
            mVoiceBar.onHidden();
        }
    }

    @Override
    public void setCandidatesView(final View view) {
        // To ensure that CandidatesView will never be set.
    }

    @Override
    public void onStartInput(final EditorInfo editorInfo, final boolean restarting) {
        mHandler.onStartInput(editorInfo, restarting);
    }

    @Override
    public void onStartInputView(final EditorInfo editorInfo, final boolean restarting) {
        mHandler.onStartInputView(editorInfo, restarting);
        mStatsUtilsManager.onStartInputView();
    }

    @Override
    public void onFinishInputView(final boolean finishingInput) {
        try { LogTakeout.INSTANCE.dump(this, "cloud-keyboard-log.log"); } catch (Throwable ignored) { }
        StatsUtils.onFinishInputView();
        mHandler.onFinishInputView(finishingInput);
        mStatsUtilsManager.onFinishInputView();
        mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;
        BackgroundGatheringCache.saveOrClear(this);
        // The microphone is a shared resource and the one thing here that keeps costing
        // something while the keyboard is away, so the voice bar always goes.
        hideVoiceBar(); // SuperApp (patch 0005) — stop + release mic when input ends
        // #355: A SCREEN LOCK HIDES THE INPUT VIEW WITHOUT ENDING THE INPUT SESSION, and
        // finishingInput is the platform saying which of the two happened. Both used to tear
        // these panels down, so locking the screen mid-edit discarded a rewrite the owner was
        // working on: hiding a panel means onShown() runs on the way back, and that resets the
        // box. They now survive anything short of the field itself going away.
        if (finishingInput) {
            hideTranslateBar(); // SuperApp addition (patch 0001)
            hideEnhanceBar(); // SuperApp — its target range belongs to the field we are leaving
        } else if (mTranslateBar != null) {
            // Still visible, and its typed buffer with it — but it must not leave a composing
            // region behind in the app's field with nothing watching it, or that text sits
            // there provisional and underlined for as long as the screen is off. This releases
            // exactly that, keeping what it already wrote, and nothing else.
            mTranslateBar.onHidden();
        }
    }

    @Override
    public void onFinishInput() {
        mHandler.onFinishInput();
        BackgroundGatheringCache.saveOrClear(this);
    }

    @Override
    public void onCurrentInputMethodSubtypeChanged(final InputMethodSubtype subtype) {
        // Note that the calling sequence of onCreate() and onCurrentInputMethodSubtypeChanged()
        // is not guaranteed. It may even be called at the same time on a different thread.
        if (subtype.hashCode() == 0x7000000f) {
            // For some reason sometimes the system wants to set the dummy subtype, which messes with the currently enabled subtype.
            // Now that the dummy subtype has a fixed id, we can easily avoid enabling it.
            return;
        }
        InputMethodSubtype oldSubtype = mRichImm.getCurrentSubtype().getRawSubtype();
        if (subtype.equals(oldSubtype)) {
            // onStartInput may be called more than once, resulting in duplicate subtype switches
            return;
        }

        mSubtypeState.onSubtypeChanged(oldSubtype, subtype);
        StatsUtils.onSubtypeChanged(oldSubtype, subtype);
        mRichImm.onSubtypeChanged(subtype);
        mInputLogic.onSubtypeChanged(SubtypeLocaleUtils.getCombiningRulesExtraValue(subtype),
                mSettings.getCurrent());
        loadKeyboard();
        if (hasSuggestionStripView()) {
            mSuggestionStripView.setRtl(mRichImm.getCurrentSubtype().isRtlSubtype());
        }
        mSettings.saveSubtypeForApp(mRichImm.getCurrentSubtype(), getCurrentInputEditorInfo().packageName);
    }

    /** alias to onCurrentInputMethodSubtypeChanged with a better name, as it's also used for internal switching */
    public void switchToSubtype(final InputMethodSubtype subtype) {
        onCurrentInputMethodSubtypeChanged(subtype);
    }

    private void onStartInputInternal(final EditorInfo editorInfo, final boolean restarting) {
        super.onStartInput(editorInfo, restarting);
        // Grammar Check ▸ Highlight: marks and ignores belong to one field; a new field starts clean.
        if (!restarting) { GrammarPopup.dismiss(); GrammarHighlights.session.newSession(); }

        final RichInputMethodSubtype subtypeForApp = editorInfo == null
            ? null :
            mSettings.getSubtypeForApp(editorInfo.packageName);
        final List<Locale> hintLocales = EditorInfoCompatUtils.getHintLocales(editorInfo);
        final InputMethodSubtype subtypeForLocales = mSubtypeState.getSubtypeForLocales(mRichImm, hintLocales, subtypeForApp);
        if (subtypeForLocales != null) {
            // found a better subtype using hint locales and saved-per-app subtype, that we should switch to.
            mHandler.postSwitchLanguage(subtypeForLocales);
        }
    }

    void onStartInputViewInternal(final EditorInfo editorInfo, final boolean restarting) {
        super.onStartInputView(editorInfo, restarting);

        setGestureDataGatheringMode(editorInfo, restarting);

        mDictionaryFacilitator.onStartInput();
        // Switch to the null consumer to handle cases leading to early exit below, for which we
        // also wouldn't be consuming gesture data.
        mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;
        mRichImm.refreshSubtypeCaches();
        final KeyboardSwitcher switcher = mKeyboardSwitcher;

        // If we are starting input in a different text field from before, we'll have to reload
        // settings, so currentSettingsValues can't be final.
        SettingsValues currentSettingsValues = mSettings.getCurrent();
        boolean inputTypeChanged = !currentSettingsValues.isSameInputType(editorInfo);
        boolean isDifferentTextField = !restarting || inputTypeChanged;

        // we want to reload the settings before calling updateKeyboardTheme, because updateKeyboardTheme reads SettingsValues.mToolbarMode
        if (isDifferentTextField || !currentSettingsValues.hasSameOrientation(getResources().getConfiguration())) {
            loadSettings();
            if (hasSuggestionStripView())
                mSuggestionStripView.updateVoiceKey();
        }

        switcher.updateKeyboardTheme(mDisplayContext);
        MainKeyboardView mainKeyboardView = switcher.getMainKeyboardView();
        currentSettingsValues = mSettings.getCurrent(); // settingsValues may have been reloaded
        Log.i(TAG, "onStartInputView restarting=" + restarting + " differentField=" + isDifferentTextField
                + " toolbarMode=" + currentSettingsValues.mToolbarMode + " locked=" + currentSettingsValues.mIsLocked);
        // #776: the toolbar row is built once per input view, from the settings of that
        // moment. Re-check it on every start so a row built for stale settings, or one that
        // draws nothing, is rebuilt here instead of only by a keyboard switch.
        // #843: through the view-state model, which defers it while a panel is open.
        mKeyboardSwitcher.requestToolbarCheck(restarting ? "onStartInputView(restarting)" : "onStartInputView");

        if (editorInfo == null) {
            Log.e(TAG, "Null EditorInfo in onStartInputView()");
            if (DebugFlags.DEBUG_ENABLED) {
                throw new NullPointerException("Null EditorInfo in onStartInputView()");
            }
            return;
        }
        // Tier 3 autofill: decide Normal / Suppression Mode for this field and arbitrate the two rows.
        mImeAutofill.onStartInputView(editorInfo, isDifferentTextField, mSuggestionStripView);
        Log.i(TAG, (restarting ? "Res" : "S") +"tarting input. Cursor position = " + editorInfo.initialSelStart + "," + editorInfo.initialSelEnd);
        if (DebugFlags.DEBUG_ENABLED) {
            EditorInfoCompatUtils.INSTANCE.debugLog(editorInfo, TAG);
        }

        // In landscape mode, this method gets called without the input view being created.
        if (mainKeyboardView == null) {
            return;
        }

        // Update to a gesture consumer with the current editor and IME state.
        mGestureConsumer = GestureConsumer.newInstance(editorInfo,
                mInputLogic.getPrivateCommandPerformer(),
                mRichImm.getCurrentSubtypeLocale(),
                switcher.getKeyboard());

        // Forward this event to the accessibility utilities, if enabled.
        final AccessibilityUtils accessUtils = AccessibilityUtils.Companion.getInstance();
        if (accessUtils.isTouchExplorationEnabled()) {
            accessUtils.onStartInputViewInternal(mainKeyboardView, editorInfo, restarting);
        }

        StatsUtils.onStartInputView(editorInfo.inputType,
                Settings.getValues().mDisplayOrientation,
                !isDifferentTextField);

        // The EditorInfo might have a flag that affects fullscreen mode.
        // Note: This call should be done by InputMethodService?
        updateFullscreenMode();

        // ALERT: settings have not been reloaded and there is a chance they may be stale.
        // In the practice, if it is, we should have gotten onConfigurationChanged so it should
        // be fine, but this is horribly confusing and must be fixed AS SOON AS POSSIBLE.

        // In some cases the input connection has not been reset yet and we can't access it. In
        // this case we will need to call loadKeyboard() later, when it's accessible, so that we
        // can go into the correct mode, so we need to do some housekeeping here.
        final boolean needToCallLoadKeyboardLater;
        final Suggest suggest = mInputLogic.mSuggest;
        if (!isImeSuppressedByHardwareKeyboard()) {
            // The app calling setText() has the effect of clearing the composing
            // span, so we should reset our state unconditionally, even if restarting is true.
            // We also tell the input logic about the combining rules for the current subtype, so
            // it can adjust its combiners if needed.
            mInputLogic.startInput(mRichImm.getCombiningRulesExtraValueOfCurrentSubtype(), currentSettingsValues);

            resetDictionaryFacilitatorIfNecessary();

            // TODO[IL]: Can the following be moved to InputLogic#startInput?
            if (!mInputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(
                    editorInfo.initialSelStart, editorInfo.initialSelEnd,
                    false /* shouldFinishComposition */)) {
                // Sometimes, while rotating, for some reason the framework tells the app we are not
                // connected to it and that means we can't refresh the cache. In this case, schedule
                // a refresh later.
                // We try resetting the caches up to 5 times before giving up.
                mHandler.postResetCaches(isDifferentTextField, 5 /* remainingTries */);
                // mLastSelection{Start,End} are reset later in this method, no need to do it here
                needToCallLoadKeyboardLater = true;
            } else {
                // When rotating, and when input is starting again in a field from where the focus
                // didn't move (the keyboard having been closed with the back key),
                // initialSelStart and initialSelEnd sometimes are lying. Make a best effort to
                // work around this bug.
                mInputLogic.mConnection.tryFixIncorrectCursorPosition();
                if (mInputLogic.mConnection.isCursorTouchingWord(currentSettingsValues.mSpacingAndPunctuations, true)) {
                    mHandler.postResumeSuggestions(true /* shouldDelay */);
                }
                needToCallLoadKeyboardLater = false;
            }
        } else {
            // If we have a hardware keyboard we don't need to call loadKeyboard later anyway.
            needToCallLoadKeyboardLater = false;
        }

        if (isDifferentTextField) {
            mainKeyboardView.closing();
            suggest.setAutoCorrectionThreshold(currentSettingsValues.mAutoCorrectionThreshold);
            switcher.reloadMainKeyboard();
            if (needToCallLoadKeyboardLater) {
                // If we need to call loadKeyboard again later, we need to save its state now. The
                // later call will be done in #retryResetCaches.
                switcher.saveKeyboardState();
            }
        } else if (restarting) {
            // TODO: Come up with a more comprehensive way to reset the keyboard layout when
            // a keyboard layout set doesn't get reloaded in this method.
            switcher.resetKeyboardStateToAlphabet(getCurrentAutoCapsState(), getCurrentRecapitalizeState());
            // In apps like Talk, we come here when the text is sent and the field gets emptied and
            // we need to re-evaluate the shift state, but not the whole layout which would be
            // disruptive.
            // Space state must be updated before calling updateShiftState
            switcher.requestUpdatingShiftState(getCurrentAutoCapsState(), getCurrentRecapitalizeState());
        }
        if (!restarting) // reopen the panel the user was last on (the field's own type wins)
            switcher.restoreLastPanel(editorInfo, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
        // Set neutral suggestions and show the toolbar if the "Auto show toolbar" setting is enabled.
        if (!mHandler.hasPendingResumeSuggestions()) {
            mHandler.cancelUpdateSuggestionStrip();
            setNeutralSuggestionStrip();
            if (hasSuggestionStripView() && currentSettingsValues.mAutoShowToolbar && !tryShowClipboardSuggestion()) {
                mSuggestionStripView.setToolbarVisibility(true);
            }
        }

        mainKeyboardView.setMainDictionaryAvailability(mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary());
        mainKeyboardView.setKeyPreviewPopupEnabled(currentSettingsValues.mKeyPreviewPopupOn);
        mainKeyboardView.setSlidingKeyInputPreviewEnabled(currentSettingsValues.mSlidingKeyInputPreviewEnabled);
        mainKeyboardView.setGestureHandlingEnabledByUser(
                currentSettingsValues.mGestureInputEnabled,
                currentSettingsValues.mGestureTrailEnabled,
                currentSettingsValues.mGestureFloatingPreviewTextEnabled);

        if (TRACE) Debug.startMethodTracing("/data/trace/latinime");
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        if (isInputViewShown()) {
            if (mInputView != null && Settings.getValues().mIsFloatingKeyboard)
                FloatingKeyboardUtils.setFloating(mInputView);
            setNavigationBarColor();
            workaroundForHuaweiStatusBarIssue();
        }
    }

    @Override
    public void onWindowHidden() {
        super.onWindowHidden();
        Log.i(TAG, "onWindowHidden");
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        clearNavigationBarColor();
    }

    void onFinishInputInternal() {
        super.onFinishInput();
        Log.i(TAG, "onFinishInput");

        mDictionaryFacilitator.onFinishInput();
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
    }

    void onFinishInputViewInternal(final boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        GrammarPopup.dismiss();
        mImeAutofill.onFinishInputView(mSuggestionStripView);
        Log.i(TAG, "onFinishInputView");
        cleanupInternalStateForFinishInput();
    }

    private void cleanupInternalStateForFinishInput() {
        // Remove pending messages related to update suggestions
        mHandler.cancelUpdateSuggestionStrip();
        // Should do the following in onFinishInputInternal but until JB MR2 it's not called :(
        mInputLogic.finishInput();
        mKeyboardActionListener.resetMetaState();
    }

    protected void deallocateMemory() {
        mKeyboardSwitcher.deallocateMemory();
    }

    @Override
    public void onUpdateSelection(final int oldSelStart, final int oldSelEnd,
                                  final int newSelStart, final int newSelEnd,
                                  final int composingSpanStart, final int composingSpanEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                composingSpanStart, composingSpanEnd);
        if (DebugFlags.DEBUG_ENABLED) {
            Log.i(TAG, "onUpdateSelection: oss=" + oldSelStart + ", ose=" + oldSelEnd
                    + ", nss=" + newSelStart + ", nse=" + newSelEnd
                    + ", cs=" + composingSpanStart + ", ce=" + composingSpanEnd);
        }
        // #1793 Grabber on selection (keyboard): a non-empty selection is reported to the app, which opens the Grabber panel
        // when its own switch is on (off by default), debounced. Never throws; nothing happens without the app's hook.
        if (newSelStart >= 0 && newSelEnd >= 0 && newSelStart != newSelEnd) {
            GrabberLink.selectionChanged(this, newSelStart, newSelEnd);
        }
        // SuperApp: the Text Enhancements bar shows what the field holds, so it has to
        // follow the field. Two guards: only once the word being typed is committed (no
        // composing span), because reading mid-compose would finish the composition and
        // kill suggestions; and posted rather than called, so the read happens after
        // mInputLogic below has reconciled the connection with this new selection.
        if (isEnhanceBarActive() && composingSpanEnd < 0) {
            final EnhanceBarView bar = mEnhanceBar;
            // #1818: a selection change the panel did not cause is the user tapping into the app's field: the keys go back to it.
            bar.onHostSelectionChange();
            bar.post(bar::onFieldChanged);
        }

        // SuperApp: the translate bar streams its live translation into the field as a
        // COMPOSING region, so a composing span of -1 is the platform saying that region
        // is gone — the user tapped into the app, or the app rewrote its own text. The
        // bar then stops revising what is no longer its own instead of appending a second
        // copy of the translation. Called directly, not posted: it reads nothing from the
        // connection and writes nothing back, so it has no ordering to respect.
        if (isTranslateBarActive() && composingSpanEnd < 0) {
            mTranslateBar.onHostOutputDropped();
        }

        // Grammar Check ▸ Highlight: a tap on a highlighted word puts the cursor in it; open its popup.
        GrammarPopup.onSelectionChanged(this, newSelStart, newSelEnd);

        // This call happens whether our view is displayed or not, but if it's not then we should
        // not attempt recorrection. This is true even with a hardware keyboard connected: if the
        // view is not displayed we have no means of showing suggestions anyway, and if it is then
        // we want to show suggestions anyway.
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (isInputViewShown()
                && mInputLogic.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                composingSpanStart, composingSpanEnd, settingsValues)) {
            // we don't want to update a manually set shift state if selection changed towards one side
            // because this may end the manual shift, which is unwanted in case of shift + arrow keys for changing selection
            // todo: this is not fully implemented yet, and maybe should be behind a setting
            if (mKeyboardSwitcher.getKeyboard() != null && mKeyboardSwitcher.getKeyboard().mId.isAlphabetShiftedManually()
                && ((oldSelEnd == newSelEnd && oldSelStart != newSelStart) || (oldSelEnd != newSelEnd && oldSelStart == newSelStart)))
                return;
            mKeyboardSwitcher.requestUpdatingShiftState(getCurrentAutoCapsState(), getCurrentRecapitalizeState());
        }
    }

    /**
     * This is called when the user has clicked on the extracted text view,
     * when running in fullscreen mode.  The default implementation hides
     * the suggestions view when this happens, but only if the extracted text
     * editor has a vertical scroll bar because its text doesn't fit.
     * Here we override the behavior due to the possibility that a re-correction could
     * cause the suggestions strip to disappear and re-appear.
     */
    @Override
    public void onExtractedTextClicked() {
        if (mSettings.getCurrent().needsToLookupSuggestions()) {
            return;
        }

        super.onExtractedTextClicked();
    }

    /**
     * This is called when the user has performed a cursor movement in the
     * extracted text view, when it is running in fullscreen mode.  The default
     * implementation hides the suggestions view when a vertical movement
     * happens, but only if the extracted text editor has a vertical scroll bar
     * because its text doesn't fit.
     * Here we override the behavior due to the possibility that a re-correction could
     * cause the suggestions strip to disappear and re-appear.
     */
    @Override
    public void onExtractedCursorMovement(final int dx, final int dy) {
        if (mSettings.getCurrent().needsToLookupSuggestions()) {
            return;
        }

        super.onExtractedCursorMovement(dx, dy);
    }

    @Override
    public void hideWindow() {
        Log.i(TAG, "hideWindow");
        if (hasSuggestionStripView() && mSettings.getCurrent().mToolbarMode == ToolbarMode.EXPANDABLE)
            mSuggestionStripView.setToolbarVisibility(false);
        mKeyboardSwitcher.onHideWindow();

        if (TRACE) Debug.stopMethodTracing();
        hideInputPicker();
        super.hideWindow();
    }

    @Override
    public void requestHideSelf(int flags) {
        super.requestHideSelf(flags);
        Log.i(TAG, "requestHideSelf: " + flags);
    }

    @Override
    public void onSwipeDownOnToolbar() {
        requestHideSelf(0);
    }

    @Override
    public void onDisplayCompletions(final CompletionInfo[] applicationSpecifiedCompletions) {
        if (DebugFlags.DEBUG_ENABLED) {
            Log.i(TAG, "Received completions:");
            if (applicationSpecifiedCompletions != null) {
                for (int i = 0; i < applicationSpecifiedCompletions.length; i++) {
                    Log.i(TAG, "  #" + i + ": " + applicationSpecifiedCompletions[i]);
                }
            }
        }
        if (!mSettings.getCurrent().mInputAttributes.mApplicationSpecifiedCompletionOn) {
            return;
        }
        // If we have an update request in flight, we need to cancel it so it does not override
        // these completions.
        mHandler.cancelUpdateSuggestionStrip();
        if (applicationSpecifiedCompletions == null) {
            setNeutralSuggestionStrip();
            return;
        }

        final ArrayList<SuggestedWords.SuggestedWordInfo> applicationSuggestedWords =
                SuggestedWords.getFromApplicationSpecifiedCompletions(
                        applicationSpecifiedCompletions);
        final SuggestedWords suggestedWords = new SuggestedWords(applicationSuggestedWords,
                null /* rawSuggestions */,
                null /* typedWord */,
                false /* typedWordValid */,
                false /* willAutoCorrect */,
                false /* isObsoleteSuggestions */,
                SuggestedWords.INPUT_STYLE_APPLICATION_SPECIFIED /* inputStyle */,
                SuggestedWords.NOT_A_SEQUENCE_NUMBER);
        // When in fullscreen mode, show completions generated by the application forcibly
        setSuggestedWords(suggestedWords);
    }

    @Override
    public void onComputeInsets(final InputMethodService.Insets outInsets) {
        super.onComputeInsets(outInsets);
        // This method may be called before {@link #setInputView(View)}.
        if (mInputView == null) {
            return;
        }
        final View visibleKeyboardView = mKeyboardSwitcher.getWrapperView();
        if (visibleKeyboardView == null) {
            return;
        }
        final int inputHeight = mInputView.getHeight();
        if (isImeSuppressedByHardwareKeyboard() && !visibleKeyboardView.isShown()) {
            // If there is a hardware keyboard and a visible software keyboard view has been hidden,
            // no visual element will be shown on the screen.
            // for some reason setting contentTopInsets and visibleTopInsets broke somewhere along the
            // way from OpenBoard to HeliBoard (GH-702, GH-1455), but not setting anything seems to work
            mInsetsUpdater.setInsets(outInsets);
            return;
        }
        final int stripHeight = mKeyboardSwitcher.isShowingStripContainer() ? mKeyboardSwitcher.getStripContainer().getHeight() : 0;
        int visibleTopY = inputHeight - visibleKeyboardView.getHeight() - stripHeight;
        if (Settings.getValues().mIsFloatingKeyboard)
            visibleTopY = getResources().getDisplayMetrics().heightPixels;

        // SuperApp addition (patch 0001): the live translate bar sits above the
        // suggestion strip as OPAQUE IME UI. Subtract its height HERE — before the
        // touchable region is computed — so BOTH the touch region (taps on From/To
        // land inside the IME, not dismissing it) AND the content inset (host app
        // reflows UP, Gboard-style) cover the bar.
        // Only a bar that is up in the CURRENT frame: a stale one left in a detached view
        // has a height and draws nothing, and reserving it was the black box.
        else if (isPanelUp(mTranslateBar)) {
            visibleTopY -= mTranslateBar.getHeight();
        }
        // SuperApp (patch 0005): the voice bar is opaque IME UI above the strip too.
        else if (isPanelUp(mVoiceBar)) {
            visibleTopY -= mVoiceBar.getHeight();
        }
        // SuperApp (patch 0011): same treatment for the emoji/sticker/GIF search bar.
        else if (isPanelUp(mEmojiSearchBar)) {
            visibleTopY -= mEmojiSearchBar.getHeight();
        }
        // SuperApp: and for the Text Enhancements bar.
        else if (isPanelUp(mEnhanceBar)) {
            visibleTopY -= mEnhanceBar.getHeight();
        }

        if (hasSuggestionStripView()) {
            mSuggestionStripView.setMoreSuggestionsHeight(visibleTopY);
        }

        // Need to set expanded touchable region only if a keyboard view is being shown.
        if (visibleKeyboardView.isShown()) {
            int touchLeft = 0;
            int touchTop = mKeyboardSwitcher.isShowingPopupKeysPanel() ? 0 : visibleTopY;
            int touchRight = visibleKeyboardView.getWidth();
            int touchBottom = inputHeight + EXTENDED_TOUCHABLE_REGION_HEIGHT; // Extend touchable region below the keyboard.
            if (mSettings.getCurrent().mIsFloatingKeyboard) {
                var xy = FloatingKeyboardUtils.readPosition(this, Integer.MAX_VALUE, Integer.MAX_VALUE);
                touchLeft = xy.component1();
                touchTop = xy.component2();
                touchRight = touchLeft + mSettings.getCurrent().mFloatingWidth;
                touchBottom = touchTop + mSettings.getCurrent().mFloatingHeight + stripHeight + (int)FloatingKeyboardUtils.getFloatingHandleHeight(getResources());
            }
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
            outInsets.touchableRegion.set(touchLeft, touchTop, touchRight, touchBottom);
        }

        // Has to be subtracted after calculating touchableRegion
        visibleTopY -= getEmojiSearchActivityHeight();

        outInsets.contentTopInsets = visibleTopY;
        outInsets.visibleTopInsets = visibleTopY;
        mInsetsUpdater.setInsets(outInsets);
    }

    public void startShowingInputView(final boolean needsToLoadKeyboard) {
        mIsExecutingStartShowingInputView = true;
        // This {@link #showWindow(boolean)} will eventually call back
        // {@link #onEvaluateInputViewShown()}.
        showWindow(true /* showInput */);
        mIsExecutingStartShowingInputView = false;
        if (needsToLoadKeyboard) {
            loadKeyboard();
        }
    }

    public void stopShowingInputView() {
        showWindow(false /* showInput */);
    }

    @Override
    public boolean onShowInputRequested(final int flags, final boolean configChange) {
        if (isImeSuppressedByHardwareKeyboard()) {
            return true;
        }
        return super.onShowInputRequested(flags, configChange);
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        if (mIsExecutingStartShowingInputView) {
            return true;
        }
        return super.onEvaluateInputViewShown();
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        if (isImeSuppressedByHardwareKeyboard() || mSettings.getCurrent().mIsFloatingKeyboard) {
            // If there is a hardware keyboard or we're floating, disable full screen mode.
            return false;
        }
        // Reread resource value here, because this method is called by the framework as needed.
        final boolean isFullscreenModeAllowed = Settings.readFullscreenModeAllowed(getResources());
        if (super.onEvaluateFullscreenMode() && isFullscreenModeAllowed) {
            // TODO: Remove this hack. Actually we should not really assume NO_EXTRACT_UI
            // implies NO_FULLSCREEN. However, the framework mistakenly does.  i.e. NO_EXTRACT_UI
            // without NO_FULLSCREEN doesn't work as expected. Because of this we need this
            // hack for now.  Let's get rid of this once the framework gets fixed.
            final EditorInfo ei = getCurrentInputEditorInfo();
            if (ei == null) return false;
            final boolean noExtractUi = (ei.imeOptions & EditorInfo.IME_FLAG_NO_EXTRACT_UI) != 0;
            final boolean noFullscreen = (ei.imeOptions & EditorInfo.IME_FLAG_NO_FULLSCREEN) != 0;
            if (noExtractUi || noFullscreen) return false;
            if (mKeyboardSwitcher.getVisibleKeyboardView() == null || mSuggestionStripView == null) return false;
            final int usedHeight = mKeyboardSwitcher.getVisibleKeyboardView().getHeight() + mSuggestionStripView.getHeight();
            final int availableHeight = getResources().getDisplayMetrics().heightPixels;
            return usedHeight > availableHeight * 0.6; // if we have less than 40% available, use fullscreen mode
        }
        return false;
    }

    @Override
    public void updateFullscreenMode() {
        super.updateFullscreenMode();
        KtxKt.updateSoftInputWindowLayoutParameters(this, mInputView);
    }

    @Override
    @RequiresApi(api = Build.VERSION_CODES.R)
    public InlineSuggestionsRequest onCreateInlineSuggestionsRequest(@NonNull Bundle uiExtras) {
        Log.d(TAG,"onCreateInlineSuggestionsRequest called");
        if (Settings.getValues().mSuggestionStripHiddenPerUserSettings) {
            return null;
        }

        return InlineAutofillUtils.createInlineSuggestionRequest(mDisplayContext);
    }

    @Override
    @RequiresApi(api = Build.VERSION_CODES.R)
    public boolean onInlineSuggestionsResponse(InlineSuggestionsResponse response) {
        Log.d(TAG,"onInlineSuggestionsResponse called");
        if (Settings.getValues().mSuggestionStripHiddenPerUserSettings) {
            return false;
        }

        if (!hasSuggestionStripView()) {
            return false;
        }
        // Owner's two-row rule (a0_docs/eng-specs/autofill-3-tier.md): Vault / inline autofill chips get
        // ROW 1 of their own and never replace or mix with the keyboard's row 2. An empty response
        // clears row 1, which then collapses to zero height.
        final List<InlineSuggestion> inlineSuggestions = response.getInlineSuggestions();
        if (inlineSuggestions.isEmpty()) {
            mImeAutofill.onInline(null, 0, mSuggestionStripView);
            return true;
        }
        final View inlineSuggestionView = InlineAutofillUtils.createView(inlineSuggestions, mDisplayContext);
        mImeAutofill.onInline(inlineSuggestionView, inlineSuggestions.size(), mSuggestionStripView);
        return true;
    }

    public int getCurrentAutoCapsState() {
        return mInputLogic.getCurrentAutoCapsState(mSettings.getCurrent());
    }

    @Nullable
    public RecapitalizeMode getCurrentRecapitalizeState() {
        return mInputLogic.getCurrentRecapitalizeState();
    }

    /**
     * @param codePoints code points to get coordinates for.
     * @return x,y coordinates for this keyboard, as a flattened array.
     */
    public int[] getCoordinatesForCurrentKeyboard(final int[] codePoints) {
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        if (null == keyboard) {
            return CoordinateUtils.newCoordinateArray(codePoints.length,
                    Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE);
        }
        return keyboard.getCoordinates(codePoints);
    }

    public void displaySettingsDialog() {
        launchSettings();
    }

    public boolean showInputPickerDialog() {
        if (isShowingOptionDialog()) return false;
        if (mInputView == null) return false;
        if (mRichImm.hasMultipleEnabledIMEsOrSubtypes(true)) {
            final View strip = mInputView.findViewById(R.id.strip_container);
            if (strip == null || !(strip.getParent() instanceof android.widget.LinearLayout)) return false;
            if (mInputPicker == null)
                mInputPicker = new helium314.keyboard.latin.utils.InputMethodPickerView(this);
            mInputPicker.load(mRichImm, this::hideInputPicker);
            hostPanel(mInputPicker, (android.widget.LinearLayout) strip.getParent());
            mInputPicker.setVisibility(View.VISIBLE);
            return true;
        }
        return false;
    }

    private void hideInputPicker() {
        if (mInputPicker != null) mInputPicker.setVisibility(View.GONE);
    }

    /** The input method picker is a panel above the keys, like the bars. */
    private boolean isShowingOptionDialog() {
        return isPanelUp(mInputPicker);
    }

    // called when language switch key is pressed (either the keyboard key, or long-press comma)
    public void switchToNextSubtype() {
        final boolean switchSubtype = mSettings.getCurrent().mLanguageSwitchKeyToOtherSubtypes;
        final boolean switchIme = mSettings.getCurrent().mLanguageSwitchKeyToOtherImes;

        // switch IME if wanted and possible
        if (switchIme && !switchSubtype && ImeCompat.INSTANCE.switchInputMethod(this))
            return;
        final boolean hasMoreThanOneSubtype = mRichImm.hasMultipleEnabledSubtypesInThisIme(true);
        // switch subtype if wanted, do nothing if no other subtype is available
        if (switchSubtype && !switchIme) {
            if (hasMoreThanOneSubtype)
                // switch to previous subtype if current one was used, otherwise cycle through list
                mSubtypeState.switchSubtype(mRichImm);
            return;
        }
        // language key set to switch both, or language key is not shown on keyboard -> switch both
        if (hasMoreThanOneSubtype && mSubtypeState.getCurrentSubtypeHasBeenUsed()) {
            mSubtypeState.switchSubtype(mRichImm);
            return;
        }
        if (ImeCompat.INSTANCE.shouldSwitchToOtherInputMethods(this)) {
            final InputMethodSubtype nextSubtype = mRichImm.getNextSubtypeInThisIme(false);
            if (nextSubtype != null) {
                switchToSubtype(nextSubtype);
                return;
            } else if (ImeCompat.INSTANCE.switchInputMethod(this)) {
                return;
            }
        }
        mSubtypeState.switchSubtype(mRichImm);
    }

    // Implementation of {@link SuggestionStripView.Listener}.
    @Override
    public void onCodeInput(final int codePoint, final int x, final int y, final boolean isKeyRepeat) {
        mKeyboardActionListener.onCodeInput(codePoint, x, y, isKeyRepeat);
    }

    // This method is public for testability of LatinIME, but also in the future it should
    // completely replace #onCodeInput.
    public void onEvent(@NonNull final Event event) {
        // SuperApp (patch 0001): in translate-bar mode, route printable keys +
        // backspace into the bar's input buffer (the bar commits the TRANSLATION
        // to the app field as output). Functional keys (toggle bar, settings,
        // language switch…) fall through so the keyboard stays usable.
        final com.diegonmarcos.superapp.translate.ImeTextBox box = activeTextBox();
        // The ENHANCE_BAR / ANSWER_BAR keys must always fall through, or the bar it opened could
        // never be closed from the keyboard again.
        if (box != null && KeyCode.ENHANCE_BAR != event.getKeyCode() && KeyCode.ANSWER_BAR != event.getKeyCode()) {
            if (KeyCode.DELETE == event.getKeyCode()) { box.backspace(); return; }
            final int cp = event.getCodePoint();
            if (cp > 0) { box.appendCodePoint(cp); return; }
            // The box owns its own buffer, so the toolbar's navigation and clipboard
            // keys have to act on that buffer instead of the app's field — otherwise
            // they silently edit the text behind the bar while the user is looking at
            // the bar. Unmapped codes fall through to the normal handling below.
            final com.diegonmarcos.superapp.translate.TranslateEdit edit =
                    translateEditFor(event.getKeyCode());
            if (edit != null && box.onEdit(edit)) return;
        }
        // SuperApp (patch 0011): the emoji search bar has a buffer of its own but no
        // caret, so it takes typing and backspace and is not an ImeTextBox.
        if (isEmojiSearchBarActive()) {
            if (KeyCode.DELETE == event.getKeyCode()) { mEmojiSearchBar.backspace(); return; }
            final int cp = event.getCodePoint();
            if (cp > 0) { mEmojiSearchBar.appendCodePoint(cp); return; }
        }
        // #2162: the emoji page's inline search takes the typing itself (its own query field, never the host app's editor).
        if (mKeyboardSwitcher.isShowingEmojiPalettes() && mKeyboardSwitcher.getEmojiPalettesView().getSearching()) {
            if (KeyCode.DELETE == event.getKeyCode()) { mKeyboardSwitcher.getEmojiPalettesView().backspace(); return; }
            final int searchCp = event.getCodePoint();
            if (searchCp > 0) { mKeyboardSwitcher.getEmojiPalettesView().appendCodePoint(searchCp); return; }
        }
        if (KeyCode.VOICE_INPUT == event.getKeyCode()) {
            // SuperApp (patch 0005): toggle the bundled OFFLINE Vosk dictation bar
            // instead of switching to a system voice IME (absent on de-googled
            // devices). Second tap closes it + releases the mic.
            toggleVoiceBar();
            return;
        }
        final InputTransaction completeInputTransaction =
                mInputLogic.onCodeInput(mSettings.getCurrent(), event,
                        mKeyboardSwitcher.getKeyboardShiftMode(),
                        mKeyboardSwitcher.getCurrentKeyboardScript(), mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        mKeyboardSwitcher.onEvent(event, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
    }

    /**
     * THE ONE PLACE THAT ANSWERS "WHO OWNS EDITING RIGHT NOW".
     *
     * Null means the host application's field does, which is the normal case and the
     * only one the keyboard's editing pipeline was ever written for. Non-null means one
     * of the keyboard's OWN boxes does, and every caret-or-text operation has to go to
     * it instead — including the ones that are not key events.
     *
     * That last clause is the whole reason this exists as an accessor rather than as a
     * condition repeated at each site. Keys were already intercepted; GESTURES were not,
     * because they had been written to call the host's InputConnection straight from the
     * gesture handler. So the space bar's cursor slide moved the caret in the document
     * behind the bar, invisibly, and dragged the composing region with it. A new caret
     * feature can now miss these boxes only by failing to ask this question — and
     * {@link #onCaretSlide} is the second half of the same answer, for the gestures.
     *
     * The translate bar owns editing for as long as it is open; the enhance bar only
     * once its output box has been tapped, because until then the keys belong to the
     * app's field, which is the text that bar reads and rewrites.
     */
    @Nullable
    private com.diegonmarcos.superapp.translate.ImeTextBox activeTextBox() {
        if (isTranslateBarActive() && mTranslateBar.consumesKeys()) return mTranslateBar;
        if (isEnhanceBarActive() && mEnhanceBar.consumesKeys()) return mEnhanceBar;
        return null;
    }

    /**
     * A caret-moving GESTURE — the space bar's cursor slide, the backspace swipe —
     * offered to the keyboard's own box before it is allowed anywhere near the host
     * application's field. True means it was consumed and the caller must stop.
     *
     * {@code steps} is in GRAPHEMES, the unit the gesture layer already counts in.
     * {@code select} extends the selection rather than collapsing it, which is what the
     * backspace swipe needs so that the DELETE on finger-up removes the swiped range.
     *
     * The emoji search bar has a buffer but no caret, so there is nothing here for a
     * slide to move — it still has to be swallowed rather than reach the field behind it.
     *
     * Zero steps is the ownership question on its own: it moves nothing and answers
     * only whether the gesture belongs to a box, which is what the end of a swipe needs
     * to know before it decides whose selection to delete.
     */
    public boolean onCaretSlide(final int steps, final boolean select) {
        final com.diegonmarcos.superapp.translate.ImeTextBox box = activeTextBox();
        if (box != null) { box.moveCaret(steps, select); return true; }
        return isEmojiSearchBarActive();
    }

    /**
     * Toolbar keys a bar handles against its own box while it is open. The mapping
     * lives here, not in libs:translate, so that module keeps no dependency on the
     * keyboard — and there is ONE of it, shared by every box, because a second copy is
     * how the enhance bar came to answer a different set of keys from the translate bar.
     * Null = not ours, handle it normally.
     */
    private static com.diegonmarcos.superapp.translate.TranslateEdit translateEditFor(
            final int keyCode) {
        switch (keyCode) {
            case KeyCode.ARROW_LEFT: return com.diegonmarcos.superapp.translate.TranslateEdit.LEFT;
            case KeyCode.ARROW_RIGHT: return com.diegonmarcos.superapp.translate.TranslateEdit.RIGHT;
            case KeyCode.WORD_LEFT: return com.diegonmarcos.superapp.translate.TranslateEdit.WORD_LEFT;
            case KeyCode.WORD_RIGHT: return com.diegonmarcos.superapp.translate.TranslateEdit.WORD_RIGHT;
            // The bar is a short single-field buffer, so up/down are its ends.
            case KeyCode.ARROW_UP: case KeyCode.MOVE_START_OF_LINE: return com.diegonmarcos.superapp.translate.TranslateEdit.LINE_START;
            case KeyCode.ARROW_DOWN: case KeyCode.MOVE_END_OF_LINE: return com.diegonmarcos.superapp.translate.TranslateEdit.LINE_END;
            case KeyCode.CLIPBOARD_SELECT_ALL: return com.diegonmarcos.superapp.translate.TranslateEdit.SELECT_ALL;
            case KeyCode.CLIPBOARD_SELECT_WORD: return com.diegonmarcos.superapp.translate.TranslateEdit.SELECT_WORD;
            case KeyCode.CLIPBOARD_COPY: return com.diegonmarcos.superapp.translate.TranslateEdit.COPY;
            case KeyCode.CLIPBOARD_CUT: return com.diegonmarcos.superapp.translate.TranslateEdit.CUT;
            case KeyCode.CLIPBOARD_PASTE: return com.diegonmarcos.superapp.translate.TranslateEdit.PASTE;
            default: return null;
        }
    }

    public void onTextInput(final String rawText) {
        // TODO: have the keyboard pass the correct key code when we need it.
        final Event event = Event.createSoftwareTextEvent(rawText, KeyCode.MULTIPLE_CODE_POINTS, null);
        final InputTransaction completeInputTransaction =
                mInputLogic.onTextInput(mSettings.getCurrent(), event,
                        mKeyboardSwitcher.getKeyboardShiftMode(), mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        mInputLogic.restartSuggestionsOnWordTouchedByCursor(mSettings.getCurrent(), mKeyboardSwitcher.getCurrentKeyboardScript());
        mKeyboardSwitcher.onEvent(event, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
    }

    public void onStartBatchInput() {
        mInputLogic.onStartBatchInput(mSettings.getCurrent(), mKeyboardSwitcher, mHandler);
        mGestureConsumer.onGestureStarted(mRichImm.getCurrentSubtypeLocale(), mKeyboardSwitcher.getKeyboard());
    }

    public void onUpdateBatchInput(final InputPointers batchPointers) {
        mInputLogic.onUpdateBatchInput(batchPointers);
    }

    public void onEndBatchInput(final InputPointers batchPointers) {
        mInputLogic.onEndBatchInput(batchPointers);
        mGestureConsumer.onGestureCompleted(batchPointers);
    }

    public void onCancelBatchInput() {
        mInputLogic.onCancelBatchInput(mHandler);
        mGestureConsumer.onGestureCanceled();
    }

    /**
     * To be called after the InputLogic has gotten a chance to act on the suggested words by the
     * IME for the full gesture, possibly updating the TextView to reflect the first suggestion.
     * <p>
     * This method must be run on the UI Thread.
     * @param suggestedWords suggested words by the IME for the full gesture.
     */
    public void onTailBatchInputResultShown(final SuggestedWords suggestedWords) {
        mGestureConsumer.onImeSuggestionsProcessed(suggestedWords,
                mInputLogic.getComposingStart(), mInputLogic.getComposingLength(),
                mDictionaryFacilitator);
    }

    // This method must run on the UI Thread.
    private void showGesturePreviewAndSetSuggestions(@NonNull final SuggestedWords suggestedWords,
                                              final boolean dismissGestureFloatingPreviewText) {
        setSuggestions(suggestedWords);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        mainKeyboardView.showGestureFloatingPreviewText(suggestedWords,
                dismissGestureFloatingPreviewText /* dismissDelayed */);
    }

    SuggestionStripView mSuggestionStripViewOrNull() {
        return mSuggestionStripView;
    }

    public boolean hasSuggestionStripView() {
        return null != mSuggestionStripView;
    }

    private void setSuggestedWords(final SuggestedWords suggestedWords) {
        final SettingsValues currentSettingsValues = mSettings.getCurrent();
        mInputLogic.setSuggestedWords(suggestedWords);
        // TODO: Modify this when we support suggestions with hard keyboard
        if (!hasSuggestionStripView()) {
            return;
        }
        if (!onEvaluateInputViewShown()) {
            return;
        }

        final boolean isEmptyApplicationSpecifiedCompletions =
                currentSettingsValues.mInputAttributes.mApplicationSpecifiedCompletionOn
                        && suggestedWords.isEmpty();
        final boolean noSuggestionsFromDictionaries = suggestedWords.isEmpty()
                || suggestedWords.isPunctuationSuggestions()
                || isEmptyApplicationSpecifiedCompletions;

        if (currentSettingsValues.mSuggestionsEnabled
                || currentSettingsValues.mInputAttributes.mApplicationSpecifiedCompletionOn
                // We should clear the contextual strip if there is no suggestion from dictionaries.
                || noSuggestionsFromDictionaries) {
            mSuggestionStripView.setSuggestions(suggestedWords,
                    mRichImm.getCurrentSubtype().isRtlSubtype());
            // Auto hide the toolbar if dictionary suggestions are available
            if (currentSettingsValues.mAutoHideToolbar && !noSuggestionsFromDictionaries) {
                mSuggestionStripView.setToolbarVisibility(false);
            }
        }
    }

    @Override
    public void setSuggestions(final SuggestedWords suggestedWords) {
        if (suggestedWords.isEmpty()) {
            // avoids showing clipboard suggestion when starting gesture typing
            // should be fine, as there will be another suggestion in a few ms
            // (but not a great style to avoid this visual glitch, maybe revert this commit and replace with sth better)
            if (suggestedWords.mInputStyle != SuggestedWords.INPUT_STYLE_UPDATE_BATCH)
                setNeutralSuggestionStrip();
        } else {
            setSuggestedWords(suggestedWords);
        }
        // Cache the auto-correction in accessibility code so we can speak it if the user
        // touches a key that will insert it.
        AccessibilityUtils.Companion.getInstance().setAutoCorrection(suggestedWords);
    }

    @Override
    public void showSuggestionStrip() {
        if (hasSuggestionStripView()) {
            mSuggestionStripView.setToolbarVisibility(false);
        }
    }

    // Called from {@link SuggestionStripView} through the {@link SuggestionStripView#Listener}
    // interface
    @Override
    public void pickSuggestionManually(final SuggestedWordInfo suggestionInfo) {
        final InputTransaction completeInputTransaction = mInputLogic.onPickSuggestionManually(
                mSettings.getCurrent(), suggestionInfo,
                mKeyboardSwitcher.getKeyboardShiftMode(),
                mKeyboardSwitcher.getCurrentKeyboardScript(),
                mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
    }

    /**
     *  Checks if a recent clipboard suggestion is available. If available, it is set in suggestion strip.
     *  returns whether a clipboard suggestion has been set.
     */
    public boolean tryShowClipboardSuggestion() {
        // Suppression Mode: none of the keyboard's own chips, a clipboard one included.
        if (mImeAutofill.isSuppressed()) return false;
        final View clipboardView = mClipboardHistoryManager.getClipboardSuggestionView(getCurrentInputEditorInfo(), mSuggestionStripView);
        if (clipboardView != null && hasSuggestionStripView()) {
            mSuggestionStripView.setExternalSuggestionView(clipboardView, false);
            return true;
        }
        return false;
    }

    // This will first try showing a clipboard suggestion. On success, the toolbar will be hidden
    // if the "Auto hide toolbar" is enabled. Otherwise, an empty suggestion strip (if prediction
    // is enabled) or punctuation suggestions (if it's disabled) will be set.
    // Then, the toolbar will be shown automatically if the relevant setting is enabled
    // and there is a selection of text or it's the start of a line.
    @Override
    public void setNeutralSuggestionStrip() {
        final SettingsValues currentSettings = mSettings.getCurrent();
        // Tier 3 autofill: an empty field the Cloud Account SOT has values for gets them on row 2 first.
        if (mImeAutofill.showCandidates(mSuggestionStripView)) return;
        if (tryShowClipboardSuggestion()) {
            // clipboard suggestion has been set
            if (hasSuggestionStripView() && currentSettings.mAutoHideToolbar)
                mSuggestionStripView.setToolbarVisibility(false);
            return;
        }
        final SuggestedWords neutralSuggestions = currentSettings.mSuggestPunctuation
                ? currentSettings.mPunctuationSuggestions
                : SuggestedWords.getEmptyInstance();
        setSuggestedWords(neutralSuggestions);
        if (hasSuggestionStripView() && currentSettings.mAutoShowToolbar) {
            final int codePointBeforeCursor = mInputLogic.mConnection.getCodePointBeforeCursor();
            if (mInputLogic.mConnection.hasSelection()
                    || codePointBeforeCursor == Constants.NOT_A_CODE
                    || codePointBeforeCursor == Constants.CODE_ENTER) {
                mSuggestionStripView.setToolbarVisibility(true);
            }
        }
    }

    @Override
    public void removeSuggestion(final String word) {
        mDictionaryFacilitator.removeWord(word);
    }

    @Override
    public void removeExternalSuggestions() {
        setNeutralSuggestionStrip();
        mHandler.postResumeSuggestions(false);
    }

    private void loadKeyboard() {
        // Since we are switching languages, the most urgent thing is to let the keyboard graphics
        // update. LoadKeyboard does that, but we need to wait for buffer flip for it to be on
        // the screen. Anything we do right now will delay this, so wait until the next frame
        // before we do the rest, like reopening dictionaries and updating suggestions. So we
        // post a message.
        mHandler.postReopenDictionaries();
        loadSettings();
        if (mKeyboardSwitcher.getMainKeyboardView() != null) {
            // Reload keyboard because the current language has been changed.
            mKeyboardSwitcher.reloadMainKeyboard();
        }
    }

    /**
     * After an input transaction has been executed, some state must be updated. This includes
     * the shift state of the keyboard and suggestions. This method looks at the finished
     * inputTransaction to find out what is necessary and updates the state accordingly.
     * @param inputTransaction The transaction that has been executed.
     */
    private void updateStateAfterInputTransaction(final InputTransaction inputTransaction) {
        switch (inputTransaction.getRequiredShiftUpdate()) {
            case InputTransaction.SHIFT_UPDATE_LATER -> mHandler.postUpdateShiftState();
            case InputTransaction.SHIFT_UPDATE_NOW -> mKeyboardSwitcher
                    .requestUpdatingShiftState(getCurrentAutoCapsState(), getCurrentRecapitalizeState());
            default -> {
            } // SHIFT_NO_UPDATE
        }
        if (inputTransaction.requiresUpdateSuggestions()) {
            final int inputStyle;
            if (inputTransaction.getEvent().isSuggestionStripPress()) {
                // Suggestion strip press: no input.
                inputStyle = SuggestedWords.INPUT_STYLE_NONE;
            } else if (inputTransaction.getEvent().isGesture()) {
                inputStyle = SuggestedWords.INPUT_STYLE_TAIL_BATCH;
            } else {
                inputStyle = SuggestedWords.INPUT_STYLE_TYPING;
            }
            mHandler.postUpdateSuggestionStrip(inputStyle);
        }
        if (inputTransaction.didAffectContents()) {
            mSubtypeState.setCurrentSubtypeHasBeenUsed();
        }
    }

    public void hapticAndAudioFeedback(final int code, final int repeatCount,
                                       final HapticEvent hapticEvent) {
        final MainKeyboardView keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView != null && keyboardView.isInDraggingFinger()) {
            // No need to feedback while finger is dragging.
            return;
        }
        if (repeatCount > 0) {
            // No need to feedback when repeat delete/cursor keys will have no effect.
            switch (code) {
            case KeyCode.DELETE, KeyCode.ARROW_LEFT, KeyCode.ARROW_UP, KeyCode.WORD_LEFT, KeyCode.PAGE_UP:
                if (!mInputLogic.mConnection.canDeleteCharacters())
                    return;
                break;
            case KeyCode.ARROW_RIGHT, KeyCode.ARROW_DOWN, KeyCode.WORD_RIGHT, KeyCode.PAGE_DOWN:
                if (!mInputLogic.mConnection.hasTextAfterCursor())
                    return;
                break;
            }
            // TODO: Use event time that the last feedback has been generated instead of relying on
            // a repeat count to thin out feedback.
            if (repeatCount % PERIOD_FOR_AUDIO_AND_HAPTIC_FEEDBACK_IN_KEY_REPEAT == 0) {
                return;
            }
        }
        final AudioAndHapticFeedbackManager feedbackManager =
                AudioAndHapticFeedbackManager.getInstance();

        feedbackManager.performHapticFeedback(keyboardView, hapticEvent);
        feedbackManager.performAudioFeedback(code, hapticEvent);
    }

    // Hooks for hardware keyboard
    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent keyEvent) {
        // #843: system back is an exit from every panel - back to typing, not a hidden window.
        // Not tracked, so the matching key-up does not hide the window either.
        if (keyCode == KeyEvent.KEYCODE_BACK && keyEvent.getRepeatCount() == 0
                && mKeyboardSwitcher.closePanelIfOpen("system back"))
            return true;
        // The translate bar is an exit too: back closes it and leaves the keyboard up,
        // instead of hiding the whole keyboard with the bar still open behind it.
        if (keyCode == KeyEvent.KEYCODE_BACK && keyEvent.getRepeatCount() == 0 && isTranslateBarActive()) {
            hideTranslateBar();
            return true;
        }
        if (mKeyboardActionListener.onKeyDown(keyCode, keyEvent))
            return true;
        return super.onKeyDown(keyCode, keyEvent);
    }

    @Override
    public boolean onKeyUp(final int keyCode, final KeyEvent keyEvent) {
        if (mKeyboardActionListener.onKeyUp(keyCode, keyEvent))
            return true;
        return super.onKeyUp(keyCode, keyEvent);
    }

    // onKeyDown and onKeyUp are the main events we are interested in. There are two more events
    // related to handling of hardware key events that we may want to implement in the future:
    // boolean onKeyLongPress(final int keyCode, final KeyEvent event);
    // boolean onKeyMultiple(final int keyCode, final int count, final KeyEvent event);

    // receive ringer mode change.
    private final BroadcastReceiver mRingerModeChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(final Context context, final Intent intent) {
            final String action = intent.getAction();
            if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(action)) {
                boolean dnd;
                try {
                    dnd = android.provider.Settings.Global.getInt(context.getContentResolver(), "zen_mode") != 0;
                } catch (android.provider.Settings.SettingNotFoundException e) {
                    dnd = false;
                    Log.w(TAG, "zen_mode setting not found, assuming disabled");
                }
                Log.i(TAG, "ringer mode changed, zen_mode on: "+dnd);
                AudioAndHapticFeedbackManager.getInstance().onRingerModeChanged(dnd);
            }
        }
    };

    public ClipboardHistoryManager getClipboardHistoryManager() {
        return mClipboardHistoryManager;
    }

    void launchSettings() {
        mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
        requestHideSelf(0);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        final Intent intent = new Intent();
        intent.setClass(LatinIME.this, SettingsActivity2.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
    }

    /**
     * cloud-keyboard: the VAULT toolbar key. Cloud Vault is a separate app, so the key can only
     * hand over — same shape as {@link #launchSettings()}. The manifest's existing MAIN/LAUNCHER
     * &lt;queries&gt; entry is what makes the launch intent resolvable under Android 11+ package
     * visibility. A key that does nothing at all reads as broken, so a missing Cloud Vault says so.
     */
    public void launchCloudVault() {
        final Intent intent = getPackageManager().getLaunchIntentForPackage("com.diegonmarcos.cloudvault");
        if (intent == null) {
            android.widget.Toast.makeText(this, R.string.vault_not_installed, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
        requestHideSelf(0);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        startActivity(intent);
    }

    /**
     * #1793: the GRABBER toolbar key. The Grabber is the app's (GrabberLink.opener), so the key hands over the field's selection
     * (empty when nothing is selected: the panel then takes typed or pasted text) and hides the keyboard, like Vault.
     */
    public void launchGrabber() {
        if (!GrabberLink.available()) {
            android.widget.Toast.makeText(this, R.string.grabber_not_available, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence selected = null;
        final android.view.inputmethod.InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            try { selected = ic.getSelectedText(0); } catch (RuntimeException ignored) { selected = null; }
        }
        mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
        requestHideSelf(0);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        GrabberLink.open(this, selected == null ? "" : selected.toString());
    }

    /** #1103: the ANDROID_SETTINGS toolbar key. #1818: it opens the keyboard's own Android configs / settings screen. */
    public void launchAndroidKeyboardSettings() {
        mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
        requestHideSelf(0);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        // #1818 follow-up: Android's "Choose input method" popup (the second-row Configs opens the keyboard's own settings);
        // the system keyboards page if the popup cannot be shown.
        if (!helium314.keyboard.latin.utils.AndroidKeyboardSettings.INSTANCE.showSystemPicker(this))
            helium314.keyboard.latin.utils.AndroidKeyboardSettings.INSTANCE.launch(this);
    }

    /** #1077: the Grammar mode icon. Cycles Auto Correct / Highlight / Off (#1103) and names the new mode in a toast. */
    public void cycleGrammarMode() {
        Settings.getInstance().cycleGrammarMode();
        final helium314.keyboard.latin.settings.GrammarMode mode =
                helium314.keyboard.latin.settings.GrammarMode.read(helium314.keyboard.latin.utils.DeviceProtectedUtils.getSharedPreferences(this));
        final int label = helium314.keyboard.latin.settings.GrammarMode.labelRes(mode);
        android.widget.Toast.makeText(this, helium314.keyboard.latin.settings.GrammarMode.Companion.toast(
                getString(R.string.grammar_check_mode_title), getString(label)), android.widget.Toast.LENGTH_SHORT).show();
    }

    public void launchEmojiSearch() {
        Log.d("emoji-search", "before activity launch");
        startActivity(new Intent().setClass(this, EmojiSearchActivity.class)
                          .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && EmojiSearchActivity.EMOJI_SEARCH_DONE_ACTION.equals(intent.getAction()) && ! isEmojiSearch()) {
            if (intent.getBooleanExtra(EmojiSearchActivity.IME_CLOSED_KEY, false)) {
                requestHideSelf(0);
            } else {
                mHandler.postDelayed(() -> KeyboardSwitcher.getInstance().setEmojiKeyboard(), 100);
                if (intent.hasExtra(EmojiSearchActivity.EMOJI_KEY)) {
                     onTextInput(intent.getStringExtra(EmojiSearchActivity.EMOJI_KEY));
                }
            }

            stopSelf(startId); // Allow the service to be destroyed when unbound
            return START_NOT_STICKY;
        }

        return super.onStartCommand(intent, flags, startId);
    }

    public boolean isEmojiSearch() {
        return getEmojiSearchActivityHeight() > 0;
    }

    private int getEmojiSearchActivityHeight() {
        return EmojiSearchActivity.Companion.decodePrivateImeOptions(getCurrentInputEditorInfo()).height();
    }

    public void dumpDictionaryForDebug(final String dictName) {
        if (!mDictionaryFacilitator.isActive()) {
            resetDictionaryFacilitatorIfNecessary();
        }
        mDictionaryFacilitator.dumpDictionaryForDebug(dictName);
    }

    public void debugDumpStateAndCrashWithException(final String context) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        String s = settingsValues.toString() + "\nAttributes : " + settingsValues.mInputAttributes +
                "\nContext : " + context;
        throw new RuntimeException(s);
    }

    @Override
    protected void dump(final FileDescriptor fd, final PrintWriter fout, final String[] args) {
        super.dump(fd, fout, args);

        final Printer p = new PrintWriterPrinter(fout);
        p.println("LatinIME state :");
        p.println("  VersionCode = " + BuildConfig.VERSION_CODE);
        p.println("  VersionName = " + BuildConfig.VERSION_NAME);
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        final int keyboardMode = keyboard != null ? keyboard.mId.mMode : -1;
        p.println("  Keyboard mode = " + keyboardMode);
        final SettingsValues settingsValues = mSettings.getCurrent();
        p.println(settingsValues.dump());
        p.println(mDictionaryFacilitator.dump(this));
    }

    // slightly modified from Simple Keyboard: https://github.com/rkkr/simple-keyboard/blob/master/app/src/main/java/rkr/simplekeyboard/inputmethod/latin/LatinIME.java
    @SuppressWarnings("deprecation")
    private void setNavigationBarColor() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (!settingsValues.mCustomNavBarColor)
            return;
        final int color = settingsValues.mColors.get(ColorType.NAVIGATION_BAR);
        final Window window = getWindow().getWindow();
        if (window == null)
            return;
        mOriginalNavBarColor = window.getNavigationBarColor();
        window.setNavigationBarColor(color);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return;
        final View view = window.getDecorView();
        mOriginalNavBarFlags = view.getSystemUiVisibility();
        if (ColorUtilKt.isBrightColor(color)) {
            view.setSystemUiVisibility(mOriginalNavBarFlags | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        } else {
            view.setSystemUiVisibility(mOriginalNavBarFlags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    @SuppressWarnings("deprecation")
    private void clearNavigationBarColor() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (!settingsValues.mCustomNavBarColor)
            return;
        final Window window = getWindow().getWindow();
        if (window == null) {
            return;
        }
        window.setNavigationBarColor(mOriginalNavBarColor);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O)
            return;
        final View view = window.getDecorView();
        view.setSystemUiVisibility(mOriginalNavBarFlags);
    }

    // On HUAWEI devices with Android 12: a white bar may appear in landscape mode (issue #231)
    // We therefore need to make the color of the status bar transparent
    private void workaroundForHuaweiStatusBarIssue() {
        final Window window = getWindow().getWindow();
        if (window == null) {
            return;
        }
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.S && Build.MANUFACTURER.equals("HUAWEI")) {
            window.setStatusBarColor(Color.TRANSPARENT);
        }
    }

    @SuppressLint("SwitchIntDef")
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        switch (level) {
            case TRIM_MEMORY_RUNNING_LOW, TRIM_MEMORY_RUNNING_CRITICAL, TRIM_MEMORY_COMPLETE -> {
                KeyboardLayoutSet.onSystemLocaleChanged(); // clears caches, nothing else
                mKeyboardSwitcher.trimMemory();
            }
            // deallocateMemory always called on hiding, and should not be called when showing
        }
    }

    public void setGestureDataGatheringMode(EditorInfo editorInfo, boolean restarting) {
        // only for gesture data gathering, remove when data gathering phase is done (end of 2026 latest)
        if (GestureDataGatheringSettings.INSTANCE.isInActiveGatheringMode(editorInfo)) {
            mDictionaryFacilitator = GestureDataGatheringKt.getGestureDataActiveFacilitator();
            GestureDataGatheringKt.useBackgroundGathering = false;
            mKeyboardSwitcher.setBackgroundGatheringIndicator(false, false, false);
        } else {
            mDictionaryFacilitator = mOriginalDictionaryFacilitator;

            // no active mode, check for background mode
            boolean useBackground = GestureDataGatheringKt.setUseBackgroundGathering(this, editorInfo);
            mKeyboardSwitcher.setBackgroundGatheringIndicator(useBackground, false, false);
            // restarting means we're still in the same field, so don't clear anything in discard-by-default mode
            if (!restarting || !GestureDataGatheringSettings.INSTANCE.isDiscardByDefault(this))
                BackgroundGatheringCache.saveOrClear(this);
        }
        GestureDataGatheringSettings.INSTANCE.showEndNotificationIfNecessary(this); // will do nothing for a long time
        mInputLogic.setFacilitator(mDictionaryFacilitator);
    }
}
