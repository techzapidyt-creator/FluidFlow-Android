package com.fluidflow.app.render

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the shader sources against accidental damage. Every program must be a
 * GLSL ES 3.00 shader with an entry point and the uniforms the Kotlin code
 * sets, otherwise the app would fail at runtime on a device.
 */
class ShaderSourcesTest {

    private val fragments = mapOf(
        "splat" to Shaders.SPLAT,
        "advection" to Shaders.ADVECTION,
        "divergence" to Shaders.DIVERGENCE,
        "curl" to Shaders.CURL,
        "vorticity" to Shaders.VORTICITY,
        "pressure" to Shaders.PRESSURE,
        "gradient" to Shaders.GRADIENT_SUBTRACT,
        "display" to Shaders.DISPLAY
    )

    @Test
    fun vertexShaderIsGles3WithEntryPoint() {
        assertValid(Shaders.VERTEX)
        assertTrue(Shaders.VERTEX.contains("uniform vec2 uTexelSize;"))
        assertTrue(Shaders.VERTEX.contains("layout(location = 0) in vec2 aPosition;"))
    }

    @Test
    fun allFragmentShadersAreGles3WithEntryPoint() {
        for ((name, source) in fragments) {
            assertValid(source)
            assertTrue("$name must declare an output", source.contains("out vec4 fragColor;"))
        }
    }

    @Test
    fun fragmentShadersDeclareUniformsUsedByKotlin() {
        assertUniforms("splat", "uTarget", "uAspect", "uColor", "uPoint", "uRadius")
        assertUniforms("advection", "uVelocity", "uSource", "uVelocityTexelSize", "uDt", "uDissipation")
        assertUniforms("divergence", "uVelocity")
        assertUniforms("curl", "uVelocity")
        assertUniforms("vorticity", "uVelocity", "uCurl", "uCurlStrength", "uDt")
        assertUniforms("pressure", "uPressure", "uDivergence")
        assertUniforms("gradient", "uPressure", "uVelocity")
        assertUniforms("display", "uTexture")
    }

    @Test
    fun simulationParametersAreStable() {
        assertTrue(FluidConfig.SIM_RESOLUTION in 64..512)
        assertTrue(FluidConfig.DYE_RESOLUTION >= FluidConfig.SIM_RESOLUTION)
        assertTrue(FluidConfig.PRESSURE_ITERATIONS in 10..60)
        assertTrue(FluidConfig.MAX_DT > 0f)
        assertTrue(FluidConfig.MIN_SPLAT_RADIUS < FluidConfig.MAX_SPLAT_RADIUS)
    }

    private fun assertValid(source: String) {
        assertTrue("Missing GLSL ES 3.00 header", source.trimStart().startsWith("#version 300 es"))
        assertTrue("Missing main()", source.contains("void main()"))
        assertTrue("Missing precision qualifier", source.contains("precision highp float;"))
    }

    private fun assertUniforms(shader: String, vararg uniforms: String) {
        val source = fragments.getValue(shader)
        for (uniform in uniforms) {
            assertTrue(
                "$shader shader must declare uniform $uniform",
                Regex("uniform\\s+\\w+\\s+$uniform\\s*;").containsMatchIn(source)
            )
        }
    }
}
