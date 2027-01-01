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
import android.telephony.TelephonyManager;
import android.util.Log;

/**
 * Client of the "mwis" service that the stock ImsService publishes. The transaction codes are the
 * ones of its com.mediatek.wfo interfaces.
 */
final class MwiClient {
    private static final String TAG = "MtkIwlanMwi";

    static final int STATE_DISCONNECTED = 0;
    static final int STATE_CONNECTED = 1;
    static final int STATE_CONNECTING = 2;
    private static final int STATE_INVALID = 255;

    private static final String SERVICE = "mwis";
    private static final long RETRY_MS = 1000;

    private static final String MWI_DESCRIPTOR = "com.mediatek.wfo.IMwiService";
    private static final int MWI_GET_WFC_HANDLER = IBinder.FIRST_CALL_TRANSACTION;
    private static final int MWI_GET_WFC_STATE = IBinder.FIRST_CALL_TRANSACTION + 1;

    private static final String OFFLOAD_DESCRIPTOR = "com.mediatek.wfo.IWifiOffloadService";
    private static final int OFFLOAD_REGISTER = IBinder.FIRST_CALL_TRANSACTION;

    private static final String LISTENER_DESCRIPTOR = "com.mediatek.wfo.IWifiOffloadListener";
    private static final int LISTENER_FIRST = IBinder.FIRST_CALL_TRANSACTION;
    private static final int LISTENER_WFC_STATE_CHANGED = IBinder.FIRST_CALL_TRANSACTION + 5;

    interface Listener {
        /** Runs on the thread of the client or on a binder thread. */
        void onWfcStateChanged(int slotIndex, int state);
    }

    private final Listener mListener;
    private final HandlerThread mThread = new HandlerThread(TAG);
    private Handler mHandler;
    private IBinder mMwi;
    private boolean mWaitLogged;

    private final IBinder.DeathRecipient mDeath = () -> mHandler.post(() -> {
        Log.w(TAG, "service died");
        mMwi = null;
        for (int i = 0; i < slotCount(); i++) {
            notifyState(i, STATE_DISCONNECTED);
        }
        connect();
    });

    private final Binder mCallback = new Binder() {
        {
            attachInterface(null, LISTENER_DESCRIPTOR);
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code < LISTENER_FIRST || code > LISTENER_WFC_STATE_CHANGED) {
                return super.onTransact(code, data, reply, flags);
            }
            data.enforceInterface(LISTENER_DESCRIPTOR);
            if (code == LISTENER_WFC_STATE_CHANGED) {
                final int slotIndex = data.readInt();
                final int state = data.readInt();
                mHandler.post(() -> notifyState(slotIndex, state));
            }
            return true;
        }
    };

    MwiClient(Listener listener) {
        mListener = listener;
    }

    void start() {
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mHandler.post(this::connect);
    }

    void stop() {
        mHandler.post(() -> {
            if (mMwi != null) {
                mMwi.unlinkToDeath(mDeath, 0);
                mMwi = null;
            }
            mThread.quit();
        });
    }

    void refresh() {
        mHandler.post(() -> {
            if (mMwi != null) {
                readStates();
            }
        });
    }

    private void connect() {
        if (mMwi != null) {
            return;
        }
        final IBinder mwi = ServiceManager.checkService(SERVICE);
        if (mwi == null) {
            if (!mWaitLogged) {
                Log.i(TAG, "waiting for " + SERVICE);
                mWaitLogged = true;
            }
            mHandler.postDelayed(this::connect, RETRY_MS);
            return;
        }
        try {
            final IBinder offload = getWfcHandler(mwi);
            if (offload == null) {
                mHandler.postDelayed(this::connect, RETRY_MS);
                return;
            }
            register(offload);
            mwi.linkToDeath(mDeath, 0);
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "cannot register", e);
            mHandler.postDelayed(this::connect, RETRY_MS);
            return;
        }
        Log.i(TAG, "registered");
        mWaitLogged = false;
        mMwi = mwi;
        readStates();
    }

    private void readStates() {
        for (int i = 0; i < slotCount(); i++) {
            try {
                notifyState(i, getWfcState(mMwi, i));
            } catch (RemoteException | RuntimeException e) {
                Log.e(TAG, "cannot read the state of slot " + i, e);
            }
        }
    }

    private void notifyState(int slotIndex, int state) {
        if (state != STATE_INVALID) {
            mListener.onWfcStateChanged(slotIndex, state);
        }
    }

    private static int slotCount() {
        return TelephonyManager.getDefault().getActiveModemCount();
    }

    private static IBinder getWfcHandler(IBinder mwi) throws RemoteException {
        final Parcel data = Parcel.obtain();
        final Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(MWI_DESCRIPTOR);
            mwi.transact(MWI_GET_WFC_HANDLER, data, reply, 0);
            reply.readException();
            return reply.readStrongBinder();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static int getWfcState(IBinder mwi, int slotIndex) throws RemoteException {
        final Parcel data = Parcel.obtain();
        final Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(MWI_DESCRIPTOR);
            data.writeInt(slotIndex);
            mwi.transact(MWI_GET_WFC_STATE, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private void register(IBinder offload) throws RemoteException {
        final Parcel data = Parcel.obtain();
        final Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(OFFLOAD_DESCRIPTOR);
            data.writeStrongBinder(mCallback);
            offload.transact(OFFLOAD_REGISTER, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }
}
