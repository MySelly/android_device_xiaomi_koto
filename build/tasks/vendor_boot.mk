#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#
# There is no init_boot partition and boot.img carries no ramdisk, so on a normal
# boot the PLATFORM fragment of vendor_boot is all the kernel gets. It has to hold
# the generic ramdisk (/init, snapuserd, first_stage_ramdisk/...) too, otherwise
# the kernel panics with "Unable to mount root fs".
#
# Merge the generic ramdisk into the vendor ramdisk staging directory. Doing it
# there, and not on the cpio, keeps the target-files package in sync: releasetools
# packs vendor_boot again from VENDOR_BOOT/RAMDISK.
#
# In recovery the RECOVERY fragment is unpacked on top and replaces /init with its
# own symlink.
#

ifeq ($(TARGET_DEVICE),taiko)

ifneq ($(BUILDING_RAMDISK_IMAGE),true)
$(error taiko needs the generic ramdisk, PRODUCT_BUILD_RAMDISK_IMAGE must not be false)
endif

TAIKO_GENERIC_RAMDISK_STAMP := $(call intermediates-dir-for,PACKAGING,taiko_vendor_ramdisk)/generic_ramdisk.stamp

$(TAIKO_GENERIC_RAMDISK_STAMP): $(INSTALLED_RAMDISK_TARGET) $(INTERNAL_VENDOR_RAMDISK_FILES)
	@echo "Merge generic ramdisk into vendor ramdisk: $(TARGET_VENDOR_RAMDISK_OUT)"
	$(hide) test -e $(TARGET_RAMDISK_OUT)/init
	$(hide) mkdir -p $(TARGET_VENDOR_RAMDISK_OUT)
	$(hide) cp -a $(TARGET_RAMDISK_OUT)/. $(TARGET_VENDOR_RAMDISK_OUT)/
	$(hide) mkdir -p $(dir $@) && touch $@

$(INTERNAL_VENDOR_RAMDISK_TARGET): $(TAIKO_GENERIC_RAMDISK_STAMP)
$(BUILT_TARGET_FILES_DIR): $(TAIKO_GENERIC_RAMDISK_STAMP)

endif
