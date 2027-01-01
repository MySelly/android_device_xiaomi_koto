/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "vendor.xiaomi.hw.touchfeature-service"

#include "TouchFeature.h"

#include <android-base/logging.h>
#include <dirent.h>
#include <fcntl.h>
#include <linux/input.h>
#include <sys/ioctl.h>
#include <unistd.h>

#include <algorithm>
#include <cstring>
#include <memory>

using ::android::base::unique_fd;

namespace aidl::vendor::xiaomi::hw::touchfeature {

namespace {

constexpr int32_t kTouchId = 0;
constexpr int32_t kUnsupported = -1;

// Mode numbers of the Xiaomi touch framework.
constexpr int32_t kGameMode = 0;
constexpr int32_t kActiveMode = 1;
constexpr int32_t kUpThreshold = 2;
constexpr int32_t kTolerance = 3;
constexpr int32_t kEdgeFilter = 7;
constexpr int32_t kOrientation = 8;
constexpr int32_t kDoubleTap = 14;
constexpr int32_t kPen = 20;
constexpr int32_t kPassivePen = 23;

// The driver takes the command number as is and an array of six integers, the
// mode and the value first. Its commands to read a value only return what was
// last written, so the values are kept here.
constexpr char kTouchDevice[] = "/dev/xiaomi-touch";
constexpr int kSetMode = 0;
constexpr size_t kTouchArgs = 6;

// The wake gesture is not a mode of this device: both panel drivers take it as
// an event written to the input device.
constexpr char kInputDir[] = "/dev/input";
constexpr char kNovatekName[] = "NVTCapacitiveTouchScreen";
constexpr char kFocaltechName[] = "fts_ts";
constexpr int32_t kWakeGestureOff = 4;
constexpr int32_t kWakeGestureOn = 5;

}  // namespace

bool TouchFeature::findPanel() {
    if (mPanel != Panel::UNKNOWN) return true;

    std::unique_ptr<DIR, int (*)(DIR*)> dir(opendir(kInputDir), closedir);
    if (!dir) {
        PLOG(ERROR) << "Failed to open " << kInputDir;
        return false;
    }

    while (const dirent* entry = readdir(dir.get())) {
        if (strncmp(entry->d_name, "event", 5) != 0) continue;

        const std::string path = std::string(kInputDir) + "/" + entry->d_name;
        unique_fd fd(open(path.c_str(), O_RDONLY | O_CLOEXEC));
        char name[80] = {};
        if (fd < 0 || ioctl(fd.get(), EVIOCGNAME(sizeof(name) - 1), name) < 0) continue;

        if (strcmp(name, kNovatekName) == 0) {
            mPanel = Panel::NOVATEK;
        } else if (strcmp(name, kFocaltechName) == 0) {
            mPanel = Panel::FOCALTECH;
        } else {
            continue;
        }
        mInputPath = path;
        LOG(INFO) << "Found " << name << " at " << path;
        return true;
    }

    LOG(WARNING) << "No known touch panel found";
    return false;
}

const TouchFeature::Range* TouchFeature::findRange(int32_t type, int32_t mode) {
    static constexpr Range kSwitch = {0, 1, 0};
    static constexpr Range kThreshold = {0, 4, 2};
    static constexpr Range kEdge = {0, 3, 2};
    static constexpr Range kRotation = {0, 3, 0};
    // -1 forgets all pens, otherwise the pen id, plus 16 when it is connected.
    static constexpr Range kPenId = {-1, 31, -1};

    if (type != kTouchId || !findPanel()) return nullptr;

    switch (mode) {
        case kGameMode:
        case kDoubleTap:
        case kPassivePen:
            return &kSwitch;
        case kUpThreshold:
        case kTolerance:
            // The Novatek driver accepts these but its firmware has no use for them.
            return mPanel == Panel::FOCALTECH ? &kThreshold : nullptr;
        case kEdgeFilter:
            return &kEdge;
        case kOrientation:
            return &kRotation;
        case kPen:
            return &kPenId;
        default:
            return nullptr;
    }
}

bool TouchFeature::writeDriverMode(int32_t mode, int32_t value) {
    if (mTouchFd < 0) {
        mTouchFd.reset(open(kTouchDevice, O_RDWR | O_CLOEXEC));
        if (mTouchFd < 0) {
            PLOG(ERROR) << "Failed to open " << kTouchDevice;
            return false;
        }
    }

    int32_t args[kTouchArgs] = {mode, value};
    if (ioctl(mTouchFd.get(), kSetMode, args) < 0) {
        PLOG(ERROR) << "Failed to set mode " << mode << " to " << value;
        return false;
    }
    return true;
}

bool TouchFeature::writeWakeGesture(bool enabled) {
    unique_fd fd(open(mInputPath.c_str(), O_WRONLY | O_CLOEXEC));
    if (fd < 0) {
        PLOG(ERROR) << "Failed to open " << mInputPath;
        return false;
    }

    input_event event = {};
    event.type = EV_SYN;
    event.code = SYN_CONFIG;
    event.value = enabled ? kWakeGestureOn : kWakeGestureOff;
    if (TEMP_FAILURE_RETRY(write(fd.get(), &event, sizeof(event))) != sizeof(event)) {
        PLOG(ERROR) << "Failed to switch the wake gesture";
        return false;
    }
    return true;
}

int32_t TouchFeature::setMode(int32_t type, int32_t mode, int32_t value) {
    const Range* range = findRange(type, mode);
    if (range == nullptr) return kUnsupported;

    value = std::clamp(value, range->min, range->max);

    bool ok;
    if (mode == kDoubleTap) {
        ok = writeWakeGesture(value != 0);
    } else {
        ok = writeDriverMode(mode, value);
        // The Novatek driver switches its game mode with the active mode.
        if (mode == kGameMode && mPanel == Panel::NOVATEK) {
            ok = writeDriverMode(kActiveMode, value) && ok;
        }
    }
    if (!ok) return kUnsupported;

    mValues[mode] = value;
    return 0;
}

ndk::ScopedAStatus TouchFeature::getModeCurValue(int32_t type, int32_t mode,
                                                 int32_t* _aidl_return) {
    std::lock_guard lock(mLock);
    const Range* range = findRange(type, mode);
    if (range == nullptr) {
        *_aidl_return = kUnsupported;
    } else {
        const auto value = mValues.find(mode);
        *_aidl_return = value != mValues.end() ? value->second : range->def;
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getModeDefaultValue(int32_t type, int32_t mode,
                                                     int32_t* _aidl_return) {
    std::lock_guard lock(mLock);
    const Range* range = findRange(type, mode);
    *_aidl_return = range != nullptr ? range->def : kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getModeMaxValue(int32_t type, int32_t mode,
                                                 int32_t* _aidl_return) {
    std::lock_guard lock(mLock);
    const Range* range = findRange(type, mode);
    *_aidl_return = range != nullptr ? range->max : kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getModeMinValue(int32_t type, int32_t mode,
                                                 int32_t* _aidl_return) {
    std::lock_guard lock(mLock);
    const Range* range = findRange(type, mode);
    *_aidl_return = range != nullptr ? range->min : kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getModeValue(int32_t type, int32_t mode,
                                              std::vector<int32_t>* _aidl_return) {
    int32_t current;
    getModeCurValue(type, mode, &current);

    std::lock_guard lock(mLock);
    const Range* range = findRange(type, mode);
    if (range != nullptr) {
        *_aidl_return = {current, range->def, range->min, range->max};
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getTouchEvent(std::string* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::modeReset(int32_t type, int32_t mode, int32_t* _aidl_return) {
    std::lock_guard lock(mLock);
    const Range* range = findRange(type, mode);
    *_aidl_return = range != nullptr ? setMode(type, mode, range->def) : kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::setModeLongValue(int32_t, int32_t, int32_t,
                                                  const std::vector<int32_t>&,
                                                  int32_t* _aidl_return) {
    *_aidl_return = kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::setModeValue(int32_t type, int32_t mode, int32_t value,
                                              int32_t* _aidl_return) {
    std::lock_guard lock(mLock);
    *_aidl_return = setMode(type, mode, value);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getModeCurValueString(int32_t type, int32_t mode,
                                                       std::string* _aidl_return) {
    int32_t current;
    getModeCurValue(type, mode, &current);
    *_aidl_return = std::to_string(current);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::getModeWhiteList(int32_t, const std::vector<int32_t>&,
                                                  std::string* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::registerCallback(int32_t,
                                                  const std::shared_ptr<ITouchFeatureCallback>&,
                                                  const std::string&, int32_t* _aidl_return) {
    *_aidl_return = kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::unregisterCallback(int32_t,
                                                    const std::shared_ptr<ITouchFeatureCallback>&,
                                                    const std::string&, int32_t* _aidl_return) {
    *_aidl_return = kUnsupported;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus TouchFeature::setModePackageName(int32_t, int32_t, const std::string&,
                                                    std::string* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::vendor::xiaomi::hw::touchfeature
