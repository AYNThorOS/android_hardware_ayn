# Android interface: sysfs ABI, HAL and ThorCenter changes

How Android uses `thor-gamepad.ko`: the sysfs ABI, the HAL
(`hardware/ayn/handheld/Gamepad.cpp`, `IGamepad`) and ThorCenter
(`hardware/ayn/packages/ThorCenter`, package `org.thoros.center.joystick` and
the Controls pane).

**Ownership:**

| Owner | Responsibilities |
|---|---|
| Kernel driver | the device, power, updates, and the configuration of the running session. It caches every value written, so writes work at any time after probe and are re-sent at each MCU power-on. |
| HAL | persistence: save what is set, restore it once at start. Also the IGamepad API. |
| ThorCenter | UI and the calibration wizard |

## 1. Input device

With the `xbox` and `nintendo` layouts the input device is unchanged for
Android. It is still `"Xbox Wireless
Controller"`, vendor 0x045e, product 0x028e, version 0x1234, `BUS_VIRTUAL`, so
hardware/ayn's `Vendor_045e_Product_028e_Version_1234.kl` and `.idc` and the
existing game mappings still apply.

With the `switch` layout it is a `"Nintendo Switch Pro Controller"`, vendor
0x057e, product 0x2009, with a key layout and idc of its own. Like the real one
it has no trigger axes, only `BTN_TL2/TR2`, in every trigger mode, and it has
`BTN_MODE`, never pressed since Home stays `KEY_HOME`. SDL finds the
controller's mapping by this set of inputs. The face buttons send
the codes of the real one (X is `BTN_NORTH`, Y `BTN_WEST`), which the key layout
puts by position, as Android has every controller's, and a game that knows Switch
controllers shows and uses the printed letters. In menus Android would then take
the button printed B for "select", so the controller has a key character map of
its own: where an app leaves the face buttons to Android, A selects and B goes
back. Apps that handle the buttons themselves are not affected. Changing to or from
`switch` unplugs the gamepad and plugs in the other one: apps see one controller
go and another come, with another input descriptor.

Thor Center can set a layout per game (Games). It puts the user's own back when
the game leaves the screen, or at the next boot.

| Event | Source |
|---|---|
| `BTN_SOUTH/EAST/NORTH/WEST` | A/B/X/Y, swapped by `layout` exactly as the old driver did |
| `BTN_TL`, `BTN_TR`, `BTN_SELECT`, `BTN_START`, `BTN_THUMBL`, `BTN_THUMBR`, `KEY_HOME`, `KEY_BACK` | as before |
| `ABS_HAT0X/Y` (−1..1) | d-pad |
| `ABS_X/Y/RX/RY` (−32767..32767) | sticks. Calibrated, deadzoned and circular on the MCU. **fuzz 0, flat 0**, so Android adds no deadzone of its own. |
| `ABS_Z/RZ` (0..32767) | triggers. In `digital` mode they read 0 or 32767. |
| `BTN_TL2/TR2` | digital triggers, in `digital` and `both` modes |

A second input device, `"thor-gamepad-mapper"` (phys `thor-gamepad/input1`,
`BUS_VIRTUAL`, vendor and product 0), carries the same events while `map_mask`
is not 0: every input, whether in the mask or not, always with the `xbox` face
button codes (A `BTN_EAST`, B `BTN_SOUTH`, X `BTN_WEST`, Y `BTN_NORTH`), so its
reader needn't know the layout. When `map_mask` changes, the last report is
sent again on both devices with the new mask, so nothing stays pressed; when
it goes to 0 the mapper device reads released and centred. Android ignores
it (`excluded-input-devices.xml`); the HAL's touch mapper reads it.

Changes from the old driver:

- Value ranges are ±32767 instead of ±1350-style ranges.
- No M-button key codes: the Thor has no M buttons.
- Every event carries an MCU-derived timestamp (`input_set_timestamp`), so
  `MotionEvent.getEventTimeNanos()` reflects when the input changed, not when
  the frame was parsed. Timestamps never go backwards: a report re-sent by the
  driver (after a `map_mask` change or a stick offset write) is stamped with
  the current time, and a later MCU timestamp is raised to it if needed.
