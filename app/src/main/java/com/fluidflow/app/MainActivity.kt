package com.fluidflow.app

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.fluidflow.app.render.FluidSurfaceView
import com.fluidflow.app.ui.FluidUi

/**
 * Single full-screen activity: the fluid canvas is drawn by
 * [FluidSurfaceView] and the controls live in a [FluidUi] overlay.
 */
class MainActivity : Activity() {

    private lateinit var surfaceView: FluidSurfaceView
    private lateinit var ui: FluidUi
    private var paused = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val root = FrameLayout(this)
        surfaceView = FluidSurfaceView(this)
        root.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        ui = FluidUi(this)
        root.addView(
            ui.root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)
        wireControls()
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ui.setCompact(true)
        }
        hideSystemBars()
    }

    private fun wireControls() {
        surfaceView.setBrushColor(FluidUi.defaultColor)
        surfaceView.setBrushRadius(FluidUi.brushRadiusFor(FluidUi.DEFAULT_BRUSH_FRACTION))
        surfaceView.setSensitivity(FluidUi.sensitivityFor(FluidUi.DEFAULT_SENSITIVITY_FRACTION))

        ui.onColorSelected = { color -> surfaceView.setBrushColor(color) }
        ui.onBrushSizeChanged = { fraction -> surfaceView.setBrushRadius(FluidUi.brushRadiusFor(fraction)) }
        ui.onSensitivityChanged = { fraction ->
            surfaceView.setSensitivity(FluidUi.sensitivityFor(fraction))
        }
        ui.onReset = { surfaceView.resetCanvas() }
        ui.onPauseToggled = {
            paused = !paused
            surfaceView.setPaused(paused)
            ui.setPaused(paused)
        }
        surfaceView.onInteractionStateChanged = { state -> ui.setInteractionState(state) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ui.setCompact(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        surfaceView.onResume()
    }

    override fun onPause() {
        surfaceView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        surfaceView.release()
        super.onDestroy()
    }
}
