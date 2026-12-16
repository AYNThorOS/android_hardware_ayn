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
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

/**
 * What KeyHandler runs for games in system_server, next to {@link GameProfileSwitcher}:
 * {@link HomeGuard} (Home in games), {@link BypassCharging} (run from cable while gaming), and
 * starting Thor Center's performance overlay service whenever {@link #STATS_OVERLAY} turns on
 * (also at boot). The service stops itself when it turns off.
 */
final class GameFeatures {
    private static final String TAG = "ThorGameFeatures";

    /** ThorSettings.STATS_OVERLAY: 0 = off. */
    private static final String STATS_OVERLAY = "thoros_stats_overlay";
    private static final String THOR_CENTER_PACKAGE = "org.thoros.center";
    private static final String STATS_SERVICE = "org.thoros.center.stats.StatsOverlayService";

    private final Context mContext;
    private final Handler mHandler;
    private final HomeGuard mHomeGuard;
    private final BypassCharging mBypass;

    /** {@code handler} is KeyHandler's, on the background thread. */
    GameFeatures(Context context, Handler handler, GameProfileSwitcher games) {
        mContext = context;
        mHandler = handler;
        mHomeGuard = new HomeGuard(context, handler, games);
        mBypass = new BypassCharging(context, handler, games);
        games.setListener(mBypass::onGameChanged);
    }

    /** Call on the handler's thread once the system is up. */
    void start() {
        mHomeGuard.start();
        mBypass.start();
        final ContentResolver cr = mContext.getContentResolver();
        cr.registerContentObserver(Settings.Secure.getUriFor(STATS_OVERLAY), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        startStatsOverlay();
                    }
                }, UserHandle.USER_ALL);
        startStatsOverlay();
    }

    /** Home from the controller; null swallows it. Called on the input thread. */
    KeyEvent handleHomeKey(KeyEvent event) {
        return mHomeGuard.handle(event);
    }

    private void startStatsOverlay() {
        if (Settings.Secure.getIntForUser(mContext.getContentResolver(), STATS_OVERLAY, 0,
                UserHandle.USER_SYSTEM) == 0) {
            return;
        }
        final Intent intent = new Intent().setClassName(THOR_CENTER_PACKAGE, STATS_SERVICE);
        try {
            mContext.startServiceAsUser(intent, UserHandle.SYSTEM);
        } catch (RuntimeException e) {
            Log.w(TAG, "Can't start the performance overlay", e);
        }
    }
}