- The sticks can carry an offset from `/dev/thor-gamepad-offset` (gyro aiming,
  below).

### Stick offset device (`/dev/thor-gamepad-offset`)

A misc character device through which the HAL adds a deflection to the
gamepad's sticks, for gyro aiming. No other input device appears to games:
they see the "Xbox Wireless Controller" stick move.

- **Open:** write only (`O_WRONLY`; other modes fail with `EINVAL`), one
  writer at a time (`EBUSY`). `ENODEV` while no gamepad is bound.
- **Write:** exactly 8 bytes, four little-endian `s16`: left X, left Y, right
  X, right Y, in stick units (−32767..32767, X right, Y down). Any other size
  is `EINVAL`. Each write replaces the four offsets; there is no seek or read.
- **Effect:** the offset is added to the MCU's calibrated, deadzoned value and
  the sum clamped to ±32767, on the "Xbox Wireless Controller" device only.
  It is not added to the `"thor-gamepad-mapper"` device, nor to a stick that
  is disabled (`disable_mask`) or mapped (`map_mask`). When the offsets
  change, the last report is sent again at once with them, so the stick moves
  without waiting for the MCU's next report; an unchanged write sends nothing.
- **Lifetime:** the offsets go back to 0 (and the stick is re-reported) when
  the writer closes the device or dies, and when the MCU powers off. While the
  MCU is off or starting, writes fail with `EAGAIN` and change nothing; the
  writer sends its offset again once `state` reads `running`.
- **Cost:** one input report per changed write; the HAL writes at most at the
  gyroscope rate (200 Hz), and only when the value changes.
- **Inspection:** `stick_offset` (below) shows the current offsets.

## 2. sysfs ABI

Nodes are in `/sys/class/thor-gamepad/gamepad/`, which is
`/sys/devices/virtual/thor-gamepad/gamepad/`. Integers are decimal unless
marked otherwise. Writes return `-EINVAL`/`-ERANGE` for bad input. When the
MCU rejects a value the write fails, the cached value is unchanged, and the
error is `-EINVAL`.

