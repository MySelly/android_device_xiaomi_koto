/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.mtkiwlan;

import android.telephony.AccessNetworkConstants;
import android.telephony.LteVopsSupportInfo;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.NetworkService;
import android.telephony.NetworkServiceCallback;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.util.SparseArray;

import java.util.List;

/** Registration state over Wi-Fi, it comes from the Wi-Fi offload part of the ImsService. */
public class IwlanNetworkService extends NetworkService implements MwiClient.Listener {
    private static final String TAG = "MtkIwlanNetwork";

    private final SparseArray<Provider> mProviders = new SparseArray<>();
    private MwiClient mClient;

    @Override
    public NetworkServiceProvider onCreateNetworkServiceProvider(int slotIndex) {
        Log.i(TAG, "create provider for slot " + slotIndex);
        if (!SubscriptionManager.isValidSlotIndex(slotIndex)) {
            return null;
        }
        final Provider provider = new Provider(slotIndex);
        synchronized (mProviders) {
            mProviders.put(slotIndex, provider);
            if (mClient == null) {
                mClient = new MwiClient(this);
                mClient.start();
            } else {
                mClient.refresh();
            }
        }
        return provider;
    }

    @Override
    public void onDestroy() {
        synchronized (mProviders) {
            if (mClient != null) {
                mClient.stop();
                mClient = null;
            }
        }
        super.onDestroy();
    }

    @Override
    public void onWfcStateChanged(int slotIndex, int state) {
        final Provider provider;
        synchronized (mProviders) {
            provider = mProviders.get(slotIndex);
        }
        if (provider != null) {
            provider.setState(state);
        }
    }

    private class Provider extends NetworkServiceProvider {
        private volatile int mState = MwiClient.STATE_DISCONNECTED;

        Provider(int slotIndex) {
            super(slotIndex);
        }

        void setState(int state) {
            if (mState != state) {
                Log.i(TAG, "[" + getSlotIndex() + "] Wi-Fi calling state " + mState + " -> "
                        + state);
                mState = state;
                notifyNetworkRegistrationInfoChanged();
            }
        }

        @Override
        public void requestNetworkRegistrationInfo(int domain, NetworkServiceCallback callback) {
            if (domain != NetworkRegistrationInfo.DOMAIN_PS) {
                callback.onRequestNetworkRegistrationInfoComplete(
                        NetworkServiceCallback.RESULT_ERROR_INVALID_ARG, null);
                return;
            }
            callback.onRequestNetworkRegistrationInfoComplete(
                    NetworkServiceCallback.RESULT_SUCCESS, createInfo(mState));
        }

        private NetworkRegistrationInfo createInfo(int state) {
            int registrationState =
                    NetworkRegistrationInfo.REGISTRATION_STATE_NOT_REGISTERED_OR_SEARCHING;
            int technology = TelephonyManager.NETWORK_TYPE_UNKNOWN;
            List<Integer> services = null;
            if (state == MwiClient.STATE_CONNECTED) {
                registrationState = NetworkRegistrationInfo.REGISTRATION_STATE_HOME;
                technology = TelephonyManager.NETWORK_TYPE_IWLAN;
                services = List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA);
            } else if (state == MwiClient.STATE_CONNECTING) {
                registrationState =
                        NetworkRegistrationInfo.REGISTRATION_STATE_NOT_REGISTERED_SEARCHING;
                technology = TelephonyManager.NETWORK_TYPE_IWLAN;
            }
            return new NetworkRegistrationInfo(NetworkRegistrationInfo.DOMAIN_PS,
                    AccessNetworkConstants.TRANSPORT_TYPE_WLAN, registrationState, technology,
                    0 /* rejectCause */, false /* emergencyOnly */, services,
                    null /* cellIdentity */, null /* rplmn */, 0 /* maxDataCalls */,
                    false /* isDcNrRestricted */, false /* isNrAvailable */,
                    false /* isEndcAvailable */,
                    new LteVopsSupportInfo(LteVopsSupportInfo.LTE_STATUS_NOT_AVAILABLE,
                            LteVopsSupportInfo.LTE_STATUS_NOT_AVAILABLE));
        }

        @Override
        public void close() {
            synchronized (mProviders) {
                if (mProviders.get(getSlotIndex()) == this) {
                    mProviders.remove(getSlotIndex());
                }
            }
        }
    }
}
