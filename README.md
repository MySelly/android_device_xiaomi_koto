# crDroid 17.0 (Android 17) for the Xiaomi Redmi Pad 2 4G (koto)

**Status (2026-12-29): never built and never booted.** The tree started as a copy
of the one for the Wi-Fi model (taiko), which boots Android 17 on the tablet. It
was then adapted from the stock firmware of koto and checked on a PC only.

The two tablets have separate device, kernel and vendor trees. A fix for one has to
be applied to the other by hand. Never install the package of one on the other: the
firmware images differ.

| | |
|---|---|
| SoC | MediaTek MT6789 (Helio G100 class), 2x A76 + 6x A55, Mali-G57 |
| Panel | 2560x1600, 90 Hz, 360 dpi, mounted upside down |
| Modem / GNSS | LTE modem, GNSS, compass and gyroscope |
| Kernel | stock GKI `6.12.30-android16-5`, prebuilt (no public source) |
| TEE | MiTEE, KeyMint 4 |
| Blobs | `OS3.0.305.0.WOWMIXM` (Global, Android 16) |
| Layout | virtual A/B, dynamic partitions, no init_boot |

## Boot images

`boot` is the stock GKI kernel without a ramdisk. The bootloader loads only the
PLATFORM fragment of `vendor_boot` for a normal boot, so that fragment has to
contain the generic ramdisk as well; `build/tasks/vendor_boot.mk` merges it in.
In recovery the RECOVERY fragment is unpacked on top of it.

Kernel, modules and dtbo come from `device/xiaomi/koto-kernel`.

## Building

    git -C frameworks/base apply "$PWD"/device/xiaomi/koto/patches/frameworks_base.patch
    git -C frameworks/native apply "$PWD"/device/xiaomi/koto/patches/frameworks_native.patch
    git -C packages/modules/Bluetooth apply "$PWD"/device/xiaomi/koto/patches/packages_modules_Bluetooth.patch
    git -C frameworks/av apply "$PWD"/hardware/dolby/patches/frameworks_av.patch
    . build/envsetup.sh
    lunch lineage_koto-cp2a-userdebug
    m vendorbootimage      # quick check of the riskiest part
    m bacon

- `frameworks_base`: text and icons keep their size when the screen resolution is
  changed in Settings > Display, and the screen recorder picks a size that the video
  encoder takes (it failed with 1600x2560).
- `frameworks_native`: cheaper blur for this GPU.
- `frameworks_av`: Dolby keeps working when the sound moves to another output.
- `packages_modules_Bluetooth`: without it, pausing or switching apps can cut
  Bluetooth sound. It also hands the pressure reports of the Xiaomi pens to the touch driver
  (`/dev/mipp_pen0`); as normal HID input they become a flood of `+` key presses.

Apply them again after every `repo sync` that resets those repositories.

To regenerate `vendor/xiaomi/koto`, run `./extract-files.py <unpacked stock dump>`.

## First boot, step by step

Not tried on this tablet yet. Requirements: unlocked bootloader. The OTA package contains the OS3.0.305.0
firmware (preloader, lk, tee...) and writes it to the slot it installs to, as the
stock OTA does: the other slot can still hold Android 15 firmware. The
anti-rollback fields were not compared with other firmware versions of this tablet.
Know how to get back to stock before you start.

1. Recovery. Flash `vbmeta`, `vbmeta_system`, `vbmeta_vendor`, `boot`, `dtbo` and
   `vendor_boot` from the build and boot into recovery. Check display, touch, adb.
2. Our system on the stock vendor. A GSI is known to boot with the stock vendor of
   the Wi-Fi model, so with stock `boot`/`vendor_boot`/`vendor`/`*_dlkm` and verification disabled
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
- the XML files are well-formed, and the framework overlay names exist in LineageOS

These checks ran on the sources, not in a build. No hardware function was tested.

## Hardware and regional variants

One build is meant for all koto tablets. The stock image has the SKUs `koto_gl`,
`koto_eea`, `koto_in` and `koto_cn`. None of them was at hand.

The bootloader reports the SKU in `ro.boot.product.hardware.sku`;
`configs/props/odm.prop` loads the matching file of `configs/props/sku`.

## Extras

- Dolby Atmos: the stock engine with the app of `hardware/dolby`, which other
  devices share
- Xiaomi camera app of the stock firmware (`vendor/xiaomi/taiko-miuicamera`) in place of Aperture
- VoLTE and VoWiFi with the ImsService of the stock firmware. `blob-patches` holds
  the changes that Android 17 needs in it, `extract-files.py` applies them.
  `packages/apps/MtkIwlan` carries the data over Wi-Fi, on stock that is part of
  the phone app of MediaTek. `overlay/CarrierConfigResOverlay` holds the operators
  for which the stock firmware offers both
- FM radio, with a wired headset as the antenna
- GameBar (`packages/apps/GameBar`), reads the GPU load and clock from the GED driver
- `ro.frp.pst` is not set, so factory reset protection is off

## Known gaps

- Widevine and the vendor CAS APEX are not included
- `libaudioutils_shim` (from `hardware/lineage/compat`) replaces a function that
  Android 16 QPR2 removed from libaudioutils
- there is no light sensor chip: `sensors.camera.light.so` emulates one with the
  front camera, for automatic brightness
- the audio effect libraries are the stock ones, renamed with `-mt6789`: they share
  AIDL structures with the stock audio service, so the source-built ones do not fit
- the stock `fpsgo` and MBrain services are not included
- images are signed with the public AVB test key: never relock the bootloader