| Node | Mode | Format | Meaning |
|---|---|---|---|
| `state` | r | `off` \| `starting` \| `flashing` \| `running` \| `failed` | Pollable (`sysfs_notify`). `raw` and `raw_range` need `running`. |
| `firmware_version` | r | e.g. `90.001.00 2026-12-08 00:00:00`, `90.001.00 unverified`, or `unknown` | Running firmware. "unverified" means it is not the bundled image (bundled file missing, or the flash limit reached). |
| `firmware_info` | r | `key: value` lines | state, bundled version and CRC, flashes, baud, protocol, bootloader major, flags, image CRCs, flash/SRAM size, UID, reset cause, boot failures, boot count, sensor init status, last fault |
| `calibration` | rw | 18 space-separated integers | Per stick (left, then right): `cx cy min_x max_x min_y max_y deadzone`. Then per trigger (left, then right): `rest pressed`. Stick values are in `raw` stick units (−32767..32767). Deadzone is 0..16384 as a fraction of full radius × 32768 (1638 = 5 %). Trigger values are in `raw` trigger units (0..65535, 12-bit ADC × 16). The driver and firmware both check, per stick axis, `c − min >= 1024` and `max − c >= 1024`, and `|rest − pressed| >= 256`. |
| `raw` | r | `lx ly rx ry lt rt 0xBBBB` | One uncalibrated sample from the MCU: sticks after conversion and filtering, triggers as filtered ADC, buttons as a hex mask (bit order below). Blocks for one round trip, about 1 ms. |
| `raw_range` | rw | `lx_min lx_max ly_min ly_max rx_min rx_max ry_min ry_max lt_min lt_max rt_min rt_max` | Extremes seen by the MCU since the last reset, at full sensor rate. Any write resets. |
| `trigger_mode` | rw | `analog` \| `digital` \| `both` | Default `both`. |
| `trigger_threshold` | rw | `press release` | Digital trigger thresholds in output units (1..32767, release < press), both triggers. Default `16384 12288`. |
| `layout` | rw | `xbox` \| `nintendo` \| `switch` | Default from the DT `ayn,layout` (Thor: `nintendo`). |
| `disable_mask` | rw | hex | Bits 0..15 buttons UP DOWN LEFT RIGHT X Y A B L1 R1 SELECT START L3 R3 HOME BACK; bit 16 LT, 17 RT, 18 left stick, 19 right stick. Same bit layout as the old `ignore_mask`. Disabled inputs read released or centred. |
| `map_mask` | rw | hex | Touch mapper and mouse mode, same bits as `disable_mask`; default 0. The inputs in it read released, centred or 0 on the gamepad and are reported on the `"thor-gamepad-mapper"` input device instead. A driver setting, not an MCU one; not restored by the HAL. |
| `stick_offset` | r | `lx ly rx ry` | Offsets written to `/dev/thor-gamepad-offset`, 0 when nobody writes. |
| `stats` | r | `key: value` lines | Link counters (bytes, frames, CRC errors, sequence gaps, timeouts, recoveries, flashes), then the MCU's last HEALTH record: uptime, I2C errors and sensor reinits per side, sensor state, stick/report/ADC rates per second, stack free. |
| `config/report_mode` | rw | 0 \| 1 | 0 on change (default), 1 fixed rate |
| `config/report_interval_us` | rw | 250..1000000 | Polling period or minimum spacing, default 2000 (500 Hz). Rounded down to 250 µs. |
| `config/stick_interval_us` | rw | 500..100000 | Sensor sample period, default 2000 |
| `config/i2c_khz` | rw | 100..250 | Default 200 |
| `config/tilt_gain_q8` | rw | 64..8192 | Sensor geometry gain × 256, default 1536 |
| `config/stick_filter_shift` | rw | 0..6 | Stick IIR, 0 = off (default) |
| `config/stick_hysteresis` | rw | 0..4096 | Default 48 |
| `config/key_debounce_us` | rw | 0..50000 | Default 5000 |
| `config/adc_oversample_log2` | rw | 4..8 | Default 8 |
| `config/adc_sample_time` | rw | 0..7 | Default 3 |
| `config/trigger_filter_shift` | rw | 0..6 | Default 1 |
| `config/trigger_hysteresis` | rw | 0..4096 | Default 48 |
| `config/rumble_strength` | rw | 0..100 | Rumble on the LRA, percent of its full amplitude, default 100, 0 = off. A driver setting, not an MCU one (same as the `rumble` module parameter). |

**Driver defaults until the HAL restores values:**

- Sticks: centre 0, range ±30000, deadzone 1638.
- Triggers: rest 23680, pressed 0.
- These are deliberately conservative. Run the wizard after the first flash.

**Blocking:** writes take the driver's device lock. During an MCU update
(about 5 s) they block until it finishes. Restore from a worker thread, not
from the binder thread that answers the app.

The removed nodes `triggers`, `digital_trigger_threshold`, `ignore_mask`,
`m0_function`, `m1_function` and the old `calibration` format have no
equivalent and are not emulated.

### ueventd (`hardware/ayn/init/ueventd.ayn.rc`)

`calibration`, `trigger_mode`, `trigger_threshold`, `layout`, `disable_mask`,
`map_mask`, `raw_range` and `config/*` are 0660 system:system. ueventd globs attribute
names, and `config/*` resolves inside the device's directory. The
`moorechip-joystick` lines are gone: ThorOS only targets the Thor.
`/dev/thor-gamepad-offset` is 0660 system:system.

### SELinux

- `genfs_contexts` labels `/devices/virtual/thor-gamepad/gamepad` as
  `vendor_sysfs_joystick`, which the HAL may read and write.
