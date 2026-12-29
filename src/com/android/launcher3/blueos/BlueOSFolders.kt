/*
 * SPDX-FileCopyrightText: 2026 GDmio (BlueOS)
 * SPDX-FileCopyrightText: 2026 m89wppy (BlueOS)
 * SPDX-License-Identifier: Apache-2.0
 *
 * Part of BlueOS by m89wppy: https://github.com/m89wppy/BlueOS
 * Reusing this code (as it is, changed or renamed)? Keep this notice, copy NOTICE and say
 * "based on BlueOS by m89wppy" with the link in your project's description. See LICENSE.
 */

package com.android.launcher3.blueos

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import com.android.launcher3.BubbleTextView
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.apppairs.AppPairIconDrawingParams
import com.android.launcher3.apppairs.AppPairIconGraphic
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.graphics.PreloadIconDelegate.Companion.newPendingIcon
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.FastBitmapDrawable
import com.android.launcher3.icons.IconCache
import com.android.launcher3.icons.cache.CacheLookupFlag
import com.android.launcher3.model.data.AppPairInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.model.data.ItemInfoWithIcon
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.touch.ItemClickHandler
import com.android.launcher3.util.CancellableTask
import com.android.launcher3.util.StableViewInfo
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Resizable expanded folders (2x1, 1x2, 2x2, 3x2, ...) with direct app launch from visible
 * slots and an overflow 2x2 mini-grid tile that opens the full folder.
 */
object BlueOSFolders {

    private data class SlotHit(val rect: RectF, val item: WorkspaceItemInfo?)
    private data class CachedSlotDrawable(val key: String, val drawable: Drawable)
    private data class ExpandedGridSpec(
        val cols: Int,
        val rows: Int,
        val totalSlots: Int,
        val directCount: Int,
        val hasOverflow: Boolean,
        val gridLeft: Float,
        val gridTop: Float,
        val stepX: Float,
        val stepY: Float,
        val iconSize: Int,
    )

    private class ExpandedCache(
        var key: String = "",
        val cardRect: Rect = Rect(),
        var directCount: Int = 0,
        val slotIconRects: ArrayList<RectF> = ArrayList(),
        var overflowIconRect: RectF? = null,
        val hits: ArrayList<SlotHit> = ArrayList(),
        var overflowRect: RectF? = null,
        val drawables: ArrayList<CachedSlotDrawable> = ArrayList(),
        val overflowDrawables: ArrayList<CachedSlotDrawable> = ArrayList(),
        val pendingLoads: HashMap<Int, CancellableTask<*>> = HashMap(),
        val requestedBitmapIds: HashMap<Int, Int> = HashMap(),
        var sheenHeight: Float = -1f,
        var sheenShader: LinearGradient? = null,
    )

    private data class ExpandedTransition(
        val token: Long,
        val slotIndex: Int,
        val item: WorkspaceItemInfo?,
        val bounds: Rect,
        val drawable: FastBitmapDrawable?,
    )

    private var nextTransitionToken: Long = 1L
    private val expandedCaches = WeakHashMap<FolderIcon, ExpandedCache>()
    private val expandedTransitions = WeakHashMap<FolderIcon, ExpandedTransition>()
    private val lastTouchXY = WeakHashMap<FolderIcon, FloatArray>()
    private val dragAcceptIcons = WeakHashMap<FolderIcon, Boolean>()

    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dragAcceptPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val miniBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val miniStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tmpClipPath = Path()
    private val tmpRectF = RectF()
    private val tmpRect = Rect()

