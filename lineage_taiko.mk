#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

# Keep zygote64_32 like the stock firmware does, so that 32-bit apps work.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base.mk)

# Inherit from the device
$(call inherit-product, device/xiaomi/taiko/device.mk)

# Face unlock (read by the common config)
TARGET_FACE_UNLOCK_SUPPORTED := true

# Inherit some common Lineage stuff
$(call inherit-product, vendor/lineage/config/common_full_tablet_wifionly.mk)

PRODUCT_NAME := lineage_taiko
PRODUCT_DEVICE := taiko
PRODUCT_MANUFACTURER := Xiaomi
PRODUCT_BRAND := Redmi
PRODUCT_MODEL := 25040RP0AL

PRODUCT_GMS_CLIENTID_BASE := android-xiaomi

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="taiko_global-user 16 BP2A.250605.031.A3 OS3.0.305.0.WOVMIXM release-keys" \
    BuildFingerprint=Redmi/taiko_global/taiko:16/BP2A.250605.031.A3/OS3.0.305.0.WOVMIXM:user/release-keys \
    DeviceProduct=taiko
