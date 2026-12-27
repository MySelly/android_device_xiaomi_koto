/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.resolution;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Point;
import android.net.Uri;
import android.os.Bundle;

/** Tells Settings the resolution in use, for the line under the entry's title. */
public class SummaryProvider extends ContentProvider {
    private static final String METHOD_RESOLUTION = "resolution";
    private static final String KEY_SUMMARY = "com.android.settings.summary";

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        final Point size = METHOD_RESOLUTION.equals(method) ? Resolution.getCurrentSize() : null;
        if (size == null) {
            return null;
        }
        final Bundle result = new Bundle();
        result.putString(KEY_SUMMARY, Resolution.format(getContext(), size));
        return result;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
            String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
