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
import android.content.Context;
import android.content.Intent;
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
 *   <li>Short press: opens the quick panel on the bottom screen (on the event's display when the
 *       bottom screen is off), or Thor Center on the event's display, see {@link #PRESS}.
 *   <li>Long press and double press: configurable, see {@link #ACTION_NONE} and friends.
 * </ul>
 *
 * Nothing happens while the device is locked or not interactive. Keep the Settings keys in sync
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

    private static final int PRESS_QUICK_PANEL = 0;
    private static final int PRESS_THOR_CENTER = 1;

    private static final int LONG_PRESS_DEFAULT = ACTION_SCREENSHOT;
    private static final int DOUBLE_PRESS_DEFAULT = ACTION_NONE;

    private static final int SCREEN_MODE_COUNT = 3;

    private static final String THOR_CENTER_PACKAGE = "org.thoros.center";
    private static final String THOR_CENTER_ACTIVITY = "org.thoros.center.MainActivity";
    private static final String QUICK_PANEL_ACTIVITY =
            "org.thoros.center.quickpanel.QuickPanelActivity";
    private static final String EXTRA_RETURN_DISPLAY = "org.thoros.center.extra.RETURN_DISPLAY";

    private static final int MSG_KEY_DOWN = 1;
    private static final int MSG_KEY_UP = 2;
    private static final int MSG_LONG_PRESS = 3;
    private static final int MSG_SINGLE_PRESS = 4;

    private final Context mContext;
    private final Handler mHandler;
    private final long mLongPressTimeout;
    private final long mDoubleTapTimeout;

    // Only touched on mHandler's thread.
    private boolean mLongPressHandled;
    private boolean mIsSecondPress;
    private int mDisplayId = Display.INVALID_DISPLAY;

    private KeyguardManager mKeyguardManager;
    private PowerManager mPowerManager;
    private ScreenshotHelper mScreenshotHelper;
    private DisplayManager mDisplayManager;

    public KeyHandler(Context context) {
        mContext = context;
        mHandler = new EventHandler(BackgroundThread.getHandler().getLooper());
        mLongPressTimeout = ViewConfiguration.getLongPressTimeout();
        mDoubleTapTimeout = ViewConfiguration.getDoubleTapTimeout();
    }

    @Override
    public KeyEvent handleKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KEYCODE_AYN) {
            return event;
        }
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            mHandler.obtainMessage(MSG_KEY_DOWN, event.getDisplayId(), 0).sendToTarget();
        } else if (action == KeyEvent.ACTION_UP) {
            final int canceled = (event.getFlags() & KeyEvent.FLAG_CANCELED) != 0 ? 1 : 0;
            mHandler.obtainMessage(MSG_KEY_UP, canceled, 0).sendToTarget();
        }
        // Consume every AYN button event, including repeats.
        return null;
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
            }
        }
    }

    private void onKeyDown(int displayId) {
        mDisplayId = displayId;
        mLongPressHandled = false;
        // A pending single press means this is the second press of a double press.
        mIsSecondPress = mHandler.hasMessages(MSG_SINGLE_PRESS);
        mHandler.removeMessages(MSG_SINGLE_PRESS);
        if (!mIsSecondPress && getAction(LONG_PRESS, LONG_PRESS_DEFAULT) != ACTION_NONE) {
            mHandler.sendEmptyMessageDelayed(MSG_LONG_PRESS, mLongPressTimeout);
        }
    }

    private void onKeyUp(boolean canceled) {
        mHandler.removeMessages(MSG_LONG_PRESS);
        if (canceled || mLongPressHandled) {
            return;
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
            default:
                break;
        }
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
     * Opens the quick panel on the bottom screen, so the app on the top one keeps running in
     * view, or on the event's display when the bottom screen is off. A press while it is open
     * closes it (singleInstance: the activity gets a new intent).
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
        int displayId = secondaryInternalDisplay();
        if (displayId == Display.INVALID_DISPLAY) {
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

    /** The bottom screen: the built-in display that isn't the default one, if it is on. */
    private int secondaryInternalDisplay() {
        if (mDisplayManager == null) {
            mDisplayManager = mContext.getSystemService(DisplayManager.class);
        }
        if (mDisplayManager == null) {
            return Display.INVALID_DISPLAY;
        }
        for (Display display : mDisplayManager.getDisplays()) {
            if (display.getDisplayId() != Display.DEFAULT_DISPLAY
                    && display.getType() == Display.TYPE_INTERNAL) {
                return display.getDisplayId();
            }
        }
        return Display.INVALID_DISPLAY;
    }

    private void openThorCenter() {
        final Intent intent = new Intent(Intent.ACTION_MAIN)
                .setClassName(THOR_CENTER_PACKAGE, THOR_CENTER_ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final ActivityOptions options = ActivityOptions.makeBasic();
        final int displayId = targetDisplayId();
        if (displayId != Display.INVALID_DISPLAY) {
            options.setLaunchDisplayId(displayId);
        }
        try {
            mContext.startActivityAsUser(intent, options.toBundle(), UserHandle.CURRENT);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "Thor Center is not installed", e);
        }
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
