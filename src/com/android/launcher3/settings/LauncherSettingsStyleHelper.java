/*
 * Copyright (C) 2026 CustomOS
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

package com.android.launcher3.settings;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.CollapsingToolbarLayout;

import java.util.Locale;

/**
 * Synchronizes Launcher3 Settings appearance with CustomOS System Settings:
 * - Settings icon style (Settings.System.custom_settings_vivid_icons):
 *     0 = Stock, 1 = Circle Vivid, 2 = Monet Rounded Square, 3 = Pastel Circle
 * - Project Elixir warm pastel vs dynamic Monet pastel (Settings.System.custom_elixir_pastel_warm)
 * - Settings home style (Settings.System.mist_settings_home_style: 2 = Elixir Pastel)
 * - Pure AMOLED black dark mode (Settings.Secure.custom_monet_amoled_black / custom_amoled_black)
 */
public final class LauncherSettingsStyleHelper {

    public static final String KEY_ICON_STYLE = "custom_settings_vivid_icons";
    public static final String KEY_PASTEL_WARM = "custom_elixir_pastel_warm";
    public static final String KEY_HOME_STYLE = "mist_settings_home_style";
    public static final String KEY_MONET_AMOLED = "custom_monet_amoled_black";
    public static final String KEY_AMOLED = "custom_amoled_black";

    public static final int ICON_STOCK = 0;
    public static final int ICON_CIRCLE_VIVID = 1;
    public static final int ICON_ROUNDED_SQUARE = 2;
    public static final int ICON_CIRCLE_PASTEL = 3;

    public static final int HOME_STYLE_ELIXIR = 2;

    private static final int COLOR_BLUE = 0xFF1A73E8;
    private static final int COLOR_ORANGE = 0xFFFB8C00;
    private static final int COLOR_MAGENTA = 0xFFE91E63;
    private static final int COLOR_AMBER = 0xFFF9AB00;
    private static final int COLOR_GREEN = 0xFF34A853;
    private static final int COLOR_PURPLE = 0xFF9334E6;
    private static final int COLOR_CYAN = 0xFF00ACC1;
    private static final int COLOR_RED = 0xFFEA4335;

    private static final int[] VIVID_PALETTE = new int[] {
            COLOR_BLUE, COLOR_ORANGE, COLOR_MAGENTA, COLOR_AMBER,
            COLOR_GREEN, COLOR_PURPLE, COLOR_CYAN, COLOR_RED
    };

    private LauncherSettingsStyleHelper() {
    }

    public static Uri[] observedSystemUris() {
        return new Uri[] {
                Settings.System.getUriFor(KEY_ICON_STYLE),
                Settings.System.getUriFor(KEY_PASTEL_WARM),
                Settings.System.getUriFor(KEY_HOME_STYLE),
        };
    }

    public static Uri[] observedSecureUris() {
        return new Uri[] {
                Settings.Secure.getUriFor(KEY_MONET_AMOLED),
                Settings.Secure.getUriFor(KEY_AMOLED),
        };
    }

