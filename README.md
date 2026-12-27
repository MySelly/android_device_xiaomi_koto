# crDroid 17.0 (Android 17) for the Xiaomi Redmi Pad 2 (taiko)

**Status (2026-12-26): boots Android 17 on the tablet.** SELinux is enforcing.
Bluetooth sound (SBC and LDAC), speaker, cameras, automatic brightness, Wi-Fi,
hotspot, SD card and 90 Hz work. Still has to be tried by hand: charging limit,
suspend drain, the pen.

| | |
|---|---|
| SoC | MediaTek MT6789 (Helio G100 class), 2x A76 + 6x A55, Mali-G57 |
| Panel | 2560x1600, 90 Hz, 360 dpi, mounted upside down |
| Modem / GNSS | none, Wi-Fi only |
| Kernel | stock GKI `6.12.30-android16-5`, prebuilt (no public source) |
| TEE | MiTEE, KeyMint 4 |
| Blobs | `OS3.0.305.0.WOVMIXM` (Global, Android 16) |
| Layout | virtual A/B, dynamic partitions, no init_boot |

## Boot images

`boot` is the stock GKI kernel without a ramdisk. The bootloader loads only the
PLATFORM fragment of `vendor_boot` for a normal boot, so that fragment has to
contain the generic ramdisk as well; `build/tasks/vendor_boot.mk` merges it in.
In recovery the RECOVERY fragment is unpacked on top of it.

Kernel, modules and dtbo come from `device/xiaomi/taiko-kernel`.

## Building

    git -C frameworks/base apply "$PWD"/device/xiaomi/taiko/patches/frameworks_base.patch
    git -C frameworks/native apply "$PWD"/device/xiaomi/taiko/patches/frameworks_native.patch
    git -C packages/modules/Bluetooth apply "$PWD"/device/xiaomi/taiko/patches/packages_modules_Bluetooth.patch
    . build/envsetup.sh
    lunch lineage_taiko-cp2a-userdebug
    m vendorbootimage      # quick check of the riskiest part
    m bacon

- `frameworks_base`: text and icons keep their size when the screen resolution is
  changed in Settings > Display.
- `frameworks_native`: cheaper blur for this GPU.
- `packages_modules_Bluetooth`: without it, pausing or switching apps can cut
  Bluetooth sound.

Apply them again after every `repo sync` that resets those repositories.

To regenerate `vendor/xiaomi/taiko`, run `./extract-files.py <unpacked stock dump>`.

## First boot, step by step

Requirements: unlocked bootloader. The OTA package contains the OS3.0.305.0
firmware (preloader, lk, tee...) and writes it to the slot it installs to, as the
stock OTA does: the other slot can still hold Android 15 firmware. The
version fields in the lk and tee certificates are the same in OS2.0.206.0,
OS3.0.304.0 and OS3.0.305.0 (the preloader's was not compared). Compare them again
before putting this over a newer firmware, and update `proprietary-firmware.txt`
together with the blobs. Know how to get back to stock before you start.

1. Recovery. Flash `vbmeta`, `vbmeta_system`, `vbmeta_vendor`, `boot`, `dtbo` and
   `vendor_boot` from the build and boot into recovery. Check display, touch, adb.
2. Our system on the stock vendor. A GSI is known to boot with the stock vendor,
   so with stock `boot`/`vendor_boot`/`vendor`/`*_dlkm` and verification disabled
   in `vbmeta`, flash only `system`, `system_ext` and `product` from fastbootd.
   If this boots, later failures are in our vendor, vendor_boot or modules.
3. The full package: sideload the zip from our recovery.

Format data when coming from stock, its encryption keys cannot be used here.
Skipping this looks like a hang on the boot animation or an endless boot.

If it does not boot, collect `/sys/fs/pstore` from recovery right after the
failed boot, and `adb logcat -b all` if adb comes up. Points to look at first:

- `wait_for_prop keystore.module_hash.sent true`: KeyMint did not start
- a panic in `metis`: see the kernel tree's README
- `avc: denied`: some stock wakeup/sysfs labels were left out on purpose. To tell
  a policy problem from another one, add
  `BOARD_BOOTCONFIG += androidboot.selinux=permissive` to a userdebug build,
  for testing only.

## What was checked

- every blob dependency is satisfied by a blob or a source module, and blob
  symbols resolve against the libraries of an official LineageOS 24.0 build
  of another device (libraries absent from that build could not be compared)
- vendor sepolicy compiles with checkpolicy, neverallows included
- the VINTF manifest against the framework matrices (own script, not checkvintf)
- the overlays with aapt2, XML files with xmllint

These checks ran on the sources, not in a build. Hardware functions: see the
status at the top.

## Hardware and regional variants

One build is meant for all taiko tablets. Only one with the `taiko_gl_nonsar` SKU,
a BOE panel and the Southchip charger was at hand; the rest follows from the stock
image and is untested.

| | Variants |
|---|---|
| Panel, touch | BOE and TM (Novatek), Huaxing (Focaltech) |
| Charger, Type-C | Southchip, Nuvolta, Silergy |
| Speaker amplifier | fs1815, rt5512, sia81xx |
| Model number | 25040RP0AC (cn), AE (eea), AG (gl_nonsar, gl_kidsar), AL (gl), AI (in) |

The bootloader reports the SKU in `ro.boot.product.hardware.sku`;
`configs/props/odm.prop` loads the matching file of `configs/props/sku`.

## Extras

- Dolby Atmos: the stock engine with the app of `hardware/dolby`, which other
  devices share
- Xiaomi camera app of the stock firmware (`vendor/xiaomi/camera`) in place of Aperture
- GameBar (`packages/apps/GameBar`), reads the GPU load and clock from the GED driver
- `ro.frp.pst` is not set, so factory reset protection is off

## Known gaps

- Widevine and the vendor CAS APEX are not included
- Xiaomi extras (stylus/keyboard features) are not included
- `libaudioutils_shim` (from `hardware/lineage/compat`) replaces a function that
  Android 16 QPR2 removed from libaudioutils
- there is no light sensor chip: `sensors.camera.light.so` emulates one with the
  front camera, for automatic brightness
- the audio effect libraries are the stock ones, renamed with `-mt6789`: they share
  AIDL structures with the stock audio service, so the source-built ones do not fit
- the stock `fpsgo` and MBrain services are not included
- images are signed with the public AVB test key: never relock the bootloader
