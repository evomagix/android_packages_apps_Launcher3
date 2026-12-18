package com.android.launcher3.icons

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Log
import com.android.launcher3.LauncherPrefs
import org.xmlpull.v1.XmlPullParser

object IconPackManager {
    private const val TAG = "IconPackManager"
    private val THEME_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.gau.go.launcherex.theme",
        "com.anddoes.launcher.THEME",
        "ginlemon.smartlauncher.THEMES"
    )
    private var cachedPackPkg: String = ""
    private var cachedPackRes: Resources? = null
    private var componentMap: Map<String, String> = emptyMap()

    @JvmStatic
    fun getInstalledIconPacks(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val found = LinkedHashMap<String, String>()
        for (action in THEME_ACTIONS) {
            val list = runCatching {
                pm.queryIntentActivities(Intent(action), PackageManager.ResolveInfoFlags.of(0))
            }.getOrDefault(emptyList())
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (!found.containsKey(pkg)) {
                    found[pkg] = ri.loadLabel(pm)?.toString() ?: pkg
                }
            }
        }
        return found.entries.map { it.key to it.value }.sortedBy { it.second.lowercase() }
    }

    @Synchronized
    private fun ensureLoaded(context: Context, packPkg: String) {
        if (packPkg == cachedPackPkg) return
        cachedPackPkg = packPkg
        cachedPackRes = null
        componentMap = emptyMap()
        if (packPkg.isBlank()) return
        try {
            val res = context.packageManager.getResourcesForApplication(packPkg)
            cachedPackRes = res
            val map = HashMap<String, String>()
            val xmlId = res.getIdentifier("appfilter", "xml", packPkg)
            if (xmlId != 0) {
                res.getXml(xmlId).use { parser ->
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && parser.name == "item") {
                            val comp = parser.getAttributeValue(null, "component")
                            val drawable = parser.getAttributeValue(null, "drawable")
                            if (!comp.isNullOrBlank() && !drawable.isNullOrBlank()) map[comp] = drawable
                        }
                        event = parser.next()
                    }
                }
            }
            componentMap = map
        } catch (e: Exception) {
            Log.w(TAG, "Failed loading icon pack $packPkg", e)
        }
    }

    @JvmStatic
    fun getIconForComponent(context: Context, componentName: ComponentName?, densityDpi: Int): Drawable? {
        if (componentName == null) return null
        val packPkg = LauncherPrefs.ICON_PACK.get(context)
        if (packPkg.isBlank()) return null
        ensureLoaded(context, packPkg)
        val res = cachedPackRes ?: return null
        val drawableName = componentMap["ComponentInfo{${componentName.packageName}/${componentName.className}}"] ?: return null
        val resId = res.getIdentifier(drawableName, "drawable", packPkg)
        return if (resId != 0) runCatching { res.getDrawableForDensity(resId, densityDpi, null) }.getOrNull() else null
    }
}
