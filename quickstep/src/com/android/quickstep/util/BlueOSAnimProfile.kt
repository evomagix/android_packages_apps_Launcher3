/*
 * SPDX-FileCopyrightText: 2026 m89wppy (BlueOS)
 * SPDX-License-Identifier: Apache-2.0
 *
 * Part of BlueOS by m89wppy: https://github.com/m89wppy/BlueOS
 * Reusing this code (as it is, changed or renamed)? Keep this notice, copy NOTICE and say
 * "based on BlueOS by m89wppy" with the link in your project's description. See LICENSE.
 */

package com.android.quickstep.util

import android.content.Context
import android.provider.Settings
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.max
import kotlin.math.round

/**
 * Unified animation profile registry ported from BlueOS 1.1.
 *
 * Styles:
 *   0 — System (stock / Aurora-AOSP untouched)
 *   5 — One UI (450ms launch, restrained workspace recession, 480ms return)
 *   6 — iOS (Apple-spring: 460ms zoom, 520ms velocity-inheriting return)
 */
class BlueOSAnimProfile private constructor(
    @JvmField val id: Int,
    @JvmField val isCustom: Boolean,
    @JvmField val openDurationMs: Long,
    @JvmField val openInterpolator: Interpolator,
    @JvmField val openXInterpolator: Interpolator,
    @JvmField val openCornerInterpolator: Interpolator,
    @JvmField val openIconFadeMode: Int,
    @JvmField val homeScale: Float,
    @JvmField val homePushDurationMs: Long,
    @JvmField val homePushInterpolator: Interpolator,
    @JvmField val closeStiffnessX: Float,
    @JvmField val closeDampingX: Float,
    @JvmField val closeStiffnessY: Float,
    @JvmField val closeDampingY: Float,
    @JvmField val closeScaleStiffness: Float,
    @JvmField val closeScaleDamping: Float,
    @JvmField val closeWindowAlphaEnd: Float,
    @JvmField val revealDurationMs: Long,
    @JvmField val revealInterpolator: Interpolator,
    @JvmField val revealFadeDurationMs: Long,
    @JvmField val wallpaperOpenDurationMs: Long,
    @JvmField val wallpaperOpenInterpolator: Interpolator,
    @JvmField val wallpaperCloseDurationMs: Long,
    @JvmField val wallpaperCloseInterpolator: Interpolator,
    @JvmField val fallbackCloseDurationMs: Int,
) {
    fun scaledOpenDuration(context: Context): Long =
        max(120L, round(openDurationMs * launchSpeedScale(context)).toLong())

    fun scaledHomePushDuration(context: Context): Long =
        max(120L, round(homePushDurationMs * launchSpeedScale(context)).toLong())

    fun scaledRevealDuration(context: Context): Long =
        max(180L, round(revealDurationMs * closeSpeedScale(context)).toLong())

    fun scaledRevealFadeDuration(context: Context): Long =
        max(60L, round(revealFadeDurationMs * closeSpeedScale(context)).toLong())

    fun scaledWallpaperOpenDuration(context: Context): Long =
        max(150L, round(wallpaperOpenDurationMs * launchSpeedScale(context)).toLong())

    fun scaledWallpaperCloseDuration(context: Context): Long =
        max(220L, round(wallpaperCloseDurationMs * closeSpeedScale(context)).toLong())

    fun scaledFallbackCloseDuration(context: Context): Int =
        max(120, round(fallbackCloseDurationMs * closeSpeedScale(context)).toInt())

    fun openIconAlphaInterpolator(launchDurationMs: Long): Interpolator = when (openIconFadeMode) {
        ICON_FADE_ONE_UI -> ONE_UI_ALPHA
        ICON_FADE_IOS -> IOS_ALPHA
        else -> Interpolator { p ->
            val start = 25f / max(1L, launchDurationMs)
            val span = 50f / max(1L, launchDurationMs)
            ((p - start) / span).coerceIn(0f, 1f)
        }
    }

    fun closeWindowAlpha(progress: Float): Float {
        val start = when (id) {
            STYLE_ONE_UI -> 0.49f
            STYLE_IOS -> 0.55f
            else -> 0.14f
        }
        val end = closeWindowAlphaEnd
        if (progress <= start) return 1f
        if (progress >= end) return 0f
        val t = (progress - start) / (end - start)
        return 1f - t * t * (3f - 2f * t)
    }

    companion object {
        const val KEY_STYLE = "custom_app_transition_style"
        const val KEY_SPEED = "custom_app_transition_speed"
        const val KEY_BLUR = "custom_app_transition_blur"

        const val STYLE_SYSTEM = 0
        const val STYLE_ONE_UI = 5
        const val STYLE_IOS = 6

        const val ICON_FADE_STOCK = 0
        private const val ICON_FADE_ONE_UI = 5
        private const val ICON_FADE_IOS = 6

        private val LINEAR_INTERP = LinearInterpolator()

        private fun iconDissolve(start: Float, span: Float) =
            Interpolator { progress ->
                val t = ((progress - start) / span).coerceIn(0f, 1f)
                t * t * (3f - 2f * t)
            }

        @JvmField
        val SYSTEM = BlueOSAnimProfile(
            id = STYLE_SYSTEM,
            isCustom = false,
            openDurationMs = 500L,
            openInterpolator = LINEAR_INTERP,
            openXInterpolator = LINEAR_INTERP,
            openCornerInterpolator = LINEAR_INTERP,
            openIconFadeMode = ICON_FADE_STOCK,
            homeScale = 0.85f,
            homePushDurationMs = 350L,
            homePushInterpolator = LINEAR_INTERP,
            closeStiffnessX = 450f,
            closeDampingX = 0.965f,
            closeStiffnessY = 400f,
            closeDampingY = 0.95f,
            closeScaleStiffness = 500f,
            closeScaleDamping = 0.99f,
            closeWindowAlphaEnd = 0.85f,
            revealDurationMs = 1000L,
            revealInterpolator = LINEAR_INTERP,
            revealFadeDurationMs = 200L,
            wallpaperOpenDurationMs = 500L,
            wallpaperOpenInterpolator = LINEAR_INTERP,
            wallpaperCloseDurationMs = 1000L,
            wallpaperCloseInterpolator = LINEAR_INTERP,
            fallbackCloseDurationMs = 250,
        )

        private val ONE_UI_OPEN = PathInterpolator(0.22f, 0.25f, 0f, 1f)
        private val ONE_UI_ALPHA = iconDissolve(0.025f, 0.19f)
        private val ONE_UI_REVEAL = PathInterpolator(0.32f, 0.54f, 0.02f, 1f)

        @JvmField
        val ONE_UI = BlueOSAnimProfile(
            id = STYLE_ONE_UI,
            isCustom = true,
            openDurationMs = 450L,
            openInterpolator = ONE_UI_OPEN,
            openXInterpolator = ONE_UI_OPEN,
            openCornerInterpolator = PathInterpolator(0.28f, 0.32f, 0.14f, 1f),
            openIconFadeMode = ICON_FADE_ONE_UI,
            homeScale = 0.964f,
            homePushDurationMs = 450L,
            homePushInterpolator = ONE_UI_OPEN,
            closeStiffnessX = 340f,
            closeDampingX = 0.87f,
            closeStiffnessY = 320f,
            closeDampingY = 0.88f,
            closeScaleStiffness = 390f,
            closeScaleDamping = 0.94f,
            closeWindowAlphaEnd = 0.88f,
            revealDurationMs = 480L,
            revealInterpolator = ONE_UI_REVEAL,
            revealFadeDurationMs = 145L,
            wallpaperOpenDurationMs = 450L,
            wallpaperOpenInterpolator = ONE_UI_OPEN,
            wallpaperCloseDurationMs = 480L,
            wallpaperCloseInterpolator = ONE_UI_REVEAL,
            fallbackCloseDurationMs = 480,
        )

        private val IOS_OPEN = PathInterpolator(0.14f, 0.84f, 0.18f, 1f)
        private val IOS_ALPHA = iconDissolve(0.02f, 0.15f)
        private val IOS_REVEAL = PathInterpolator(0.18f, 0.88f, 0.20f, 1f)

        @JvmField
        val IOS = BlueOSAnimProfile(
            id = STYLE_IOS,
            isCustom = true,
            openDurationMs = 460L,
            openInterpolator = IOS_OPEN,
            openXInterpolator = PathInterpolator(0.12f, 0.86f, 0.16f, 1f),
            openCornerInterpolator = PathInterpolator(0.20f, 0.82f, 0.18f, 1f),
            openIconFadeMode = ICON_FADE_IOS,
            homeScale = 0.875f,
            homePushDurationMs = 460L,
            homePushInterpolator = IOS_OPEN,
            closeStiffnessX = 340f,
            closeDampingX = 0.89f,
            closeStiffnessY = 305f,
            closeDampingY = 0.88f,
            closeScaleStiffness = 460f,
            closeScaleDamping = 0.87f,
            closeWindowAlphaEnd = 0.86f,
            revealDurationMs = 520L,
            revealInterpolator = IOS_REVEAL,
            revealFadeDurationMs = 150L,
            wallpaperOpenDurationMs = 460L,
            wallpaperOpenInterpolator = IOS_OPEN,
            wallpaperCloseDurationMs = 520L,
            wallpaperCloseInterpolator = IOS_REVEAL,
            fallbackCloseDurationMs = 520,
        )

        @JvmStatic
        fun currentForOpening(context: Context): BlueOSAnimProfile = current(context)

        @JvmStatic
        fun byId(id: Int): BlueOSAnimProfile = when (id) {
            STYLE_ONE_UI -> ONE_UI
            STYLE_IOS -> IOS
            else -> SYSTEM
        }

        @JvmStatic
        fun current(context: Context): BlueOSAnimProfile {
            val id = Settings.Secure.getInt(context.contentResolver, KEY_STYLE, STYLE_SYSTEM)
            return byId(id)
        }

        @JvmStatic
        fun launchSpeedScale(context: Context): Float = when (
            Settings.Secure.getInt(context.contentResolver, KEY_SPEED, 0)
        ) {
            1 -> 0.80f
            2 -> 0.60f
            else -> 1.0f
        }

        @JvmStatic
        fun closeSpeedScale(context: Context): Float = launchSpeedScale(context)

        @JvmStatic
        fun stiffnessScale(context: Context): Float {
            val s = closeSpeedScale(context)
            return 1f / (s * s)
        }

        @JvmStatic
        fun isBlurEnabled(context: Context): Boolean =
            Settings.Secure.getInt(context.contentResolver, KEY_BLUR, 1) != 0
    }
}
