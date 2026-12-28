/*
 * SPDX-FileCopyrightText: 2026 m89wppy (BlueOS)
 * SPDX-License-Identifier: Apache-2.0
 *
 * Part of BlueOS by m89wppy: https://github.com/m89wppy/BlueOS
 * Reusing this code (as it is, changed or renamed)? Keep this notice, copy NOTICE and say
 * "based on BlueOS by m89wppy" with the link in your project's description. See LICENSE.
 */

package com.android.launcher3.blueos

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.provider.Settings

/**
 * Material You color helpers and widget/search-bar corner radius settings for Launcher3.
 */
object BlueOSColors {
    const val KEY_WIDGET_CORNER_RADIUS = "custom_widget_corner_radius"
    const val KEY_QSB_ROUND = "custom_qsb_corner_round"

    @JvmStatic
    fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    @JvmStatic
    fun homeAccent(context: Context): Int = try {
        context.getColor(
            if (isNight(context)) android.R.color.system_accent1_200
            else android.R.color.system_accent1_600
        )
    } catch (_: Throwable) {
        0xFF1A73E8.toInt()
    }

    @JvmStatic
    fun homeOnPrimary(context: Context): Int = try {
        context.getColor(
            if (isNight(context)) android.R.color.system_accent1_800
            else android.R.color.system_accent1_0
        )
    } catch (_: Throwable) {
        Color.WHITE
    }

    @JvmStatic
    fun homeSurface(context: Context): Int = try {
        val base = context.getColor(
            if (isNight(context)) android.R.color.system_neutral1_900
            else android.R.color.system_neutral1_50
        )
        (base and 0x00FFFFFF) or (0xEB shl 24)
    } catch (_: Throwable) {
        if (isNight(context)) 0xEB1C1E22.toInt() else 0xEBF6F7FA.toInt()
    }

    @JvmStatic
    fun homeOnSurface(context: Context): Int = try {
        context.getColor(
            if (isNight(context)) android.R.color.system_neutral1_100
            else android.R.color.system_neutral1_900
        )
    } catch (_: Throwable) {
        if (isNight(context)) Color.WHITE else 0xFF1C1E22.toInt()
    }

    @JvmStatic
    fun homeCardDrawable(context: Context, cornerPx: Float): GradientDrawable {
        val dp = context.resources.displayMetrics.density
        val strokeColor = if (isNight(context)) 0x26FFFFFF else 0x1F000000
        return GradientDrawable().apply {
            cornerRadius = cornerPx
            setColor(homeSurface(context))
            setStroke((1f * dp).toInt().coerceAtLeast(1), strokeColor)
        }
    }

    /** Custom widget corner radius in px; -1 uses Android's default system widget radius. */
    @JvmStatic
    fun radius(context: Context): Float {
        val dpVal = Settings.Secure.getInt(context.contentResolver, KEY_WIDGET_CORNER_RADIUS, -1)
        if (dpVal < 0) {
            return context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        }
        return dpVal.coerceIn(0, 44) * context.resources.displayMetrics.density
    }

    /** Custom home search bar roundness [0f..1f]; 1f = default pill. */
    @JvmStatic
    fun qsbRound(context: Context): Float {
        val pct = Settings.Secure.getInt(context.contentResolver, KEY_QSB_ROUND, 100)
        return pct.coerceIn(0, 100) / 100f
    }
}
