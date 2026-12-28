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
 * Screen-space geometry for BlueOS One UI transition profile (style 5).
 */
public final class BlueOSOneUiMotion {
    public static final int OPEN_MS = 450;
    public static final int CLOSE_MS = 480;

    private static final float REF_ICON_RADIUS = 14.7f;
    private static final float REF_WINDOW_RADIUS = 21f;

    private static final Track OPEN_X = new Track(
            0, 0f,  9, 0.068f,  18, 0.135f,  37, 0.26f,
            55, 0.399f,  73, 0.528f,  92, 0.647f,  110, 0.755f,
            128, 0.812f,  164, 0.877f,  202, 0.925f,  240, 0.951f,
            280, 0.974f,  340, 0.987f,  395, 0.994f,  450, 1f);
    private static final Track OPEN_Y = new Track(
            0, 0f,  9, 0.06f,  18, 0.13f,  37, 0.254f,
            55, 0.403f,  73, 0.531f,  92, 0.646f,  110, 0.756f,
            128, 0.813f,  164, 0.88f,  202, 0.927f,  240, 0.951f,
            280, 0.975f,  340, 0.989f,  395, 0.996f,  450, 1f);
    private static final Track OPEN_RADIUS = new Track(
            0, 14.7f,  10, 24f,  28, 44f,  66, 72f,
            93, 76f,  122, 55f,  176, 35f,  254, 26f,
            365, 22f,  450, 21f);
    private static final Track OPEN_WINDOW = new Track(
            0, 0f,  9, 0.04f,  18, 0.72f,  27, 0.88f,
            37, 0.955f,  52, 1f,  450, 1f);
    private static final Track SHRINK = new Track(
            0, 0f,  12, 0.006f,  52, 0.09f,  92, 0.2f,
            135, 0.305f,  182, 0.444f,  232, 0.62f,  285, 0.782f,
            340, 0.887f,  389, 0.949f,  442, 0.99f,  480, 1f);
    private static final Track CLOSE_X = new Track(
            0, 0f,  80, 0.075f,  128, 0.135f,  181, 0.21f,
            218, 0.31f,  280, 0.575f,  340, 0.814f,  407, 0.949f,
            480, 1f);
    private static final Track CLOSE_Y = new Track(
            0, 0f,  74, -0.051f,  125, -0.094f,  153, -0.066f,
            181, 0.016f,  214, 0.167f,  255, 0.399f,  307, 0.68f,
            360, 0.872f,  420, 0.97f,  480, 1f);
    private static final Track CLOSE_WINDOW = new Track(
            0, 1f,  135, 1f,  177, 0.96f,  214, 0.8f,
            253, 0.59f,  295, 0.245f,  325, 0.04f,  358, 0f,
            480, 0f);
    private static final Track CLOSE_RADIUS = new Track(
            0, 21f,  116, 24f,  195, 34f,  258, 41f,
            302, 40f,  368, 27f,  430, 19f,  480, 14.7f);

    private BlueOSOneUiMotion() {}

