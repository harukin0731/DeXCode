package com.example.dexcode.ui

import android.content.Context
import android.view.ViewGroup

/**
 * Lays its children out left to right and wraps to a new line when the next one does not fit, so a
 * row of buttons never runs off a narrow window or a phone sheet. Children keep their own size.
 */
class FlowRow(context: Context, private val spacing: Int, private val lineSpacing: Int = spacing) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        var x = 0
        var lineHeight = 0
        var height = 0
        var widest = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            // A child never gets more than the whole line; text inside it ellipsizes instead.
            child.measure(getChildMeasureSpec(MeasureSpec.makeMeasureSpec(available, if (bounded) MeasureSpec.AT_MOST else MeasureSpec.UNSPECIFIED), 0, child.layoutParams.width),
                getChildMeasureSpec(heightMeasureSpec, 0, child.layoutParams.height))
            if (bounded && x > 0 && x + child.measuredWidth > available) {
                height += lineHeight + lineSpacing
                x = 0; lineHeight = 0
            }
            x += child.measuredWidth + spacing
            widest = maxOf(widest, x - spacing)
            lineHeight = maxOf(lineHeight, child.measuredHeight)
        }
        height += lineHeight
        setMeasuredDimension(resolveSize(widest + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val available = r - l - paddingLeft - paddingRight
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        var x = 0
        var y = paddingTop
        var lineHeight = 0
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            if (x > 0 && x + child.measuredWidth > available) {
                y += lineHeight + lineSpacing
                x = 0; lineHeight = 0
            }
            val left = if (rtl) r - l - paddingRight - x - child.measuredWidth else paddingLeft + x
            child.layout(left, y, left + child.measuredWidth, y + child.measuredHeight)
            x += child.measuredWidth + spacing
            lineHeight = maxOf(lineHeight, child.measuredHeight)
        }
    }

    override fun generateDefaultLayoutParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(p: LayoutParams) = LayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?) = p != null
}
