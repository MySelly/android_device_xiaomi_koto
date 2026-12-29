#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

# Keep zygote64_32 like the stock firmware does, so that 32-bit apps work.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base_telephony.mk)

# Inherit from the device
$(call inherit-product, device/xiaomi/koto/device.mk)

# Face unlock (read by the common config)
TARGET_FACE_UNLOCK_SUPPORTED := true

# Inherit some common Lineage stuff
$(call inherit-product, vendor/lineage/config/common_full_tablet.mk)

PRODUCT_NAME := lineage_koto
PRODUCT_DEVICE := koto
PRODUCT_MANUFACTURER := Xiaomi
PRODUCT_BRAND := Redmi
PRODUCT_MODEL := 2505DRP06G

PRODUCT_GMS_CLIENTID_BASE := android-xiaomi

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="koto_global-user 16 BP2A.250605.031.A3 OS3.0.305.0.WOWMIXM release-keys" \
    BuildFingerprint=Redmi/koto_global/koto:16/BP2A.250605.031.A3/OS3.0.305.0.WOWMIXM:user/release-keys \
    DeviceProduct=koto