- The HAL no longer reads AYN's factory calibration in
  `/mnt/vendor/persist/odin/joys`, so it has no access to it any more.
- The HAL keeps its own calibration in `/mnt/vendor/persist/handheld`
  (`vendor_persist_handheld_file`), created by its init script.
- `/dev/thor-gamepad-offset` is `vendor_thor_gamepad_device`, which the HAL
  may write.
- Gyro aiming: the HAL may find `fwk_sensor_service`
  (`android.frameworks.sensorservice.ISensorManager/default`, in
  system_server) and make binder calls to and from system_server (the sensor
  events come back as calls on the HAL's callback).
- Mouse mode needs nothing new: like the touch mapper it reads `input_device`
  and creates its device through `/dev/uinput` (`uhid_device`).

## 3. HAL (`Gamepad.cpp`) and IGamepad

`vendor.ayn.hardware.handheld` V1 was never released, so `IGamepad` was
redesigned in place for this driver and its frozen API dump and hash
regenerated. The stock driver's calls (M buttons, the 0..255 threshold, the
20-field calibration string) are gone.

| Method | Node |
|---|---|
| `get/setLayout` | `layout` |
| `get/setTriggerMode` | `trigger_mode` |
| `get/setTriggerThresholds` | `trigger_threshold`, `{press, release}` |
| `get/setIgnoreMask` | `disable_mask` (written as `0x…`) |
| `getFirmwareVersion` | `firmware_version` |
| `getRawAxes` | `raw`, returned as `[buttons, lx, ly, rx, ry, lt, rt]` |
| `getRawRange`, `resetRawRange` | `raw_range` |
| `get/setCalibration` | `calibration`, 18 integers |
| `isCalibrated` | whether a calibration of this MCU is applied (before the restore: whether one is saved) |
| `getParameterNames`, `get/setParameter` | `config/*` |
| `getFirmwareInfo`, `getStats` | `firmware_info`, `stats` |
| `setTouchMapping` (V2) | `map_mask`, then `TouchMapper.cpp` reads `thor-gamepad-mapper` and drives the uinput touchscreen `"thor-touch-mapper"` (`hardware/ayn/configs/idc/thor-touch-mapper.idc` binds it to the top display). Not persisted; the restore writes `map_mask` 0. |
| `get/setGyroConfig` (V3) | `GyroAim.cpp`: the gyroscope through the sensor service, written to `/dev/thor-gamepad-offset`. Not persisted. |
| `get/setMouseConfig` (V3) | `MouseMapper.cpp`: `map_mask` `0xc03c0`, then reads `thor-gamepad-mapper` and drives the uinput mouse `"thor-mouse-mapper"`. Not persisted. |

V3 settings made before the restore has found the driver (up to 30 s after
the HAL starts) are kept and applied once it has; without a driver they fail
with `EX_UNSUPPORTED_OPERATION`. ThorCenter applies its settings at boot and
whenever they change.

#### Gyro aiming (`GyroConfig`)

| Field | Values | Default |
|---|---|---|
| `mode` | `MODE_OFF` 0, `MODE_HOLD` 1 (while `button` is held), `MODE_ALWAYS` 2 | off |
| `button` | ignore mask bit: 8 L1, 9 R1, 12 L3, 13 R3, 16 L2, 17 R2 | 16 (L2) |
| `stick` | 18 left, 19 right | 19 |
| `sensitivityX`, `sensitivityY` | 1..10 | 5 |
| `invertY` | | false |
| `deadzone` | `DEADZONE_SMALL` 0, `MEDIUM` 1, `LARGE` 2: 0.03, 0.06, 0.12 rad/s | small |

- The gyro only runs while it is active: the MCU is `running` (it waits on
  `state`) and, in hold mode, the button is held. The button is read on the
  gamepad's own evdev node, with `EVIOCSMASK` so only that input wakes the
  HAL; a trigger counts as held past 16384 and until under 12288 (with the
  `switch` layout, while its button is pressed). The button
  still works in the game. While a touch mapping or mouse mode hides it
  (`map_mask`), it reads released.
