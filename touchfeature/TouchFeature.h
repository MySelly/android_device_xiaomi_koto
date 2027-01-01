/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/vendor/xiaomi/hw/touchfeature/BnTouchFeature.h>
#include <android-base/unique_fd.h>

#include <map>
#include <mutex>
#include <string>
#include <vector>

namespace aidl::vendor::xiaomi::hw::touchfeature {

class TouchFeature : public BnTouchFeature {
  public:
    ndk::ScopedAStatus getModeCurValue(int32_t type, int32_t mode, int32_t* _aidl_return) override;
    ndk::ScopedAStatus getModeDefaultValue(int32_t type, int32_t mode,
                                           int32_t* _aidl_return) override;
    ndk::ScopedAStatus getModeMaxValue(int32_t type, int32_t mode, int32_t* _aidl_return) override;
    ndk::ScopedAStatus getModeMinValue(int32_t type, int32_t mode, int32_t* _aidl_return) override;
    ndk::ScopedAStatus getModeValue(int32_t type, int32_t mode,
                                    std::vector<int32_t>* _aidl_return) override;
    ndk::ScopedAStatus getTouchEvent(std::string* _aidl_return) override;
    ndk::ScopedAStatus modeReset(int32_t type, int32_t mode, int32_t* _aidl_return) override;
    ndk::ScopedAStatus setModeLongValue(int32_t type, int32_t mode, int32_t len,
                                        const std::vector<int32_t>& values,
                                        int32_t* _aidl_return) override;
    ndk::ScopedAStatus setModeValue(int32_t type, int32_t mode, int32_t value,
                                    int32_t* _aidl_return) override;
    ndk::ScopedAStatus getModeCurValueString(int32_t type, int32_t mode,
                                             std::string* _aidl_return) override;
    ndk::ScopedAStatus getModeWhiteList(int32_t type, const std::vector<int32_t>& modes,
                                        std::string* _aidl_return) override;
    ndk::ScopedAStatus registerCallback(int32_t type,
                                        const std::shared_ptr<ITouchFeatureCallback>& callback,
                                        const std::string& name, int32_t* _aidl_return) override;
    ndk::ScopedAStatus unregisterCallback(int32_t type,
                                          const std::shared_ptr<ITouchFeatureCallback>& callback,
                                          const std::string& name, int32_t* _aidl_return) override;
    ndk::ScopedAStatus setModePackageName(int32_t type, int32_t mode,
                                          const std::string& packageName,
                                          std::string* _aidl_return) override;

  private:
    enum class Panel { UNKNOWN, NOVATEK, FOCALTECH };

    struct Range {
        int32_t min;
        int32_t max;
        int32_t def;
    };

    // All of these expect mLock to be held.
    const Range* findRange(int32_t type, int32_t mode);
    int32_t setMode(int32_t type, int32_t mode, int32_t value);
    bool findPanel();
    bool writeDriverMode(int32_t mode, int32_t value);
    bool writeWakeGesture(bool enabled);

    std::mutex mLock;
    Panel mPanel = Panel::UNKNOWN;
    std::string mInputPath;
    ::android::base::unique_fd mTouchFd;
    std::map<int32_t, int32_t> mValues;
};

}  // namespace aidl::vendor::xiaomi::hw::touchfeature
