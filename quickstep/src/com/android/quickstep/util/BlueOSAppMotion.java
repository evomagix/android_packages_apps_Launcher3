/*
 * SPDX-FileCopyrightText: 2026 m89wppy (BlueOS)
 * SPDX-License-Identifier: Apache-2.0
 *
 * Part of BlueOS by m89wppy: https://github.com/m89wppy/BlueOS
 * Reusing this code (as it is, changed or renamed)? Keep this notice, copy NOTICE and say
 * "based on BlueOS by m89wppy" with the link in your project's description. See LICENSE.
 */

package com.android.quickstep.util;

import android.animation.ValueAnimator;
import android.graphics.RenderEffect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.WindowManager;
import android.view.animation.Interpolator;

import com.android.launcher3.Launcher;
import com.android.launcher3.LauncherState;
import com.android.launcher3.R;
import com.android.launcher3.views.FloatingIconView;
import com.android.systemui.shared.system.BlurUtils;

import java.util.ArrayList;
import java.util.List;

/** One instance per fullscreen icon transition. All callbacks run on Launcher's UI thread. */
public final class BlueOSAppMotion {
    private static final float[][] NO_REGIONS = new float[0][];
    private static final float[] BLACK = new float[] {0, 0, 0};

    private static final BlueOSMotionFrame LAST = new BlueOSMotionFrame();
    private static long sLastMs;
    private static int sLastTask = -1, sLastDisplay = -1, sLastStyle;
    private static boolean sLastOpen;
    private static float sDx, sDy, sDw, sDh, sDepthVelocity;
    private static float sLastDepth;
    private static long sLastDepthMs;
    private static int sBackdropGen;
    private static boolean sBackdropAllApps;

    public final BlueOSMotionFrame frame = new BlueOSMotionFrame();
    public final long duration;
    private final int mStyle, mTask, mDisplay, mMaxBlur;
    private int mBackdropGen;
    private boolean mBlurAllApps;
    private final float mDensity;
    private final boolean mOpening;
    private final RectF mIcon, mWindow;
    private final float mRadius;
    private final View mRoot;
    private final float[][] mBands = new float[4][14];
    private final int[] mOffset = new int[2];
    private final List<View> mBlurredViews = new ArrayList<>(3);
    private SurfaceControl mLayer;
    private BlueOSIosMotion.Session mIosSession;
    private boolean mInitialized, mHasBands, mFinished;
    private int mLastViewBlurPx = -1;
    private float mVx, mVy, mVz, mOffsetProgress, mDepthDelta, mAlphaDelta, mGlyphDelta;
    private float mLeft, mRight, mTop, mBottom, mRadiusDelta;
    private float mGestureVxPxPerSec, mGestureVyPxPerSec;

    public BlueOSAppMotion(View root, int task, BlueOSAnimProfile profile, RectF icon,
            RectF window, float radius, boolean opening, boolean gesture) {
        mRoot = root;
        mStyle = profile.id;
        mTask = task;
        mDisplay = root.getDisplay() == null ? -1 : root.getDisplay().getDisplayId();
        mDensity = root.getResources().getDisplayMetrics().density;
        mIcon = new RectF(icon);
        mWindow = new RectF(window);
        mRadius = radius;
        mOpening = opening;
        frame.fromGesture = gesture;
        duration = opening ? profile.scaledOpenDuration(root.getContext())
                : profile.scaledRevealDuration(root.getContext());
        WindowManager wm = root.getContext().getSystemService(WindowManager.class);
        mMaxBlur = BlurUtils.supportsBlursOnWindows() && wm != null
                && wm.isCrossWindowBlurEnabled() && BlueOSAnimProfile.isBlurEnabled(root.getContext())
                ? root.getResources().getDimensionPixelSize(R.dimen.max_depth_blur_radius_enhanced)
                : 0;
        root.getLocationOnScreen(mOffset);
        if (mStyle == BlueOSAnimProfile.STYLE_IOS && mMaxBlur > 0) {
            collectBlurTargets();
        }
    }

