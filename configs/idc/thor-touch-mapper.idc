#
# SPDX-FileCopyrightText: The ThorOS Project
# SPDX-License-Identifier: Apache-2.0
#

# Touch mapper: the handheld HAL's uinput touchscreen, which plays gamepad
# inputs as touches (IGamepad.setTouchMapping). Its coordinates are in the top
# display's rotation-0 space already, so unlike fts_ts.idc no orientation.

device.internal = 1

touch.deviceType = touchScreen
touch.displayId = local:4630946441858561667
