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

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ComponentName
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.android.launcher3.CellLayout
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.R
import com.android.launcher3.SecondaryDropTarget
import com.android.launcher3.Workspace
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragLayer
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.folder.Folder
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.CollectionInfo
import com.android.launcher3.model.data.FolderInfo
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.views.BaseDragLayer
import java.lang.ref.WeakReference
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-select mode on Launcher workspace/hotseat with stacked cross-page drag,
 * distribute on current screen, select all on page, cancel, remove from home, and app uninstall.
 */
object BlueOSMultiSelect {

    private var launcherRef: WeakReference<Launcher>? = null
    private var active = false
    private val selectedItems = LinkedHashMap<Int, ItemInfo>()

    private var toolbarContainer: FrameLayout? = null
    private var toolbarCard: LinearLayout? = null
    private var countChip: TextView? = null
    private var btnDistribute: TextView? = null
    private var btnRemove: TextView? = null
    private var btnUninstall: TextView? = null

    @Volatile
    private var multiDragActive = false
    private var draggingItems: List<ItemInfo> = emptyList()
    private val hiddenDuringDrag = ArrayList<View>()

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val tmpRect = RectF()
    private val checkPath = Path()

    @JvmStatic
    fun isActive(launcher: Launcher?): Boolean = active && launcher != null && launcherRef?.get() === launcher

    @JvmStatic
    fun isAnyActive(): Boolean = active

    @JvmStatic
    fun isMultiDragActive(): Boolean = multiDragActive && draggingItems.size > 1

    @JvmStatic
    fun isSelected(tag: Any?): Boolean = active && tag is ItemInfo && selectedItems.containsKey(tag.id)

    @JvmStatic
    fun enter(launcher: Launcher, initialItem: ItemInfo? = null) {
        if (active && launcherRef?.get() === launcher) {
            if (initialItem != null && isSelectable(initialItem)) {
                selectedItems[initialItem.id] = initialItem
                updateToolbar()
                invalidateAllItems(launcher)
            }
            return
        }
        com.android.launcher3.AbstractFloatingView.closeAllOpenViews(launcher)
        active = true
        launcherRef = WeakReference(launcher)
        selectedItems.clear()
        multiDragActive = false
        draggingItems = emptyList()
        if (initialItem != null && isSelectable(initialItem)) {
            selectedItems[initialItem.id] = initialItem
        }
        showToolbar(launcher)
        invalidateAllItems(launcher)
    }

    @JvmStatic
    fun exit(launcher: Launcher? = launcherRef?.get()) {
        if (!active) return
        active = false
        selectedItems.clear()
        multiDragActive = false
        draggingItems = emptyList()
        restoreHiddenDragViews()
        removeToolbar(launcher)
        if (launcher != null) {
            invalidateAllItems(launcher)
        }
        launcherRef = null
    }

    @JvmStatic
    fun onItemClick(launcher: Launcher, view: View): Boolean {
        if (!isActive(launcher)) return false
        val info = view.tag as? ItemInfo ?: return true
        if (!isSelectable(info)) return true
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (selectedItems.containsKey(info.id)) {
            selectedItems.remove(info.id)
        } else {
            selectedItems[info.id] = info
        }
        view.invalidate()
        (view.parent as? View)?.invalidate()
        updateToolbar()
        return true
    }

    @JvmStatic
    fun prepareMultiDrag(launcher: Launcher, anchorView: View, info: ItemInfo) {
        if (!isActive(launcher)) {
            multiDragActive = false
            draggingItems = emptyList()
            return
        }
        if (!isSelectable(info)) {
            multiDragActive = false
            draggingItems = emptyList()
            return
        }
        selectedItems[info.id] = info
        updateToolbar()
        anchorView.invalidate()

        if (selectedItems.size <= 1) {
            multiDragActive = false
            draggingItems = emptyList()
            return
        }

        val ordered = ArrayList<ItemInfo>(selectedItems.size)
        ordered.add(info)
        for (it in selectedItems.values) {
            if (it.id != info.id) ordered.add(it)
        }
        draggingItems = ordered
        multiDragActive = true

        hiddenDuringDrag.clear()
        toolbarContainer?.visibility = View.GONE
        val workspace = launcher.workspace
        for (i in 1 until ordered.size) {
            val v = workspace.getViewByItemId(ordered[i].id)
            if (v != null && v.visibility == View.VISIBLE) {
                v.visibility = View.INVISIBLE
                hiddenDuringDrag.add(v)
            }
        }

        val dc = launcher.dragController
        dc.addDragSessionListener(object : DragController.DragSessionListener {
            override fun onDragSessionStart(dragObject: DropTarget.DragObject?, options: DragOptions?) {}
            override fun onDragSessionEnd() {
                dc.removeDragSessionListener(this)
                restoreHiddenDragViews()
                multiDragActive = false
                draggingItems = emptyList()
                if (active) {
                    toolbarContainer?.visibility = View.VISIBLE
                }
                invalidateAllItems(launcher)
            }
        })
    }

