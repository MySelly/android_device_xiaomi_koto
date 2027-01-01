# Xiaomi Parts

Settings-embedded hardware features app for Xiaomi devices on Android, built with Kotlin, Jetpack Compose, and Material 3 Expressive. Every feature except Clear Speaker starts disabled and is enabled per device through a runtime resource overlay (RRO), so one codebase covers multiple Xiaomi boards without device checks in app code.

## Features

All entries inject directly into Android Settings without icons to match native menus.

| Feature | Settings location | What it does |
|---|---|---|
| **Charging limiter** | Battery | Pauses charging via `input_suspend` using four modes: Adaptive (7 to 14 day idle-window learning, clamped to earlier alarms), Alarm-based, Custom schedule (cyclic scroll-wheel timepicker), and All-time limit (70% to 100% with 10% recharge hysteresis). Runs silently with no ongoing notification, resets hardware state on boot, shutdown, unplug, and toggle-off, and includes an on/off Quick Settings tile. |
| **Thermal profiles** | Battery | Per-app `sconfig` thermal profile overrides with automatic game detection and bulk editing. |
| **High brightness mode** | Display > Brightness | Main switch controls Auto HBM with a 5,000 to 40,000 lux trigger slider and hysteresis; secondary switch forces peak brightness manually. Quick Settings tile tap toggles Auto HBM and long-press toggles Force HBM. Resets the sysfs node on disable, screen off, boot, and shutdown. |
| **Display saturation** | Display | Global SurfaceFlinger saturation control with per-app neutral exclusions and a Quick Settings tile. |
| **DC dimming** | Display | Sysfs DC dimming toggle with optional boot restore and a Quick Settings tile. |
| **Per-app refresh rate** | Display | Per-app peak refresh rate overrides from `Display.supportedModes` and a Quick Settings tile. |
| **Clear speaker** | Sound | 30-second audio sweep at full media volume with usage guidance in the bottom footer. |
| **Game touch** | Apps | Per-game touch tuning (TouchFeature HAL or sysfs touch sampling rate), expert preset mode, app picker hiding non-launcher system apps by default, fullscreen touch sampling rate test, and a Quick Settings tile. |
| **Pen and cover** | Connected devices | Turns the pen mode of the panel on while a Xiaomi or Redmi pen is connected or always, simple pen mode for pens without a battery, optional refresh rate while a pen is in use, a switch for the smart cover, and a Quick Settings tile. |

## Runtime Behavior

- **Direct Boot ready:** Preferences live in device-encrypted storage (`directBootAware`), so boot and shutdown hardware resets run before first unlock.
- **Persistent monitor:** A single background monitor service handles foreground-app switching, ambient light sensing, and battery/schedule transitions without posting a persistent notification.
- **Per-app hygiene:** Per-app overrides (Thermal, Refresh Rate, Saturation, Game Touch) bind to the installed app's signing certificate and are purged automatically when the app is uninstalled.
- **Haptic feedback:** Sliders and timepicker wheels use rate-limited `PRIMITIVE_LOW_TICK` detents (falling back to `EFFECT_TICK`).

## Device Integration

This copy lives in the device tree and differs from the original: the values of the tablet are set directly in `res/values/config.xml`, the sepolicy is added with `sepolicy/SEPolicy.mk` from `BoardConfig.mk`, game touch only offers the modes that the panel has, the tap to wake setting of the framework is passed to the touch feature HAL, and the pen page is new (the idea comes from the peripheral manager of the pipa device tree).

### 1. Include the build makefile

Inherit `parts.mk` from your device makefile:

```makefile
$(call inherit-product-if-exists, <path-to-XiaomiParts>/parts.mk)
```

### 2. Enable features in a device RRO

Create a vendor `runtime_resource_overlay` targeting the app package declared in `AndroidManifest.xml` and override keys in `res/values/config.xml`:

