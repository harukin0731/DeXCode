package com.example.dexcode.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.TextView
import com.example.dexcode.util.dp

class AppSurface(private val context: Context, val dark: Boolean) {
    val background=if(dark)Color.rgb(18,23,32) else Color.rgb(241,245,251)
    val card=if(dark)Color.rgb(28,35,47) else Color.WHITE
    val ink=if(dark)Color.rgb(234,239,248) else Color.rgb(30,43,63)
    val muted=if(dark)Color.rgb(157,172,194) else Color.rgb(100,116,138)
    val accent=if(dark)Color.rgb(151,193,255) else Color.rgb(37,95,195)
    val line=if(dark)Color.rgb(49,63,83) else Color.rgb(219,228,240)
    /** Editor header and menu surfaces. Every screen takes its colors from this one class. */
    val chrome=if(dark)Color.rgb(23,28,37) else Color.rgb(242,246,252)
    val raised=if(dark)Color.rgb(39,50,69) else Color.rgb(232,240,254)
    val selected=if(dark)Color.rgb(47,65,91) else Color.rgb(216,231,255)
    val danger=if(dark)Color.rgb(255,151,151) else Color.rgb(178,48,59)
    val success=if(dark)Color.rgb(96,193,152) else Color.rgb(22,112,80)
    val successContainer=if(dark)Color.rgb(25,58,44) else Color.rgb(227,243,234)
    /** Filled primary buttons with white text (the dark-mode accent is too light for white). */
    val accentFill=if(dark)Color.rgb(59,91,219) else Color.rgb(37,95,195)

