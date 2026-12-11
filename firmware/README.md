# Thor gamepad MCU firmware image

`thor-gamepad-mcu.bin` is the released ThorOS firmware for the gamepad MCU
(GD32E230). `device/ayn/odin2thor/device.mk` copies it to
`/vendor/firmware`, and the `thor-gamepad` driver flashes it whenever the MCU
runs anything else.

| | |
|---|---|
| Source | [AYNThorOS/thor-gamepad-mcu](https://github.com/AYNThorOS/thor-gamepad-mcu), tag `v90.001.03` |
| Version text | `90.001.03 2026-12-11 00:00:00` |
| Size | 13092 bytes |
| CRC-32 (image trailer) | `d5554a97` |
| SHA-256 | `7ac7a7c0611662e8003856908c905b07a25be7e0f7b976cd60323f661041f87d` |

The build is reproducible: `make TOP=<ThorOS tree>` at that tag gives this
file byte for byte. To update it, follow "Releasing a new version" in the
firmware repository, copy the new image here and update this table in the
same commit.

The sysfs ABI, the HAL and Thor Center's use of the gamepad are described in
[`handheld/GAMEPAD.md`](../handheld/GAMEPAD.md).
