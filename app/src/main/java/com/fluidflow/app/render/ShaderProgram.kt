package com.fluidflow.app.render

import android.opengl.GLES30

/**
 * A linked GLSL program with a small uniform-location cache.
 *
 * Instances are owned by the simulation or the renderer and must be released
 * from the GL thread.
 */
internal class ShaderProgram(vertexSource: String, fragmentSource: String) {

    var id: Int = 0
        private set

    private val uniforms = HashMap<String, Int>()

    init {
        val vertex = GlUtils.compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fragment = GlUtils.compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        id = GlUtils.linkProgram(vertex, fragment)
    }

    fun use() {
        GLES30.glUseProgram(id)
    }

    fun uniformLocation(name: String): Int =
        uniforms.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun setFloat(name: String, value: Float) {
        GLES30.glUniform1f(uniformLocation(name), value)
    }

    fun setInt(name: String, value: Int) {
        GLES30.glUniform1i(uniformLocation(name), value)
    }

    fun setVec2(name: String, x: Float, y: Float) {
        GLES30.glUniform2f(uniformLocation(name), x, y)
    }

    fun setVec3(name: String, x: Float, y: Float, z: Float) {
        GLES30.glUniform3f(uniformLocation(name), x, y, z)
    }

    fun release() {
        if (id != 0) {
            GLES30.glDeleteProgram(id)
            id = 0
            uniforms.clear()
        }
    }
}
