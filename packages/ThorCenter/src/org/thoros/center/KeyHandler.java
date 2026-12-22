/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PowerManager;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;

import com.android.internal.os.BackgroundThread;
import com.android.internal.os.DeviceKeyHandler;
import com.android.internal.util.ScreenshotHelper;
import com.android.internal.util.ScreenshotRequest;

/**
 * Handles the AYN button (KEY_F24 -> KEYCODE_F24). Loaded into system_server by
 * PhoneWindowManager through config_deviceKeyHandlerLibs / config_deviceKeyHandlerClasses.
 *
 * <p>handleKeyEvent() runs on the input dispatch path, so it only posts a message and returns.
 * Everything else happens on the background thread. No allocations per event besides the
 * message.
 *
 * <ul>
 *   <li>Short press: opens the quick panel on the screen without the focused app (on the focused
 *       one when the other is off), or Thor Center on the event's display, see {@link #PRESS}.
 *   <li>Long press and double press: configurable, see {@link #ACTION_NONE} and friends.
 *   <li>Shortcuts: while AYN is held, a pad button runs its action (see {@link AynChords}) and
 *       never reaches the app. With shortcuts on, a long press acts when AYN is released, so
 *       that holding AYN to reach a button doesn't trigger it.
 * </ul>
 *
 * <p>It also runs {@link GameProfileSwitcher}, which applies the per-game profiles, and
 * {@link InputModeSwitcher}, which applies gyro aiming and mouse mode; holding Select turns mouse
 * mode on or off.
 *
 * Asleep, a press only wakes the Thor. Nothing else happens while the device is locked or not
 * interactive. Keep the Settings keys in sync
 * with ThorSettings.kt.
 */
public class KeyHandler implements DeviceKeyHandler {
    private static final String TAG = "ThorKeyHandler";

    private static final int KEYCODE_AYN = KeyEvent.KEYCODE_F24;

    private static final String SCREEN_MODE = "thoros_screen_mode";
    private static final String PRESS = "thoros_ayn_button_press";
    private static final String LONG_PRESS = "thoros_ayn_button_long_press";
    private static final String DOUBLE_PRESS = "thoros_ayn_button_double_press";

    private static final int ACTION_NONE = 0;
    private static final int ACTION_SCREENSHOT = 1;
    private static final int ACTION_SWITCH_SCREENS = 2;
    private static final int ACTION_RECENTS = 3;
    private static final int ACTION_SWAP_SCREENS = 4;
    private static final int ACTION_BLANK_BOTTOM = 5;
    private static final int ACTION_BRIGHTNESS_UP = 6;
    private static final int ACTION_BRIGHTNESS_DOWN = 7;
    private static final int ACTION_VOLUME_UP = 8;
    private static final int ACTION_VOLUME_DOWN = 9;
    private static final int ACTION_NEXT_PROFILE = 10;
    private static final int ACTION_PREVIOUS_PROFILE = 11;
    private static final int ACTION_QUICK_PANEL = 12;
    private static final int ACTION_MOUSE_MODE = 13;
    private static final int ACTION_GYRO = 14;

    private static final String CHORDS_ENABLED = "thoros_ayn_chords_enabled";
    private static final String CHORDS = "thoros_ayn_chords";
    private static final String BOTTOM_BLANK = "thoros_bottom_blank";

    private static final String ACTION_CYCLE_PROFILE = "org.thoros.center.action.CYCLE_PROFILE";
    private static final String EXTRA_STEP = "org.thoros.center.extra.STEP";
    private static final String ACTION_RECEIVER = "org.thoros.center.ActionReceiver";

    private static final int PRESS_QUICK_PANEL = 0;
    private static final int PRESS_THOR_CENTER = 1;

    private static final int LONG_PRESS_DEFAULT = ACTION_SCREENSHOT;
    private static final int DOUBLE_PRESS_DEFAULT = ACTION_NONE;

    private static final int SCREEN_MODE_COUNT = 3;

