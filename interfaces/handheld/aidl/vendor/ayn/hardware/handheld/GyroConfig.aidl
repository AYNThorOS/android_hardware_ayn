/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package vendor.ayn.hardware.handheld;

/**
 * Gyro aiming: the gyroscope moves a stick of the gamepad, added to the
 * physical stick; see IGamepad.setGyroConfig.
 */
@VintfStability
parcelable GyroConfig {
    const int MODE_OFF = 0;
    /** Active while the button is held. */
    const int MODE_HOLD = 1;
    const int MODE_ALWAYS = 2;

    const int DEADZONE_SMALL = 0;
    const int DEADZONE_MEDIUM = 1;
    const int DEADZONE_LARGE = 2;

    int mode = 0;
    /**
     * MODE_HOLD: the button, as a bit index of IGamepad's ignore mask: 8 L1,
     * 9 R1, 12 L3, 13 R3, 16 left trigger, 17 right trigger (past half travel).
     */
    int button = 16;
    /** The stick it moves, as a bit index of the ignore mask: 18 left, 19 right. */
    int stick = 19;
    /** 1..10: how far the stick moves for a turn of the device. */
    int sensitivityX = 5;
    int sensitivityY = 5;
    /** Turning the device's top towards the player moves the stick down, not up. */
    boolean invertY;
    /** Rotation below it is ignored (hand tremor): one of DEADZONE_*. */
    int deadzone = 0;
}