    private fun withAlpha(color: Int, alphaFrac: Float): Int {
        val a = (alphaFrac.coerceIn(0f, 1f) * 255f).roundToInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    @JvmStatic
    fun isExpanded(info: FolderInfo?): Boolean = info != null && (info.spanX > 1 || info.spanY > 1)

    @JvmStatic
    fun setExpandedDragAccept(icon: FolderIcon, accept: Boolean) {
        if (accept) {
            dragAcceptIcons[icon] = true
        } else {
            dragAcceptIcons.remove(icon)
        }
        val targetScale = if (accept) 1.03f else 1f
        icon.animate().cancel()
        icon.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(140L)
            .start()
        icon.invalidate()
    }

    private fun cancelExpandedLoads(icon: FolderIcon) {
        val cache = expandedCaches[icon] ?: return
        if (cache.pendingLoads.isNotEmpty()) {
            for (task in cache.pendingLoads.values) {
                task.cancel()
            }
            cache.pendingLoads.clear()
            cache.requestedBitmapIds.clear()
            cache.key = ""
        }
    }

    @JvmStatic
    fun invalidateExpandedCache(icon: FolderIcon) {
        expandedCaches[icon]?.let {
            it.key = ""
            it.requestedBitmapIds.clear()
        }
        icon.invalidate()
    }

    @JvmStatic
    fun verifyExpandedDrawable(icon: FolderIcon, who: Drawable): Boolean {
        val cache = expandedCaches[icon] ?: return false
        for (sd in cache.drawables) {
            if (sd.drawable === who) return true
        }
        for (sd in cache.overflowDrawables) {
            if (sd.drawable === who) return true
        }
        return false
    }

    @JvmStatic
    fun detachExpandedBlur(icon: FolderIcon) {
        cancelExpandedLoads(icon)
        dragAcceptIcons.remove(icon)
        expandedTransitions.remove(icon)
        if (icon.scaleX != 1f || icon.scaleY != 1f) {
            icon.scaleX = 1f
            icon.scaleY = 1f
        }
    }

    private fun rectFToSquareRect(src: RectF): Rect {
        val side = min(src.width(), src.height()).roundToInt().coerceAtLeast(1)
        val cx = src.centerX()
        val cy = src.centerY()
        val l = (cx - side * 0.5f).roundToInt()
        val t = (cy - side * 0.5f).roundToInt()
        return Rect(l, t, l + side, t + side)
    }

    private fun prepareExpandedOpenTarget(
        icon: FolderIcon,
        cache: ExpandedCache,
        slotIndex: Int,
        item: WorkspaceItemInfo,
    ) {
        val rectF = cache.slotIconRects.getOrNull(slotIndex) ?: return
        val drawable = (cache.drawables.getOrNull(slotIndex)?.drawable as? FastBitmapDrawable)
            ?: item.newIcon(icon.context, BitmapInfo.FLAG_THEMED)
        expandedTransitions[icon] = ExpandedTransition(
            token = nextTransitionToken++,
            slotIndex = slotIndex,
            item = item,
            bounds = rectFToSquareRect(rectF),
            drawable = drawable,
        )
    }

    @JvmStatic
    fun prepareExpandedCloseTarget(
        icon: FolderIcon,
        svi: StableViewInfo?,
        packageName: String?,
        user: UserHandle?,
    ) {
        val info = icon.mInfo ?: return
        if (!isExpanded(info)) return
        getExpandedCardRect(icon, tmpRect)
        if (tmpRect.isEmpty) return
        val cache = expandedCaches.getOrPut(icon) { ExpandedCache() }
        val ratio = ThemeManager.INSTANCE.get(icon.context).iconState.folderRadius
        buildExpandedCache(icon, cache, info, tmpRect, ratio)

        fun matchesPreferred(it: ItemInfo?): Boolean = svi != null && it != null && svi.matches(it)
        fun matchesPkg(it: ItemInfo?): Boolean = it != null &&
            it.itemType == LauncherSettings.Favorites.ITEM_TYPE_APPLICATION &&
            it.user == user &&
            TextUtils.equals(it.targetPackage, packageName)

        var directIdx = cache.hits.indexOfFirst { matchesPreferred(it.item) }
        if (directIdx < 0) {
            directIdx = cache.hits.indexOfFirst { matchesPkg(it.item) }
        }
        if (directIdx >= 0) {
            val rectF = cache.slotIconRects.getOrNull(directIdx)
            if (rectF != null) {
                val item = cache.hits[directIdx].item
                val drawable = (cache.drawables.getOrNull(directIdx)?.drawable as? FastBitmapDrawable)
                    ?: item?.newIcon(icon.context, BitmapInfo.FLAG_THEMED)
                expandedTransitions[icon] = ExpandedTransition(
                    token = nextTransitionToken++,
                    slotIndex = directIdx,
                    item = item,
                    bounds = rectFToSquareRect(rectF),
                    drawable = drawable,
                )
                return
            }
        }
    }

    @JvmStatic
    fun getExpandedLabelReservePx(icon: FolderIcon): Int {
        val label = icon.folderName ?: return 0
        if (!label.shouldShowLabel()) return 0
        val title = (icon.tag as? FolderInfo)?.title ?: label.text
        if (title.isNullOrEmpty()) return 0
        val dp = icon.context.resources.displayMetrics.density
        val fm = label.paint.fontMetrics
        val textH = kotlin.math.ceil((fm.bottom - fm.top).toDouble()).toInt().coerceAtLeast((14f * dp).roundToInt())
        val hReserve = textH + (6f * dp).roundToInt()
        return if (icon.height > 0) hReserve.coerceAtMost((icon.height * 0.28f).toInt()) else hReserve
    }

    @JvmStatic
    fun getExpandedCardRect(icon: FolderIcon, outRect: Rect) {
        val w = icon.width
        val h = icon.height
        val dp = icon.context.resources.displayMetrics.density
        val padH = (8f * dp).roundToInt()
        val padTop = (8f * dp).roundToInt()
        val labelReserve = getExpandedLabelReservePx(icon)
        val padBottom = if (labelReserve > 0) labelReserve else (8f * dp).roundToInt()
        if (w <= 0 || h <= 0) {
            outRect.setEmpty()
            return
        }
        val right = (w - padH).coerceAtLeast(padH + 1)
        val bottom = (h - padBottom).coerceAtLeast(padTop + 1)
        outRect.set(padH, padTop, right, bottom)
    }

    @JvmStatic
    fun getExpandedCornerRadius(icon: FolderIcon, folderShapeRatio: Float): Float {
        getExpandedCardRect(icon, tmpRect)
        val minDim = min(tmpRect.width(), tmpRect.height()).coerceAtLeast(1).toFloat()
        val dp = icon.context.resources.displayMetrics.density
        val base = 24f * dp
        val shapeHint = (minDim * 0.5f * folderShapeRatio.coerceIn(0.18f, 1f)).coerceAtLeast(base * 0.72f)
        return min(base, shapeHint).coerceAtMost(minDim * 0.44f)
    }

    private fun computeExpandedGrid(
        info: FolderInfo,
        contentsSize: Int,
        cardRect: Rect,
        ctx: Context,
    ): ExpandedGridSpec {
        val dp = ctx.resources.displayMetrics.density
        val cols: Int
        val rows: Int
        when {
            info.spanX == 2 && info.spanY == 1 -> {
                cols = if (contentsSize in 1..2) 2 else 3
                rows = 1
            }
            info.spanX == 1 && info.spanY == 2 -> {
                cols = 1
                rows = if (contentsSize in 1..2) 2 else 3
            }
            else -> {
                cols = info.spanX.coerceAtLeast(1)
                rows = info.spanY.coerceAtLeast(1)
            }
        }
        val totalSlots = (cols * rows).coerceAtLeast(2)
        val hasOverflow = contentsSize > totalSlots
        val directCount = if (hasOverflow) totalSlots - 1 else contentsSize

        val cardW = cardRect.width().coerceAtLeast(1).toFloat()
        val cardH = cardRect.height().coerceAtLeast(1).toFloat()
        val innerPad = (if (cols >= 3 || rows >= 3) 9f else 12f) * dp
        val availW = (cardW - innerPad * 2).coerceAtLeast(1f)
        val availH = (cardH - innerPad * 2).coerceAtLeast(1f)
        val cellStep = min(availW / cols, availH / rows)
        val stepX = min(availW / cols, cellStep * 1.18f)
        val stepY = min(availH / rows, cellStep * 1.18f)
        val gridW = stepX * cols
        val gridH = stepY * rows
        val gridLeft = cardRect.left + (cardW - gridW) * 0.5f
        val gridTop = cardRect.top + (cardH - gridH) * 0.5f

        val desktopIconSize = runCatching {
            Launcher.getLauncher(ctx).deviceProfile.workspaceProfile.iconSizePx
        }.getOrDefault((58f * dp).roundToInt())
        val iconSize = (min(stepX, stepY) * 0.78f).roundToInt()
            .coerceIn((32f * dp).roundToInt(), desktopIconSize)

        return ExpandedGridSpec(
            cols = cols,
            rows = rows,
            totalSlots = totalSlots,
            directCount = directCount,
            hasOverflow = hasOverflow,
            gridLeft = gridLeft,
            gridTop = gridTop,
            stepX = stepX,
            stepY = stepY,
            iconSize = iconSize,
        )
    }

    private fun ensureHighResIcon(
        icon: FolderIcon,
        cache: ExpandedCache,
        item: ItemInfo,
        expectedFlag: CacheLookupFlag,
    ) {
        when (item) {
            is ItemInfoWithIcon -> {
                if (!item.getMatchingLookupFlag().isVisuallyLessThan(expectedFlag)) return
                val bmpId = System.identityHashCode(item.bitmap)
                if (cache.requestedBitmapIds[item.id] == bmpId || item.id in cache.pendingLoads) return
                cache.requestedBitmapIds[item.id] = bmpId
                val ctx = icon.context
                val task = LauncherAppState.getInstance(ctx).iconCache.updateIconInBackground(
                    ctx.mainExecutor,
                    IconCache.ItemInfoUpdateReceiver {
                        cache.pendingLoads.remove(item.id)
                        cache.key = ""
                        icon.invalidate()
                    },
                    item,
                    expectedFlag,
                )
                cache.pendingLoads[item.id] = task
            }
            is AppPairInfo -> {
                for (child in item.getContents()) {
                    ensureHighResIcon(icon, cache, child, expectedFlag)
                }
            }
        }
    }

    private fun createSlotDrawable(ctx: Context, icon: FolderIcon, item: ItemInfo): Drawable? {
        val d: Drawable = when (item) {
            is WorkspaceItemInfo -> if (item.shouldShowPendingIcon()) {
                item.newPendingIcon(ctx, BitmapInfo.FLAG_THEMED)
            } else {
                item.newIcon(ctx, BitmapInfo.FLAG_THEMED)
            }
            is AppPairInfo -> AppPairIconGraphic.composeDrawable(
                item,
                AppPairIconDrawingParams(ctx, BubbleTextView.DISPLAY_FOLDER),
            )
            else -> return null
        }
        d.callback = icon
        return d
    }

    private fun buildExpandedCache(
        icon: FolderIcon,
        cache: ExpandedCache,
        info: FolderInfo,
        cardRect: Rect,
        folderShapeRatio: Float,
    ) {
        val ctx = icon.context
        val dp = ctx.resources.displayMetrics.density
        val contents = info.getContents()
        val themed = ThemeManager.INSTANCE.get(ctx).isIconThemeEnabled
        val expectedFlag = CacheLookupFlag.DEFAULT_LOOKUP_FLAG.withThemeIcon(themed)
        val labelReserve = getExpandedLabelReservePx(icon)
        val sig = buildString {
            append(icon.width).append('x').append(icon.height).append('|')
            append(cardRect.left).append(',').append(cardRect.top).append(',')
            append(cardRect.right).append(',').append(cardRect.bottom).append('|')
            append(labelReserve).append('|')
            append(info.spanX).append('x').append(info.spanY).append('|')
            append(themed).append('|')
            append(contents.size).append('|')
            for (i in 0 until min(contents.size, 24)) {
                val it = contents[i]
                append(it.id).append(':')
                when (it) {
                    is ItemInfoWithIcon -> append(System.identityHashCode(it.bitmap))
                        .append('/').append(it.runtimeStatusFlags)
                        .append('/').append(it.getMatchingLookupFlag().hashCode())
                    is AppPairInfo -> for (c in it.getContents()) {
                        append(c.id).append('@')
                            .append(if (c is ItemInfoWithIcon) System.identityHashCode(c.bitmap) else 0)
                            .append(',')
                    }
                }
                append(';')
            }
        }
        if (cache.key == sig) return

        val grid = computeExpandedGrid(info, contents.size, cardRect, ctx)
        cache.key = sig
        cache.cardRect.set(cardRect)
        cache.directCount = grid.directCount
        cache.slotIconRects.clear()
        cache.overflowIconRect = null
        cache.hits.clear()
        cache.drawables.clear()
        cache.overflowDrawables.clear()
        cache.overflowRect = null

        for (i in 0 until grid.directCount) {
            val item = contents[i]
            val col = i % grid.cols
            val row = i / grid.cols
            val sl = grid.gridLeft + col * grid.stepX
            val st = grid.gridTop + row * grid.stepY
            val slotRect = RectF(sl, st, sl + grid.stepX, st + grid.stepY)
            cache.hits.add(SlotHit(slotRect, item as? WorkspaceItemInfo))

            val ix = (slotRect.centerX() - grid.iconSize / 2f).roundToInt()
            val iy = (slotRect.centerY() - grid.iconSize / 2f).roundToInt()
            cache.slotIconRects.add(
                RectF(ix.toFloat(), iy.toFloat(), (ix + grid.iconSize).toFloat(), (iy + grid.iconSize).toFloat())
            )
            val d = createSlotDrawable(ctx, icon, item)
            if (d != null) {
                d.setBounds(ix, iy, ix + grid.iconSize, iy + grid.iconSize)
                cache.drawables.add(CachedSlotDrawable(item.id.toString(), d))
            }
            ensureHighResIcon(icon, cache, item, expectedFlag)
        }

        if (grid.hasOverflow) {
            val lastIdx = grid.totalSlots - 1
            val col = lastIdx % grid.cols
            val row = lastIdx / grid.cols
            val sl = grid.gridLeft + col * grid.stepX
            val st = grid.gridTop + row * grid.stepY
            val ovSlot = RectF(sl, st, sl + grid.stepX, st + grid.stepY)
            val ox = ovSlot.centerX()
            val oy = ovSlot.centerY()
            val ovPlateSize = grid.iconSize.toFloat()
            val plateRect = RectF(
                ox - ovPlateSize / 2f, oy - ovPlateSize / 2f,
                ox + ovPlateSize / 2f, oy + ovPlateSize / 2f,
            )
            cache.overflowRect = ovSlot
            cache.overflowIconRect = plateRect

            val pad = ovPlateSize * 0.14f
            val inner = ovPlateSize - pad * 2f
            val gap = inner * 0.12f
            val subCell = ((inner - gap) * 0.5f).coerceAtLeast(4f * dp)
            val cx0 = plateRect.left + pad
            val cy0 = plateRect.top + pad
            val ovCount = min(4, contents.size - grid.directCount)
            for (j in 0 until ovCount) {
                val item = contents[grid.directCount + j]
                val sc = j % 2
                val sr = j / 2
                val dx = (cx0 + sc * (subCell + gap)).roundToInt()
                val dy = (cy0 + sr * (subCell + gap)).roundToInt()
                val sd = createSlotDrawable(ctx, icon, item)
                if (sd != null) {
                    sd.setBounds(dx, dy, dx + subCell.roundToInt(), dy + subCell.roundToInt())
                    cache.overflowDrawables.add(CachedSlotDrawable(item.id.toString(), sd))
                }
                ensureHighResIcon(icon, cache, item, expectedFlag)
            }
        }
    }

    @JvmStatic
    fun getExpandedSlotBounds(icon: FolderIcon, itemIndex: Int, outRect: RectF): Boolean {
        val info = icon.mInfo ?: return false
        if (!isExpanded(info)) return false
        getExpandedCardRect(icon, tmpRect)
        if (tmpRect.isEmpty) return false
        val cache = expandedCaches.getOrPut(icon) { ExpandedCache() }
        val ratio = ThemeManager.INSTANCE.get(icon.context).iconState.folderRadius
        buildExpandedCache(icon, cache, info, tmpRect, ratio)
        val directRect = cache.slotIconRects.getOrNull(itemIndex)
        if (directRect != null) {
            outRect.set(directRect)
            return true
        }
        if (itemIndex >= cache.directCount && itemIndex != Int.MAX_VALUE) {
            val ovIdx = itemIndex - cache.directCount
            if (ovIdx in 0 until cache.overflowDrawables.size) {
                outRect.set(cache.overflowDrawables[ovIdx].drawable.bounds)
                return false
            }
        }
        val ov = cache.overflowIconRect ?: cache.overflowRect
        if (ov != null) {
            outRect.set(ov)
        } else if (cache.slotIconRects.isNotEmpty()) {
            outRect.set(cache.slotIconRects.last())
        } else {
            outRect.set(tmpRect)
        }
        return false
    }

    @JvmStatic
    fun onTouchEvent(icon: FolderIcon, ev: MotionEvent) {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_UP) {
            val pt = lastTouchXY.getOrPut(icon) { FloatArray(2) }
            pt[0] = ev.x
            pt[1] = ev.y
        }
    }

