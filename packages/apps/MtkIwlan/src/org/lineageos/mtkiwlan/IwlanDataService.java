/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.mtkiwlan;

import android.net.LinkProperties;
import android.os.AsyncResult;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.telephony.SubscriptionManager;
import android.telephony.data.DataCallResponse;
import android.telephony.data.DataProfile;
import android.telephony.data.DataService;
import android.telephony.data.DataServiceCallback;
import android.telephony.data.NetworkSliceInfo;
import android.telephony.data.TrafficDescriptor;
import android.util.Log;

import com.android.internal.telephony.CommandException;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneFactory;

import java.util.Collections;
import java.util.List;

/**
 * Data calls over Wi-Fi. The modem builds the ePDG tunnel itself, so the requests go to the same
 * radio HAL as the cellular ones, only with IWLAN as the access network.
 */
public class IwlanDataService extends DataService {
    private static final String TAG = "MtkIwlanData";

    private static final int EVENT_SETUP_DONE = 1;
    private static final int EVENT_DEACTIVATE_DONE = 2;
    private static final int EVENT_LIST_DONE = 3;
    private static final int EVENT_LIST_CHANGED = 4;
    private static final int EVENT_LIST_UPDATED = 5;
    private static final int EVENT_HANDOVER_STARTED = 6;
    private static final int EVENT_HANDOVER_CANCELLED = 7;
    private static final int EVENT_APN_UNTHROTTLED = 8;

    @Override
    public DataServiceProvider onCreateDataServiceProvider(int slotIndex) {
        Log.i(TAG, "create provider for slot " + slotIndex);
        if (!SubscriptionManager.isValidSlotIndex(slotIndex)
                || PhoneFactory.getPhone(slotIndex) == null) {
            Log.e(TAG, "no phone for slot " + slotIndex);
            return null;
        }
        return new Provider(slotIndex);
    }

    private class Provider extends DataServiceProvider {
        private final Phone mPhone;
        private final Handler mHandler;

        Provider(int slotIndex) {
            super(slotIndex);
            mPhone = PhoneFactory.getPhone(slotIndex);
            // Created on the handler thread of DataService
            mHandler = new Handler(Looper.myLooper()) {
                @Override
                public void handleMessage(Message msg) {
                    handleEvent(msg);
                }
            };
            mPhone.mCi.registerForDataCallListChanged(mHandler, EVENT_LIST_CHANGED, null);
            mPhone.mCi.registerForDataCallListUpdated(mHandler, EVENT_LIST_UPDATED, null);
            mPhone.mCi.registerForApnUnthrottled(mHandler, EVENT_APN_UNTHROTTLED, null);
        }

        @SuppressWarnings("unchecked")
        private void handleEvent(Message msg) {
            final AsyncResult ar = (AsyncResult) msg.obj;
            final DataServiceCallback callback = (DataServiceCallback) ar.userObj;
            switch (msg.what) {
                case EVENT_SETUP_DONE:
                    Log.i(TAG, "[" + getSlotIndex() + "] setup done: " + ar.result
                            + (ar.exception != null ? " error " + ar.exception : ""));
                    callback.onSetupDataCallComplete(toResult(ar.exception),
                            (DataCallResponse) ar.result);
                    break;
                case EVENT_DEACTIVATE_DONE:
                    callback.onDeactivateDataCallComplete(toResult(ar.exception));
                    break;
                case EVENT_LIST_DONE:
                    callback.onRequestDataCallListComplete(toResult(ar.exception),
                            ar.result != null ? (List<DataCallResponse>) ar.result
                                    : Collections.emptyList());
                    break;
                case EVENT_LIST_CHANGED:
                    if (ar.result != null) {
                        notifyDataCallListChanged((List<DataCallResponse>) ar.result);
                    }
                    break;
                case EVENT_LIST_UPDATED:
                    if (ar.result != null) {
                        notifyDataCallListUpdated((List<DataCallResponse>) ar.result);
                    }
                    break;
                case EVENT_HANDOVER_STARTED:
                    callback.onHandoverStarted(toResult(ar.exception));
                    break;
                case EVENT_HANDOVER_CANCELLED:
                    callback.onHandoverCancelled(toResult(ar.exception));
                    break;
                case EVENT_APN_UNTHROTTLED:
                    if (ar.result instanceof DataProfile) {
                        notifyDataProfileUnthrottled((DataProfile) ar.result);
                    } else if (ar.result instanceof String) {
                        notifyApnUnthrottled((String) ar.result);
                    }
                    break;
                default:
                    Log.e(TAG, "unexpected event " + msg.what);
            }
        }