- The gyroscope runs at 200 Hz, the accelerometer at 50 Hz for gravity. Yaw is
  the rotation about gravity ("player space", with GyroWiki's 1.41 relaxation
  factor), so turning works the same whether the device is held upright or
  flat; pitch is the rotation about the device's X axis.
- Output: the rate, minus the dead zone, times `32767 × sensitivity / 10` per
  rad/s, clamped: at 5, 2 rad/s (115°/s) is a full deflection. Turning left
  moves the stick left, tilting the top towards you aims up (inverted with
  `invertY`). The offset is relative to the stick, which still works.
- Every activation starts from 0 (re-centre); deactivation writes 0, and
  closing the device makes the driver reset it in any case.
- Errors: `EX_ILLEGAL_ARGUMENT` for a bad field, `EX_UNSUPPORTED_OPERATION`
  without the offset device or a gyroscope, `EX_ILLEGAL_STATE` if it can't
  start. The mode then reads off.

#### Mouse mode (`MouseConfig`)

| Field | Values | Default |
|---|---|---|
| `enabled` | | false |
| `pointerSpeed` | 1..10: 350 × 1.3^(s−1) px/s at full deflection (1210 at 5) | 5 |
| `scrollSpeed` | 1..10: 4 × 1.25^(s−1) wheel steps/s at full deflection (10 at 5) | 5 |

- The right stick moves the pointer (curve 0.2·r + 0.8·r³ past a 6 % dead
  zone, every 8 ms while it is off centre), the left stick scrolls vertically
  and horizontally (r², the minor axis dropped under half the major one).
  R1 or A is the left button (held: drag), L1 or B the right one. These are
  hidden from games through `map_mask`; the other inputs still reach them.
- The uinput device `"thor-mouse-mapper"` (`BUS_VIRTUAL`) has `BTN_LEFT`,
  `BTN_RIGHT`, `REL_X/Y`, `REL_WHEEL/HWHEEL` and their `_HI_RES` versions
  (120 per step). It has no idc: the pointer appears on the display Android
  gives mice.
- Buttons held when it turns on are ignored until released, so the press that
  turned it on doesn't click.
- **Precedence:** mouse mode wins. Turning it on pauses a touch mapping
  (`setTouchMapping` while it is on is kept and applied later) and suspends
  gyro aiming; turning it off resumes both.
- `getMouseConfig().enabled` is false again if the mapper device went away
  while it ran; the touch mapping and the gyro stay paused until mouse mode is
  set off.

Errors:

- `EX_ILLEGAL_ARGUMENT`: the driver answered `EINVAL` or `ERANGE`.
- `EX_UNSUPPORTED_OPERATION`: no driver.
- `EX_ILLEGAL_STATE`: any other failure, such as `raw` while the MCU is off.

### Persistence

- The HAL's settings store (`/data/vendor/handheld/settings.conf`) keeps the
  preferences, which a factory reset clears:
  - `gamepad.layout`, `gamepad.triggers` (the trigger mode) and
    `gamepad.ignore_mask`, which keep their meaning;
  - `gamepad.v2.trigger_threshold` and `gamepad.v2.param.<name>`.
- The calibration describes the hardware, so it is kept apart, in
  `/mnt/vendor/persist/handheld/gamepad.conf`, which survives factory resets
  and clean installs (not an EDL flash of `persist`):
  - `calibration`: the 18 integers;
  - `uid`: the `firmware_info` uid of the MCU it was measured on. A
    calibration of another MCU (a replaced controller board) is not applied.
  - A `gamepad.v2.calibration` left in the settings store by an older build is
    moved there at the first start.
  - The MCU flash is not used: what the stock bootloader erases on an update
    is unknown, and the MCU stores nothing by design.
- At the first start the stock driver's keys are dropped:
  `gamepad.calibration`, `gamepad.digital_trigger_threshold` and the M-button
  functions. A bare-hex `gamepad.ignore_mask` is rewritten as `0x…`.