    @JvmStatic
    fun handleExpandedClick(icon: FolderIcon): Boolean {
        val info = icon.tag as? FolderInfo ?: return false
        if (!isExpanded(info)) return false
        if (icon.isSelected) return false
        val cache = expandedCaches[icon] ?: return false
        val pt = lastTouchXY[icon] ?: return false
        val x = pt[0]
        val y = pt[1]
        if (cache.overflowRect?.contains(x, y) == true) {
            return false // Fall through to open full folder
        }
        val launcher = runCatching { Launcher.getLauncher(icon.context) }.getOrNull() ?: return false
        for ((idx, hit) in cache.hits.withIndex()) {
            if (hit.rect.contains(x, y) && hit.item != null) {
                prepareExpandedOpenTarget(icon, cache, idx, hit.item)
                launchItem(launcher, icon, hit.item)
                return true
            }
        }
        return false
    }

    private fun launchItem(launcher: Launcher, anchor: View, item: WorkspaceItemInfo) {
        if (item.isDisabled && ItemClickHandler.handleDisabledItemClicked(item, launcher)) {
            return
        }
        val intent = item.intent ?: return
        launcher.startActivitySafely(anchor, intent, item)
    }

    @JvmStatic
    fun drawExpandedFolder(
        icon: FolderIcon,
        canvas: Canvas,
        info: FolderInfo,
        folderShapeRatio: Float,
    ): Boolean {
        if (!isExpanded(info)) {
            detachExpandedBlur(icon)
            expandedCaches.remove(icon)
            return false
        }
        val w = icon.width
        val h = icon.height
        if (w <= 0 || h <= 0) return true

        val ctx = icon.context
        val dp = ctx.resources.displayMetrics.density
        getExpandedCardRect(icon, tmpRect)
        if (tmpRect.isEmpty) return true
        val corner = getExpandedCornerRadius(icon, folderShapeRatio)

        val night = BlueOSColors.isNight(ctx)
        val fillColor = withAlpha(BlueOSColors.homeSurface(ctx), if (night) 0.72f else 0.78f)
        val strokeColor = if (night) 0x30FFFFFF else 0x26000000
        val strokeWidthPx = 1f * dp

        val cardL = tmpRect.left.toFloat()
        val cardT = tmpRect.top.toFloat()
        val cardR = tmpRect.right.toFloat()
        val cardB = tmpRect.bottom.toFloat()
        tmpRectF.set(cardL, cardT, cardR, cardB)
        cardPaint.style = Paint.Style.FILL
        cardPaint.color = fillColor
        canvas.drawRoundRect(tmpRectF, corner, corner, cardPaint)

        val cache = expandedCaches.getOrPut(icon) { ExpandedCache() }
        buildExpandedCache(icon, cache, info, tmpRect, folderShapeRatio)

        val save = canvas.save()
        tmpClipPath.reset()
        tmpClipPath.addRoundRect(tmpRectF, corner, corner, Path.Direction.CW)
        canvas.clipPath(tmpClipPath)

        val sheenH = min(tmpRectF.height() * 0.34f, 34f * dp)
        if (cache.sheenShader == null || kotlin.math.abs(cache.sheenHeight - sheenH) > 1f) {
            cache.sheenHeight = sheenH
            cache.sheenShader = LinearGradient(
                0f, cardT, 0f, cardT + sheenH,
                intArrayOf(0x20FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP,
            )
        }
        sheenPaint.shader = cache.sheenShader
        canvas.drawRect(cardL, cardT, cardR, cardT + sheenH, sheenPaint)

        for (sd in cache.drawables) {
            sd.drawable.draw(canvas)
        }
        cache.overflowIconRect?.let { ovPlate ->
            val ovPlateSize = min(ovPlate.width(), ovPlate.height())
            val ovCorner = (ovPlateSize * 0.28f).coerceAtLeast(10f * dp)
            val tileTint = if (!night) 0xFF101318.toInt() else Color.WHITE
            miniBgPaint.color = withAlpha(tileTint, 0.11f)
            canvas.drawRoundRect(ovPlate, ovCorner, ovCorner, miniBgPaint)
            miniStrokePaint.color = withAlpha(tileTint, 0.22f)
            miniStrokePaint.strokeWidth = 0.9f * dp
            tmpRectF.set(ovPlate)
            val mIns = miniStrokePaint.strokeWidth * 0.5f
            tmpRectF.inset(mIns, mIns)
            canvas.drawRoundRect(
                tmpRectF,
                (ovCorner - mIns).coerceAtLeast(0f),
                (ovCorner - mIns).coerceAtLeast(0f),
                miniStrokePaint,
            )
            for (sd in cache.overflowDrawables) {
                sd.drawable.draw(canvas)
            }
        }
        canvas.restoreToCount(save)

        strokePaint.color = strokeColor
        strokePaint.strokeWidth = strokeWidthPx
        val ins = strokeWidthPx * 0.5f
        tmpRectF.set(cardL + ins, cardT + ins, cardR - ins, cardB - ins)
        canvas.drawRoundRect(tmpRectF, (corner - ins).coerceAtLeast(0f), (corner - ins).coerceAtLeast(0f), strokePaint)

        if (dragAcceptIcons[icon] == true) {
            val hiColor = if (!night) 0xFF101318.toInt() else Color.WHITE
            dragAcceptPaint.style = Paint.Style.FILL
            dragAcceptPaint.color = withAlpha(hiColor, 0.10f)
            tmpRectF.set(cardL, cardT, cardR, cardB)
            canvas.drawRoundRect(tmpRectF, corner, corner, dragAcceptPaint)

            val sw = 2f * dp
            val hIns = sw * 0.5f
            dragAcceptPaint.style = Paint.Style.STROKE
            dragAcceptPaint.strokeWidth = sw
            dragAcceptPaint.color = withAlpha(hiColor, 0.45f)
            tmpRectF.set(cardL + hIns, cardT + hIns, cardR - hIns, cardB - hIns)
            canvas.drawRoundRect(tmpRectF, (corner - hIns).coerceAtLeast(0f), (corner - hIns).coerceAtLeast(0f), dragAcceptPaint)
        }
        return true
    }
}