    private static final String THOR_CENTER_PACKAGE = "org.thoros.center";
    private static final String THOR_CENTER_ACTIVITY = "org.thoros.center.MainActivity";
    /** ThorSettings.APP_SCREENS: apps that always open on one screen. */
    private static final String APP_SCREENS = "thoros_app_screens";
    private static final String QUICK_PANEL_ACTIVITY =
            "org.thoros.center.quickpanel.QuickPanelActivity";
    private static final String EXTRA_RETURN_DISPLAY = "org.thoros.center.extra.RETURN_DISPLAY";

    private static final int MSG_KEY_DOWN = 1;
    private static final int MSG_KEY_UP = 2;
    private static final int MSG_LONG_PRESS = 3;
    private static final int MSG_SINGLE_PRESS = 4;
    private static final int MSG_CHORD = 5;
    private static final int MSG_GAME_PROFILE = 6;
    private static final int MSG_START = 7;
    private static final int MSG_INPUT_MODES = 8;
    private static final int MSG_SELECT_HELD = 9;

    /** Holding Select this long turns mouse mode on or off. */
    private static final long SELECT_HOLD_MS = 1000;

    private final Context mContext;
    private final Handler mHandler;
    private final long mLongPressTimeout;
    private final long mDoubleTapTimeout;

    // Only touched on mHandler's thread.
    private boolean mLongPressHandled;
    private boolean mIsSecondPress;
    private int mDisplayId = Display.INVALID_DISPLAY;
    private long mDownTime;
    private int[] mChordActions = AynChords.DEFAULTS;
    private final GameProfileSwitcher mGameProfiles;
    private final GameFeatures mGameFeatures;
    private final InputModeSwitcher mInputModes;

    // The shortcut state, touched on the input threads: handleKeyEvent() is called both before
    // queueing and before dispatching.
    private final Object mChordLock = new Object();
    private boolean mAynDown;
    /** The AYN press in progress woke the Thor: it does nothing else. */
    private boolean mWakePress;
    private boolean mChordUsed;
    /** Bits of the AynChords.BUTTONS whose down was consumed: their up is consumed too. */
    private int mConsumedKeys;
    private volatile boolean mChordsEnabled = true;

    private KeyguardManager mKeyguardManager;
    private PowerManager mPowerManager;
    private ScreenshotHelper mScreenshotHelper;
    private DisplayManager mDisplayManager;