    public static void sample(float fraction, boolean opening, RectF source, RectF target,
            float targetRadius, BlueOSMotionFrame out) {
        final float progress = unit(fraction);
        final float windowRadius = Math.max(0f, targetRadius);
        final boolean fullSource = source.width() >= target.width() * 0.85f
                && source.height() >= target.height() * 0.85f;
        final float iconRadius = fullSource
                ? windowRadius
                : 0.30f * Math.min(source.width(), source.height());
        final float scale = Math.min(target.width(), target.height()) / 360f;
        final float radius;
        final float home;
        final float wallpaper;
        final float nav;
        if (opening) {
            final float t = progress * OPEN_MS;
            final float x = OPEN_X.at(t);
            final float y = OPEN_Y.at(t);
            out.bounds.set(mix(source.left, target.left, x), mix(source.top, target.top, y),
                    mix(source.right, target.right, x), mix(source.bottom, target.bottom, y));
            radius = fullSource
                    ? windowRadius
                    : mix(iconRadius, windowRadius, x)
                            + (OPEN_RADIUS.at(t) - mix(REF_ICON_RADIUS, REF_WINDOW_RADIUS, x)) * scale;
            out.reveal = unit(OPEN_WINDOW.at(t));
            out.glyphFade = smooth(0, 57, t);
            out.depth = smooth(0, 104, t);
            home = smooth(0, 175, t);
            wallpaper = smooth(0, 255, t);
            nav = home;
        } else {
            final float t = progress * CLOSE_MS;
            final float k = SHRINK.at(t);
            final float x = out.fromGesture ? k : CLOSE_X.at(t);
            final float y = out.fromGesture ? k : CLOSE_Y.at(t);
            final float cx = mix(target.centerX(), source.centerX(), x);
            final float cy = mix(target.centerY(), source.centerY(), y);
            final float heightProgress = k + (1f - k) * 0.15f * smooth(0.28f, 0.65f, progress);
            final float hw = mix(target.width(), source.width(), k) * 0.5f;
            final float hh = mix(target.height(), source.height(), heightProgress) * 0.5f;
            out.bounds.set(cx - hw, cy - hh, cx + hw, cy + hh);
            final float base = mix(windowRadius, iconRadius, k);
            radius = out.fromGesture ? base : base
                    + (CLOSE_RADIUS.at(t) - mix(REF_WINDOW_RADIUS, REF_ICON_RADIUS, k)) * scale;
            out.reveal = unit(CLOSE_WINDOW.at(t));
            out.glyphFade = 1f - smooth(92, 328, t);
            out.depth = 1f - smooth(0, 373, t);
            home = 1f - smooth(24, 337, t);
            wallpaper = 1f - smooth(20, 377, t);
            nav = 1f - smooth(8, 156, t);
        }
        if (progress == 0f || progress == 1f) {
            out.bounds.set((progress == 0f) == opening ? source : target);
        }
        final float maxRadius = 0.48f * Math.min(out.bounds.width(), out.bounds.height());
        out.radius = Math.max(0f, Math.min(radius, maxRadius));
        out.contentAnchorY = 0.5f;
        out.foregroundScale = 1f - 0.09f * out.glyphFade;
        out.homeScale = 1f - 0.036f * home;
        out.wallpaperScale = 1f + 0.028f * wallpaper;
        out.navAlpha = 0.98f - 0.31f * (float) Math.sin(Math.PI * nav);
    }

    private static float unit(float x) {
        return Math.max(0f, Math.min(x, 1f));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smooth(float start, float end, float t) {
        final float x = unit((t - start) / (end - start));
        return x * x * (3f - 2f * x);
    }

    private static final class Track {
        private final float[] mPoints;
        private final float[] mTangents;

        Track(float... points) {
            mPoints = points;
            final int count = points.length / 2;
            mTangents = new float[count];
            float previous = slope(0);
            mTangents[0] = previous;
            for (int i = 1; i < count - 1; i++) {
                final float next = slope(i * 2);
                mTangents[i] = previous * next > 0f
                        ? 2f * previous * next / (previous + next) : 0f;
                previous = next;
            }
        }

        private float slope(int i) {
            return (mPoints[i + 3] - mPoints[i + 1]) / (mPoints[i + 2] - mPoints[i]);
        }

        float at(float time) {
            final float[] p = mPoints;
            if (time <= 0f) return p[1];
            if (time >= p[p.length - 2]) return p[p.length - 1];
            int i = 0;
            while (time > p[i + 2]) i += 2;
            final float h = p[i + 2] - p[i];
            final float t = (time - p[i]) / h;
            final float k = 1f - t;
            return k * k * (1f + 2f * t) * p[i + 1] + t * t * (3f - 2f * t) * p[i + 3]
                    + h * (t * k * k * mTangents[i / 2] - t * t * k * mTangents[i / 2 + 1]);
        }
    }
}
