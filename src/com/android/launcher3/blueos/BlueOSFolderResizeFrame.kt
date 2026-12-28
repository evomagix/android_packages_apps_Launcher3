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
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.CellLayout
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.celllayout.CellLayoutLayoutParams
import com.android.launcher3.dragndrop.DragLayer
import com.android.launcher3.folder.FolderIcon
import com.android.launcher3.model.data.ItemInfo
import com.android.launcher3.views.BaseDragLayer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Interactive resize frame with 4 edge drag handles for workspace folders,
 * supporting sizes from 1x1 up to available grid spans (2x1, 1x2, 2x2, 3x2, ...).
 */
class BlueOSFolderResizeFrame(context: Context) : AbstractFloatingView(context, null, 0) {

    private val launcher: Launcher = Launcher.getLauncher(context)
    private val dragLayer: DragLayer = launcher.dragLayer as DragLayer
    private lateinit var targetView: View
    private lateinit var cellLayout: CellLayout
    private lateinit var borderView: View

    private val backgroundPadding =
        resources.getDimensionPixelSize(R.dimen.resize_frame_background_padding)
    private val handleTouchSize = (48f * resources.displayMetrics.density).roundToInt()

    private lateinit var leftHandleWrap: View
    private lateinit var rightHandleWrap: View
    private lateinit var resetChip: TextView
    private val exclusionRects = mutableListOf<Rect>()

    private val baselineRect = Rect()
    private val currentRect = Rect()
    private val tmpRect = Rect()

    private var activeLeft = false
    private var activeTop = false
    private var activeRight = false
    private var activeBottom = false

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastHInc = 0
    private var lastVInc = 0

    override fun isOfType(type: Int): Boolean = (type and TYPE_WIDGET_RESIZE_FRAME) != 0

    override fun canHandleBack(): Boolean = true