    public static boolean isDark(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean isAmoledBlack(Context context) {
        if (!isDark(context)) return false;
        return Settings.Secure.getIntForUser(
                context.getContentResolver(), KEY_MONET_AMOLED, 0, UserHandle.USER_CURRENT) == 1
                || Settings.Secure.getIntForUser(
                        context.getContentResolver(), KEY_AMOLED, 0, UserHandle.USER_CURRENT) == 1;
    }

    public static int getHomeStyle(Context context) {
        return Settings.System.getIntForUser(
                context.getContentResolver(), KEY_HOME_STYLE, 0, UserHandle.USER_CURRENT);
    }

    public static boolean isWarmPastel(Context context) {
        return Settings.System.getIntForUser(
                context.getContentResolver(), KEY_PASTEL_WARM, 1, UserHandle.USER_CURRENT) != 0;
    }

    public static int getIconStyle(Context context) {
        int val = Settings.System.getIntForUser(
                context.getContentResolver(), KEY_ICON_STYLE, ICON_STOCK, UserHandle.USER_CURRENT);
        return (val < ICON_STOCK || val > ICON_CIRCLE_PASTEL) ? ICON_STOCK : val;
    }

    public static final class Palette {
        @ColorInt public final int bg;
        @ColorInt public final int card;
        @ColorInt public final int pill;
        @ColorInt public final int pillAlt1;
        @ColorInt public final int pillAlt2;
        @ColorInt public final int pillText;
        @ColorInt public final int accent;
        public final boolean useCustomCardSurface;

        Palette(int bg, int card, int pill, int pillAlt1, int pillAlt2,
                int pillText, int accent, boolean useCustomCardSurface) {
            this.bg = bg;
            this.card = card;
            this.pill = pill;
            this.pillAlt1 = pillAlt1;
            this.pillAlt2 = pillAlt2;
            this.pillText = pillText;
            this.accent = accent;
            this.useCustomCardSurface = useCustomCardSurface;
        }

        public int pastelBadgeForIndex(int index) {
            switch (Math.abs(index) % 3) {
                case 0: return pillAlt1;
                case 1: return pill;
                default: return pillAlt2;
            }
        }
    }

    public static Palette resolvePalette(Context context) {
        final boolean dark = isDark(context);
        final boolean amoled = isAmoledBlack(context);
        final boolean elixirHome = getHomeStyle(context) == HOME_STYLE_ELIXIR;
        final boolean warm = isWarmPastel(context);

        final int pastelBg;
        final int pastelCard;
        final int pill;
        final int pillAlt1;
        final int pillAlt2;
        final int pillText;
        final int accent;

        if (warm) {
            if (!dark) {
                pastelBg = 0xFFF7EFE3;
                pastelCard = 0xFFFFFCF7;
                pill = 0xFFF7DCB0;
                pillAlt1 = 0xFFF2DEC2;
                pillAlt2 = 0xFFF7D7CA;
                pillText = 0xFF422C0A;
                accent = 0xFF835B23;
            } else {
                pastelBg = 0xFF16130F;
                pastelCard = 0xFF221D17;
                pill = 0xFF543F20;
                pillAlt1 = 0xFF433626;
                pillAlt2 = 0xFF4D3430;
                pillText = 0xFFFCE2BA;
                accent = 0xFFE6BA7A;
            }
        } else {
            int a1_100 = context.getColor(android.R.color.system_accent1_100);
            int a1_200 = context.getColor(android.R.color.system_accent1_200);
            int a1_600 = context.getColor(android.R.color.system_accent1_600);
            int a1_700 = context.getColor(android.R.color.system_accent1_700);
            int a1_800 = context.getColor(android.R.color.system_accent1_800);
            int a2_100 = context.getColor(android.R.color.system_accent2_100);
            int a2_700 = context.getColor(android.R.color.system_accent2_700);
            int a3_100 = context.getColor(android.R.color.system_accent3_100);
            int a3_700 = context.getColor(android.R.color.system_accent3_700);
            int n1_50 = context.getColor(android.R.color.system_neutral1_50);
            int n1_800 = context.getColor(android.R.color.system_neutral1_800);
            int n1_900 = context.getColor(android.R.color.system_neutral1_900);

            if (!dark) {
                pastelBg = blend(n1_50, a1_100, 0.25f);
                pastelCard = Color.WHITE;
                pill = blend(a1_100, a1_200, 0.35f);
                pillAlt1 = blend(a2_100, Color.WHITE, 0.15f);
                pillAlt2 = blend(a3_100, Color.WHITE, 0.15f);
                pillText = a1_800;
                accent = a1_600;
            } else {
                pastelBg = blend(n1_900, a1_800, 0.14f);
                pastelCard = blend(n1_800, a1_800, 0.12f);
                pill = a1_700;
                pillAlt1 = a2_700;
                pillAlt2 = a3_700;
                pillText = a1_100;
                accent = a1_200;
            }
        }

        if (amoled) {
            return new Palette(Color.BLACK, 0xFF121212, pill, pillAlt1, pillAlt2,
                    pillText, accent, true);
        }
        if (elixirHome) {
            return new Palette(pastelBg, pastelCard, pill, pillAlt1, pillAlt2,
                    pillText, accent, true);
        }

        int defaultBg = context.getColor(
                com.android.settingslib.widget.theme.R.color
                        .settingslib_materialColorSurfaceContainer);
        int defaultCard = context.getColor(
                com.android.settingslib.widget.theme.R.color
                        .settingslib_materialColorSurfaceBright);
        return new Palette(defaultBg, defaultCard, pill, pillAlt1, pillAlt2,
                pillText, accent, false);
    }

    public static void applyActivitySurface(CollapsingToolbarBaseActivity activity) {
        Palette p = resolvePalette(activity);
        activity.getWindow().getDecorView().setBackgroundColor(p.bg);
        View contentParent = activity.findViewById(
                com.android.settingslib.collapsingtoolbar.R.id.content_parent);
        if (contentParent != null) {
            contentParent.setBackgroundColor(p.bg);
        }
        AppBarLayout appBar = activity.getAppBarLayout();
        if (appBar != null) {
            appBar.setBackgroundColor(p.bg);
        }
        CollapsingToolbarLayout collapsing = activity.getCollapsingToolbarLayout();
        if (collapsing != null) {
            collapsing.setContentScrimColor(p.bg);
            collapsing.setBackgroundColor(p.bg);
        }
    }

    public static void applyPreferenceIcons(Context context, PreferenceGroup root) {
        final int style = getIconStyle(context);
        final Palette palette = resolvePalette(context);
        final int stockTint = resolveAttrColor(context, android.R.attr.colorControlNormal,
                isDark(context) ? 0xFFE6E1E5 : 0xFF49454F);
        applyGroupIconsRecursive(context, root, style, palette, stockTint, new int[] { 0 });
    }

    private static void applyGroupIconsRecursive(
            Context context,
            PreferenceGroup group,
            int style,
            Palette palette,
            @ColorInt int stockTint,
            int[] counter) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference pref = group.getPreference(i);
            if (pref instanceof PreferenceCategory subGroup) {
                applyGroupIconsRecursive(context, subGroup, style, palette, stockTint, counter);
                continue;
            }
            if (pref instanceof PreferenceGroup subGroup
                    && !(pref instanceof PreferenceScreen)) {
                applyGroupIconsRecursive(context, subGroup, style, palette, stockTint, counter);
                continue;
            }

            int idx = counter[0]++;
            Drawable current = pref.getIcon();
            if (current == null) continue;

            Drawable raw = current instanceof StyledIconDrawable styled
                    ? styled.getOriginalDrawable()
                    : current;

            if (style == ICON_STOCK) {
                Drawable clean = raw.getConstantState() != null
                        ? raw.getConstantState().newDrawable(context.getResources()).mutate()
                        : raw.mutate();
                clean.setTint(stockTint);
                pref.setIcon(clean);
                continue;
            }

            int bg;
            int fg;
            boolean roundedSquare = false;
            if (style == ICON_ROUNDED_SQUARE) {
                int[] pair = monetSquareColors(context, pref.getKey(), idx);
                bg = pair[0];
                fg = pair[1];
                roundedSquare = true;
            } else if (style == ICON_CIRCLE_PASTEL) {
                bg = palette.pastelBadgeForIndex(idx);
                fg = palette.pillText;
            } else {
                bg = vividColorForKey(pref.getKey(), idx);
                fg = Color.WHITE;
            }

            if (current instanceof StyledIconDrawable styled && styled.matches(style, bg, fg)) {
                continue;
            }

            pref.setIcon(new StyledIconDrawable(context, raw, style, bg, fg, roundedSquare));
        }
    }

    /**
     * Tints Expressive rounded preference cards and category headers when Elixir Pastel or
     * AMOLED Black surface mode is active, and restores native Expressive styling otherwise.
     */
    public static void applyRecyclerItemStyle(Context context, RecyclerView listView, View child) {
        Palette p = resolvePalette(context);
        Drawable bg = child.getBackground();
        if (bg != null) {
            if (p.useCustomCardSurface) {
                bg.mutate().setTintList(ColorStateList.valueOf(p.card));
            } else {
                bg.mutate().setTintList(null);
            }
        }
        // Category headers have no card background and show a single title TextView.
        if (bg == null) {
            View titleView = child.findViewById(android.R.id.title);
            if (titleView instanceof TextView tv) {
                if (p.useCustomCardSurface) {
                    tv.setTextColor(p.accent);
                } else {
                    tv.setTextColor(context.getColor(
                            com.android.settingslib.widget.theme.R.color
                                    .settingslib_materialColorPrimary));
                }
            }
        }
    }

    public static void refreshRecyclerSurface(Context context, @Nullable RecyclerView listView) {
        if (listView == null) return;
        Palette p = resolvePalette(context);
        listView.setBackgroundColor(p.bg);
        for (int i = 0; i < listView.getChildCount(); i++) {
            applyRecyclerItemStyle(context, listView, listView.getChildAt(i));
        }
        if (listView.getAdapter() != null) {
            listView.getAdapter().notifyDataSetChanged();
        }
    }

    @ColorInt
    private static int vividColorForKey(@Nullable String key, int fallbackIndex) {
        if (key != null) {
            String k = key.toLowerCase(Locale.ROOT);
            if (k.contains("icon_pack") || k.contains("themed") || k.contains("palette")
                    || k.contains("scale")) {
                return COLOR_BLUE;
            }
            if (k.contains("lock") || k.contains("sleep") || k.contains("home")
                    || k.contains("hotseat") || k.contains("minus_one")) {
                return COLOR_ORANGE;
            }
            if (k.contains("gesture") || k.contains("swipe") || k.contains("quickspace")) {
                return COLOR_MAGENTA;
            }
            if (k.contains("notif") || k.contains("badging") || k.contains("suggest")) {
                return COLOR_AMBER;
            }
            if (k.contains("drawer") || k.contains("pinned") || k.contains("recents")
                    || k.contains("meminfo")) {
                return COLOR_GREEN;
            }
            if (k.contains("trust") || k.contains("privacy") || k.contains("blur")) {
                return COLOR_PURPLE;
            }
            if (k.contains("label") || k.contains("text") || k.contains("column")) {
                return COLOR_CYAN;
            }
            return VIVID_PALETTE[Math.abs(k.hashCode()) % VIVID_PALETTE.length];
        }
        return VIVID_PALETTE[Math.abs(fallbackIndex) % VIVID_PALETTE.length];
    }

    private static int[] monetSquareColors(Context context, @Nullable String key, int index) {
        boolean dark = isDark(context);
        int bucket = key != null ? Math.abs(key.hashCode()) % 3 : Math.abs(index) % 3;
        switch (bucket) {
            case 0:
                return dark
                        ? new int[] {
                                context.getColor(android.R.color.system_accent1_700),
                                context.getColor(android.R.color.system_accent1_100)
                        }
                        : new int[] {
                                context.getColor(android.R.color.system_accent1_100),
                                context.getColor(android.R.color.system_accent1_800)
                        };
            case 1:
                return dark
                        ? new int[] {
                                context.getColor(android.R.color.system_accent2_700),
                                context.getColor(android.R.color.system_accent2_100)
                        }
                        : new int[] {
                                context.getColor(android.R.color.system_accent2_100),
                                context.getColor(android.R.color.system_accent2_800)
                        };
            default:
                return dark
                        ? new int[] {
                                context.getColor(android.R.color.system_accent3_700),
                                context.getColor(android.R.color.system_accent3_100)
                        }
                        : new int[] {
                                context.getColor(android.R.color.system_accent3_100),
                                context.getColor(android.R.color.system_accent3_800)
                        };
        }
    }

    private static int resolveAttrColor(Context context, int attr, int fallback) {
        TypedValue tv = new TypedValue();
        if (context.getTheme().resolveAttribute(attr, tv, true)) {
            if (tv.resourceId != 0) {
                return context.getColor(tv.resourceId);
            }
            return tv.data;
        }
        return fallback;
    }

    private static int blend(@ColorInt int a, @ColorInt int b, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(a) * inv + Color.red(b) * ratio);
        int g = Math.round(Color.green(a) * inv + Color.green(b) * ratio);
        int bl = Math.round(Color.blue(a) * inv + Color.blue(b) * ratio);
        return Color.rgb(r, g, bl);
    }

    /** 40dp circular or 14dp rounded-square badge matching VividSettingsIcons.StyledIconDrawable. */
    public static final class StyledIconDrawable extends Drawable {

        private final Paint mBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRectF = new RectF();
        private final Drawable mOriginal;
        private final Drawable mInner;
        private final int mStyle;
        private final int mBgColor;
        private final int mFgColor;
        private final int mSizePx;
        private final int mIconPx;
        private final float mCornerRadiusPx;
        private final boolean mRoundedSquare;

        StyledIconDrawable(
                Context context,
                Drawable original,
                int style,
                @ColorInt int bgColor,
                @ColorInt int fgColor,
                boolean roundedSquare) {
            final float density = context.getResources().getDisplayMetrics().density;
            mOriginal = original;
            mStyle = style;
            mBgColor = bgColor;
            mFgColor = fgColor;
            mBgPaint.setColor(bgColor);
            mBgPaint.setStyle(Paint.Style.FILL);
            mSizePx = Math.round(40f * density);
            mIconPx = Math.round(20f * density);
            mCornerRadiusPx = 14f * density;
            mRoundedSquare = roundedSquare;

            Drawable copy = original.getConstantState() != null
                    ? original.getConstantState().newDrawable(context.getResources()).mutate()
                    : original.mutate();
            copy.setTint(fgColor);
            mInner = copy;
        }

        @NonNull
        public Drawable getOriginalDrawable() {
            return mOriginal;
        }

        public boolean matches(int style, @ColorInt int bgColor, @ColorInt int fgColor) {
            return mStyle == style && mBgColor == bgColor && mFgColor == fgColor;
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float minDim = Math.min(b.width(), b.height());
            if (mRoundedSquare) {
                float halfBox = minDim * 0.5f;
                mRectF.set(cx - halfBox, cy - halfBox, cx + halfBox, cy + halfBox);
                float corner = Math.min(mCornerRadiusPx, minDim * 0.35f);
                canvas.drawRoundRect(mRectF, corner, corner, mBgPaint);
            } else {
                canvas.drawCircle(cx, cy, minDim * 0.5f, mBgPaint);
            }

            int half = Math.round(Math.min(mIconPx, minDim * 0.525f) * 0.5f);
            mInner.setBounds(
                    Math.round(cx) - half,
                    Math.round(cy) - half,
                    Math.round(cx) + half,
                    Math.round(cy) + half);
            mInner.draw(canvas);
        }

        @Override
        public int getIntrinsicWidth() {
            return mSizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return mSizePx;
        }

        @Override
        public void setAlpha(int alpha) {
            mBgPaint.setAlpha(alpha);
            mInner.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            // Preserve styled container & glyph contrast.
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
