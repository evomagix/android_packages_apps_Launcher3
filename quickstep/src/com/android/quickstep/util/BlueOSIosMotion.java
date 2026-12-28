/*
 * SPDX-FileCopyrightText: 2026 m89wppy (BlueOS)
 * SPDX-License-Identifier: Apache-2.0
 *
 * Part of BlueOS by m89wppy: https://github.com/m89wppy/BlueOS
 * Reusing this code (as it is, changed or renamed)? Keep this notice, copy NOTICE and say
 * "based on BlueOS by m89wppy" with the link in your project's description. See LICENSE.
 */

package com.android.quickstep.util;

import android.graphics.RectF;

/**
 * BlueOS iOS-style app transition engine written from scratch following Apple's
 * fluid-interface spring principles.
 */
public final class BlueOSIosMotion {
    public static final long OPEN_MS = 460L;
    public static final long CLOSE_MS = 520L;

    public static final float HOME_DEPTH_SCALE = 0.125f;      // homeScale = 1 - 0.125 = 0.875
    public static final float WALLPAPER_DEPTH_SCALE = 0.065f; // wallpaperScale = 1 + 0.065 = 1.065

    private static final float OPEN_RESP_X = 0.34f;
    private static final float OPEN_RESP_Y = 0.37f;
    private static final float OPEN_RESP_W = 0.34f;
    private static final float OPEN_RESP_H = 0.38f;
    private static final float OPEN_RESP_DEPTH = 0.32f;
    private static final float OPEN_VEL_X = 10.5f;
    private static final float OPEN_VEL_Y = 9.0f;
    private static final float OPEN_VEL_W = 11.2f;
    private static final float OPEN_VEL_H = 8.2f;
    private static final float OPEN_VEL_DEPTH = 11.5f;

    private static final float CLOSE_RESP_X = 0.34f;
    private static final float CLOSE_ZETA_X = 0.89f;
    private static final float CLOSE_RESP_Y = 0.36f;
    private static final float CLOSE_ZETA_Y = 0.88f;
    private static final float CLOSE_RESP_W = 0.27f;
    private static final float CLOSE_ZETA_W = 0.87f;
    private static final float CLOSE_RESP_H = 0.29f;
    private static final float CLOSE_ZETA_H = 0.88f;
    private static final float CLOSE_RESP_DEPTH = 0.42f;
    private static final float CLOSE_ZETA_DEPTH = 1.00f;

    private static final float TWO_PI = (float) (2.0 * Math.PI);

    private BlueOSIosMotion() {}

    static final class Channel {
        float target;
        private float mGamma;
        private float mOmegaD;
        private float mA;
        private float mB;
        private boolean mUnderdamped;

        float value;
        float velocity;

        void reset(float x0, float v0, float targetValue, float responseSec, float zeta) {
            target = targetValue;
            value = x0;
            velocity = v0;
            float r = Math.max(0.06f, responseSec);
            float w0 = TWO_PI / r;
            float d0 = x0 - targetValue;
            mGamma = zeta * w0;
            if (zeta < 0.999f) {
                mUnderdamped = true;
                mOmegaD = w0 * (float) Math.sqrt(Math.max(0.0, 1.0 - zeta * zeta));
                mA = d0;
                mB = (v0 + mGamma * d0) / Math.max(1e-4f, mOmegaD);
            } else {
                mUnderdamped = false;
                mOmegaD = w0;
                mA = d0;
                mB = v0 + w0 * d0;
            }
        }

        void eval(float tSec) {
            if (tSec <= 0f) return;
            float env = (float) Math.exp(-mGamma * tSec);
            if (mUnderdamped) {
                float angle = mOmegaD * tSec;
                float c = (float) Math.cos(angle);
                float s = (float) Math.sin(angle);
                value = target + env * (mA * c + mB * s);
                velocity = env * ((mB * mOmegaD - mA * mGamma) * c
                        - (mA * mOmegaD + mB * mGamma) * s);
            } else {
                float lin = mA + mB * tSec;
                value = target + env * lin;
                velocity = env * (mB - mOmegaD * lin);
            }
        }
    }

