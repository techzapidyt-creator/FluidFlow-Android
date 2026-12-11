package com.fluidflow.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.fluidflow.app.interaction.FluidInteractionController
import com.fluidflow.app.interaction.InteractionState
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Minimal overlay in the style of the O Relax fluid screen: the canvas fills
 * the screen and only a small back button is visible. A single button opens a
 * compact settings card, hidden by default. All callbacks run on the main
 * thread.
 */
class FluidUi(context: Context) {

    val root = FrameLayout(context)

    var onColorSelected: ((Int) -> Unit)? = null
    var onAutoColor: (() -> Unit)? = null
    var onBrushSizeChanged: ((Float) -> Unit)? = null
    var onSensitivityChanged: ((Float) -> Unit)? = null
    var onReset: (() -> Unit)? = null
    var onExit: (() -> Unit)? = null

    private val ctx = context

    private val backButton = roundButton("\u2190", "Close the fluid canvas")
    private val settingsButton = roundButton("\u22EF", "Show or hide the settings")
    private val hintView = TextView(context)

    private val controlsCard = LinearLayout(context)
    private val swatchRing = ArrayList<View>()
    private val brushValue = TextView(context)
    private val sensitivityValue = TextView(context)
    private var autoChip = TextView(context)

    private var panelVisible = false
    private var hintDismissed = false
    private var autoColor = true

    /** Selected palette colour, or null while the automatic colour is active. */
    var selectedColor: Int? = null
        private set

    init {
        root.clipChildren = false
        root.clipToPadding = false

        buildControls()
        buildHint()

        backButton.setOnClickListener { onExit?.invoke() }
        root.addView(
            backButton,
            FrameLayout.LayoutParams(dp(44), dp(44)).apply {
                gravity = Gravity.TOP or Gravity.START
                setMargins(dp(14), dp(14), 0, 0)
            }
        )

        settingsButton.setOnClickListener { setPanelVisible(!panelVisible) }
        root.addView(
            settingsButton,
            FrameLayout.LayoutParams(dp(44), dp(44)).apply {
                gravity = Gravity.TOP or Gravity.END
                setMargins(0, dp(14), dp(14), 0)
            }
        )

        root.addView(
            controlsCard,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM
                setMargins(dp(14), 0, dp(14), dp(14))
            }
        )