        private int toResult(Throwable t) {
            if (t == null) {
                return DataServiceCallback.RESULT_SUCCESS;
            }
            if (t instanceof CommandException && ((CommandException) t).getCommandError()
                    == CommandException.Error.REQUEST_NOT_SUPPORTED) {
                return DataServiceCallback.RESULT_ERROR_UNSUPPORTED;
            }
            return DataServiceCallback.RESULT_ERROR_ILLEGAL_STATE;
        }

        /** The callback comes back as AsyncResult.userObj. */
        private Message obtain(int what, DataServiceCallback callback) {
            return callback != null ? mHandler.obtainMessage(what, callback) : null;
        }

        @Override
        public void setupDataCall(int accessNetworkType, DataProfile dataProfile,
                boolean isRoaming, boolean allowRoaming, int reason,
                LinkProperties linkProperties, int pduSessionId, NetworkSliceInfo sliceInfo,
                TrafficDescriptor trafficDescriptor, boolean matchAllRuleAllowed,
                DataServiceCallback callback) {
            Log.i(TAG, "[" + getSlotIndex() + "] setup, access network " + accessNetworkType
                    + ", reason " + reason);
            mPhone.mCi.setupDataCall(accessNetworkType, dataProfile, allowRoaming, reason,
                    linkProperties, pduSessionId, sliceInfo, trafficDescriptor,
                    matchAllRuleAllowed, obtain(EVENT_SETUP_DONE, callback));
        }

        @Override
        public void deactivateDataCall(int cid, int reason, DataServiceCallback callback) {
            Log.i(TAG, "[" + getSlotIndex() + "] deactivate " + cid + ", reason " + reason);
            mPhone.mCi.deactivateDataCall(cid, reason, obtain(EVENT_DEACTIVATE_DONE, callback));
        }

        // The initial attach APN and the data profiles belong to the cellular service

        @Override
        public void setInitialAttachApn(DataProfile dataProfile, boolean isRoaming,
                DataServiceCallback callback) {
            if (callback != null) {
                callback.onSetInitialAttachApnComplete(DataServiceCallback.RESULT_SUCCESS);
            }
        }

        @Override
        public void setDataProfile(List<DataProfile> dps, boolean isRoaming,
                DataServiceCallback callback) {
            if (callback != null) {
                callback.onSetDataProfileComplete(DataServiceCallback.RESULT_SUCCESS);
            }
        }

        @Override
        public void requestDataCallList(DataServiceCallback callback) {
            mPhone.mCi.getDataCallList(obtain(EVENT_LIST_DONE, callback));
        }

        @Override
        public void startHandover(int cid, DataServiceCallback callback) {
            mPhone.mCi.startHandover(obtain(EVENT_HANDOVER_STARTED, callback), cid);
        }

        @Override
        public void cancelHandover(int cid, DataServiceCallback callback) {
            mPhone.mCi.cancelHandover(obtain(EVENT_HANDOVER_CANCELLED, callback), cid);
        }

        @Override
        public void close() {
            mPhone.mCi.unregisterForDataCallListChanged(mHandler);
            mPhone.mCi.unregisterForDataCallListUpdated(mHandler);
        }
    }
}