    static final class Session {
        final Channel cx = new Channel();
        final Channel cy = new Channel();
        final Channel w = new Channel();
        final Channel h = new Channel();
        final Channel depth = new Channel();

        private final boolean mOpening;
        private final boolean mFromGesture;
        private final RectF mIcon;
        private final RectF mWindow;
        private final float mStartRadius;
        private final float mScreenRadius;
        private final float mBaseSec;
        private final float mSpanW;

        Session(boolean opening, boolean fromGesture, RectF icon, RectF window,
                float screenRadius, float startRadius,
                RectF initBounds, float vxPxPerSec, float vyPxPerSec,
                float vwPxPerSec, float vhPxPerSec,
                float initDepth, float initDepthVel,
                boolean resumedSameTask) {
            mOpening = opening;
            mFromGesture = fromGesture;
            mIcon = new RectF(icon);
            mWindow = new RectF(window);
            mScreenRadius = Math.max(0f, screenRadius);
            mStartRadius = Math.max(0f, startRadius);
            mBaseSec = (opening ? OPEN_MS : CLOSE_MS) / 1000f;
            mSpanW = Math.max(1f, Math.abs(window.width() - icon.width()));

            float targetCx = opening ? window.centerX() : icon.centerX();
            float targetCy = opening ? window.centerY() : icon.centerY();
            float targetW = opening ? window.width() : icon.width();
            float targetH = opening ? window.height() : icon.height();

            float startCx = initBounds.centerX();
            float startCy = initBounds.centerY();
            float startW = initBounds.width();
            float startH = initBounds.height();

            if (opening) {
                float dx = targetCx - startCx;
                float dy = targetCy - startCy;
                float dw = targetW - startW;
                float dh = targetH - startH;
                float vx = resumedSameTask ? vxPxPerSec : dx * OPEN_VEL_X;
                float vy = resumedSameTask ? vyPxPerSec : dy * OPEN_VEL_Y;
                float vw = resumedSameTask ? vwPxPerSec : dw * OPEN_VEL_W;
                float vh = resumedSameTask ? vhPxPerSec : dh * OPEN_VEL_H;
                float dDepth = 1f - initDepth;
                float vDep = (initDepth > 0.02f)
                        ? (Math.max(0f, initDepthVel) + dDepth * OPEN_VEL_DEPTH * 0.65f)
                        : (dDepth * OPEN_VEL_DEPTH);

                cx.reset(startCx, vx, targetCx, OPEN_RESP_X, 1.0f);
                cy.reset(startCy, vy, targetCy, OPEN_RESP_Y, 1.0f);
                w.reset(startW, vw, targetW, OPEN_RESP_W, 1.0f);
                h.reset(startH, vh, targetH, OPEN_RESP_H, 1.0f);
                depth.reset(initDepth, vDep, 1.0f, OPEN_RESP_DEPTH, 1.0f);
            } else {
                float vy = vyPxPerSec;
                if (!fromGesture && !resumedSameTask) {
                    vy = -0.85f * Math.max(1f, window.height());
                }
                cx.reset(startCx, vxPxPerSec, targetCx, CLOSE_RESP_X, CLOSE_ZETA_X);
                cy.reset(startCy, vy, targetCy, CLOSE_RESP_Y, CLOSE_ZETA_Y);
                w.reset(startW, vwPxPerSec, targetW, CLOSE_RESP_W, CLOSE_ZETA_W);
                h.reset(startH, vhPxPerSec, targetH, CLOSE_RESP_H, CLOSE_ZETA_H);
                depth.reset(initDepth, initDepthVel, 0.0f, CLOSE_RESP_DEPTH, CLOSE_ZETA_DEPTH);
            }
        }