    public KeyHandler(Context context) {
        mContext = context;
        mHandler = new EventHandler(BackgroundThread.getHandler().getLooper());
        mLongPressTimeout = ViewConfiguration.getLongPressTimeout();
        mDoubleTapTimeout = ViewConfiguration.getDoubleTapTimeout();
        mGameProfiles = new GameProfileSwitcher(context, mHandler, MSG_GAME_PROFILE);
        mGameFeatures = new GameFeatures(context, mHandler, mGameProfiles);
        mInputModes = new InputModeSwitcher(context, mHandler, MSG_INPUT_MODES);
        // Settings and the task stack need the system to be up: start once it has booted.
        context.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                mHandler.sendEmptyMessage(MSG_START);
            }
        }, new IntentFilter(Intent.ACTION_LOCKED_BOOT_COMPLETED), null, mHandler,
                Context.RECEIVER_NOT_EXPORTED);
    }

    private void start() {
        final ContentResolver cr = mContext.getContentResolver();
        final Runnable update = () -> {
            mChordsEnabled = Settings.Secure.getIntForUser(cr, CHORDS_ENABLED, 1,
                    UserHandle.USER_SYSTEM) != 0;
            mChordActions = AynChords.parse(
                    Settings.Secure.getStringForUser(cr, CHORDS, UserHandle.USER_SYSTEM));
        };
        final ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                update.run();
            }
        };
        cr.registerContentObserver(Settings.Secure.getUriFor(CHORDS_ENABLED), false, observer,
                UserHandle.USER_ALL);
        cr.registerContentObserver(Settings.Secure.getUriFor(CHORDS), false, observer,
                UserHandle.USER_ALL);
        update.run();
        mGameProfiles.start();
        mGameFeatures.start();
        mInputModes.start();
    }

    @Override
    public KeyEvent handleKeyEvent(KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (keyCode == KeyEvent.KEYCODE_HOME) {
            return mGameFeatures.handleHomeKey(event);
        }
        if (keyCode != KEYCODE_AYN) {
            final KeyEvent result = handleChordKey(event, action);
            if (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
                handleSelectHold(result, action);
            }
            return result;
        }
        synchronized (mChordLock) {
            // Asleep, a press wakes the Thor (the key is WAKE in gpio-keys.kl): leave it to the
            // window manager, which wakes on the down and drops the up. Held repeats do nothing.
            if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0
                    && !isInteractive()) {
                mWakePress = true;
                return event;
            }
            if (mWakePress) {
                if (action == KeyEvent.ACTION_UP) {
                    mWakePress = false;
                    return event;
                }
                return null;
            }
        }
        if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            synchronized (mChordLock) {
                mAynDown = true;
                mChordUsed = false;
            }
            mHandler.obtainMessage(MSG_KEY_DOWN, event.getDisplayId(), 0).sendToTarget();
        } else if (action == KeyEvent.ACTION_UP) {
            final boolean chordUsed;
            synchronized (mChordLock) {
                mAynDown = false;
                chordUsed = mChordUsed;
            }
            // A press that ran a shortcut does nothing else.
            final int canceled =
                    chordUsed || (event.getFlags() & KeyEvent.FLAG_CANCELED) != 0 ? 1 : 0;
            mHandler.obtainMessage(MSG_KEY_UP, canceled, 0).sendToTarget();
        }
        // Consume every AYN button event, including repeats.
        return null;
    }

    private boolean isInteractive() {
        final PowerManager power = mContext.getSystemService(PowerManager.class);
        return power == null || power.isInteractive();
    }

    /** A pad button while AYN is held runs its shortcut; its down and up never reach the app. */
    private KeyEvent handleChordKey(KeyEvent event, int action) {
        final int index = AynChords.indexOfKeyCode(event.getKeyCode());
        if (index < 0) {
            return event;
        }
        final int bit = 1 << index;
        synchronized (mChordLock) {
            if (action == KeyEvent.ACTION_DOWN) {
                if ((mConsumedKeys & bit) != 0) {
                    return null; // A repeat.
                }
                if (!mAynDown || !mChordsEnabled) {
                    return event;
                }
                mConsumedKeys |= bit;
                mChordUsed = true;
            } else if (action == KeyEvent.ACTION_UP) {
                if ((mConsumedKeys & bit) == 0) {
                    return event;
                }
                mConsumedKeys &= ~bit;
                return null;
            } else {
                return event;
            }
        }
        mHandler.obtainMessage(MSG_CHORD, index, 0).sendToTarget();
        return null;
    }

    /**
     * Select held for {@link #SELECT_HOLD_MS} toggles mouse mode. Select still reaches the app;
     * a Select that ran a shortcut doesn't count. Called twice per event, hence the remove.
     */
    private void handleSelectHold(KeyEvent result, int action) {
        if (result != null && action == KeyEvent.ACTION_DOWN && result.getRepeatCount() == 0) {
            mHandler.removeMessages(MSG_SELECT_HELD);
            mHandler.sendEmptyMessageAtTime(MSG_SELECT_HELD,
                    result.getDownTime() + SELECT_HOLD_MS);
        } else if (action == KeyEvent.ACTION_UP || result == null) {
            mHandler.removeMessages(MSG_SELECT_HELD);
        }
    }

    private final class EventHandler extends Handler {
        EventHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MSG_KEY_DOWN:
                    onKeyDown(msg.arg1);
                    break;
                case MSG_KEY_UP:
                    onKeyUp(msg.arg1 != 0);
                    break;
                case MSG_LONG_PRESS:
                    mLongPressHandled = true;
                    perform(getAction(LONG_PRESS, LONG_PRESS_DEFAULT));
                    break;
                case MSG_SINGLE_PRESS:
                    onPress();
                    break;
                case MSG_CHORD:
                    onChord(msg.arg1);
                    break;
                case MSG_GAME_PROFILE:
                    mGameProfiles.handleMessage(msg);
                    break;
                case MSG_START:
                    start();
                    break;
                case MSG_INPUT_MODES:
                    mInputModes.handleMessage(msg);
                    break;
                case MSG_SELECT_HELD:
                    if (mInputModes.holdSelectEnabled() && canAct()) {
                        mInputModes.toggleMouseMode();
                    }
                    break;
            }
        }
    }

    private void onKeyDown(int displayId) {
        mDisplayId = displayId;
        mDownTime = SystemClock.uptimeMillis();
        mLongPressHandled = false;
        // A pending single press means this is the second press of a double press.
        mIsSecondPress = mHandler.hasMessages(MSG_SINGLE_PRESS);
        mHandler.removeMessages(MSG_SINGLE_PRESS);
        // With shortcuts on, a long press acts on release (see onKeyUp).
        if (!mIsSecondPress && !mChordsEnabled
                && getAction(LONG_PRESS, LONG_PRESS_DEFAULT) != ACTION_NONE) {
            mHandler.sendEmptyMessageDelayed(MSG_LONG_PRESS, mLongPressTimeout);
        }
    }

    private void onKeyUp(boolean canceled) {
        mHandler.removeMessages(MSG_LONG_PRESS);
        if (canceled || mLongPressHandled) {
            mIsSecondPress = false;
            return;
        }
        if (mChordsEnabled && !mIsSecondPress
                && SystemClock.uptimeMillis() - mDownTime >= mLongPressTimeout) {
            final int longPress = getAction(LONG_PRESS, LONG_PRESS_DEFAULT);
            if (longPress != ACTION_NONE) {
                perform(longPress);
                return;
            }
        }
        if (mIsSecondPress) {
            mIsSecondPress = false;
            perform(getAction(DOUBLE_PRESS, DOUBLE_PRESS_DEFAULT));
        } else if (getAction(DOUBLE_PRESS, DOUBLE_PRESS_DEFAULT) != ACTION_NONE) {
            // Wait to see whether a second press follows.
            mHandler.sendEmptyMessageDelayed(MSG_SINGLE_PRESS, mDoubleTapTimeout);
        } else {
            onPress();
        }
    }

    private int getAction(String key, int def) {
        return Settings.Secure.getIntForUser(
                mContext.getContentResolver(), key, def, UserHandle.USER_SYSTEM);
    }

    private boolean canAct() {
        if (mKeyguardManager == null) {
            mKeyguardManager = mContext.getSystemService(KeyguardManager.class);
            mPowerManager = mContext.getSystemService(PowerManager.class);
        }
        if (mPowerManager != null && !mPowerManager.isInteractive()) {
            return false;
        }
        if (mKeyguardManager != null && mKeyguardManager.isKeyguardLocked()) {
            return false;
        }
        return Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.USER_SETUP_COMPLETE, 0, UserHandle.USER_CURRENT) != 0;
    }

    private int targetDisplayId() {
        if (mDisplayId != Display.INVALID_DISPLAY) {
            return mDisplayId;
        }
        try {
            final ActivityTaskManager.RootTaskInfo info =
                    ActivityTaskManager.getService().getFocusedRootTaskInfo();
            if (info != null) {
                return info.displayId;
            }
        } catch (RemoteException e) {
            Log.w(TAG, "Can't get the focused display", e);
        }
        return Display.INVALID_DISPLAY;
    }

    private void onChord(int index) {
        final int[] actions = mChordActions;
        if (index >= 0 && index < actions.length) {
            perform(actions[index]);
        }
    }

    private void perform(int action) {
        if (!canAct()) {
            return;
        }
        switch (action) {
            case ACTION_SCREENSHOT:
                takeScreenshot();
                break;
            case ACTION_SWITCH_SCREENS:
                switchScreens();
                break;
            case ACTION_RECENTS:
                injectKey(KeyEvent.KEYCODE_APP_SWITCH);
                break;
            case ACTION_SWAP_SCREENS:
                TaskSwap.swap(mContext);
                break;
            case ACTION_BLANK_BOTTOM:
                toggleBottomBlank();
                break;
            case ACTION_BRIGHTNESS_UP:
                injectKey(KeyEvent.KEYCODE_BRIGHTNESS_UP);
                break;
            case ACTION_BRIGHTNESS_DOWN:
                injectKey(KeyEvent.KEYCODE_BRIGHTNESS_DOWN);
                break;
            case ACTION_VOLUME_UP:
                injectKey(KeyEvent.KEYCODE_VOLUME_UP);
                break;
            case ACTION_VOLUME_DOWN:
                injectKey(KeyEvent.KEYCODE_VOLUME_DOWN);
                break;
            case ACTION_NEXT_PROFILE:
                cycleProfile(1);
                break;
            case ACTION_PREVIOUS_PROFILE:
                cycleProfile(-1);
                break;
            case ACTION_QUICK_PANEL:
                openQuickPanel();
                break;
            case ACTION_MOUSE_MODE:
                mInputModes.toggleMouseMode();
                break;
            case ACTION_GYRO:
                mInputModes.toggleGyro();
                break;
            default:
                break;
        }
    }

    private void toggleBottomBlank() {
        final ContentResolver cr = mContext.getContentResolver();
        final int blank = Settings.Secure.getIntForUser(cr, BOTTOM_BLANK, 0,
                UserHandle.USER_SYSTEM);
        Settings.Secure.putIntForUser(cr, BOTTOM_BLANK, blank != 0 ? 0 : 1,
                UserHandle.USER_SYSTEM);
    }

    /** Thor Center changes the profile through the HAL and shows the new one. */
    private void cycleProfile(int step) {
        final Intent intent = new Intent(ACTION_CYCLE_PROFILE)
                .setClassName(THOR_CENTER_PACKAGE, ACTION_RECEIVER)
                .putExtra(EXTRA_STEP, step)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        mContext.sendBroadcastAsUser(intent, UserHandle.SYSTEM);
    }

    private void onPress() {
        if (!canAct()) {
            return;
        }
        if (getAction(PRESS, PRESS_QUICK_PANEL) == PRESS_THOR_CENTER) {
            openThorCenter();
        } else {
            openQuickPanel();
        }
    }

    /**
     * Opens the quick panel on the screen without the focused app, so the app keeps running in
     * view, or on the focused screen when the other one is off, blanked or covered by an app's
     * Presentation (as a sheet). A press while it is open closes it where it is (singleInstance:
     * the activity gets a new intent).
     */
    private void openQuickPanel() {
        int focusedDisplayId = Display.INVALID_DISPLAY;
        try {
            final ActivityTaskManager.RootTaskInfo info =
                    ActivityTaskManager.getService().getFocusedRootTaskInfo();
            if (info != null) {
                focusedDisplayId = info.displayId;
            }
        } catch (RemoteException e) {
            Log.w(TAG, "Can't get the focused display", e);
        }
        final int bottom = secondaryInternalDisplay();
        int displayId = Display.INVALID_DISPLAY;
        final ActivityTaskManager.RootTaskInfo panel = taskOf(QUICK_PANEL_ACTIVITY);
        if (panel != null && panel.visible) {
            displayId = panel.displayId;
        } else if (panel != null) {
            // Left behind something that covers its screen (an app's Presentation, if it was
            // opened there before the app): it can't be seen, so it isn't open. Start anew.
            try {
                ActivityTaskManager.getService().removeTask(panel.taskId);
            } catch (RemoteException e) {
                Log.w(TAG, "Can't remove the hidden quick panel", e);
            }
        }
        if (displayId != Display.INVALID_DISPLAY) {
            // Open: launching it on its own screen only delivers the press that closes it.
        } else if (focusedDisplayId == bottom && bottom != Display.INVALID_DISPLAY) {
            displayId = Display.DEFAULT_DISPLAY;
        } else if (bottom != Display.INVALID_DISPLAY && !isPresenting(bottom)) {
            displayId = bottom;
        } else if (bottom != Display.INVALID_DISPLAY) {
            // A Presentation (a dual-screen emulator's second screen) hides every activity on
            // the bottom screen and is drawn above them: there the panel would be invisible and
            // take the controls from the game. Open it over the game instead.
            displayId = Display.DEFAULT_DISPLAY;
        } else {
            displayId = targetDisplayId();
        }
        final Intent intent = new Intent(Intent.ACTION_MAIN)
                .setClassName(THOR_CENTER_PACKAGE, QUICK_PANEL_ACTIVITY)
                .putExtra(EXTRA_RETURN_DISPLAY, focusedDisplayId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final ActivityOptions options = ActivityOptions.makeBasic();
        if (displayId != Display.INVALID_DISPLAY) {
            options.setLaunchDisplayId(displayId);
        }
        try {
            mContext.startActivityAsUser(intent, options.toBundle(), UserHandle.CURRENT);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "The quick panel is not installed", e);
            openThorCenter();
        }
    }

    /** The display of a task whose top activity is this Thor Center class, if one exists. */
    private int displayOfTask(String className) {
        final ActivityTaskManager.RootTaskInfo info = taskOf(className);
        return info != null ? info.displayId : Display.INVALID_DISPLAY;
    }

    /** A task whose top activity is this Thor Center class, if one exists. */
    private ActivityTaskManager.RootTaskInfo taskOf(String className) {
        try {
            for (ActivityTaskManager.RootTaskInfo info :
                    ActivityTaskManager.getService().getAllRootTaskInfos()) {
                if (info.topActivity != null
                        && THOR_CENTER_PACKAGE.equals(info.topActivity.getPackageName())
                        && className.equals(info.topActivity.getClassName())) {
                    return info;
                }
            }
        } catch (RemoteException e) {
            Log.w(TAG, "Can't list the tasks", e);
        }
        return null;
    }

    /**
     * Whether an app shows a Presentation on this display: then it has tasks but none of them is
     * visible (the window manager stops every activity behind a Presentation).
     */
    private boolean isPresenting(int displayId) {
        boolean hasTasks = false;
        try {
            for (ActivityTaskManager.RootTaskInfo info : ActivityTaskManager.getService()
                    .getAllRootTaskInfosOnDisplay(displayId)) {
                if (info.visible) {
                    return false;
                }
                hasTasks = true;
            }
        } catch (RemoteException e) {
            Log.w(TAG, "Can't list the tasks of display " + displayId, e);
        }
        return hasTasks;
    }

    /** The bottom screen: the built-in display that isn't the default one, if it is on. */
    // Display.getState() is OFF while it is blanked (BOTTOM_BLANK) as well.
    private int secondaryInternalDisplay() {
        if (mDisplayManager == null) {
            mDisplayManager = mContext.getSystemService(DisplayManager.class);
        }
        if (mDisplayManager == null) {
            return Display.INVALID_DISPLAY;
        }
        for (Display display : mDisplayManager.getDisplays()) {
            if (display.getDisplayId() != Display.DEFAULT_DISPLAY
                    && display.getType() == Display.TYPE_INTERNAL
                    && display.getState() != Display.STATE_OFF) {
                return display.getDisplayId();
            }
        }
        return Display.INVALID_DISPLAY;
    }

    /** The top screen (the default display) if it is on, else INVALID_DISPLAY. */
    private int topDisplayIfOn() {
        if (mDisplayManager == null) {
            mDisplayManager = mContext.getSystemService(DisplayManager.class);
        }
        final Display top = mDisplayManager == null
                ? null : mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY);
        return top != null && top.getState() != Display.STATE_OFF
                ? Display.DEFAULT_DISPLAY : Display.INVALID_DISPLAY;
    }

    private void openThorCenter() {
        final Intent intent = new Intent(Intent.ACTION_MAIN)
                .setClassName(THOR_CENTER_PACKAGE, THOR_CENTER_ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final ActivityOptions options = ActivityOptions.makeBasic();
        // A pin of Thor Center to a screen that is on wins over the screen in use. Already open,
        // it stays on its screen: moving it there each time made it jump between screens.
        int displayId = pinnedThorCenterDisplay();
        if (displayId == Display.INVALID_DISPLAY) {
            displayId = displayOfTask(THOR_CENTER_ACTIVITY);
        }
        if (displayId == Display.INVALID_DISPLAY) {
            displayId = targetDisplayId();
        }
        if (displayId != Display.INVALID_DISPLAY) {
            options.setLaunchDisplayId(displayId);
        }
        try {
            mContext.startActivityAsUser(intent, options.toBundle(), UserHandle.CURRENT);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "Thor Center is not installed", e);
        }
    }

    /**
     * The display of the screen Thor Center is pinned to in "Where apps open"
     * ({@code package=top|bottom} pairs), or INVALID_DISPLAY if it isn't pinned or that screen is
     * off.
     */
    private int pinnedThorCenterDisplay() {
        final String screens = Settings.Secure.getStringForUser(mContext.getContentResolver(),
                APP_SCREENS, UserHandle.USER_CURRENT);
        if (screens == null) {
            return Display.INVALID_DISPLAY;
        }
        for (String pair : screens.split(";")) {
            final String[] parts = pair.trim().split("=", 2);
            if (parts.length == 2 && parts[0].trim().equals(THOR_CENTER_PACKAGE)) {
                return "bottom".equals(parts[1].trim())
                        ? secondaryInternalDisplay() : topDisplayIfOn();
            }
        }
        return Display.INVALID_DISPLAY;
    }

    private void takeScreenshot() {
        if (mScreenshotHelper == null) {
            mScreenshotHelper = new ScreenshotHelper(mContext);
        }
        final ScreenshotRequest.Builder builder = new ScreenshotRequest.Builder(
                WindowManager.TAKE_SCREENSHOT_FULLSCREEN,
                WindowManager.ScreenshotSource.SCREENSHOT_VENDOR_GESTURE);
        final int displayId = targetDisplayId();
        if (displayId != Display.INVALID_DISPLAY) {
            builder.setDisplayId(displayId);
        }
        mScreenshotHelper.takeScreenshot(builder.build(), mHandler, null);
    }

    /** Cycles both screens -> top only -> bottom only. SystemUI applies the setting. */
    private void switchScreens() {
        final ContentResolver cr = mContext.getContentResolver();
        final int mode = Settings.Secure.getIntForUser(cr, SCREEN_MODE, 0, UserHandle.USER_SYSTEM);
        final int next = (Math.max(0, mode) + 1) % SCREEN_MODE_COUNT;
        Settings.Secure.putIntForUser(cr, SCREEN_MODE, next, UserHandle.USER_SYSTEM);
    }

    /** Same as PhoneWindowManager's own virtual key presses. */
    private void injectKey(int keyCode) {
        final long now = SystemClock.uptimeMillis();
        final KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD);
        final int displayId = targetDisplayId();
        if (displayId != Display.INVALID_DISPLAY) {
            down.setDisplayId(displayId);
        }
        final KeyEvent up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP);
        final InputManager im = mContext.getSystemService(InputManager.class);
        if (im != null) {
            im.injectInputEvent(down, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
            im.injectInputEvent(up, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
        }
    }
}
