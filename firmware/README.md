# Thor gamepad MCU firmware image

`thor-gamepad-mcu.bin` is the released ThorOS firmware for the gamepad MCU
(GD32E230). `device/ayn/odin2thor/device.mk` copies it to
`/vendor/firmware`, and the `thor-gamepad` driver flashes it whenever the MCU
runs anything else.

| | |
|---|---|
| Source | [AYNThorOS/thor-gamepad-mcu](https://github.com/AYNThorOS/thor-gamepad-mcu), tag `v90.001.01` |
| Version text | `90.001.01 2026-12-08 00:00:00` |
| Size | 12796 bytes |
| CRC-32 (image trailer) | `8fc2bb6c` |
| SHA-256 | `7cd79793fa48238a1103b71f205af3b0605c28153ed745f3beaac28dbf074716` |

The build is reproducible: `make TOP=<ThorOS tree>` at that tag gives this
file byte for byte. To update it, follow "Releasing a new version" in the
firmware repository, copy the new image here and update this table in the
same commit.

The sysfs ABI, the HAL and Thor Center's use of the gamepad are described in
[`handheld/GAMEPAD.md`](../handheld/GAMEPAD.md).
