/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center;

import android.view.KeyEvent;

/**
 * The AYN button shortcuts: hold AYN and press a pad button. Plain Java with no dependencies, as
 * KeyHandler uses it inside system_server. The D-pad isn't offered: the pad reports it as a hat
 * axis, which never reaches the key handler as keys.
 *
 * <p>The setting (ThorSettings.AYN_CHORDS) holds only the shortcuts that differ from
 * {@link #DEFAULTS}, as {@code button=action} pairs separated by {@code ,}.
 */
public final class AynChords {
    /** Setting names of the buttons, in display order. */
    public static final String[] BUTTONS = {
        "l1", "r1", "l2", "r2", "y", "x", "a", "b", "start", "select", "l3", "r3",
    };

    /** The key codes of {@link #BUTTONS}. */
    public static final int[] KEY_CODES = {
        KeyEvent.KEYCODE_BUTTON_L1,
        KeyEvent.KEYCODE_BUTTON_R1,
        KeyEvent.KEYCODE_BUTTON_L2,
        KeyEvent.KEYCODE_BUTTON_R2,
        KeyEvent.KEYCODE_BUTTON_Y,
        KeyEvent.KEYCODE_BUTTON_X,
        KeyEvent.KEYCODE_BUTTON_A,
        KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_START,
        KeyEvent.KEYCODE_BUTTON_SELECT,
        KeyEvent.KEYCODE_BUTTON_THUMBL,
        KeyEvent.KEYCODE_BUTTON_THUMBR,
    };

    // Same values as ThorSettings.AYN_ACTION_*.
    static final int NONE = 0;
    static final int SCREENSHOT = 1;
    static final int SWITCH_SCREENS = 2;
    static final int RECENTS = 3;
    static final int SWAP_SCREENS = 4;
    static final int BLANK_BOTTOM = 5;
    static final int BRIGHTNESS_UP = 6;
    static final int BRIGHTNESS_DOWN = 7;
    static final int VOLUME_UP = 8;
    static final int VOLUME_DOWN = 9;
    static final int NEXT_PROFILE = 10;
    static final int PREVIOUS_PROFILE = 11;
    static final int QUICK_PANEL = 12;
    static final int MOUSE_MODE = 13;
    static final int GYRO = 14;

    /** The default action of each of {@link #BUTTONS}. */
    public static final int[] DEFAULTS = {
        BRIGHTNESS_DOWN, // L1
        BRIGHTNESS_UP, // R1
        VOLUME_DOWN, // L2
        VOLUME_UP, // R2
        NEXT_PROFILE, // Y
        BLANK_BOTTOM, // X
        NONE, // A
        NONE, // B
        QUICK_PANEL, // Start
        SWAP_SCREENS, // Select
        NONE, // L3
        SCREENSHOT, // R3
    };

    private AynChords() {}

    /** The action of each of {@link #BUTTONS} for a setting value (null for the defaults). */
    public static int[] parse(String value) {
        final int[] actions = DEFAULTS.clone();
        if (value == null || value.isEmpty()) {
            return actions;
        }
        for (String pair : value.split(",")) {
            final int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            final int index = indexOf(pair.substring(0, eq).trim());
            if (index < 0) {
                continue;
            }
            try {
                actions[index] = Integer.parseInt(pair.substring(eq + 1).trim());
            } catch (NumberFormatException e) {
                // Keep the default.
            }
        }
        return actions;
    }

    /** The setting value for {@code actions}: only what differs from the defaults. */
    public static String format(int[] actions) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < BUTTONS.length && i < actions.length; i++) {
            if (actions[i] == DEFAULTS[i]) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(BUTTONS[i]).append('=').append(actions[i]);
        }
        return sb.toString();
    }

    /** The index in {@link #BUTTONS} of the button with {@code keyCode}, or -1. */
    public static int indexOfKeyCode(int keyCode) {
        for (int i = 0; i < KEY_CODES.length; i++) {
            if (KEY_CODES[i] == keyCode) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOf(String button) {
        for (int i = 0; i < BUTTONS.length; i++) {
            if (BUTTONS[i].equals(button)) {
                return i;
            }
        }
        return -1;
    }
}
