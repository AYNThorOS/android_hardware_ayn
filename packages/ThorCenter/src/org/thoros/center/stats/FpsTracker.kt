/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.stats

import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.window.TaskFpsCallback
import java.util.concurrent.Executor

/**
 * Frames per second of the app on the top screen.
 *
 * Uses WindowManager's task FPS callback (a system API: ACCESS_FPS_COUNTER, granted to the system
 * UID). SurfaceFlinger counts the frames that the task's layers present (FrameTimeline), so it
 * measures what the game draws, whatever its engine, with nothing hooked into the game, and
 * it keeps working when the game is in another process or uses SurfaceView. Reports come about
 * twice a second while frames change; none come while the picture is still, which reads as 0.
 *
 * The task is the top screen's top visible app task (Thor Center's own aside), looked up on every
 * sample, and the callback moves along when it changes.
 */
class FpsTracker(context: Context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var taskId = INVALID_TASK
    private var registered = false

    @Volatile private var fps = 0f
    @Volatile private var reportedAt = 0L

    private val callback =
        object : TaskFpsCallback() {
            override fun onFpsReported(fps: Float) {
                this@FpsTracker.fps = fps
                reportedAt = SystemClock.uptimeMillis()
            }
        }

    // Reports are tiny: handle them on the binder thread.
    private val direct = Executor { it.run() }

    /** The current FPS, or null when no app is open on the top screen. Blocking (binder). */
    fun sample(): Float? {
        val task = topTask()
        if (task == INVALID_TASK) {
            stop()
            return null
        }
        if (task != taskId || !registered) {
            stop()
            register(task)
        }
        return if (SystemClock.uptimeMillis() - reportedAt <= STALE_MS) fps else 0f
    }

    fun stop() {
        if (registered) {
            try {
                windowManager?.unregisterTaskFpsCallback(callback)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Can't stop counting frames", e)
            }
            registered = false
        }
        taskId = INVALID_TASK
        fps = 0f
        reportedAt = 0L
    }

    private fun register(task: Int) {
        val wm = windowManager ?: return
        try {
            wm.registerTaskFpsCallback(task, direct, callback)
            registered = true
            taskId = task
        } catch (e: IllegalArgumentException) {
            // The task went away meanwhile.
            Log.d(TAG, "Task $task is gone")
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to count frames", e)
        }
    }

    private fun topTask(): Int =
        try {
            ActivityTaskManager.getService()
                .getAllRootTaskInfosOnDisplay(Display.DEFAULT_DISPLAY)
                .firstOrNull {
                    it.visible &&
                        it.windowingMode != WindowConfiguration.WINDOWING_MODE_PINNED &&
                        it.activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD &&
                        it.topActivity?.packageName != OWN_PACKAGE
                }
                ?.taskId ?: INVALID_TASK
        } catch (e: Exception) {
            Log.w(TAG, "Can't list the top screen's tasks", e)
            INVALID_TASK
        }

    private companion object {
        const val TAG = "ThorFps"
        const val INVALID_TASK = -1
        const val STALE_MS = 1500L
        const val OWN_PACKAGE = "org.thoros.center"
    }
}
