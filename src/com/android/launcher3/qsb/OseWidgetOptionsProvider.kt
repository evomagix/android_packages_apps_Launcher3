/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.qsb

import android.app.AlertDialog
import android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
import android.provider.Settings
import android.util.Log
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.BaseActivity
import com.android.launcher3.R
import com.android.launcher3.blueos.BlueOSColors
import com.android.launcher3.logging.StatsLogManager
import com.android.launcher3.popup.PopupCategory
import com.android.launcher3.popup.PopupData
import com.android.launcher3.views.ActivityContext
import java.text.NumberFormat
import javax.inject.Inject
import kotlin.math.roundToInt

/** Provides option items when QSB is long pressed. */
open class OseWidgetOptionsProvider
@Inject
constructor(
    private val oseWidgetManager: OseWidgetManager,
    private val activityContext: ActivityContext,
) {

    open fun getOptionItems(): List<PopupData> =
        listOf(
            PopupData(
                iconResId = R.drawable.ic_setting,
                labelResId = R.string.gadget_setup_text,
                category = PopupCategory.SYSTEM_SHORTCUT_FIXED,
                eventId = StatsLogManager.LauncherEvent.LAUNCHER_QSB_WIDGET_SETTINGS_TAP,
            ) { activityContext, _, _ ->
                AbstractFloatingView.closeAllOpenViews(activityContext)
                showSettings(activityContext)
            }
        )

    private fun showSettings(ac: ActivityContext) {
        val dialog = AlertDialog.Builder(ac.asContext())
        val c = dialog.context
        val dp = c.resources.displayMetrics.density
        val percent = NumberFormat.getPercentInstance()
        val now = (BlueOSColors.qsbRound(c) * STEPS).roundToInt()
        val value = TextView(c).apply {
            textSize = 14f
            text = percent.format(now / STEPS.toDouble())
        }
        val name = TextView(c).apply {
            textSize = 16f
            setText(R.string.blueos_qsb_round)
        }
        val bar = SeekBar(c).apply {
            max = STEPS
            progress = now
            contentDescription = name.text
            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                        value.text = percent.format(p / STEPS.toDouble())
                        if (fromUser) {
                            Settings.Secure.putInt(
                                c.contentResolver,
                                BlueOSColors.KEY_QSB_ROUND,
                                p * 100 / STEPS,
                            )
                        }
                    }

                    override fun onStartTrackingTouch(s: SeekBar) {}

                    override fun onStopTrackingTouch(s: SeekBar) {}
                }
            )
        }
        val pad = (24 * dp).toInt()
        val content =
            LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, (12 * dp).toInt(), pad, (4 * dp).toInt())
                addView(
                    LinearLayout(c).apply {
                        addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(value)
                    }
                )
                addView(
                    bar,
                    LinearLayout.LayoutParams(-1, (48 * dp).toInt()).apply {
                        marginStart = -bar.paddingStart / 2
                        marginEnd = -bar.paddingEnd / 2
                    },
                )
            }
        dialog
            .setTitle(R.string.gadget_setup_text)
            .setView(content)
            .setPositiveButton(android.R.string.ok, null)
        if (appWidgetSupportsReconfigure() && ac is BaseActivity) {
            dialog.setNeutralButton(R.string.blueos_qsb_google) { _, _ ->
                oseWidgetManager.startConfigActivity(ac)
            }
        }
        dialog.show().window?.setDimAmount(0.15f)
    }

    /**
     * Checks whether the widget supports configuration.
     *
     * A widget supports configuration if it has a configuration activity
     *
     * @return true if the widget supports configuration, false otherwise.
     */
    fun appWidgetSupportsReconfigure(): Boolean {
        val providerInfo = oseWidgetManager.providerInfo.value
        val featureFlags = providerInfo?.widgetFeatures ?: 0
        val canReconfigure = (featureFlags and WIDGET_FEATURE_RECONFIGURABLE) != 0
        if (DEBUG) {
            Log.i(
                TAG,
                "configurationActivity = " +
                    providerInfo?.configure +
                    " reconfigurable= " +
                    (featureFlags and WIDGET_FEATURE_RECONFIGURABLE),
            )
        }
        return providerInfo?.configure != null && canReconfigure
    }

    companion object {
        private const val STEPS = 20
        private const val TAG = "SearchWidgetOptionsProvider"
        private const val DEBUG = false
    }
}