- Restore runs on a worker thread once `/sys/class/thor-gamepad/gamepad`
  exists (it waits up to 30 s for the driver's probe, then up to 15 s for the
  MCU's uid), in this order:
  1. `layout`
  2. `trigger_mode`
  3. `disable_mask`
  4. `config/*`
  5. `trigger_threshold`
  6. `calibration`
- A stored preference the driver rejects is logged and deleted from the store.
  A rejected calibration is only logged: the measurement is kept.
- The MCU does not need to be running: the driver caches.

### Factory calibration

AYN's `/mnt/vendor/persist/odin/joys` is not used.

- Its values are in the stock firmware's post-curve units, with a different
  stick model, and cannot be converted.
- The file is left untouched: a rollback to stock firmware still uses it.
- Until the user calibrates, the driver defaults apply. They work but are
  conservative on range.
- The Controls pane says so in the calibration row until `isCalibrated()`.
- The setup wizard's device step (Thor Center `SetupCalibrationActivity`,
  `org.lineageos.settings.device.SUW_SETTINGS`) offers the calibration when
  `isCalibrated()` is false, and skips itself otherwise. Skipped, a
  notification after setup reminds the user at every boot until it is done.

**Not handled:** stock `joys` files can carry `left_xy_convert=1.0`, which
made the stock firmware swap the left stick's axes on some units. This Thor
has no such line. A unit that needs it would show the swap in the wizard's
live view.

## 4. ThorCenter

### Calibration wizard

The phases are unchanged. They sample `getRawAxes()` at about 60 Hz, and the
range phases also use the MCU's own extremes (`getRawRange()`, taken at the
full sensor rate after a `resetRawRange()` at the start of the phase).

| Phase | Result |
|---|---|
| Center | rough centre, once every axis is steady (σ < 400) |
| RangeLeft, RangeRight | min/max per axis. Each direction must reach 8192 from the centre. Each end is pulled 3 % towards the centre. |
| DeadzoneLeft, DeadzoneRight | Three pull-and-release cycles. The centre is the average of all resting samples. The deadzone is 1.5 × the worst resting offset, as a share of the radius, clamped to 2–15 % (655..4915). |
| TriggerRest | rest, once steady (σ < 160) |
| TriggerPress | pressed = the extreme farthest from rest (it falls on the Thor), at least 4096 away. Rest is pulled in 10 % of the travel, pressed 3 %. |
| Test | Previews the firmware's mapping (`stick_calibrate`, `trigger_calibrate`) next to the raw values. Save calls `setCalibration()`. |

The sign of the raw values is the output's (X right, Y down). The firmware
does not flip them.

### Controls pane

- **Removed:** M-button mapping (the Thor has none).
- **Trigger threshold:** the four press points (¼, ½, ¾, 90 %) in output units.
  The release point is 10 % of full scale below the press point.
- **Polling rate:** `report_interval_us` 4000/2000/1000 (250/500/1000 Hz).
- **Calibration row:** says "Not calibrated yet" until a calibration is saved.
- **Controller diagnostics:** `getFirmwareInfo()` and `getStats()`.
- **Unchanged:** layout, trigger mode and ignore input.
- The firmware version is shown as reported. The family `90.` means ThorOS
  firmware.
- Not exposed: the fixed-rate `report_mode` and the other `config/*`
  tunables. Set them with `adb` (they are not persisted that way).
- **Gyro aiming** and **Mouse mode** sub-pages (Sticks group). Their settings
  are in `Settings.Secure` (`thoros_gyro_*`, `thoros_mouse_*`). KeyHandler
  (system_server) watches them and asks ThorCenter's `InputModeReceiver` to
  push them to the HAL, which also happens at boot. Turning mouse mode on or
  off from anywhere (holding Select for 1 s, an AYN-button or chord action,
  the quick panel tile) shows a "Mouse mode on/off" toast.
