package com.android.launcher3.icons

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.Log
import com.android.launcher3.LauncherPrefs
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

object IconPackManager {
    private const val TAG = "IconPackManager"
    private val THEME_ACTIONS = listOf(
        "org.adw.launcher.THEMES",
        "com.novalauncher.THEME",
        "com.gau.go.launcherex.theme",
        "com.anddoes.launcher.THEME",
        "ginlemon.smartlauncher.THEMES"
    )

    @Volatile
    private var cachedPackPkg: String = ""

    @Volatile
    private var cachedPackRes: Resources? = null

    @Volatile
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

    @JvmStatic
    @Synchronized
    fun clearCache() {
        cachedPackPkg = ""
        cachedPackRes = null
        componentMap = emptyMap()
    }

    private fun parseAppFilter(parser: XmlPullParser, map: MutableMap<String, String>) {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val comp = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                if (!comp.isNullOrBlank() && !drawable.isNullOrBlank()) {
                    map[comp] = drawable
                }
            }
            event = parser.next()
        }
    }

    @Synchronized
    private fun ensureLoaded(context: Context, packPkg: String) {
        if (packPkg == cachedPackPkg && (packPkg.isBlank() || cachedPackRes != null)) return
        cachedPackPkg = packPkg
        cachedPackRes = null
        componentMap = emptyMap()
        if (packPkg.isBlank()) return
        try {
            val res = context.packageManager.getResourcesForApplication(packPkg)
            val map = HashMap<String, String>()
            val xmlId = res.getIdentifier("appfilter", "xml", packPkg)
            if (xmlId != 0) {
                res.getXml(xmlId).use { parser ->
                    parseAppFilter(parser, map)
                }
            } else {
                runCatching {
                    res.assets.open("appfilter.xml").use { stream ->
                        val factory = XmlPullParserFactory.newInstance()
                        factory.isNamespaceAware = true
                        val parser = factory.newPullParser()
                        parser.setInput(stream, "UTF-8")
                        parseAppFilter(parser, map)
                    }
                }
            }
            cachedPackRes = res
            componentMap = map
        } catch (e: Exception) {
            Log.w(TAG, "Failed loading icon pack $packPkg", e)
        }
    }

    @JvmStatic
    fun getThemeStoreIconPack(context: Context): String? {
        return try {
            val jsonStr = Settings.Secure.getString(context.contentResolver, "theme_engine_data")
                ?: return null
            val themes = JSONObject(jsonStr).optJSONObject("themes") ?: return null
            val iconPack = themes.optJSONObject("icon_pack") ?: return null
            if (!iconPack.optBoolean("enabled", false)) return ""
            val pkg = iconPack.optString("packageName", "")
            if (pkg.isBlank() || pkg == "null") "" else pkg
        } catch (e: Exception) {
            Log.w(TAG, "Failed parsing theme_engine_data icon pack", e)
            null
        }
    }

    @JvmStatic
    fun getActiveIconPack(context: Context): String {
        val local = LauncherPrefs.ICON_PACK.get(context)
        if (!local.isNullOrBlank()) return local
        return getThemeStoreIconPack(context) ?: ""
    }

    @JvmStatic
    fun getIconForComponent(context: Context, componentName: ComponentName?, densityDpi: Int): Drawable? {
        if (componentName == null) return null
        val packPkg = getActiveIconPack(context)
        if (packPkg.isBlank()) return null
        ensureLoaded(context, packPkg)
        val res = cachedPackRes ?: return null
        val map = componentMap
        val pkg = componentName.packageName
        val cls = componentName.className
        var drawableName = map["ComponentInfo{$pkg/$cls}"]
        if (drawableName == null && cls.startsWith("$pkg.")) {
            drawableName = map["ComponentInfo{$pkg/${cls.substring(pkg.length)}}"]
        }
        if (drawableName == null) return null
        val resId = res.getIdentifier(drawableName, "drawable", packPkg)
        return if (resId != 0) runCatching { res.getDrawableForDensity(resId, densityDpi, null) }.getOrNull() else null
    }
}
