/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.mtkiwlan;

import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;
import android.util.SparseArray;

import java.util.Arrays;

/**
 * Client of the MediaTek extension of the radio data HAL. AOSP has no code for it, and only one
 * indication is needed, so the transactions are written out here (version 3 of the interface).
 *
 * The clients live as long as the phone process: the modem reports the networks only when they
 * change, so the last report is kept for a service that is bound later.
 */
final class RadioDataClient {
    private static final String TAG = "MtkIwlanRadio";

    private static final String PACKAGE = "vendor.mediatek.hardware.mtkradioex.data.";
    private static final String DATA_DESCRIPTOR = PACKAGE + "IMtkRadioExData";
    private static final int DATA_ACKNOWLEDGE = 9;
    private static final int DATA_SET_RESPONSE_FUNCTIONS = 10;

    private static final String RESPONSE_DESCRIPTOR = PACKAGE + "IMtkRadioExDataResponse";
    private static final int RESPONSE_LAST = 7;

    private static final String INDICATION_DESCRIPTOR = PACKAGE + "IMtkRadioExDataIndication";
    private static final int INDICATION_QUALIFIED_NETWORKS = 11;
    private static final int INDICATION_POST_URSP_RULE = 12;
    /** RadioIndicationType.UNSOLICITED_ACK_EXP */
    private static final int TYPE_ACK_EXPECTED = 1;

    private static final int GET_INTERFACE_HASH = 16777214;
    private static final int GET_INTERFACE_VERSION = 16777215;
    private static final int VERSION = 3;
    private static final String HASH = "0f9b0198bf345f123790d9c279bde6bd25a2a227";

    private static final long RETRY_MS = 1000;

    private static final SparseArray<RadioDataClient> sClients = new SparseArray<>();

    interface Listener {
        /** Runs on the thread of the client. */
        void onQualifiedNetworksChanged(int[] data);
    }

    private final String mInstance;
    private final Handler mHandler;
    // The members below are only used on the thread of the handler
    private final SparseArray<int[]> mLast = new SparseArray<>();
    private Listener mListener;
    private IBinder mRemote;

    private final IBinder.DeathRecipient mDeath;
    private final Binder mResponse = new Callback(RESPONSE_DESCRIPTOR, RESPONSE_LAST);
    private final Binder mIndication = new Callback(INDICATION_DESCRIPTOR,
            INDICATION_POST_URSP_RULE) {
        @Override
        void onCall(int code, Parcel data) {
            if (code == INDICATION_POST_URSP_RULE) {
                data.readInt(); // slot, the other indications start with the type
            }
            final int type = data.readInt();
            final int[] networks =
                    code == INDICATION_QUALIFIED_NETWORKS ? data.createIntArray() : null;
            mHandler.post(() -> {
                if (type == TYPE_ACK_EXPECTED) {
                    acknowledge();
                }
                if (networks != null) {
                    onNetworks(networks);
                }
            });
        }
    };

    static RadioDataClient get(int slotIndex) {
        synchronized (sClients) {
            RadioDataClient client = sClients.get(slotIndex);
            if (client == null) {
                client = new RadioDataClient(slotIndex);
                sClients.put(slotIndex, client);
            }
            return client;
        }
    }

    private RadioDataClient(int slotIndex) {
        mInstance = DATA_DESCRIPTOR + "/slot" + (slotIndex + 1);
        final HandlerThread thread = new HandlerThread(TAG + slotIndex);
        thread.start();
        mHandler = new Handler(thread.getLooper());
        mDeath = () -> mHandler.post(() -> {
            Log.w(TAG, mInstance + " died");
            mRemote = null;
            mLast.clear();
            connect();
        });
        mHandler.post(this::connect);
    }

    void setListener(Listener listener) {
        mHandler.post(() -> {
            mListener = listener;
            for (int i = 0; i < mLast.size(); i++) {
                listener.onQualifiedNetworksChanged(mLast.valueAt(i));
            }
        });
    }

    void clearListener(Listener listener) {
        mHandler.post(() -> {
            if (mListener == listener) {
                mListener = null;
            }
        });
    }

    private void onNetworks(int[] data) {
        if (data.length < 2) {
            Log.w(TAG, "report too short: " + Arrays.toString(data));
            return;
        }
        mLast.put(data[1], data);
        if (mListener != null) {
            mListener.onQualifiedNetworksChanged(data);
        }
    }

    private void connect() {
        if (mRemote != null) {
            return;
        }
        // Blocks until the RIL is up, null if the HAL is not in the VINTF manifest
        final IBinder remote = ServiceManager.waitForDeclaredService(mInstance);
        if (remote == null) {
            Log.e(TAG, mInstance + " is not declared");
            return;
        }
        final Parcel data = Parcel.obtain(remote);
        try {
            data.writeInterfaceToken(DATA_DESCRIPTOR);
            data.writeStrongBinder(mResponse);
            data.writeStrongBinder(mIndication);
            if (!remote.transact(DATA_SET_RESPONSE_FUNCTIONS, data, null, IBinder.FLAG_ONEWAY)) {
                Log.e(TAG, mInstance + " has no setResponseFunctionsMtk");
                return;
            }
            remote.linkToDeath(mDeath, 0);
            mRemote = remote;
            Log.i(TAG, "registered at " + mInstance);
        } catch (RemoteException e) {
            Log.e(TAG, "cannot register at " + mInstance, e);
            mHandler.postDelayed(this::connect, RETRY_MS);
        } finally {
            data.recycle();
        }
    }

    private void acknowledge() {
        if (mRemote == null) {
            return;
        }
        final Parcel data = Parcel.obtain(mRemote);
        try {
            data.writeInterfaceToken(DATA_DESCRIPTOR);
            mRemote.transact(DATA_ACKNOWLEDGE, data, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException e) {
            Log.e(TAG, "cannot acknowledge", e);
        } finally {
            data.recycle();
        }
    }

    /** The answering side of a stable AIDL interface. */
    private static class Callback extends Binder {
        private final String mDescriptor;
        private final int mLastCode;

        Callback(String descriptor, int lastCode) {
            // The HAL only accepts binders with VINTF stability
            markVintfStability();
            attachInterface(null, descriptor);
            mDescriptor = descriptor;
            mLastCode = lastCode;
        }

        void onCall(int code, Parcel data) {
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == GET_INTERFACE_VERSION) {
                data.enforceInterface(mDescriptor);
                reply.writeNoException();
                reply.writeInt(VERSION);
                return true;
            }
            if (code == GET_INTERFACE_HASH) {
                data.enforceInterface(mDescriptor);
                reply.writeNoException();
                reply.writeString(HASH);
                return true;
            }
            if (code < FIRST_CALL_TRANSACTION || code > mLastCode) {
                return super.onTransact(code, data, reply, flags);
            }
            data.enforceInterface(mDescriptor);
            onCall(code, data);
            return true;
        }
    }
}
