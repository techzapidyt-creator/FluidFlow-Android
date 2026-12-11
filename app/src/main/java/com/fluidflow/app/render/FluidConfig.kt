package com.fluidflow.app.render

/** Numeric tuning values for the fluid simulation. */
internal object FluidConfig {

    /** Resolution of the velocity / pressure grids, measured on the long edge. */
    const val SIM_RESOLUTION = 192

    /** Resolution of the dye texture, measured on the long edge. */
    const val DYE_RESOLUTION = 720

    /** Velocity lost per second. */
    const val VELOCITY_DISSIPATION = 0.22f

    /** Dye brightness lost per second. */
    const val DYE_DISSIPATION = 0.10f

    /** Jacobi pressure-solver iterations per frame. */
    const val PRESSURE_ITERATIONS = 20

    /** Scale applied to the pressure gradient during projection. */
    const val PRESSURE = 0.8f

    /** Vorticity confinement strength. */
    const val CURL_STRENGTH = 22f

    /** Largest frame delta used for one simulation step, in seconds. */
    const val MAX_DT = 1f / 30f

    /** Clamp for a single injected velocity sample (texels per second). */
    const val MAX_SPLAT_VELOCITY = 220.0f

    /** Base dye radius in UV units for the smallest brush. */
    const val MIN_SPLAT_RADIUS = 0.006f

    /** Dye radius in UV units for the largest brush. */
    const val MAX_SPLAT_RADIUS = 0.055f
}