    override fun handleClose(animate: Boolean) {
        if (this::targetView.isInitialized) {
            commitResize(onDismiss = true)
        }
        dragLayer.removeView(this)
        mIsOpen = false
    }

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            if (!dragLayer.isEventOverView(this, ev)) {
                close(true)
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setup(target: View, layout: CellLayout) {
        targetView = target
        cellLayout = layout

        val dp = resources.displayMetrics.density
        val accent = BlueOSColors.homeAccent(context)

        val overlay = FrameLayout(context)
        addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        borderView = View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setStroke((2.5f * dp).roundToInt().coerceAtLeast(2), accent)
                cornerRadius = 22f * dp
            }
        }
        overlay.addView(borderView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        ).apply {
            leftMargin = backgroundPadding
            topMargin = backgroundPadding
            rightMargin = backgroundPadding
            bottomMargin = backgroundPadding
        })

        fun addHandle(gravity: Int, isL: Boolean, isT: Boolean, isR: Boolean, isB: Boolean): View {
            val dotSize = (18f * dp).roundToInt()
            val wrap = FrameLayout(context)
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                    setStroke((2f * dp).roundToInt(), Color.WHITE)
                }
            }
            wrap.addView(dot, FrameLayout.LayoutParams(dotSize, dotSize, Gravity.CENTER))
            wrap.setOnTouchListener { _, ev -> handleEdgeTouch(ev, isL, isT, isR, isB) }
            overlay.addView(wrap, FrameLayout.LayoutParams(handleTouchSize, handleTouchSize, gravity))
            return wrap
        }

        leftHandleWrap = addHandle(Gravity.START or Gravity.CENTER_VERTICAL, true, false, false, false)
        addHandle(Gravity.CENTER_HORIZONTAL or Gravity.TOP, false, true, false, false)
        rightHandleWrap = addHandle(Gravity.END or Gravity.CENTER_VERTICAL, false, false, true, false)
        addHandle(Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM, false, false, false, true)

        resetChip = TextView(context).apply {
            text = "1×1"
            setTextColor(BlueOSColors.homeOnPrimary(context))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((12f * dp).roundToInt(), 0, (12f * dp).roundToInt(), 0)
            background = GradientDrawable().apply {
                setColor(accent)
                setStroke((1.5f * dp).roundToInt(), Color.WHITE)
                cornerRadius = 14f * dp
            }
            visibility = View.GONE
            setOnClickListener { shrinkToOne() }
        }
        overlay.addView(resetChip, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, (28f * dp).roundToInt(), Gravity.END or Gravity.TOP,
        ).apply {
            marginEnd = (24f * dp).roundToInt()
            topMargin = (2f * dp).roundToInt()
        })

        snapToFolder()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        updateGestureExclusion()
    }

    private fun updateGestureExclusion() {
        val dp = resources.displayMetrics.density
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        val halfH = (90f * dp).roundToInt().coerceAtMost(h / 2)
        val zoneW = (64f * dp).roundToInt().coerceAtMost(w / 2)
        val cy = h / 2
        exclusionRects.clear()
        exclusionRects += Rect(0, cy - halfH, zoneW, cy + halfH)
        exclusionRects += Rect(w - zoneW, cy - halfH, w, cy + halfH)
        systemGestureExclusionRects = exclusionRects.toList()
    }

    private fun updateTargetLayout() {
        val v = targetView
        if (v is FolderIcon) {
            v.updateBlueOSSizeLayout()
        }
        v.requestLayout()
        v.invalidate()
    }

    private fun updateChip() {
        if (!this::resetChip.isInitialized || !this::targetView.isInitialized) return
        val wlp = targetView.layoutParams as? CellLayoutLayoutParams
        resetChip.visibility = if (wlp != null && (wlp.cellHSpan > 1 || wlp.cellVSpan > 1)) View.VISIBLE else View.GONE
    }

    private fun shrinkToOne() {
        val wlp = targetView.layoutParams as? CellLayoutLayoutParams ?: return
        val cellX = if (wlp.useTmpCoords) wlp.tmpCellX else wlp.cellX
        val cellY = if (wlp.useTmpCoords) wlp.tmpCellY else wlp.cellY
        if (cellLayout.createAreaForResize(cellX, cellY, 1, 1, targetView, intArrayOf(0, 0), true)) {
            wlp.tmpCellX = cellX
            wlp.tmpCellY = cellY
            wlp.cellHSpan = 1
            wlp.cellVSpan = 1
            (targetView.tag as? ItemInfo)?.let {
                it.spanX = 1
                it.spanY = 1
            }
            updateTargetLayout()
        }
        close(true)
    }

    private fun handleEdgeTouch(
        ev: MotionEvent,
        isL: Boolean,
        isT: Boolean,
        isR: Boolean,
        isB: Boolean,
    ): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeLeft = isL
                activeTop = isT
                activeRight = isR
                activeBottom = isB
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastHInc = 0
                lastVInc = 0
                dragLayer.getViewRectRelativeToSelf(targetView, tmpRect)
                baselineRect.set(
                    tmpRect.left - backgroundPadding,
                    tmpRect.top - backgroundPadding,
                    tmpRect.right + backgroundPadding,
                    tmpRect.bottom + backgroundPadding,
                )
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (ev.rawX - downRawX).roundToInt()
                val dy = (ev.rawY - downRawY).roundToInt()
                applyDragDelta(dx, dy)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeLeft = false; activeTop = false; activeRight = false; activeBottom = false
                commitResize(onDismiss = false)
                post { snapToFolder() }
                return true
            }
        }
        return false
    }

    private fun applyDragDelta(dx: Int, dy: Int) {
        val minW = cellLayout.cellWidth + 2 * backgroundPadding
        val minH = cellLayout.cellHeight + 2 * backgroundPadding

        var left = baselineRect.left
        var top = baselineRect.top
        var right = baselineRect.right
        var bottom = baselineRect.bottom

        if (activeLeft) left = (baselineRect.left + dx).coerceAtMost(right - minW)
        if (activeRight) right = (baselineRect.right + dx).coerceAtLeast(left + minW)
        if (activeTop) top = (baselineRect.top + dy).coerceAtMost(bottom - minH)
        if (activeBottom) bottom = (baselineRect.bottom + dy).coerceAtLeast(top + minH)

        currentRect.set(left, top, right, bottom)
        val lp = layoutParams as? BaseDragLayer.LayoutParams ?: return
        lp.x = left
        lp.y = top
        lp.width = right - left
        lp.height = bottom - top
        requestLayout()

        val dp = launcher.deviceProfile
        val stepX = (cellLayout.cellWidth + dp.workspaceProfile.cellLayoutBorderSpacePx.x).coerceAtLeast(1)
        val stepY = (cellLayout.cellHeight + dp.workspaceProfile.cellLayoutBorderSpacePx.y).coerceAtLeast(1)

        val hInc = snapSteps((dx.toFloat() / stepX) - lastHInc)
        val vInc = snapSteps((dy.toFloat() / stepY) - lastVInc)
        if (hInc != 0 || vInc != 0) {
            tryResizeGrid(hInc, vInc, commit = false)
        }
    }

    private fun snapSteps(delta: Float): Int {
        if (abs(delta) > 0.55f) return Math.round(delta)
        return 0
    }

    private fun tryResizeGrid(hInc: Int, vInc: Int, commit: Boolean) {
        val wlp = targetView.layoutParams as? CellLayoutLayoutParams ?: return
        var cellX = if (wlp.useTmpCoords) wlp.tmpCellX else wlp.cellX
        var cellY = if (wlp.useTmpCoords) wlp.tmpCellY else wlp.cellY
        var spanX = wlp.cellHSpan
        var spanY = wlp.cellVSpan

        val dir = IntArray(2)
        if (hInc != 0) {
            if (activeLeft) {
                val maxDelta = cellX
                val clamped = if (hInc < 0) -minOf(-hInc, maxDelta) else minOf(hInc, spanX - 1)
                cellX += clamped
                spanX -= clamped
                dir[0] = -1
            } else if (activeRight) {
                val maxGrow = cellLayout.countX - (cellX + spanX)
                val clamped = if (hInc > 0) minOf(hInc, maxGrow) else -minOf(-hInc, spanX - 1)
                spanX += clamped
                dir[0] = 1
            }
        }
        if (vInc != 0) {
            if (activeTop) {
                val maxDelta = cellY
                val clamped = if (vInc < 0) -minOf(-vInc, maxDelta) else minOf(vInc, spanY - 1)
                cellY += clamped
                spanY -= clamped
                dir[1] = -1
            } else if (activeBottom) {
                val maxGrow = cellLayout.countY - (cellY + spanY)
                val clamped = if (vInc > 0) minOf(vInc, maxGrow) else -minOf(-vInc, spanY - 1)
                spanY += clamped
                dir[1] = 1
            }
        }

        spanX = spanX.coerceIn(1, cellLayout.countX)
        spanY = spanY.coerceIn(1, cellLayout.countY)

        if (!commit && spanX == wlp.cellHSpan && spanY == wlp.cellVSpan && cellX == wlp.cellX && cellY == wlp.cellY) {
            return
        }

        if (cellLayout.createAreaForResize(cellX, cellY, spanX, spanY, targetView, dir, commit)) {
            lastHInc += hInc
            lastVInc += vInc
            wlp.tmpCellX = cellX
            wlp.tmpCellY = cellY
            wlp.cellHSpan = spanX
            wlp.cellVSpan = spanY

            val info = targetView.tag as? ItemInfo
            if (info != null) {
                info.spanX = spanX
                info.spanY = spanY
                if (commit) {
                    info.cellX = cellX
                    info.cellY = cellY
                }
            }
            updateTargetLayout()
            updateChip()
        }
    }

    private fun commitResize(onDismiss: Boolean) {
        val wlp = targetView.layoutParams as? CellLayoutLayoutParams ?: return
        val cellX = if (wlp.useTmpCoords) wlp.tmpCellX else wlp.cellX
        val cellY = if (wlp.useTmpCoords) wlp.tmpCellY else wlp.cellY
        val spanX = wlp.cellHSpan.coerceAtLeast(1)
        val spanY = wlp.cellVSpan.coerceAtLeast(1)

        if (onDismiss) {
            wlp.useTmpCoords = false
            wlp.cellX = cellX
            wlp.cellY = cellY
            val dir = intArrayOf(0, 0)
            cellLayout.createAreaForResize(cellX, cellY, spanX, spanY, targetView, dir, true)
            val info = targetView.tag as? ItemInfo
            if (info != null) {
                info.cellX = cellX
                info.cellY = cellY
                info.spanX = spanX
                info.spanY = spanY
                launcher.modelWriter.modifyItemInDatabase(
                    info, info.container, info.screenId, cellX, cellY, spanX, spanY
                )
            }
            updateTargetLayout()
        }
    }

    private fun snapToFolder() {
        dragLayer.getViewRectRelativeToSelf(targetView, tmpRect)
        val lp = layoutParams as? BaseDragLayer.LayoutParams ?: return
        lp.customPosition = true
        lp.x = tmpRect.left - backgroundPadding
        lp.y = tmpRect.top - backgroundPadding
        lp.width = tmpRect.width() + 2 * backgroundPadding
        lp.height = tmpRect.height() + 2 * backgroundPadding
        baselineRect.set(lp.x, lp.y, lp.x + lp.width, lp.y + lp.height)

        val dp = resources.displayMetrics.density
        val inset = (18f * dp).roundToInt()
        val edge = (28f * dp)
        if (this::leftHandleWrap.isInitialized) {
            (leftHandleWrap.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.marginStart = if (lp.x <= edge) inset else 0
                leftHandleWrap.layoutParams = it
            }
        }
        if (this::rightHandleWrap.isInitialized) {
            (rightHandleWrap.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.marginEnd = if (lp.x + lp.width >= dragLayer.width - edge) inset else 0
                rightHandleWrap.layoutParams = it
            }
        }
        updateChip()
        requestLayout()
    }

    companion object {
        @JvmStatic
        fun showForFolder(folder: FolderIcon?, cellLayout: CellLayout?) {
            if (folder == null || cellLayout == null || folder.parent == null) return
            val activity = runCatching { Launcher.getLauncher(cellLayout.context) }.getOrNull() ?: return
            val dragLayer = activity.dragLayer as? DragLayer ?: return
            closeAllOpenViewsExcept(activity, TYPE_ACTION_POPUP)

            val frame = BlueOSFolderResizeFrame(cellLayout.context)
            val lp = BaseDragLayer.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            lp.customPosition = true
            dragLayer.addView(frame, lp)
            frame.mIsOpen = true
            frame.setup(folder, cellLayout)
            frame.post { frame.snapToFolder() }
        }
    }
}
