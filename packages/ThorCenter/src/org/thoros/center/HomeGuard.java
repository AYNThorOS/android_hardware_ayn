/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.widget.Toast;

/**
 * Protects Home of the controller while a game is on the top screen: a single press, a double
 * press (default) or a hold leaves the game, see {@link #HOME_IN_GAMES}. Home from anything but a
 * gamepad (the navigation bar, a keyboard, injected keys) is never touched.
 *
 * <p>{@link #handle} runs on the input thread before the event is queued (through KeyHandler);
 * it decides with a few fields under a lock. A press is decided at its down: its repeats and its
 * up get the same answer, so an up never goes home on its own. The hint and the delayed Home of
 * a hold run on the handler's thread.
 */
final class HomeGuard {
    private static final String TAG = "ThorHomeGuard";

    /** ThorSettings.HOME_IN_GAMES: 0 single press, 1 double press (default), 2 hold. */
    private static final String HOME_IN_GAMES = "thoros_home_in_games";
    private static final int HOME_SINGLE = 0;
    private static final int HOME_DOUBLE = 1;
    private static final int HOME_HOLD = 2;

    /** The second press of a double press must come within this (the hint's duration). */
    private static final long SECOND_PRESS_TIMEOUT_MS = 2000;
    /** How long Home is held to leave in hold mode. */
    private static final long HOLD_TIMEOUT_MS = 800;

    private static final String THOR_CENTER_PACKAGE = "org.thoros.center";

    private final Context mContext;
    private final Handler mHandler;
    private final GameProfileSwitcher mGames;

    private volatile int mMode = HOME_DOUBLE;

    private final Object mLock = new Object();
    // Guarded by mLock.
    /** The down time of the last press decided, and whether that press is swallowed. */
    private long mDecidedDownTime = -1;
    private boolean mSwallowed;
    private boolean mUpSeen;
    private boolean mHold;
    /** Until when a press passes: the second press of a double press. */
    private long mArmedUntil;
    private boolean mHoldFired;

    // Only touched on mHandler's thread.
    private Toast mToast;
    private Context mResContext;
    private PowerManager mPowerManager;

    private final Runnable mHoldTimeout = this::onHoldTimeout;

    HomeGuard(Context context, Handler handler, GameProfileSwitcher games) {
        mContext = context;
        mHandler = handler;
        mGames = games;
    }

    /** Call on the handler's thread once the system is up. */
    void start() {
        final ContentResolver cr = mContext.getContentResolver();
        final Runnable update = () -> mMode = Settings.Secure.getIntForUser(cr, HOME_IN_GAMES,
                HOME_DOUBLE, UserHandle.USER_SYSTEM);
        cr.registerContentObserver(Settings.Secure.getUriFor(HOME_IN_GAMES), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        update.run();
                    }
                }, UserHandle.USER_ALL);
        update.run();
        mPowerManager = mContext.getSystemService(PowerManager.class);
    }

    /** Returns the event to let it through, or null to swallow it. Any thread. */
    KeyEvent handle(KeyEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD) {
            return event;
        }
        final int action = event.getAction();
        final long downTime = event.getDownTime();
        synchronized (mLock) {
            if (downTime == mDecidedDownTime) {
                // A repeat, the up, or the same event seen again: as its down was decided.
                if (action == KeyEvent.ACTION_UP && mSwallowed && !mUpSeen) {
                    mUpSeen = true;
                    if (mHold) {
                        mHandler.removeCallbacks(mHoldTimeout);
                        if (!mHoldFired) {
                            mHandler.post(() -> showHint(R.string.home_hint_hold));
                        }
                    }
                }
                return mSwallowed ? null : event;
            }
            if (action != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) {
                // The rest of a press that started before; nothing to decide.
                return event;
            }
            mDecidedDownTime = downTime;
            mUpSeen = false;
            mSwallowed = false;
            mHold = false;
            final int mode = mMode;
            if (mode == HOME_SINGLE || !mGames.isGameOnTopScreen()) {
                return event;
            }
            if (mode == HOME_HOLD) {
                mSwallowed = true;
                mHold = true;
                mHoldFired = false;
                mHandler.postDelayed(mHoldTimeout, HOLD_TIMEOUT_MS);
                return null;
            }
            // Double press.
            final long now = event.getEventTime();
            if (now <= mArmedUntil) {
                mArmedUntil = 0;
                mHandler.post(this::hideHint);
                return event;
            }
            mArmedUntil = now + SECOND_PRESS_TIMEOUT_MS;
            mSwallowed = true;
        }
        mHandler.post(() -> showHint(R.string.home_hint_press_again));
        return null;
    }

    /** Home was held long enough: send a Home that isn't from the gamepad, so it passes. */
    private void onHoldTimeout() {
        synchronized (mLock) {
            if (!mSwallowed || mUpSeen) {
                return;
            }
            mHoldFired = true;
        }
        hideHint();
        final long now = SystemClock.uptimeMillis();
        final KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HOME,
                0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
                InputDevice.SOURCE_KEYBOARD);
        down.setDisplayId(Display.DEFAULT_DISPLAY);
        final KeyEvent up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP);
        final InputManager im = mContext.getSystemService(InputManager.class);
        if (im != null) {
            im.injectInputEvent(down, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
            im.injectInputEvent(up, InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
        }
    }

    private void showHint(int text) {
        if (mPowerManager != null && !mPowerManager.isInteractive()) {
            return;
        }
        final Context res = resContext();
        if (res == null) {
            return;
        }
        hideHint();
        mToast = Toast.makeText(mContext, mHandler.getLooper(), res.getString(text),
                Toast.LENGTH_SHORT);
        mToast.show();
    }

    private void hideHint() {
        if (mToast != null) {
            mToast.cancel();
            mToast = null;
        }
    }

    /** Thor Center's resources: this class runs in system_server. */
    private Context resContext() {
        if (mResContext == null) {
            try {
                mResContext = mContext.createPackageContext(THOR_CENTER_PACKAGE, 0);
            } catch (PackageManager.NameNotFoundException e) {
                Log.w(TAG, "Thor Center is not installed", e);
            }
        }
        return mResContext;
    }
}
