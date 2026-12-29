/*
 * Copyright (C) 2022 The Android Open Source Project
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
package com.android.launcher3.icons;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.database.ContentObserver;
import android.graphics.drawable.Drawable;
import com.android.launcher3.LauncherAppState;
import com.android.launcher3.LauncherPrefs;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;

import com.android.launcher3.R;
import com.android.launcher3.config.FeatureFlags;
import com.android.launcher3.dagger.ApplicationContext;
import com.android.launcher3.dagger.LauncherAppSingleton;
import com.android.launcher3.graphics.ThemeManager;

import org.xmlpull.v1.XmlPullParser;

import java.util.Collections;
import java.util.Map;

import javax.inject.Inject;

/**
 * Extension of {@link IconProvider} with support for overriding theme icons
 */
@LauncherAppSingleton
public class LauncherIconProvider extends IconProvider {

    private static final String TAG_ICON = "icon";
    private static final String ATTR_PACKAGE = "package";
    private static final String ATTR_DRAWABLE = "drawable";

    private static final String TAG = "LIconProvider";
    private static final Map<String, ThemeData> DISABLED_MAP = Collections.emptyMap();

    private Map<String, ThemeData> mThemedIconMap;

    protected final ThemeManager mThemeManager;

    private final ContentObserver mThemeEngineObserver;

    @Inject
    public LauncherIconProvider(
            @ApplicationContext Context context,
            ThemeManager themeManager) {
        super(context);
        mThemeManager = themeManager;
        mThemedIconMap = FeatureFlags.USE_LOCAL_ICON_OVERRIDES.get() ? null : DISABLED_MAP;

        // Sync initial ThemeStore icon pack selection if present
        String initialStorePack = IconPackManager.getThemeStoreIconPack(mContext);
        if (initialStorePack != null
                && !TextUtils.equals(initialStorePack, LauncherPrefs.ICON_PACK.get(mContext))) {
            LauncherPrefs.get(mContext).put(LauncherPrefs.ICON_PACK, initialStorePack);
        }

        Handler mainHandler = new Handler(Looper.getMainLooper());
        mThemeEngineObserver = new ContentObserver(mainHandler) {
            @Override
            public void onChange(boolean selfChange) {
                String storePack = IconPackManager.getThemeStoreIconPack(mContext);
                if (storePack == null) return;
                String current = LauncherPrefs.ICON_PACK.get(mContext);
                if (!TextUtils.equals(storePack, current)) {
                    LauncherPrefs.get(mContext).put(LauncherPrefs.ICON_PACK, storePack);
                    IconPackManager.clearCache();
                    updateSystemState();
                    try {
                        LauncherAppState app = LauncherAppState.getInstance(mContext);
                        if (app != null && app.getModel() != null) {
                            app.getModel().forceReload("ThemeStoreIconPack");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Failed reloading model after ThemeStore icon pack change", t);
                    }
                }
            }
        };
        try {
            mContext.getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor("theme_engine_data"),
                    false,
                    mThemeEngineObserver);
        } catch (Throwable t) {
            Log.w(TAG, "Failed registering theme_engine_data observer", t);
        }
    }

    @Override
    protected ThemeData getThemeDataForPackage(String packageName) {
        return getThemedIconMap().get(packageName);
    }

    @Override
    public void updateSystemState() {
        super.updateSystemState();
        mSystemState = mSystemState.withTheme(
                mThemeManager.getIconState().getThemeCode(),
                mThemeManager.getIconState().isCircle())
                .withAdditionalValues(Build.VERSION.INCREMENTAL + ":" + IconPackManager.getActiveIconPack(mContext));
    }

    @Override
    public Drawable getIcon(ComponentInfo info) {
        return getIcon(info, mContext.getResources().getDisplayMetrics().densityDpi);
    }

    @Override
    public Drawable getIcon(ComponentInfo info, int iconDpi) {
        if (info != null) {
            Drawable packIcon = IconPackManager.getIconForComponent(
                    mContext, new ComponentName(info.packageName, info.name), iconDpi);
            if (packIcon != null) return packIcon;
        }
        return super.getIcon(info, iconDpi);
    }

    private Map<String, ThemeData> getThemedIconMap() {
        if (mThemedIconMap != null) {
            return mThemedIconMap;
        }
        ArrayMap<String, ThemeData> map = new ArrayMap<>();
        Resources res = mContext.getResources();
        try (XmlResourceParser parser = res.getXml(R.xml.grayscale_icon_map)) {
            final int depth = parser.getDepth();
            int type;
            while ((type = parser.next()) != XmlPullParser.START_TAG
                    && type != XmlPullParser.END_DOCUMENT);

            while (((type = parser.next()) != XmlPullParser.END_TAG
                    || parser.getDepth() > depth) && type != XmlPullParser.END_DOCUMENT) {
                if (type != XmlPullParser.START_TAG) {
                    continue;
                }
                if (TAG_ICON.equals(parser.getName())) {
                    String pkg = parser.getAttributeValue(null, ATTR_PACKAGE);
                    int iconId = parser.getAttributeResourceValue(null, ATTR_DRAWABLE, 0);
                    if (iconId != 0 && !TextUtils.isEmpty(pkg)) {
                        map.put(pkg, new ThemeData(res, iconId));
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Unable to parse icon map", e);
        }
        mThemedIconMap = map;
        return mThemedIconMap;
    }
}
