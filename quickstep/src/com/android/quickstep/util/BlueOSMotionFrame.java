/*
 * SPDX-FileCopyrightText: 2026 m89wppy (BlueOS)
 * SPDX-License-Identifier: Apache-2.0
 *
 * Part of BlueOS by m89wppy: https://github.com/m89wppy/BlueOS
 * Reusing this code (as it is, changed or renamed)? Keep this notice, copy NOTICE and say
 * "based on BlueOS by m89wppy" with the link in your project's description. See LICENSE.
 */

package com.android.quickstep.util;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;

/** Reusable, launcher-space output shared by the two icon transitions. */
public final class BlueOSMotionFrame {
    public final RectF bounds = new RectF();
    public float radius, reveal, glyphFade, depth, homeScale, contentAnchorY;
    public float foregroundScale = 1f, wallpaperScale = 1f, navAlpha = 1f;
    public boolean fromGesture;
    final float[] channels = new float[9];

    // Cover the mask without stretching. SurfaceControl takes an unscaled crop and radius.
    public float mapWindow(RectF buffer, RectF mask, Matrix matrix, Rect crop) {
        float scale = Math.max(.001f, Math.max(mask.width() / Math.max(1f, buffer.width()),
                mask.height() / Math.max(1f, buffer.height())));
        float width = Math.min(buffer.width(), mask.width() / scale);
        float height = Math.min(buffer.height(), mask.height() / scale);
        float left = buffer.centerX() - width * .5f;
        float top = buffer.top + (buffer.height() - height) * contentAnchorY;
        crop.set(Math.round(left), Math.round(top), Math.round(left + width),
                Math.round(top + height));
        matrix.setScale(scale, scale);
        matrix.postTranslate(mask.left - left * scale, mask.top - top * scale);
        return scale;
    }
}
