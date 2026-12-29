/*
 * Copyright (C) 2021 The Android Open Source Project
 * Copyright (C) 2022 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

// The health service of hardware/mediatek, plus a unit fix: the stock kernel
// reports charge_counter in mAh, while Android expects uAh.

#include <android-base/logging.h>
#include <android/binder_interface_utils.h>
#include <health-impl/ChargerUtils.h>
#include <health-impl/Health.h>
#include <health/utils.h>

using aidl::android::hardware::health::HalHealthLoop;
using aidl::android::hardware::health::Health;
using aidl::android::hardware::health::HealthInfo;
using aidl::android::hardware::health::charger::ChargerCallback;
using aidl::android::hardware::health::charger::ChargerModeMain;

static constexpr const char* gInstanceName = "default";
static constexpr std::string_view gChargerArg{"--charger"};

namespace {

// No battery of this device comes near 20000 mAh, and 20000 uAh is less than
// 1 % of it, so a value below this can only be in mAh. A kernel that reports
// uAh is left alone.
constexpr int32_t kMaxPlausibleMah = 20000;

int32_t ToMicroampHours(int32_t charge) {
    return charge > 0 && charge < kMaxPlausibleMah ? charge * 1000 : charge;
}

class HealthImpl : public Health {
  public:
    using Health::Health;

    // Read by BatteryManager.getIntProperty()
    ndk::ScopedAStatus getChargeCounterUah(int32_t* out) override {
        auto status = Health::getChargeCounterUah(out);
        if (status.isOk()) *out = ToMicroampHours(*out);
        return status;
    }

  protected:
    // Read by BatteryService and the battery statistics
    void UpdateHealthInfo(HealthInfo* health_info) override {
        health_info->batteryChargeCounterUah =
                ToMicroampHours(health_info->batteryChargeCounterUah);
    }
};

class ChargerCallbackImpl : public ChargerCallback {
  public:
    using ChargerCallback::ChargerCallback;
    bool ChargerEnableSuspend() override { return true; }
};

}  // namespace

int main(int argc, char** argv) {
    auto config = std::make_unique<healthd_config>();
    ::android::hardware::health::InitHealthdConfig(config.get());
    auto binder = ndk::SharedRefBase::make<HealthImpl>(gInstanceName, std::move(config));

    if (argc >= 2 && argv[1] == gChargerArg) {
        return ChargerModeMain(binder, std::make_shared<ChargerCallbackImpl>(binder));
    }

    LOG(INFO) << "Starting health HAL.";
    auto hal_health_loop = std::make_shared<HalHealthLoop>(binder, binder);
    return hal_health_loop->StartLoop();
}