    @JvmStatic
    fun decorateMultiDragDrawable(launcher: Launcher, base: Drawable?): Drawable? {
        if (base == null || !isMultiDragActive()) return base
        val count = draggingItems.size
        val dp = launcher.resources.displayMetrics.density
        val accent = BlueOSColors.homeAccent(launcher)
        val onAccent = BlueOSColors.homeOnPrimary(launcher)
        return MultiDragBadgeDrawable(base, count, accent, onAccent, dp)
    }

    private class MultiDragBadgeDrawable(
        private val base: Drawable,
        private val count: Int,
        accent: Int,
        onAccent: Int,
        private val dp: Float,
    ) : Drawable() {
        private val pad = (12f * dp).roundToInt()
        private val baseW = base.intrinsicWidth.coerceAtLeast(1)
        private val baseH = base.intrinsicHeight.coerceAtLeast(1)
        private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = onAccent
            textSize = 13f * dp
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accent
        }
        private val badgeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = 1.5f * dp
        }
        private val badgeRect = RectF()
        private var outerAlpha = 255

        override fun getIntrinsicWidth(): Int = baseW + pad * 2
        override fun getIntrinsicHeight(): Int = baseH + pad * 2

        override fun draw(canvas: Canvas) {
            val b = bounds
            val iw = intrinsicWidth.toFloat().coerceAtLeast(1f)
            val ih = intrinsicHeight.toFloat().coerceAtLeast(1f)
            val sx = if (b.width() > 0) b.width() / iw else 1f
            val sy = if (b.height() > 0) b.height() / ih else 1f
            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            canvas.scale(sx, sy)

            val ghostLayers = min(2, count - 1)
            for (i in ghostLayers downTo 1) {
                canvas.save()
                val off = i * 5f * dp
                canvas.translate(pad + off, pad - off * 0.6f)
                base.setBounds(0, 0, baseW, baseH)
                base.alpha = (((if (i == 1) 170 else 110) * outerAlpha) / 255).coerceIn(0, 255)
                base.draw(canvas)
                canvas.restore()
            }
            base.alpha = outerAlpha
            canvas.save()
            canvas.translate(pad.toFloat(), pad.toFloat())
            base.setBounds(0, 0, baseW, baseH)
            base.draw(canvas)
            canvas.restore()

            val text = count.toString()
            val r = 12f * dp
            val bw = maxOf(r * 2f, badgeTextPaint.measureText(text) + 12f * dp)
            val cx = iw - bw / 2f - 2f * dp
            val cy = r + 2f * dp
            badgeRect.set(cx - bw / 2f, cy - r, cx + bw / 2f, cy + r)
            badgeFill.alpha = outerAlpha
            badgeStroke.alpha = outerAlpha
            badgeTextPaint.alpha = outerAlpha
            canvas.drawRoundRect(badgeRect, r, r, badgeFill)
            canvas.drawRoundRect(badgeRect, r, r, badgeStroke)
            val fm = badgeTextPaint.fontMetrics
            canvas.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, badgeTextPaint)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            outerAlpha = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            base.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    private data class OrigSlot(
        val item: ItemInfo,
        val view: View?,
        val container: Int,
        val screenId: Int,
        val cellX: Int,
        val cellY: Int,
    )

    @JvmStatic
    fun handleMultiDrop(
        launcher: Launcher,
        workspace: Workspace<*>,
        d: DropTarget.DragObject,
        targetLayout: CellLayout?,
        container: Int,
        screenId: Int,
        targetCell: IntArray?,
    ): Boolean {
        if (!multiDragActive || draggingItems.size <= 1 || targetLayout == null) return false
        val items = ArrayList(draggingItems)
        multiDragActive = false
        draggingItems = emptyList()

        d.deferDragViewCleanupPostAnimation = false

        if (d.cancelled) {
            restoreHiddenDragViews()
            if (active) toolbarContainer?.visibility = View.VISIBLE
            return false
        }

        workspace.finishBlueOSMultiDropLayout(targetLayout)

        var destScreenId = if (container == Favorites.CONTAINER_HOTSEAT) {
            Favorites.CONTAINER_HOTSEAT
        } else {
            workspace.getCellLayoutId(targetLayout)
        }
        if (container == Favorites.CONTAINER_DESKTOP &&
            Workspace.EXTRA_EMPTY_SCREEN_IDS.contains(destScreenId)
        ) {
            workspace.commitExtraEmptyScreens()
            destScreenId = workspace.getCellLayoutId(targetLayout)
        }

        val overView = if (targetCell != null && targetCell[0] >= 0 && targetCell[1] >= 0) {
            targetLayout.getChildAt(targetCell[0], targetCell[1])
        } else null
        val overTagId = (overView?.tag as? ItemInfo)?.id
        if (overView is FolderIcon && items.none { it.id == overTagId } && items.all { Folder.willAccept(it) }) {
            val folder = overView.folder
            for (item in items) {
                val oldView = workspace.getViewByItemId(item.id)
                if (oldView != null) {
                    workspace.removeWorkspaceItem(oldView)
                }
                item.cellX = -1
                item.cellY = -1
                folder.addFolderContent(item)
            }
            overView.invalidate()
            restoreHiddenDragViews()
            exit(launcher)
            return true
        }

        val moving = items.map { item ->
            val v = workspace.getViewByItemId(item.id)
            OrigSlot(item, v, item.container, item.screenId, item.cellX, item.cellY)
        }
        for (entry in moving) {
            if (entry.view != null) {
                workspace.removeWorkspaceItem(entry.view)
            }
        }

        val anchorX = (targetCell?.getOrNull(0) ?: 0).coerceIn(0, (targetLayout.countX - 1).coerceAtLeast(0))
        val anchorY = (targetCell?.getOrNull(1) ?: 0).coerceIn(0, (targetLayout.countY - 1).coerceAtLeast(0))
        val destScreens = collectTargetLayouts(workspace, targetLayout, container, destScreenId)
        val vacantCell = IntArray(2)

        for (entry in moving) {
            val item = entry.item
            var placedContainer = entry.container
            var placedScreenId = entry.screenId
            var placedX = entry.cellX
            var placedY = entry.cellY

            if (findNearestVacantCell(targetLayout, anchorX, anchorY, item.spanX, item.spanY, vacantCell)) {
                placedContainer = container
                placedScreenId = destScreenId
                placedX = vacantCell[0]
                placedY = vacantCell[1]
            } else {
                for ((dc, ds, layout) in destScreens) {
                    if (layout !== targetLayout && layout.findCellForSpan(vacantCell, item.spanX, item.spanY)) {
                        placedContainer = dc
                        placedScreenId = ds
                        placedX = vacantCell[0]
                        placedY = vacantCell[1]
                        break
                    }
                }
            }

            if (placedContainer == Favorites.CONTAINER_HOTSEAT) {
                placedScreenId = placedX
            }
            moveItemViewAndDb(
                launcher, workspace, item, entry.view,
                placedContainer, placedScreenId, placedX, placedY
            )
        }

        val targetPage = if (container == Favorites.CONTAINER_DESKTOP) {
            workspace.getPageIndexForScreenId(destScreenId)
        } else -1
        if (targetPage >= 0 && targetPage != workspace.currentPage) {
            workspace.snapToPage(workspace.getLeftmostVisiblePageForIndex(targetPage))
        }
        restoreHiddenDragViews()
        exit(launcher)
        return true
    }

    private fun findNearestVacantCell(
        layout: CellLayout,
        anchorX: Int,
        anchorY: Int,
        spanX: Int,
        spanY: Int,
        outCell: IntArray,
    ): Boolean {
        val maxX = layout.countX - spanX
        val maxY = layout.countY - spanY
        if (maxX < 0 || maxY < 0) return false
        var bestDist = Int.MAX_VALUE
        var bestY = Int.MAX_VALUE
        var bestX = Int.MAX_VALUE
        var found = false
        for (cy in 0..maxY) {
            for (cx in 0..maxX) {
                if (!layout.isRegionVacant(cx, cy, spanX, spanY)) continue
                val dx = cx - anchorX
                val dy = cy - anchorY
                val dist = dx * dx + dy * dy
                if (dist < bestDist ||
                    (dist == bestDist && (cy < bestY || (cy == bestY && cx < bestX)))
                ) {
                    bestDist = dist
                    bestY = cy
                    bestX = cx
                    found = true
                }
            }
        }
        if (found) {
            outCell[0] = bestX
            outCell[1] = bestY
        }
        return found
    }

    private fun collectTargetLayouts(
        workspace: Workspace<*>,
        firstLayout: CellLayout,
        firstContainer: Int,
        firstScreenId: Int,
    ): List<Triple<Int, Int, CellLayout>> {
        val list = ArrayList<Triple<Int, Int, CellLayout>>()
        list.add(Triple(firstContainer, firstScreenId, firstLayout))
        val pageCount = workspace.pageCount
        for (i in 0 until pageCount) {
            val cl = workspace.getPageAt(i) as? CellLayout ?: continue
            val sid = workspace.getScreenIdForPageIndex(i)
            if (cl !== firstLayout && !Workspace.EXTRA_EMPTY_SCREEN_IDS.contains(sid)) {
                list.add(Triple(Favorites.CONTAINER_DESKTOP, sid, cl))
            }
        }
        return list
    }

    private fun moveItemViewAndDb(
        launcher: Launcher,
        workspace: Workspace<*>,
        item: ItemInfo,
        existingView: View?,
        container: Int,
        screenId: Int,
        cellX: Int,
        cellY: Int,
    ) {
        val view = existingView ?: workspace.getViewByItemId(item.id)
        item.container = container
        item.screenId = screenId
        item.cellX = cellX
        item.cellY = cellY
        if (view != null) {
            workspace.addInScreen(view, container, screenId, cellX, cellY, item.spanX, item.spanY)
            (view.layoutParams as? CellLayoutLayoutParams)?.apply {
                tmpCellX = cellX
                this.cellX = cellX
                tmpCellY = cellY
                this.cellY = cellY
                cellHSpan = item.spanX
                cellVSpan = item.spanY
                useTmpCoords = false
                isLockedToGrid = true
            }
            workspace.finishBlueOSMultiDropChild(view)
            view.visibility = View.VISIBLE
            view.scaleX = 0.86f
            view.scaleY = 0.86f
            view.alpha = 0.7f
            view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(160L)
                .setInterpolator(OvershootInterpolator(1.2f))
                .start()
        }
        launcher.modelWriter.modifyItemInDatabase(item, container, screenId, cellX, cellY, item.spanX, item.spanY)
    }

    @JvmStatic
    fun drawSelectionOverlay(view: View, canvas: Canvas) {
        val tag = view.tag as? ItemInfo ?: return
        if (!isSelected(tag)) return
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return

        val ctx = view.context
        val dp = ctx.resources.displayMetrics.density
        val accent = BlueOSColors.homeAccent(ctx)
        val onAccent = BlueOSColors.homeOnPrimary(ctx)
        val sx = view.scrollX.toFloat()
        val sy = view.scrollY.toFloat()

        val inset = 3f * dp
        val corner = 16f * dp
        tmpRect.set(sx + inset, sy + inset, sx + w - inset, sy + h - inset)

        fillHighlightPaint.color = (accent and 0x00FFFFFF) or (0x2A shl 24)
        canvas.drawRoundRect(tmpRect, corner, corner, fillHighlightPaint)

        ringPaint.color = accent
        ringPaint.strokeWidth = 2.2f * dp
        canvas.drawRoundRect(tmpRect, corner, corner, ringPaint)

        val badgeR = 10f * dp
        val cx = sx + w - badgeR - 5f * dp
        val cy = sy + badgeR + 5f * dp
        badgeFillPaint.color = accent
        canvas.drawCircle(cx, cy, badgeR, badgeFillPaint)
        badgeStrokePaint.color = Color.WHITE
        badgeStrokePaint.strokeWidth = 1.5f * dp
        canvas.drawCircle(cx, cy, badgeR, badgeStrokePaint)

        checkPaint.color = onAccent
        checkPaint.strokeWidth = 2.0f * dp
        checkPath.reset()
        checkPath.moveTo(cx - 4.2f * dp, cy + 0.3f * dp)
        checkPath.lineTo(cx - 1.2f * dp, cy + 3.4f * dp)
        checkPath.lineTo(cx + 4.4f * dp, cy - 3.0f * dp)
        canvas.drawPath(checkPath, checkPaint)
    }

    private fun isSelectable(info: ItemInfo): Boolean {
        val inContainer = info.container == Favorites.CONTAINER_DESKTOP || info.container == Favorites.CONTAINER_HOTSEAT
        if (!inContainer) return false
        return info.itemType == Favorites.ITEM_TYPE_APPLICATION ||
            info.itemType == Favorites.ITEM_TYPE_SHORTCUT ||
            info.itemType == Favorites.ITEM_TYPE_DEEP_SHORTCUT ||
            info.itemType == Favorites.ITEM_TYPE_FOLDER ||
            info.itemType == Favorites.ITEM_TYPE_APP_GROUP
    }

    private fun restoreHiddenDragViews() {
        for (v in hiddenDuringDrag) {
            v.visibility = View.VISIBLE
        }
        hiddenDuringDrag.clear()
    }

    private fun invalidateAllItems(launcher: Launcher) {
        val ws = launcher.workspace
        for (i in 0 until ws.pageCount) {
            val cl = ws.getPageAt(i) as? CellLayout ?: continue
            val sw = cl.shortcutsAndWidgets ?: continue
            for (c in 0 until sw.childCount) {
                sw.getChildAt(c)?.invalidate()
            }
            cl.invalidate()
        }
        val hs = launcher.hotseat?.shortcutsAndWidgets
        if (hs != null) {
            for (c in 0 until hs.childCount) {
                hs.getChildAt(c)?.invalidate()
            }
        }
    }

    private fun selectAllOnCurrentPage(launcher: Launcher) {
        val ws = launcher.workspace
        val page = ws.getPageAt(ws.currentPage) as? CellLayout ?: return
        val sw = page.shortcutsAndWidgets ?: return
        for (i in 0 until sw.childCount) {
            val child = sw.getChildAt(i) ?: continue
            val info = child.tag as? ItemInfo ?: continue
            if (isSelectable(info)) {
                selectedItems[info.id] = info
                child.invalidate()
            }
        }
        updateToolbar()
    }

    private fun distributeOnCurrentScreen(launcher: Launcher) {
        if (selectedItems.isEmpty()) return
        val ws = launcher.workspace
        val currentPage = ws.currentPage
        val destLayout = ws.getPageAt(currentPage) as? CellLayout ?: return
        val destScreenId = ws.getScreenIdForPageIndex(currentPage)
        val items = ArrayList(selectedItems.values)

        val occupied = Array(destLayout.countX) { BooleanArray(destLayout.countY) }
        val sw = destLayout.shortcutsAndWidgets
        if (sw != null) {
            for (i in 0 until sw.childCount) {
                val child = sw.getChildAt(i) ?: continue
                val info = child.tag as? ItemInfo ?: continue
                if (selectedItems.containsKey(info.id)) continue
                for (x in info.cellX until (info.cellX + info.spanX).coerceAtMost(destLayout.countX)) {
                    for (y in info.cellY until (info.cellY + info.spanY).coerceAtMost(destLayout.countY)) {
                        if (x >= 0 && y >= 0) occupied[x][y] = true
                    }
                }
            }
        }

        val placements = ArrayList<Triple<ItemInfo, Int, Int>>(items.size)
        for (item in items) {
            val sx = item.spanX.coerceIn(1, destLayout.countX)
            val sy = item.spanY.coerceIn(1, destLayout.countY)
            var foundX = -1
            var foundY = -1
            outer@ for (y in 0..(destLayout.countY - sy)) {
                for (x in 0..(destLayout.countX - sx)) {
                    var ok = true
                    for (dx in 0 until sx) {
                        for (dy in 0 until sy) {
                            if (occupied[x + dx][y + dy]) {
                                ok = false; break
                            }
                        }
                        if (!ok) break
                    }
                    if (ok) {
                        foundX = x; foundY = y
                        for (dx in 0 until sx) {
                            for (dy in 0 until sy) {
                                occupied[x + dx][y + dy] = true
                            }
                        }
                        break@outer
                    }
                }
            }
            if (foundX < 0) {
                Toast.makeText(launcher, R.string.blueos_multiselect_no_space, Toast.LENGTH_SHORT).show()
                return
            }
            placements.add(Triple(item, foundX, foundY))
        }

        val detachedViews = HashMap<Int, View>(items.size)
        for (item in items) {
            val v = ws.getViewByItemId(item.id)
            if (v != null) {
                ws.removeWorkspaceItem(v)
                detachedViews[item.id] = v
            }
        }
        for ((item, cx, cy) in placements) {
            val v = detachedViews[item.id]
            item.container = Favorites.CONTAINER_DESKTOP
            item.screenId = destScreenId
            item.cellX = cx
            item.cellY = cy
            if (v != null) {
                ws.addInScreen(v, Favorites.CONTAINER_DESKTOP, destScreenId, cx, cy, item.spanX, item.spanY)
                (v.layoutParams as? CellLayoutLayoutParams)?.apply {
                    tmpCellX = cx; cellX = cx; tmpCellY = cy; cellY = cy
                    cellHSpan = item.spanX; cellVSpan = item.spanY; isLockedToGrid = true
                }
                v.invalidate()
            }
            launcher.modelWriter.moveItemInDatabase(item, Favorites.CONTAINER_DESKTOP, destScreenId, cx, cy)
        }
        destLayout.requestLayout()
        Toast.makeText(launcher, R.string.blueos_multiselect_distributed, Toast.LENGTH_SHORT).show()
    }

    private fun removeSelectedFromDesktop(launcher: Launcher) {
        if (selectedItems.isEmpty()) return
        val items = ArrayList(selectedItems.values)
        val ws = launcher.workspace
        val looseItems = ArrayList<ItemInfo>()
        for (item in items) {
            ws.getViewByItemId(item.id)?.let { ws.removeWorkspaceItem(it) }
            if (item is CollectionInfo) {
                launcher.modelWriter.deleteCollectionAndContentsFromDatabase(item)
            } else {
                looseItems.add(item)
            }
        }
        if (looseItems.isNotEmpty()) {
            launcher.modelWriter.deleteItemsFromDatabase(looseItems, "blueos multiselect remove")
        }
        exit(launcher)
    }

    private fun uninstallSelectedApps(launcher: Launcher) {
        if (selectedItems.isEmpty()) return
        val targets = LinkedHashMap<String, Pair<ComponentName, ItemInfo>>()
        for (item in selectedItems.values) {
            if (item.itemType == Favorites.ITEM_TYPE_FOLDER || item is FolderInfo) continue
            val cn = SecondaryDropTarget.getUninstallTarget(launcher, item) ?: continue
            val key = "${cn.packageName}/${item.user.identifier}"
            if (!targets.containsKey(key)) {
                targets[key] = cn to item
            }
        }
        if (targets.isEmpty()) {
            Toast.makeText(launcher, R.string.activity_not_available, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(launcher)
            .setTitle(R.string.blueos_multiselect_uninstall)
            .setMessage(launcher.getString(R.string.blueos_multiselect_uninstall_confirm))
            .setNegativeButton(R.string.blueos_multiselect_cancel, null)
            .setPositiveButton(R.string.blueos_multiselect_uninstall) { _, _ ->
                val list = ArrayList(targets.values)
                exit(launcher)
                for ((cn, item) in list) {
                    SecondaryDropTarget.performUninstall(launcher, cn, item)
                }
            }
            .show()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showToolbar(launcher: Launcher) {
        removeToolbar(launcher)
        val dragLayer = launcher.dragLayer as? DragLayer ?: return
        val dp = launcher.resources.displayMetrics.density
        fun dpf(v: Float) = v * dp
        fun dpi(v: Float) = (v * dp).roundToInt()

        val root = FrameLayout(launcher).apply {
            isClickable = false
        }

        val card = LinearLayout(launcher).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dpi(12f), dpi(10f), dpi(12f), dpi(10f))
            elevation = dpf(8f)
            background = BlueOSColors.homeCardDrawable(launcher, dpf(24f))
        }

        val onSurf = BlueOSColors.homeOnSurface(launcher)
        val accent = BlueOSColors.homeAccent(launcher)
        val onAccent = BlueOSColors.homeOnPrimary(launcher)

        fun makeActionChip(labelRes: Int, accentBg: Boolean = false, onClick: () -> Unit): TextView {
            return TextView(launcher).apply {
                text = launcher.getString(labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                isSingleLine = true
                gravity = Gravity.CENTER
                setPadding(dpi(12f), dpi(7f), dpi(12f), dpi(7f))
                setTextColor(if (accentBg) onAccent else onSurf)
                background = GradientDrawable().apply {
                    cornerRadius = dpf(16f)
                    setColor(if (accentBg) accent else (onSurf and 0x00FFFFFF) or (0x18 shl 24))
                }
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onClick()
                }
            }
        }

        val row1 = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val counter = TextView(launcher).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(onSurf)
            setPadding(dpi(4f), 0, dpi(10f), 0)
        }
        val selectAllBtn = makeActionChip(R.string.blueos_multiselect_all) { selectAllOnCurrentPage(launcher) }
        val cancelBtn = makeActionChip(R.string.blueos_multiselect_cancel) { exit(launcher) }

        row1.addView(counter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(selectAllBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dpi(6f)
        })
        row1.addView(cancelBtn)

        val row2Scroll = HorizontalScrollView(launcher).apply {
            isHorizontalScrollBarEnabled = false
        }
        val row2 = LinearLayout(launcher).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val distBtn = makeActionChip(R.string.blueos_multiselect_distribute, accentBg = true) {
            distributeOnCurrentScreen(launcher)
        }
        val remBtn = makeActionChip(R.string.blueos_multiselect_remove) {
            removeSelectedFromDesktop(launcher)
        }
        val uninstBtn = makeActionChip(R.string.blueos_multiselect_uninstall) {
            uninstallSelectedApps(launcher)
        }

        row2.addView(distBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dpi(6f)
        })
        row2.addView(remBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dpi(6f)
        })
        row2.addView(uninstBtn)
        row2Scroll.addView(row2)

        card.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(row2Scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpi(8f)
        })

        val bottomInset = launcher.deviceProfile.getInsets().bottom + dpi(18f)
        root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            leftMargin = dpi(16f)
            rightMargin = dpi(16f)
            bottomMargin = bottomInset
        })

        val dlp = BaseDragLayer.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        }
        dragLayer.addView(root, dlp)

        card.alpha = 0f
        card.translationY = dpf(24f)
        card.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f))
            .start()

        toolbarContainer = root
        toolbarCard = card
        countChip = counter
        btnDistribute = distBtn
        btnRemove = remBtn
        btnUninstall = uninstBtn
        updateToolbar()
    }

    private fun updateToolbar() {
        val launcher = launcherRef?.get() ?: return
        val count = selectedItems.size
        countChip?.text = launcher.getString(R.string.blueos_multiselect_count, count)
        val hasAny = count > 0
        val alpha = if (hasAny) 1f else 0.42f
        btnDistribute?.apply { isEnabled = hasAny; this.alpha = alpha }
        btnRemove?.apply { isEnabled = hasAny; this.alpha = alpha }
        btnUninstall?.apply { isEnabled = hasAny; this.alpha = alpha }
    }

    private fun removeToolbar(launcher: Launcher?) {
        val root = toolbarContainer ?: return
        (root.parent as? ViewGroup ?: launcher?.dragLayer)?.removeView(root)
        toolbarContainer = null
        toolbarCard = null
        countChip = null
        btnDistribute = null
        btnRemove = null
        btnUninstall = null
    }
}
