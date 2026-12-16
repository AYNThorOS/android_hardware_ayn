/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */
///////////////////////////////////////////////////////////////////////////////
// THIS FILE IS IMMUTABLE. DO NOT EDIT IN ANY CASE.                          //
///////////////////////////////////////////////////////////////////////////////

// This file is a snapshot of an AIDL file. Do not edit it manually. There are
// two cases:
// 1). this is a frozen version file - do not edit this in any case.
// 2). this is a 'current' file. If you make a backwards compatible change to
//     the interface (from the latest frozen version), the build system will
//     prompt you to update this file with `m <name>-update-api`.
//
// You must not make a backward incompatible change to any AIDL file built
// with the aidl_interface module type with versions property set. The module
// type is used to build AIDL files in a way that they can be used across
// independently updatable components of the system. If a device is shipped
// with such a backward incompatible change, it has a high risk of breaking
// later when a module using the interface is updated, e.g., Mainline modules.

package vendor.ayn.hardware.handheld;
@VintfStability
interface IGamepad {
  String getLayout();
  void setLayout(in String layout);
  String getTriggerMode();
  void setTriggerMode(in String mode);
  int[] getTriggerThresholds();
  void setTriggerThresholds(int press, int release);
  int getIgnoreMask();
  void setIgnoreMask(int mask);
  String getFirmwareVersion();
  int[] getRawAxes();
  int[] getRawRange();
  void resetRawRange();
  int[] getCalibration();
  void setCalibration(in int[] values);
  boolean isCalibrated();
  String[] getParameterNames();
  int getParameter(in String name);
  void setParameter(in String name, int value);
  String getFirmwareInfo();
  String getStats();
  void setTouchMapping(in vendor.ayn.hardware.handheld.TouchMapping mapping);
  void setGyroConfig(in vendor.ayn.hardware.handheld.GyroConfig config);
  vendor.ayn.hardware.handheld.GyroConfig getGyroConfig();
  void setMouseConfig(in vendor.ayn.hardware.handheld.MouseConfig config);
  vendor.ayn.hardware.handheld.MouseConfig getMouseConfig();
}