        root.addView(
            hintView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER }
        )

        applyInsets()
    }

    // ---------------------------------------------------------------- public

    /** The canvas shows no status text; a touch only removes the first hint. */
    fun setInteractionState(state: InteractionState) {
        if (state == InteractionState.TOUCHING) dismissHint()
    }

    /** Collapses the settings panel on compact (landscape) layouts. */
    fun setCompact(compact: Boolean) {
        if (compact && panelVisible) setPanelVisible(false)
        if (compact) hintView.visibility = View.GONE
    }

    // --------------------------------------------------------------- layout

    private fun buildControls() {
        controlsCard.orientation = LinearLayout.VERTICAL
        controlsCard.setPadding(dp(18), dp(16), dp(18), dp(16))
        controlsCard.background = card()
        controlsCard.elevation = dp(10).toFloat()
        controlsCard.visibility = View.GONE
        controlsCard.alpha = 0f

        val colorHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        colorHeader.addView(
            sectionLabel("COLOR"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        autoChip = makeChip("Auto") { selectAutoColor() }
        colorHeader.addView(autoChip)
        controlsCard.addView(colorHeader)

        controlsCard.addView(
            buildPalette(),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        )

        val brushHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brushHeader.addView(
            sectionLabel("BRUSH SIZE"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        brushValue.apply {
            setTextColor(Color.parseColor("#C7D2E4"))
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        brushHeader.addView(brushValue)
        controlsCard.addView(
            brushHeader,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        )

        val brushBar = makeSeekBar(initial = DEFAULT_BRUSH_FRACTION) { fraction ->
            brushValue.text = "${(fraction * 100).roundToInt()}%"
            onBrushSizeChanged?.invoke(fraction)
        }
        brushValue.text = "${(DEFAULT_BRUSH_FRACTION * 100).roundToInt()}%"
        controlsCard.addView(brushBar, sliderParams())

        val sensitivityHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sensitivityHeader.addView(
            sectionLabel("TOUCH SENSITIVITY"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        sensitivityValue.apply {
            setTextColor(Color.parseColor("#C7D2E4"))
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        sensitivityHeader.addView(sensitivityValue)
        controlsCard.addView(
            sensitivityHeader,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )

        val sensitivityBar = makeSeekBar(initial = DEFAULT_SENSITIVITY_FRACTION) { fraction ->
            sensitivityValue.text = String.format(Locale.US, "%.1fx", sensitivityFor(fraction))
            onSensitivityChanged?.invoke(fraction)
        }
        sensitivityValue.text =
            String.format(Locale.US, "%.1fx", sensitivityFor(DEFAULT_SENSITIVITY_FRACTION))
        controlsCard.addView(sensitivityBar, sliderParams())

        val resetButton = makeButton("Clear canvas", "Remove all paint from the canvas").apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { onReset?.invoke() }
        }
        controlsCard.addView(
            resetButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        )

        updateColorState()
    }

    private fun buildPalette(): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        PALETTE.forEachIndexed { index, entry ->
            val ring = FrameLayout(ctx)
            val dot = View(ctx)
            val dotSize = dp(30)
            dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(entry.argb)
            }
            ring.addView(
                dot,
                FrameLayout.LayoutParams(dotSize, dotSize).apply { gravity = Gravity.CENTER }
            )
            ring.contentDescription = entry.name
            ring.isClickable = true
            ring.isFocusable = true
            ring.setOnClickListener { selectColor(index) }
            ring.foreground = ripple(radiusDp = 22)
            swatchRing.add(ring)
            row.addView(
                ring,
                LinearLayout.LayoutParams(0, dp(44), 1f)
            )
        }
        return row
    }

    private fun buildHint() {
        hintView.text = "Drag your finger to paint"
        hintView.setTextColor(Color.parseColor("#B4BECD"))
        hintView.textSize = 13f
        hintView.letterSpacing = 0.04f
        hintView.setPadding(dp(18), dp(9), dp(18), dp(9))
        hintView.background = pill(Color.parseColor("#99121A26"))
    }

    private fun selectColor(index: Int) {
        autoColor = false
        selectedColor = PALETTE[index].argb
        updateColorState()
        onColorSelected?.invoke(PALETTE[index].argb)
    }

    private fun selectAutoColor() {
        autoColor = true
        selectedColor = null
        updateColorState()
        onAutoColor?.invoke()
    }

    private fun updateColorState() {
        swatchRing.forEachIndexed { index, ring ->
            val selected = selectedColor != null && PALETTE[index].argb == selectedColor
            ring.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (selected) {
                    setColor(Color.parseColor("#33FFFFFF"))
                    setStroke(dp(2), ACCENT)
                } else {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), Color.parseColor("#22FFFFFF"))
                }
            }
            ring.isSelected = selected
        }

        autoChip.text = if (autoColor) "AUTO ON" else "AUTO"
        autoChip.setTextColor(
            if (autoColor) Color.parseColor("#04121A") else Color.parseColor("#C7D2E4")
        )
        autoChip.background = pill(
            if (autoColor) ACCENT else Color.parseColor("#2A3446")
        )
        autoChip.isSelected = autoColor
    }

    private fun setPanelVisible(visible: Boolean) {
        panelVisible = visible
        controlsCard.animate().cancel()
        if (visible) {
            dismissHint()
            controlsCard.visibility = View.VISIBLE
            controlsCard.alpha = 0f
            controlsCard.translationY = dp(28).toFloat()
            controlsCard.animate().alpha(1f).translationY(0f).setDuration(200).start()
        } else {
            controlsCard.animate().alpha(0f).translationY(dp(28).toFloat())
                .setDuration(140)
                .withEndAction { controlsCard.visibility = View.GONE }
                .start()
        }
        settingsButton.alpha = if (visible) 0.45f else 0.85f
    }

    private fun dismissHint() {
        if (hintDismissed) return
        hintDismissed = true
        hintView.animate().alpha(0f).setDuration(400).withEndAction {
            hintView.visibility = View.GONE
        }.start()
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            (backButton.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = dp(14) + bars.top
                leftMargin = dp(14) + bars.left
            }
            (settingsButton.layoutParams as FrameLayout.LayoutParams).apply {
                topMargin = dp(14) + bars.top
                rightMargin = dp(14) + bars.right
            }
            (controlsCard.layoutParams as FrameLayout.LayoutParams).apply {
                bottomMargin = dp(14) + bars.bottom
                leftMargin = dp(14) + bars.left
                rightMargin = dp(14) + bars.right
            }
            backButton.requestLayout()
            settingsButton.requestLayout()
            controlsCard.requestLayout()
            insets
        }
    }

    // --------------------------------------------------------------- helpers

    @SuppressLint("ClickableViewAccessibility")
    private fun makeSeekBar(initial: Float, onChange: (Float) -> Unit): SeekBar {
        val bar = SeekBar(ctx)
        bar.max = 100
        bar.progress = (initial * 100).roundToInt()
        bar.progressTintList = ColorStateList.valueOf(ACCENT)
        bar.thumbTintList = ColorStateList.valueOf(ACCENT)
        bar.progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#2A3446"))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                onChange(progress / 100f)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        bar.contentDescription = "Slider"
        return bar
    }

    private fun makeButton(label: String, description: String): TextView {
        return TextView(ctx).apply {
            text = label
            contentDescription = description
            setTextColor(Color.parseColor("#E6EDF9"))
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            letterSpacing = 0.02f
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = buttonBackground()
            isClickable = true
            isFocusable = true
            foreground = ripple()
        }
    }

    private fun makeChip(label: String, onClick: () -> Unit): TextView {
        return TextView(ctx).apply {
            text = label
            textSize = 10f
            letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            foreground = ripple(radiusDp = 20)
            setOnClickListener { onClick() }
        }
    }

    private fun roundButton(label: String, description: String): TextView {
        return TextView(ctx).apply {
            text = label
            contentDescription = description
            setTextColor(Color.parseColor("#E8EEF9"))
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            alpha = 0.85f
            background = circleFill()
            isClickable = true
            isFocusable = true
            foreground = ripple(radiusDp = 22)
        }
    }

    private fun sliderParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2) }

    private fun sectionLabel(textValue: String): TextView = TextView(ctx).apply {
        text = textValue
        setTextColor(Color.parseColor("#8A93A6"))
        textSize = 10f
        letterSpacing = 0.14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun card(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(22).toFloat()
        setColor(Color.parseColor("#F210151F"))
        setStroke(dp(1), Color.parseColor("#1FFFFFFF"))
    }

    private fun buttonBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(14).toFloat()
        setColor(Color.parseColor("#FF1B2333"))
        setStroke(dp(1), Color.parseColor("#1AFFFFFF"))
    }

    private fun circleFill(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#7310151F"))
        setStroke(dp(1), Color.parseColor("#26FFFFFF"))
    }

    private fun pill(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(20).toFloat()
        setColor(color)
    }

    private fun ripple(radiusDp: Int = 14): Drawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(
            ColorStateList.valueOf(Color.parseColor("#33FFFFFF")),
            null,
            mask
        )
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), ctx.resources.displayMetrics)
            .roundToInt()

    /** One selectable palette entry. */
    private data class PaletteEntry(val argb: Int, val name: String)

    companion object {
        const val DEFAULT_BRUSH_FRACTION = 0.42f
        const val DEFAULT_SENSITIVITY_FRACTION = 0.35f

        private val ACCENT = Color.parseColor("#FF56E1FF")

        private val PALETTE = arrayOf(
            PaletteEntry(0xFF56E1FF.toInt(), "Cyan"),
            PaletteEntry(0xFFFF5FA2.toInt(), "Magenta"),
            PaletteEntry(0xFFB57BFF.toInt(), "Violet"),
            PaletteEntry(0xFFA6FF4D.toInt(), "Lime"),
            PaletteEntry(0xFFFFC24B.toInt(), "Amber"),
            PaletteEntry(0xFF5C8BFF.toInt(), "Blue")
        )

        fun brushRadiusFor(fraction: Float): Float =
            FluidInteractionController.MIN_BRUSH_RADIUS +
                fraction.coerceIn(0f, 1f) *
                (FluidInteractionController.MAX_BRUSH_RADIUS - FluidInteractionController.MIN_BRUSH_RADIUS)

        fun sensitivityFor(fraction: Float): Float =
            FluidInteractionController.MIN_SENSITIVITY +
                fraction.coerceIn(0f, 1f) *
                (FluidInteractionController.MAX_SENSITIVITY - FluidInteractionController.MIN_SENSITIVITY)
    }
}