    /** Dialogs follow this palette, not the system theme, so they match the screen that opened them. */
    fun dialogTitle(value: String)=label(value,20f).apply {
        setTypeface(null,Typeface.BOLD);setPadding(context.dp(24),context.dp(20),context.dp(24),context.dp(6))
    }
    /**
     * Styles a shown dialog. On phones (narrower than 600dp) it becomes an action sheet: full width,
     * attached to the bottom edge with a grab handle, sliding up; elsewhere a centered card.
     */
    fun style(dialog: androidx.appcompat.app.AlertDialog) {
        val window=dialog.window
        if(window!=null && context.resources.configuration.screenWidthDp<SHEET_BELOW_DP) {
            window.setBackgroundDrawable(SheetBackground(background,line,muted,context.dp(24).toFloat(),context.resources.displayMetrics.density))
            window.setGravity(Gravity.BOTTOM)
            window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            window.setWindowAnimations(com.example.dexcode.R.style.SheetAnimation)
            val decor=window.decorView
            // The sheet reaches the bottom edge, its content stays above the gesture bar and below the
            // grab handle, and a sheet as tall as the screen keeps clear of the status bar.
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window,false)
            if(android.os.Build.VERSION.SDK_INT>=30) window.attributes=window.attributes.apply { fitInsetsTypes=0 }
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(decor){view,insets->
                val bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.ime())
                val screen=view.rootView.resources.displayMetrics.heightPixels
                val tall=view.height>0 && view.height>=screen-bars.top-context.dp(8)
                view.setPadding(0,context.dp(14)+if(tall)bars.top else 0,0,bars.bottom); insets
            }
            decor.addOnLayoutChangeListener{view,_,top,_,bottom,_,oldTop,_,oldBottom->
                if(bottom-top!=oldBottom-oldTop)view.requestApplyInsets()
            }
            decor.requestApplyInsets()
            // The enter animation has already run by the time a shown dialog is styled; slide in here.
            decor.post {
                decor.translationY=decor.height.toFloat()
                decor.animate().translationY(0f).setDuration(220).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        } else window?.setBackgroundDrawable(shape(background,24,false))
        listOf(android.content.DialogInterface.BUTTON_POSITIVE,android.content.DialogInterface.BUTTON_NEGATIVE,
            android.content.DialogInterface.BUTTON_NEUTRAL).forEach {dialog.getButton(it)?.setTextColor(accent)}
    }

    /** True where dialogs open as action sheets. */
    val sheets get()=context.resources.configuration.screenWidthDp<SHEET_BELOW_DP

    /** Rounded top corners, a hairline on top and a centered grab handle. */
    private class SheetBackground(private val color: Int, private val border: Int, private val handle: Int,
                                  private val radius: Float, private val density: Float): android.graphics.drawable.Drawable() {
        private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val path=android.graphics.Path()
        override fun draw(canvas: android.graphics.Canvas) {
            val b=bounds
            path.reset()
            path.addRoundRect(android.graphics.RectF(b), floatArrayOf(radius,radius,radius,radius,0f,0f,0f,0f), android.graphics.Path.Direction.CW)
            paint.style=android.graphics.Paint.Style.FILL; paint.color=color
            canvas.drawPath(path,paint)
            paint.style=android.graphics.Paint.Style.STROKE; paint.strokeWidth=density; paint.color=border
            canvas.drawPath(path,paint)
            paint.style=android.graphics.Paint.Style.FILL; paint.color=Color.argb(110,Color.red(handle),Color.green(handle),Color.blue(handle))
            val w=36*density; val h=4*density; val top=b.top+8*density
            canvas.drawRoundRect(b.exactCenterX()-w/2,top,b.exactCenterX()+w/2,top+h,h/2,h/2,paint)
        }
        override fun setAlpha(alpha: Int)=Unit
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?)=Unit
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity()=android.graphics.PixelFormat.TRANSLUCENT
    }

    companion object { const val SHEET_BELOW_DP=600 }
    /** A text field with its label above and an optional helper below; it grows with the font scale. */
    fun input(hintText: String = "", value: String = "", mono: Boolean = false)=android.widget.EditText(context).apply {
        hint=hintText;setText(value);setSingleLine(true);textSize=15f
        setTextColor(ink);setHintTextColor(muted)
        if(mono)typeface=Typeface.MONOSPACE
        minHeight=context.dp(48);setPadding(context.dp(14),context.dp(10),context.dp(14),context.dp(10))
        background=shape(card,12)
    }
    /**
     * The one retry / reconnect control every screen uses: icon and label in a compact filled pill,
     * sized to its text instead of stretching across the window.
     */
    fun retryButton(value: String, action: ()->Unit)=label(value,14f).apply {
        gravity=Gravity.CENTER_VERTICAL;minimumHeight=context.dp(44);minHeight=context.dp(44)
        setPadding(context.dp(14),0,context.dp(18),0)
        setTypeface(null,Typeface.BOLD);setTextColor(Color.WHITE)
        setCompoundDrawablesRelativeWithIntrinsicBounds(HeaderIconDrawable(HeaderIcon.RELOAD,Color.WHITE,context.dp(18)),null,null,null)
        compoundDrawablePadding=context.dp(8)
        background=RippleDrawable(ColorStateList.valueOf(0x33ffffff),GradientDrawable().apply {
            setColor(accentFill);cornerRadius=context.dp(22).toFloat()
        },null)
        isFocusable=true;setOnClickListener{action()}
    }
    fun shape(color: Int=card, radius: Int=16, border: Boolean=true)=GradientDrawable().apply {
        setColor(color);cornerRadius=context.dp(radius).toFloat();if(border)setStroke(context.dp(1),line)
    }
    fun ripple(color: Int=card)=RippleDrawable(ColorStateList.valueOf(0x337faaff),shape(color),null)
    fun label(value: String,size: Float=14f,secondary: Boolean=false)=TextView(context).apply {
        text=value;textSize=size;setTextColor(if(secondary)muted else ink)
    }
    fun button(value: String,primary: Boolean=false,action: ()->Unit)=label(value,14f).apply {
        gravity=Gravity.CENTER;minimumHeight=context.dp(48);setPadding(context.dp(16),0,context.dp(16),0)
        setTypeface(null,Typeface.BOLD);setTextColor(if(primary){if(dark)this@AppSurface.background else Color.WHITE}else accent)
        background=if(primary)ripple(accent) else ripple(card)
        isFocusable=true;setOnClickListener{action()}
    }
}