| Feature | Required / optional overlay keys |
|---|---|
| **Clear speaker** | `config_clear_speaker_supported` (bool, default `true`) |
| **Charging limiter** | `config_charging_limiter_supported` (bool), `config_charging_limiter_node` (e.g. `/sys/class/power_supply/battery/input_suspend`), `config_charging_limiter_pause_value` (default `1`), `config_charging_limiter_resume_value` (default `0`) |
| **High brightness mode** | `config_hbm_supported`, `config_hbm_node`, `config_hbm_enable_value`, `config_hbm_disable_value`, `config_hbm_disable_on_screen_off`, `config_auto_hbm_supported`, `config_auto_hbm_threshold_lux`, `config_auto_hbm_disable_lux`, `config_auto_hbm_debounce_ms` |
| **Display saturation** | `config_saturation_supported` |
| **DC dimming** | `config_dc_dimming_supported`, `config_dc_dimming_node`, `config_dc_dimming_enable_value`, `config_dc_dimming_disable_value`, `config_dc_dimming_restore_on_boot` |
| **Per-app refresh rate** | `config_per_app_refresh_rate_supported` |
| **Thermal profiles** | `config_thermal_supported`, `config_thermal_sconfig_node`, `config_thermal_profiles` (`token:sconfig` entries) |
| **Game touch** | `config_game_touch_supported`, `config_game_touch_backend` (`hal` or `sysfs`), `config_touch_sampling_supported`, `config_touch_sampling_node`, `config_touch_sampling_enable_value`, `config_touch_sampling_disable_value` |
| **Pen and cover** | `config_stylus_supported`, `config_stylus_refresh_rate`, `config_smart_cover_supported` |
| **Activity embedding** | `config_known_host_certs` (optional Settings host cert hashes) |

### 3. Add vendor SELinux rules and node permissions

The app runs in the `parts_app` domain (`android.uid.system`). Keep private policy generic and grant only your board's sysfs nodes and HALs in your device tree's `sepolicy/vendor/parts_app.te`:

- **Display / thermal / touch:** allow `parts_app` read/write access on `vendor_displayfeature_sysfs`, `sysfs_therm`, and binder access to `hal_touchfeature_xiaomi_default` as needed.
- **Charging limiter (`input_suspend`):**
  1. Ensure init sets `chown system system` and `chmod 0664` on `/sys/class/power_supply/battery/input_suspend`.
  2. Do not grant `parts_app` file access to `sysfs_batteryinfo` (AOSP Treble `neverallow` blocks `coredomain` from opening `sysfs_batteryinfo` files). Instead, label the resolved `input_suspend` sysfs path as `sysfs_power_supply` in `genfs_contexts` and allow `parts_app` `sysfs_batteryinfo:dir search` plus `sysfs_power_supply` `dir search` and `file rw_file_perms`.
  3. Drop `vendor.lineage.health-service.default` from `PRODUCT_PACKAGES` on devices where Charging limiter owns `input_suspend` to avoid duplicate Battery entries and concurrent writers.

## Credits

- **Guidix** ([GuidixX/packages_apps_XiaomiParts](https://github.com/GuidixX/packages_apps_XiaomiParts)): original codebase covering Clear Speaker, per-app Saturation, DC Dimming, DisplayFeatures, Thermal profiles, and sepolicy foundations.
- **AdarshGrewal** (via [GuidixX/packages_apps_XiaomiParts](https://github.com/GuidixX/packages_apps_XiaomiParts)): Game Touch (`NotGameTurbo`) and reversed `touchfeature` interface.
- **angelomds42** ([Shaddowalker-26/android_packages_apps_XiaomiParts](https://github.com/Shaddowalker-26/android_packages_apps_XiaomiParts)): [Auto HBM with lux hysteresis](https://github.com/Shaddowalker-26/android_packages_apps_XiaomiParts/commit/b86757b) and per-app Refresh Rate ([service and UI](https://github.com/Shaddowalker-26/android_packages_apps_XiaomiParts/commit/e1782aa), [QS tile](https://github.com/Shaddowalker-26/android_packages_apps_XiaomiParts/commit/6d0b98b)).
- **johnmart19** ([PocoF3Releases/device_xiaomi_sm8250-common](https://github.com/PocoF3Releases/device_xiaomi_sm8250-common)): per-app profile [signer binding](https://github.com/PocoF3Releases/device_xiaomi_sm8250-common/commit/e5084cf) and [uninstall cleanup](https://github.com/PocoF3Releases/device_xiaomi_sm8250-common/commit/40c160f), plus [rate-limited slider haptics](https://github.com/PocoF3Releases/device_xiaomi_sm8250-common/commit/cfa6d4e).
- **kenway214**, **TheScarastic**, **TheMysticle**, and **Bruno Martins** (via [GuidixX/packages_apps_XiaomiParts](https://github.com/GuidixX/packages_apps_XiaomiParts)): Display Saturation service, dynamic Thermal profiles, touch orientation and edge rejection, and M3E/sepolicy groundwork.

## License

Licensed under the Apache License, Version 2.0.
