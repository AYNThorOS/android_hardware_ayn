/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.app.ActivityTaskManager;
import android.app.IActivityTaskManager;
import android.app.WindowConfiguration;
import android.content.ComponentName;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.RemoteException;
import android.util.Log;
import android.view.Display;

import java.util.List;
import java.util.Set;

/**
 * Swaps the apps on the two built-in screens ("Swap screens"). Plain Java: KeyHandler runs it
 * inside system_server, the quick panel in Thor Center. Home screens never move, so with an app
 * on one screen only it is a plain move.
 */
public final class TaskSwap {
    private static final String TAG = "ThorTaskSwap";
    private static final String QUICK_PANEL =
            "org.thoros.center.quickpanel.QuickPanelActivity";

    /** Thor Center's own bottom-screen tools: they stay where they are. */
    private static final Set<String> TOOLS = Set.of(
            QUICK_PANEL,
            "org.thoros.center.mirror.MirrorActivity",
            "org.thoros.center.mapper.MapperActivity");

    private TaskSwap() {}

    /** The built-in display that isn't the default one, if it is on, else INVALID_DISPLAY. */
    public static int bottomDisplayId(Context context) {
        final DisplayManager dm = context.getSystemService(DisplayManager.class);
        if (dm == null) {
            return Display.INVALID_DISPLAY;
        }
        for (Display display : dm.getDisplays()) {
            if (display.getDisplayId() != Display.DEFAULT_DISPLAY
                    && display.getType() == Display.TYPE_INTERNAL
                    && display.getState() != Display.STATE_OFF) {
                return display.getDisplayId();
            }
        }
        return Display.INVALID_DISPLAY;
    }

    /** Swaps the top apps of the two screens. Returns false when nothing moved. */
    public static boolean swap(Context context) {
        final int bottom = bottomDisplayId(context);
        if (bottom == Display.INVALID_DISPLAY) {
            return false;
        }
        final IActivityTaskManager atm = ActivityTaskManager.getService();
        try {
            final ActivityTaskManager.RootTaskInfo onTop =
                    topAppTask(atm.getAllRootTaskInfosOnDisplay(Display.DEFAULT_DISPLAY));
            final ActivityTaskManager.RootTaskInfo onBottom =
                    topAppTask(atm.getAllRootTaskInfosOnDisplay(bottom));
            if (onTop == null && onBottom == null) {
                return false;
            }
            if (onTop != null) {
                atm.moveRootTaskToDisplay(onTop.taskId, bottom);
            }
            if (onBottom != null) {
                atm.moveRootTaskToDisplay(onBottom.taskId, Display.DEFAULT_DISPLAY);
            }
            // The controller goes with the app now on the top screen, or with the only app
            // when the top screen had it and the bottom one only its home.
            atm.focusTopTask(onBottom == null ? bottom : Display.DEFAULT_DISPLAY);
            return true;
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "Can't swap the screens", e);
            return false;
        }
    }

    /** The topmost visible app task in {@code tasks} (top first), skipping Thor Center's tools. */
    private static ActivityTaskManager.RootTaskInfo topAppTask(
            List<ActivityTaskManager.RootTaskInfo> tasks) {
        if (tasks == null) {
            return null;
        }
        for (ActivityTaskManager.RootTaskInfo task : tasks) {
            final ComponentName top = task.topActivity;
            if (task.visible
                    && task.getActivityType() == WindowConfiguration.ACTIVITY_TYPE_STANDARD
                    && top != null
                    && !TOOLS.contains(top.getClassName())) {
                return task;
            }
        }
        return null;
    }
}
