/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import lineageos.health.HealthInterface;
import lineageos.providers.LineageSettings;

/**
 * Run from cable while gaming: while a game is in front (a game of Games, see
 * {@link GameProfileSwitcher}), {@link #BYPASS_GAMING} is on and a charger is connected, the
 * battery holds its level and the Thor runs from the cable. Uses LineageOS charging control in
 * limit mode at the current level (lower if the user's own limit is lower).
 *
 * <p>The user's charging control settings (enabled, mode, limit) are saved in
 * {@link #BYPASS_SAVED} first and put back when the game leaves, the setting turns off or the
 * charger is unplugged. Thor Center edits the saved copy meanwhile. A change made elsewhere
 * (LineageOS Settings) while it runs wins: the saved copy is dropped and nothing more happens
 * until the next game or plug. A copy left by a restart is put back at start.
 *
 * <p>Runs in system_server on KeyHandler's background thread.
 */
final class BypassCharging {
    private static final String TAG = "ThorBypass";

    /** Keep in sync with ThorSettings.kt. */
    private static final String BYPASS_GAMING = "thoros_bypass_gaming";
    private static final String BYPASS_SAVED = "thoros_bypass_saved";
    private static final String BYPASS_ACTIVE = "thoros_bypass_active";

    private final Context mContext;
    private final Handler mHandler;
    private final GameProfileSwitcher mGames;

    // Only touched on mHandler's thread.
    private HealthInterface mHealth;
    private boolean mPlugged;
    private boolean mActive;
    /** The limit set while active. */
    private int mLimit;
    /** The charging control settings were changed elsewhere while active. */
    private boolean mOverridden;

    BypassCharging(Context context, Handler handler, GameProfileSwitcher games) {
        mContext = context;
        mHandler = handler;
        mGames = games;
    }

    /** Call on the handler's thread once the system is up. */
    void start() {
        if (!HealthInterface.isChargingControlSupported(mContext)) {
            Log.i(TAG, "No charging control: run from cable is unavailable");
            return;
        }
        mHealth = HealthInterface.getInstance(mContext);
        final ContentResolver cr = mContext.getContentResolver();

        cr.registerContentObserver(Settings.Secure.getUriFor(BYPASS_GAMING), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        mOverridden = false;
                        update();
                    }
                }, UserHandle.USER_ALL);

        final ContentObserver chargingControl = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                onChargingControlChanged();
            }
        };
        for (String key : new String[] {
                LineageSettings.System.CHARGING_CONTROL_ENABLED,
                LineageSettings.System.CHARGING_CONTROL_MODE,
                LineageSettings.System.CHARGING_CONTROL_LIMIT}) {
            cr.registerContentObserver(LineageSettings.System.getUriFor(key), false,
                    chargingControl, UserHandle.USER_ALL);
        }

        final IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                mPlugged = Intent.ACTION_POWER_CONNECTED.equals(intent.getAction());
                mOverridden = false;
                update();
            }
        }, filter, null, mHandler, Context.RECEIVER_NOT_EXPORTED);

        final Intent battery = batteryStatus();
        mPlugged = battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;

        // Left by a restart while running from the cable.
        final String saved = Settings.Secure.getStringForUser(cr, BYPASS_SAVED,
                UserHandle.USER_SYSTEM);
        if (!TextUtils.isEmpty(saved)) {
            Log.i(TAG, "Restoring charging control left by a restart: " + saved);
            restore(saved);
        }
        finish();
        update();
    }

    /** The game in front changed. Handler's thread. */
    void onGameChanged() {
        mOverridden = false;
        update();
    }

    private void update() {
        if (mHealth == null) {
            return;
        }
        final boolean want = mPlugged && !mOverridden && mGames.activeGame() != null
                && Settings.Secure.getIntForUser(mContext.getContentResolver(), BYPASS_GAMING, 0,
                        UserHandle.USER_SYSTEM) != 0;
        if (want == mActive) {
            return;
        }
        if (want) {
            activate();
        } else {
            deactivate();
        }
    }

    private void activate() {
        final Intent battery = batteryStatus();
        final int level = battery == null ? -1
                : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100
                        / Math.max(1, battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        if (level < 0) {
            Log.w(TAG, "Unknown battery level");
            return;
        }
        final boolean enabled = mHealth.getEnabled();
        final int mode = mHealth.getMode();
        final int limit = mHealth.getLimit();
        int target = level;
        if (enabled && mode == HealthInterface.MODE_LIMIT) {
            target = Math.min(target, limit);
        }
        Settings.Secure.putStringForUser(mContext.getContentResolver(), BYPASS_SAVED,
                (enabled ? 1 : 0) + "," + mode + "," + limit, UserHandle.USER_SYSTEM);
        mActive = true;
        mLimit = target;
        mHealth.setMode(HealthInterface.MODE_LIMIT);
        mHealth.setLimit(target);
        mHealth.setEnabled(true);
        Settings.Secure.putIntForUser(mContext.getContentResolver(), BYPASS_ACTIVE, 1,
                UserHandle.USER_SYSTEM);
        Log.i(TAG, "Running from the cable, battery held at " + target + "%");
    }

    private void deactivate() {
        mActive = false;
        final String saved = Settings.Secure.getStringForUser(mContext.getContentResolver(),
                BYPASS_SAVED, UserHandle.USER_SYSTEM);
        if (!TextUtils.isEmpty(saved)) {
            restore(saved);
        }
        finish();
        Log.i(TAG, "Charging normally again");
    }

    /** Puts back the user's charging control settings, {@code enabled,mode,limit}. */
    private void restore(String saved) {
        final String[] parts = saved.split(",");
        if (parts.length != 3) {
            Log.w(TAG, "Bad saved charging control: " + saved);
            mHealth.setEnabled(false);
            return;
        }
        try {
            final boolean enabled = Integer.parseInt(parts[0].trim()) != 0;
            final int mode = Integer.parseInt(parts[1].trim());
            final int limit = Integer.parseInt(parts[2].trim());
            if (!enabled) {
                mHealth.setEnabled(false);
            }
            mHealth.setMode(mode);
            mHealth.setLimit(limit);
            if (enabled) {
                mHealth.setEnabled(true);
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Bad saved charging control: " + saved, e);
            mHealth.setEnabled(false);
        }
    }

    private void finish() {
        final ContentResolver cr = mContext.getContentResolver();
        Settings.Secure.putStringForUser(cr, BYPASS_SAVED, null, UserHandle.USER_SYSTEM);
        Settings.Secure.putIntForUser(cr, BYPASS_ACTIVE, 0, UserHandle.USER_SYSTEM);
    }

    /** Our own writes match what we set; anything else is the user's. */
    private void onChargingControlChanged() {
        if (!mActive) {
            return;
        }
        if (mHealth.getEnabled() && mHealth.getMode() == HealthInterface.MODE_LIMIT
                && mHealth.getLimit() == mLimit) {
            return;
        }
        Log.i(TAG, "Charging control changed elsewhere: keeping the new settings");
        mActive = false;
        mOverridden = true;
        finish();
    }

    private Intent batteryStatus() {
        return mContext.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                Context.RECEIVER_NOT_EXPORTED);
    }
}