    private void collectBlurTargets() {
        try {
            Launcher launcher = Launcher.getLauncher(mRoot.getContext());
            if (launcher == null) return;
            mBlurAllApps = launcher.isInState(LauncherState.ALL_APPS);
            if (mBlurAllApps) {
                View apps = launcher.getAppsView();
                if (apps != null) mBlurredViews.add(apps);
            } else {
                View ws = launcher.getWorkspace();
                View hs = launcher.getHotseat();
                if (ws != null) mBlurredViews.add(ws);
                if (hs != null) mBlurredViews.add(hs);
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean supports(BlueOSAnimProfile profile) {
        return profile != null && (profile.id == BlueOSAnimProfile.STYLE_ONE_UI
                || profile.id == BlueOSAnimProfile.STYLE_IOS) && ValueAnimator.areAnimatorsEnabled();
    }

    private static void sampleOneUi(float t, boolean opening, RectF icon,
            RectF window, float radius, BlueOSMotionFrame result) {
        BlueOSOneUiMotion.sample(t, opening, icon, window, radius, result);
    }

    public static Interpolator channel(int style, boolean opening, boolean wallpaper) {
        if (style == BlueOSAnimProfile.STYLE_IOS) {
            return t -> {
                float d = BlueOSIosMotion.sampleDepth(t, opening);
                return unit(opening ? d : 1f - d);
            };
        }
        final RectF icon = new RectF(0, 0, 49, 49);
        final RectF window = new RectF(0, 0, 360, 800);
        final BlueOSMotionFrame result = new BlueOSMotionFrame();
        return t -> {
            sampleOneUi(t, opening, icon, window, 18.4f, result);
            float f = wallpaper ? (result.wallpaperScale - 1f) / .028f
                    : (1f - result.homeScale) / .036f;
            return unit(opening ? f : 1f - f);
        };
    }

    private static float unit(float x) { return Math.min(1f, Math.max(0f, x)); }

    void setVelocity(float vxPxPerMs, float vyPxPerMs) {
        if (!frame.fromGesture) return;
        if (mStyle == BlueOSAnimProfile.STYLE_IOS) {
            float capX = 2.8f * Math.max(1f, mWindow.width());
            float capY = 3.5f * Math.max(1f, mWindow.height());
            mGestureVxPxPerSec = Math.max(-capX, Math.min(capX, vxPxPerMs * 1000f));
            mGestureVyPxPerSec = Math.max(-capY, Math.min(capY, vyPxPerMs * 1000f));
            return;
        }
        float cap = .004f * mWindow.width();
        mVx = Math.max(-cap, Math.min(cap, vxPxPerMs));
        mVy = Math.max(-cap, Math.min(cap, vyPxPerMs));
    }

    private void beginIos(long now) {
        mInitialized = true;
        boolean sameTaskInterrupt = mTask >= 0 && mTask == sLastTask && mDisplay == sLastDisplay
                && sLastOpen != mOpening && sLastStyle == mStyle
                && (now - sLastMs) <= 300 && !LAST.bounds.isEmpty();
        boolean freshBackdrop = mDisplay == sLastDisplay && sLastStyle == mStyle
                && (now - sLastDepthMs) <= 320;

        RectF initBounds;
        float vx, vy, vw, vh;
        float startRadius = mRadius;
        float initDepth;
        float initDepthVel;

        if (sameTaskInterrupt && !frame.fromGesture) {
            initBounds = new RectF(LAST.bounds);
            vx = sDx;
            vy = sDy;
            vw = sDw;
            vh = sDh;
            startRadius = LAST.radius;
            initDepth = LAST.depth;
            initDepthVel = sDepthVelocity;
        } else if (mOpening) {
            initBounds = new RectF(mIcon);
            vx = vy = vw = vh = 0f;
            initDepth = freshBackdrop ? unit(sLastDepth) : 0f;
            initDepthVel = freshBackdrop ? sDepthVelocity : 0f;
        } else {
            initBounds = new RectF(mWindow);
            vx = mGestureVxPxPerSec;
            vy = mGestureVyPxPerSec;
            vw = vh = 0f;
            initDepth = freshBackdrop ? Math.max(0.75f, unit(sLastDepth)) : 1f;
            initDepthVel = freshBackdrop ? sDepthVelocity : 0f;
        }

        float screenRadius = frame.fromGesture
                ? com.android.systemui.shared.system.QuickStepContract.getWindowCornerRadius(
                        mRoot.getContext())
                : mRadius;
        mIosSession = new BlueOSIosMotion.Session(
                mOpening, frame.fromGesture, mIcon, mWindow,
                screenRadius, startRadius,
                initBounds, vx, vy, vw, vh,
                initDepth, initDepthVel,
                sameTaskInterrupt && !frame.fromGesture);
    }

    private void beginOneUi(long now) {
        mInitialized = true;
        if (mTask < 0 || mTask != sLastTask || mDisplay != sLastDisplay || sLastOpen == mOpening
                || sLastStyle != mStyle || now - sLastMs > 115 || LAST.bounds.isEmpty()) return;
        if (!frame.fromGesture) {
            float lo = 0f, hi = 1f;
            for (int i = 0; i < 10; i++) {
                float mid = (lo + hi) * .5f;
                sampleOneUi(mid, mOpening, mIcon, mWindow, mRadius, frame);
                if ((frame.bounds.width() < LAST.bounds.width()) == mOpening) lo = mid;
                else hi = mid;
            }
            mOffsetProgress = (lo + hi) * .5f;
            sampleOneUi(mOffsetProgress, mOpening, mIcon, mWindow, mRadius, frame);
            mLeft = LAST.bounds.left - frame.bounds.left;
            mTop = LAST.bounds.top - frame.bounds.top;
            mRight = LAST.bounds.right - frame.bounds.right;
            mBottom = LAST.bounds.bottom - frame.bounds.bottom;
            mVx = sDx;
            mVy = sDy;
            mRadiusDelta = LAST.radius - frame.radius;
        } else {
            sampleOneUi(0f, mOpening, mIcon, mWindow, mRadius, frame);
        }
        mAlphaDelta = LAST.reveal - frame.reveal;
        mGlyphDelta = LAST.glyphFade - frame.glyphFade;
        mDepthDelta = LAST.depth - frame.depth;
        mVz = sDepthVelocity;
    }

    public BlueOSMotionFrame update(float fraction) {
        long now = SystemClock.uptimeMillis();
        float t = unit(fraction);
        if (mStyle == BlueOSAnimProfile.STYLE_IOS) {
            if (!mInitialized) beginIos(now);
            mIosSession.evaluate(t, frame);
            LAST.bounds.set(frame.bounds);
            LAST.radius = frame.radius;
            LAST.depth = frame.depth;
            LAST.reveal = frame.reveal;
            LAST.glyphFade = frame.glyphFade;
            sDx = mIosSession.cx.velocity;
            sDy = mIosSession.cy.velocity;
            sDw = mIosSession.w.velocity;
            sDh = mIosSession.h.velocity;
            sDepthVelocity = mIosSession.depth.velocity;
            sLastDepth = frame.depth;
            sLastDepthMs = now;
            sLastTask = t >= 1f ? -1 : mTask;
            sLastDisplay = mDisplay;
            sLastOpen = mOpening;
            sLastStyle = mStyle;
            sLastMs = now;
            return frame;
        }

        if (!mInitialized) beginOneUi(now);
        float phase = Math.min(1f, mOffsetProgress + t);
        sampleOneUi(phase, mOpening, mIcon, mWindow, mRadius, frame);
        RectF r = frame.bounds;
        if (t < .4f) {
            float u = t / .4f, g = (1f - u) * (1f - u);
            float a = g * (1f + 2f * u), b = g * u * .4f * duration;
            r.left += a * mLeft;
            r.top += a * mTop;
            r.right += a * mRight;
            r.bottom += a * mBottom;
            r.offset(b * mVx, b * mVy);
            frame.radius = Math.max(0f, frame.radius + a * mRadiusDelta);
            frame.reveal = unit(frame.reveal + a * mAlphaDelta);
            frame.glyphFade = unit(frame.glyphFade + a * mGlyphDelta);
            frame.depth = unit(frame.depth + a * mDepthDelta + b * mVz);
        }
        if (t >= 1f) {
            r.set(mOpening ? mWindow : mIcon);
            frame.navAlpha = 1f;
        }
        long dt = now - sLastMs;
        if (mTask == sLastTask && dt > 0 && dt < 80) {
            float limit = mWindow.width() * .004f;
            sDx = Math.max(-limit, Math.min(limit, (r.centerX() - LAST.bounds.centerX()) / dt));
            sDy = Math.max(-limit, Math.min(limit, (r.centerY() - LAST.bounds.centerY()) / dt));
            sDepthVelocity = (frame.depth - LAST.depth) / dt;
        } else {
            sDx = sDy = sDepthVelocity = 0f;
        }
        LAST.bounds.set(r);
        LAST.radius = frame.radius;
        LAST.depth = frame.depth;
        LAST.reveal = frame.reveal;
        LAST.glyphFade = frame.glyphFade;
        sLastDepth = frame.depth;
        sLastDepthMs = now;
        sLastTask = t >= 1f ? -1 : mTask;
        sLastDisplay = mDisplay;
        sLastOpen = mOpening;
        sLastStyle = mStyle;
        sLastMs = now;
        return frame;
    }

    public void drawIcon(FloatingIconView view, RectF localBounds, float progress) {
        if (mStyle == BlueOSAnimProfile.STYLE_IOS) {
            float alpha = unit((1f - frame.reveal) * 6f);
            float glyphAlpha = mOpening
                    ? unit(1f - frame.glyphFade)
                    : unit(1f - frame.glyphFade * 0.85f);
            view.setBlueOSLaunchLayers(glyphAlpha, frame.foregroundScale, 0.5f);
            float shapeStart = mOpening ? 0f : 0.24f;
            view.update(alpha, localBounds, progress, shapeStart, frame.radius, mOpening);
            return;
        }
        float alpha = unit((1f - frame.reveal) * 10f);
        float glyphAlpha = unit((1f - frame.glyphFade) / Math.max(.001f, 1f - frame.reveal));
        view.setBlueOSLaunchLayers(glyphAlpha, frame.foregroundScale, 0.5f);
        view.update(alpha, localBounds, progress, mOpening ? 0f : .54f, frame.radius, mOpening);
    }

    private static void band(float[] values, int radius, float left, float top,
            float right, float bottom) {
        values[0] = radius;
        values[1] = 1f;
        values[2] = left;
        values[3] = top;
        values[4] = right;
        values[5] = bottom;
    }

    private void applyViewBlur(int blurPx) {
        if (mBlurredViews.isEmpty()) return;
        if (mBackdropGen == 0) {
            mBackdropGen = ++sBackdropGen;
            sBackdropAllApps = mBlurAllApps;
        }
        if (mBackdropGen != sBackdropGen) return;
        if (blurPx == mLastViewBlurPx) return;
        mLastViewBlurPx = blurPx;
        RenderEffect effect = blurPx >= 1
                ? RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                : null;
        for (int i = 0; i < mBlurredViews.size(); i++) {
            mBlurredViews.get(i).setRenderEffect(effect);
        }
    }

    public void backdrop(SurfaceTransaction tx) {
        if (mMaxBlur <= 0 || mFinished) return;
        if (mStyle == BlueOSAnimProfile.STYLE_IOS) {
            int wallRadius = Math.round(mMaxBlur * 1.55f * frame.depth);
            int viewRadius = Math.round(mDensity * 18f * frame.depth);
            applyViewBlur(viewRadius);
            if (mLayer == null) {
                if (wallRadius == 0) return;
                ViewRootImpl root = mRoot.getViewRootImpl();
                SurfaceControl parent = root == null ? null : root.getSurfaceControl();
                if (parent == null || !parent.isValid()) return;
                mLayer = new SurfaceControl.Builder().setName("BlueOS iOS wallpaper backdrop")
                        .setParent(parent).setEffectLayer().setHidden(true).setOpaque(false).build();
                tx.forSurface(mLayer).setLayer(-1).setColor(BLACK).setShow();
            }
            if (!mLayer.isValid()) return;
            SurfaceControl.Transaction t = tx.getTransaction();
            t.setAlpha(mLayer, 0.16f * frame.depth);
            t.setBackgroundBlurRadius(mLayer, wallRadius);
            return;
        }

        int radius = Math.round(mMaxBlur * frame.depth);
        if (mLayer == null) {
            if (radius == 0) return;
            ViewRootImpl root = mRoot.getViewRootImpl();
            SurfaceControl parent = root == null ? null : root.getSurfaceControl();
            if (parent == null || !parent.isValid()) return;
            mLayer = new SurfaceControl.Builder().setName("BlueOS icon backdrop")
                    .setParent(parent).setEffectLayer().setHidden(true).setOpaque(false).build();
            tx.forSurface(mLayer).setLayer(1000).setColor(BLACK).setShow();
        }
        if (!mLayer.isValid()) return;
        SurfaceControl.Transaction t = tx.getTransaction();
        boolean bands = frame.reveal < .999f && radius > 0;
        t.setAlpha(mLayer, .18f * frame.depth);
        if (bands) {
            float w = mRoot.getWidth(), h = mRoot.getHeight();
            RectF r = frame.bounds;
            float left = Math.max(0f, Math.min(w, r.left - mOffset[0]));
            float top = Math.max(0f, Math.min(h, r.top - mOffset[1]));
            float right = Math.max(left, Math.min(w, r.right - mOffset[0]));
            float bottom = Math.max(top, Math.min(h, r.bottom - mOffset[1]));
            band(mBands[0], radius, 0, 0, w, top);
            band(mBands[1], radius, 0, bottom, w, h);
            band(mBands[2], radius, 0, top, left, bottom);
            band(mBands[3], radius, right, top, w, bottom);
            t.setBackgroundBlurRadius(mLayer, 0).setBlurRegions(mLayer, mBands);
        } else {
            if (mHasBands) t.setBlurRegions(mLayer, NO_REGIONS);
            t.setBackgroundBlurRadius(mLayer, radius);
        }
        mHasBands = bands;
    }

    public void finish() {
        if (mFinished) return;
        mFinished = true;
        if (mBackdropGen != 0 && (mBackdropGen == sBackdropGen || mBlurAllApps != sBackdropAllApps)
                && !mBlurredViews.isEmpty()) {
            for (int i = 0; i < mBlurredViews.size(); i++) {
                mBlurredViews.get(i).setRenderEffect(null);
            }
        }
        mBlurredViews.clear();
        mLastViewBlurPx = -1;
        if (mLayer != null && mLayer.isValid()) {
            SurfaceTransaction tx = new SurfaceTransaction();
            tx.forSurface(mLayer).setRemove();
            if (mRoot.isAttachedToWindow()) new SurfaceTransactionApplier(mRoot).scheduleApply(tx);
            else tx.getTransaction().apply();
        }
        mLayer = null;
    }
}
