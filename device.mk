#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

LOCAL_PATH := device/xiaomi/taiko

# Generic ramdisk
$(call inherit-product, $(SRC_TARGET_DIR)/product/generic_ramdisk.mk)

# Userdata
$(call inherit-product, $(SRC_TARGET_DIR)/product/emulated_storage.mk)

# Updatable APEXes
$(call inherit-product, $(SRC_TARGET_DIR)/product/updatable_apex.mk)

# Window extensions
$(call inherit-product, $(SRC_TARGET_DIR)/product/window_extensions.mk)

# API levels
PRODUCT_SHIPPING_API_LEVEL := 35

# Characteristics
PRODUCT_CHARACTERISTICS := tablet

# Dalvik
PRODUCT_ENABLE_UFFD_GC := true

# Soong namespaces
PRODUCT_SOONG_NAMESPACES += \
    $(LOCAL_PATH) \
    hardware/mediatek \
    hardware/mediatek/libmtkperf_client
