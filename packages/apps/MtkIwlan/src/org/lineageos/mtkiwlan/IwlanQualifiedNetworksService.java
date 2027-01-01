/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.mtkiwlan;

import android.telephony.AccessNetworkConstants.AccessNetworkType;
import android.telephony.SubscriptionManager;
import android.telephony.data.QualifiedNetworksService;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** Passes on which network the modem wants for each APN type (cellular or Wi-Fi). */
public class IwlanQualifiedNetworksService extends QualifiedNetworksService {
    private static final String TAG = "MtkIwlanQns";

    private static final int MODEM_NETWORK_CELLULAR = 1;
    private static final int MODEM_NETWORK_IWLAN = 2;

    @Override
    public NetworkAvailabilityProvider onCreateNetworkAvailabilityProvider(int slotIndex) {
        Log.i(TAG, "create provider for slot " + slotIndex);
        if (!SubscriptionManager.isValidSlotIndex(slotIndex)) {
            return null;
        }
        return new Provider(slotIndex);
    }

    private class Provider extends NetworkAvailabilityProvider
            implements RadioDataClient.Listener {
        Provider(int slotIndex) {
            super(slotIndex);
            RadioDataClient.get(slotIndex).setListener(this);
        }

        /** data: mode, APN types, then the networks, the preferred one first */
        @Override
        public void onQualifiedNetworksChanged(int[] data) {
            final int apnTypes = data[1];
            final List<Integer> networks = new ArrayList<>();
            for (int i = 2; i < data.length; i++) {
                networks.add(toAccessNetwork(data[i]));
            }
            Log.i(TAG, "[" + getSlotIndex() + "] mode " + data[0] + ", APN types " + apnTypes
                    + ", networks " + networks);
            updateQualifiedNetworkTypes(apnTypes, networks);
        }

        private int toAccessNetwork(int network) {
            switch (network) {
                case MODEM_NETWORK_CELLULAR:
                    return AccessNetworkType.EUTRAN;
                case MODEM_NETWORK_IWLAN:
                    return AccessNetworkType.IWLAN;
                default:
                    return AccessNetworkType.UNKNOWN;
            }
        }

        @Override
        public void close() {
            RadioDataClient.get(getSlotIndex()).clearListener(this);
        }
    }
}
