/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.app.ActivityTaskManager;
import android.app.IActivityTaskManager;
import android.app.TaskStackListener;
import android.app.WindowConfiguration;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Message;
import android.os.RemoteException;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.ArraySet;
import android.util.Log;
import android.view.Display;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Finds the game whose profile should apply and tells Thor Center when it changes, which then
 * applies the profile (GameProfileReceiver). Runs in system_server next to KeyHandler, driven by
 * task stack changes: nothing runs while the apps in front stay the same.
 *
 * <p>The game in front is the profiled app of the focused task, else of the top screen's top
 * task, else of any visible task: tapping the launcher on the bottom screen doesn't end a game
 * running on the top one.
 */
final class GameProfileSwitcher {
    private static final String TAG = "ThorGameProfiles";

    private static final String GAME_PROFILES = "thoros_game_profiles";

    static final String ACTION_APPLY = "org.thoros.center.action.APPLY_GAME_PROFILE";
    static final String EXTRA_PACKAGE = "org.thoros.center.extra.PACKAGE";
    /** boolean: the top screen turned; only the game's touch mapping is applied again. */
    static final String EXTRA_ROTATED = "org.thoros.center.extra.ROTATED";
    private static final String RECEIVER = "org.thoros.center.profiles.GameProfileReceiver";
    private static final String THOR_CENTER_PACKAGE = "org.thoros.center";

    /** Lets a launch settle (trampolines, splash activities) before deciding. */
    private static final long SETTLE_DELAY_MS = 300;

    private final Context mContext;
    private final Handler mHandler;
    private final int mWhat;

    // Only touched on mHandler's thread.
    private Set<String> mProfiled = new ArraySet<>();
    private String mActive;
    private boolean mStarted;
    private int mRotation = -1;

    /** The touch mapping is in the top screen's rotation-0 pixels: it turns with the game. */
    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId != Display.DEFAULT_DISPLAY) {
                        return;
                    }
                    final int rotation = defaultRotation();
                    if (rotation == mRotation) {
                        return;
                    }
                    mRotation = rotation;
                    if (mActive != null) {
                        send(mActive, true);
                    }
                }

                @Override
                public void onDisplayAdded(int displayId) {}

                @Override
                public void onDisplayRemoved(int displayId) {}
            };

    private final TaskStackListener mTaskStackListener = new TaskStackListener() {
        @Override
        public void onTaskStackChanged() {
            scheduleCheck(false);
        }
    };

    /** {@code what} is the message KeyHandler's handler passes to {@link #handleMessage}. */
    GameProfileSwitcher(Context context, Handler handler, int what) {
        mContext = context;
        mHandler = handler;
        mWhat = what;
    }

    /** Starts watching, once the system is up. Call on the handler's thread. */
    void start() {
        if (mStarted) {
            return;
        }
        mStarted = true;
        final ContentResolver resolver = mContext.getContentResolver();
        resolver.registerContentObserver(Settings.Secure.getUriFor(GAME_PROFILES), false,
                new ContentObserver(mHandler) {
                    @Override
                    public void onChange(boolean selfChange) {
                        loadProfiles();
                        // The active game's profile may have been edited: apply it again.
                        scheduleCheck(true);
                    }
                }, UserHandle.USER_ALL);
        loadProfiles();
        try {
            ActivityTaskManager.getService().registerTaskStackListener(mTaskStackListener);
        } catch (RemoteException e) {
            Log.e(TAG, "Can't watch the task stack", e);
        }
        final DisplayManager dm = mContext.getSystemService(DisplayManager.class);
        if (dm != null) {
            mRotation = defaultRotation();
            dm.registerDisplayListener(mDisplayListener, mHandler);
        }
        scheduleCheck(false);
    }

    private int defaultRotation() {
        final DisplayManager dm = mContext.getSystemService(DisplayManager.class);
        final Display display = dm != null ? dm.getDisplay(Display.DEFAULT_DISPLAY) : null;
        return display != null ? display.getRotation() : -1;
    }

    private void scheduleCheck(boolean force) {
        mHandler.removeMessages(mWhat);
        mHandler.sendMessageDelayed(mHandler.obtainMessage(mWhat, force ? 1 : 0, 0),
                SETTLE_DELAY_MS);
    }

    /** Handles the message scheduled by {@link #scheduleCheck}. */
    void handleMessage(Message msg) {
        if (mProfiled.isEmpty() && mActive == null) {
            return;
        }
        final String game = findGame();
        if (Objects.equals(game, mActive) && msg.arg1 == 0) {
            return;
        }
        mActive = game;
        send(game, false);
    }

    private void send(String game, boolean rotated) {
        final Intent intent = new Intent(ACTION_APPLY)
                .setClassName(THOR_CENTER_PACKAGE, RECEIVER)
                // Also after Thor Center was force-stopped.
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND | Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        if (game != null) {
            intent.putExtra(EXTRA_PACKAGE, game);
        }
        if (rotated) {
            intent.putExtra(EXTRA_ROTATED, true);
        }
        mContext.sendBroadcastAsUser(intent, UserHandle.SYSTEM);
    }

    private void loadProfiles() {
        final ArraySet<String> profiled = new ArraySet<>();
        final String json = Settings.Secure.getStringForUser(mContext.getContentResolver(),
                GAME_PROFILES, UserHandle.USER_SYSTEM);
        if (json != null && !json.isEmpty()) {
            try {
                final Iterator<String> keys = new JSONObject(json).keys();
                while (keys.hasNext()) {
                    profiled.add(keys.next());
                }
            } catch (JSONException e) {
                Log.w(TAG, "Bad game profiles", e);
            }
        }
        mProfiled = profiled;
    }

    private String findGame() {
        if (mProfiled.isEmpty()) {
            return null;
        }
        final IActivityTaskManager atm = ActivityTaskManager.getService();
        try {
            final ActivityTaskManager.RootTaskInfo focused = atm.getFocusedRootTaskInfo();
            final String focusedGame = profiledPackage(focused);
            if (focusedGame != null) {
                return focusedGame;
            }
            final List<ActivityTaskManager.RootTaskInfo> tasks = atm.getAllRootTaskInfos();
            String anyGame = null;
            for (ActivityTaskManager.RootTaskInfo task : tasks) {
                final String game = profiledPackage(task);
                if (game == null) {
                    continue;
                }
                if (task.displayId == Display.DEFAULT_DISPLAY) {
                    return game;
                }
                if (anyGame == null) {
                    anyGame = game;
                }
            }
            return anyGame;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Can't list the tasks", e);
            return mActive;
        }
    }

    private String profiledPackage(ActivityTaskManager.RootTaskInfo task) {
        if (task == null || !task.visible || task.topActivity == null
                || task.getActivityType() != WindowConfiguration.ACTIVITY_TYPE_STANDARD) {
            return null;
        }
        final String pkg = task.topActivity.getPackageName();
        return mProfiled.contains(pkg) ? pkg : null;
    }
}
