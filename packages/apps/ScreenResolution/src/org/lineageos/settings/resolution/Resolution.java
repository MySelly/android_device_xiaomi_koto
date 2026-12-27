/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.resolution;

import android.content.Context;
import android.graphics.Point;
import android.os.RemoteException;
import android.util.Log;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Reads and sets the resolution that the system draws in. The panel itself has only one
 * resolution, smaller pictures are scaled up. The window
 * manager saves the size and adapts the density to it (patches/frameworks_base.patch).
 */
final class Resolution {
    private static final String TAG = "ScreenResolution";

    /** The offered resolutions, in percent of the panel's width and height. */
    static final int[] PERCENTS = {100, 90, 75};

    private Resolution() {}

    /** Returns the size of the panel in its natural orientation. */
    @Nullable
    static Point getPanelSize() {
        final Point size = new Point();
        try {
            getWindowManager().getInitialDisplaySize(Display.DEFAULT_DISPLAY, size);
        } catch (RemoteException e) {
            Log.e(TAG, "Could not read the panel size", e);
        }
        return size.x > 0 && size.y > 0 ? size : null;
    }

    /** Returns the size in use, in the natural orientation. */
    @Nullable
    static Point getCurrentSize() {
        final Point size = new Point();
        try {
            getWindowManager().getBaseDisplaySize(Display.DEFAULT_DISPLAY, size);
        } catch (RemoteException e) {
            Log.e(TAG, "Could not read the display size", e);
        }
        return size.x > 0 && size.y > 0 ? size : null;
    }

    static Point getSize(@NonNull Point panel, int percent) {
        return new Point(panel.x * percent / 100, panel.y * percent / 100);
    }

    /** Applies the size, blocks until the window manager took it over. */
    static void setSize(@NonNull Point panel, @NonNull Point size) {
        try {
            if (size.equals(panel)) {
                getWindowManager().clearForcedDisplaySize(Display.DEFAULT_DISPLAY);
            } else {
                getWindowManager().setForcedDisplaySize(Display.DEFAULT_DISPLAY, size.x, size.y);
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Could not set the display size", e);
        }
    }

    static String format(@NonNull Context context, @NonNull Point size) {
        return context.getString(R.string.resolution_value,
                Math.max(size.x, size.y), Math.min(size.x, size.y));
    }

    private static IWindowManager getWindowManager() {
        return WindowManagerGlobal.getWindowManagerService();
    }
}
