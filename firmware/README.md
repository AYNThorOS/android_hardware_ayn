# Thor gamepad MCU firmware image

`thor-gamepad-mcu.bin` is the released ThorOS firmware for the gamepad MCU
(GD32E230). `device/ayn/odin2thor/device.mk` copies it to
`/vendor/firmware`, and the `thor-gamepad` driver flashes it whenever the MCU
runs anything else.

| | |
|---|---|
| Source | [AYNThorOS/thor-gamepad-mcu](https://github.com/AYNThorOS/thor-gamepad-mcu), tag `v90.001.02` |
| Version text | `90.001.02 2026-12-09 00:00:00` |
| Size | 12940 bytes |
| CRC-32 (image trailer) | `8fa49d8d` |
| SHA-256 | `e635b430d9b77bf469fca43086bda2e550eaab9daee0f4f50cb50a4d56bdd5b0` |

The build is reproducible: `make TOP=<ThorOS tree>` at that tag gives this
file byte for byte. To update it, follow "Releasing a new version" in the
firmware repository, copy the new image here and update this table in the
same commit.

The sysfs ABI, the HAL and Thor Center's use of the gamepad are described in
[`handheld/GAMEPAD.md`](../handheld/GAMEPAD.md).
