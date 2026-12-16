/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Message;
import android.os.UserHandle;
import android.provider.Settings;

/**
 * Gyro aiming and mouse mode: watches their settings and has Thor Center push them to the HAL
 * (InputModeReceiver), once at boot and whenever one changes, wherever it was changed (Thor
 * Center, the quick panel, a game profile, an AYN action or holding Select). Runs in
 * system_server next to KeyHandler, since Thor Center doesn't always run.
 *
 * <p>Keep the keys in sync with ThorSettings.kt.
 */
final class InputModeSwitcher {
    static final String GYRO_MODE = "thoros_gyro_mode";
    static final String GYRO_LAST_MODE = "thoros_gyro_last_mode";
    static final String MOUSE_MODE = "thoros_mouse_mode";
    static final String MOUSE_HOLD_SELECT = "thoros_mouse_hold_select";

    private static final int GYRO_OFF = 0;
    private static final int GYRO_HOLD = 1;
    private static final int GYRO_ALWAYS = 2;

    /** The settings the HAL gets; a change to any of them applies them all. */
    private static final String[] KEYS = {
        GYRO_MODE,
        "thoros_gyro_button",
        "thoros_gyro_target",
        "thoros_gyro_sensitivity",
        "thoros_gyro_sensitivity_y",
        "thoros_gyro_invert_y",
        "thoros_gyro_deadzone",
        MOUSE_MODE,
        "thoros_mouse_speed",
        "thoros_mouse_scroll_speed",
    };

    private static final String ACTION_APPLY = "org.thoros.center.action.APPLY_INPUT_MODES";
    /** boolean: say when mouse mode turns on or off. */
    private static final String EXTRA_ANNOUNCE = "org.thoros.center.extra.ANNOUNCE";
    private static final String RECEIVER = "org.thoros.center.input.InputModeReceiver";
    private static final String THOR_CENTER_PACKAGE = "org.thoros.center";

    /** A slider sends a burst of changes: apply once they settle. */
    private static final long SETTLE_DELAY_MS = 30;

    private final Context mContext;
    private final Handler mHandler;
    private final int mWhat;
    private boolean mStarted;

    /** {@code what} is the message KeyHandler's handler passes to {@link #handleMessage}. */
    InputModeSwitcher(Context context, Handler handler, int what) {
        mContext = context;
        mHandler = handler;
        mWhat = what;
    }

    /** Starts watching and applies the settings once, after boot. Call on the handler's thread. */
    void start() {
        if (mStarted) {
            return;
        }
        mStarted = true;
        final ContentResolver resolver = mContext.getContentResolver();
        final ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                mHandler.removeMessages(mWhat);
                mHandler.sendMessageDelayed(mHandler.obtainMessage(mWhat, 1, 0),
                        SETTLE_DELAY_MS);
            }
        };
        for (String key : KEYS) {
            resolver.registerContentObserver(Settings.Secure.getUriFor(key), false, observer,
                    UserHandle.USER_ALL);
        }
        // The HAL doesn't keep them across a reboot.
        send(false);
    }

    /** Handles the message {@code what}. */
    void handleMessage(Message msg) {
        send(msg.arg1 != 0);
    }

    /** Turns mouse mode on or off. Any thread. */
    void toggleMouseMode() {
        final ContentResolver resolver = mContext.getContentResolver();
        final int on = Settings.Secure.getIntForUser(resolver, MOUSE_MODE, 0,
                UserHandle.USER_SYSTEM);
        Settings.Secure.putIntForUser(resolver, MOUSE_MODE, on != 0 ? 0 : 1,
                UserHandle.USER_SYSTEM);
    }

    /** Turns gyro aiming off, or back on in its last mode. Any thread. */
    void toggleGyro() {
        final ContentResolver resolver = mContext.getContentResolver();
        final int mode = Settings.Secure.getIntForUser(resolver, GYRO_MODE, GYRO_OFF,
                UserHandle.USER_SYSTEM);
        int next = GYRO_OFF;
        if (mode == GYRO_OFF) {
            next = Settings.Secure.getIntForUser(resolver, GYRO_LAST_MODE, GYRO_HOLD,
                    UserHandle.USER_SYSTEM) == GYRO_ALWAYS ? GYRO_ALWAYS : GYRO_HOLD;
        }
        Settings.Secure.putIntForUser(resolver, GYRO_MODE, next, UserHandle.USER_SYSTEM);
    }

    /** Whether holding Select toggles mouse mode (default on). */
    boolean holdSelectEnabled() {
        return Settings.Secure.getIntForUser(mContext.getContentResolver(), MOUSE_HOLD_SELECT, 1,
                UserHandle.USER_SYSTEM) != 0;
    }

    private void send(boolean announce) {
        final Intent intent = new Intent(ACTION_APPLY)
                .setClassName(THOR_CENTER_PACKAGE, RECEIVER)
                .putExtra(EXTRA_ANNOUNCE, announce)
                // Also after Thor Center was force-stopped.
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND | Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        mContext.sendBroadcastAsUser(intent, UserHandle.SYSTEM);
    }
}