        void evaluate(float fraction, BlueOSMotionFrame out) {
            float f = unit(fraction);
            float tSec = f * mBaseSec;
            cx.eval(tSec);
            cy.eval(tSec);
            w.eval(tSec);
            h.eval(tSec);
            depth.eval(tSec);

            float minW = mIcon.width() * 0.94f;
            float minH = mIcon.height() * 0.94f;
            float curW = Math.max(minW, w.value);
            float curH = Math.max(minH, h.value);
            float curCx = cx.value;
            float curCy = cy.value;
            float curDepth = unit(depth.value);

            if (f >= 1f) {
                out.bounds.set(mOpening ? mWindow : mIcon);
                curW = out.bounds.width();
                curH = out.bounds.height();
                curDepth = mOpening ? 1f : 0f;
            } else {
                out.bounds.set(curCx - curW * 0.5f, curCy - curH * 0.5f,
                        curCx + curW * 0.5f, curCy + curH * 0.5f);
            }

            float wFrac = (mWindow.width() - mIcon.width() < 4f)
                    ? 1f
                    : unit((curW - mIcon.width()) / mSpanW);
            float maxRad = 0.48f * Math.min(curW, curH);
            if (f >= 1f) {
                float endRad = mOpening ? mScreenRadius : 0.28f * Math.min(curW, curH);
                out.radius = Math.max(0f, Math.min(endRad, maxRad));
            } else {
                float squircle = continuousSquircleRadius(curW, curH, wFrac, mScreenRadius);
                if (!mOpening && mFromGesture && f < 0.25f) {
                    float blend = smooth(0f, 0.22f, f);
                    squircle = mix(mStartRadius, squircle, blend);
                }
                out.radius = Math.max(0f, Math.min(squircle, maxRad));
            }

            if (mOpening) {
                out.reveal = f >= 1f ? 1f : smooth(0.010f, 0.078f, tSec);
                out.glyphFade = f >= 1f ? 1f : smooth(0.008f, 0.072f, tSec);
                out.foregroundScale = 1f + 0.06f * out.glyphFade;
            } else {
                out.reveal = f >= 1f ? 0f : smooth(0.14f, 0.42f, wFrac);
                out.glyphFade = f >= 1f ? 0f : smooth(0.12f, 0.40f, wFrac);
                out.foregroundScale = 1f;
            }

            out.depth = curDepth;
            out.homeScale = 1f - HOME_DEPTH_SCALE * curDepth;
            out.wallpaperScale = 1f + WALLPAPER_DEPTH_SCALE * curDepth;
            out.contentAnchorY = 0.5f;
            out.navAlpha = f >= 1f ? 1f : (1f - 0.45f * (float) Math.sin(Math.PI * curDepth));
        }
    }

    public static float sampleDepth(float fraction, boolean opening) {
        float f = unit(fraction);
        if (f <= 0f) return opening ? 0f : 1f;
        if (f >= 1f) return opening ? 1f : 0f;
        float tSec = f * ((opening ? OPEN_MS : CLOSE_MS) / 1000f);
        if (opening) {
            float w0 = TWO_PI / OPEN_RESP_DEPTH;
            float env = (float) Math.exp(-w0 * tSec);
            return unit(1f + env * (-1f + (OPEN_VEL_DEPTH - w0) * tSec));
        } else {
            float w0 = TWO_PI / CLOSE_RESP_DEPTH;
            float env = (float) Math.exp(-w0 * tSec);
            return unit(env * (1f + w0 * tSec));
        }
    }

    private static float continuousSquircleRadius(float w, float h, float wFrac, float screenRadius) {
        float minSide = Math.min(w, h);
        float squircle = minSide * (0.28f - 0.042f * smooth(0f, 0.70f, wFrac));
        float settle = smooth(0.72f, 1.0f, wFrac);
        return mix(squircle, screenRadius, settle);
    }

    private static float unit(float x) {
        return Math.max(0f, Math.min(1f, x));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smooth(float a, float b, float t) {
        float x = unit((t - a) / (b - a));
        return x * x * (3f - 2f * x);
    }
}
