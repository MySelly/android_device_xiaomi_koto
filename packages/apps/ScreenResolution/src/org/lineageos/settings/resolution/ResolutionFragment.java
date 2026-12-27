/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.resolution;

import android.content.Context;
import android.graphics.Point;
import android.os.Bundle;

import androidx.preference.PreferenceScreen;

import com.android.settingslib.widget.FooterPreference;
import com.android.settingslib.widget.SelectorWithWidgetPreference;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One radio button for each resolution. */
public class ResolutionFragment extends SettingsBasePreferenceFragment {
    private static final int[] SUMMARIES = {
            R.string.resolution_full, R.string.resolution_high, R.string.resolution_low};

    /** Shared by all instances, so that quick changes are applied in the order of the taps. */
    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor();

    private final List<SelectorWithWidgetPreference> mOptions = new ArrayList<>();
    private final List<Point> mSizes = new ArrayList<>();

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        final Context context = getPreferenceManager().getContext();
        final PreferenceScreen screen =
                getPreferenceManager().createPreferenceScreen(context);
        setPreferenceScreen(screen);

        final Point panel = Resolution.getPanelSize();
        if (panel == null) {
            return;
        }
        for (int i = 0; i < Resolution.PERCENTS.length; i++) {
            final Point size = Resolution.getSize(panel, Resolution.PERCENTS[i]);
            final SelectorWithWidgetPreference option = new SelectorWithWidgetPreference(context);
            option.setKey("resolution_" + Resolution.PERCENTS[i]);
            option.setPersistent(false);
            option.setTitle(Resolution.format(context, size));
            option.setSummary(SUMMARIES[i]);
            option.setOnClickListener(clicked -> {
                select(size);
                sExecutor.execute(() -> {
                    if (!size.equals(Resolution.getCurrentSize())) {
                        Resolution.setSize(panel, size);
                    }
                });
            });
            mOptions.add(option);
            mSizes.add(size);
            screen.addPreference(option);
        }

        final FooterPreference footer = new FooterPreference(context);
        footer.setTitle(R.string.resolution_footer);
        screen.addPreference(footer);
    }

    @Override
    public void onResume() {
        super.onResume();
        select(Resolution.getCurrentSize());
    }

    private void select(Point size) {
        for (int i = 0; i < mOptions.size(); i++) {
            mOptions.get(i).setChecked(mSizes.get(i).equals(size));
        }
    }
}
