package com.aminsambung.fotostudio

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

/**
 * Motion blur sintetis: blur searah gerak kamera (hasil analisa), panjangnya mengikuti
 * kecepatan gerak x sudut shutter. Tidak mensimulasikan gerak objek.
 */
class MotionBlurEffect(
    private val a: VideoAnalysis,
    private val vx: FloatArray,
    private val vy: FloatArray,
    private val offsetUs: Long
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram =
        MotionBlurProgram(a, vx, vy, offsetUs, useHdr)
}

private const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

private const val FRAGMENT = """
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uBlurVec;
varying vec2 vTexSamplingCoord;
void main() {
  vec4 acc = vec4(0.0);
  for (int i = 0; i < 16; i++) {
    float t = float(i) / 15.0 - 0.5;
    acc += texture2D(uTexSampler, vTexSamplingCoord + uBlurVec * t);
  }
  gl_FragColor = acc / 16.0;
}
"""

private class MotionBlurProgram(
    private val a: VideoAnalysis,
    private val vx: FloatArray,
    private val vy: FloatArray,
    private val offsetUs: Long,
    useHdr: Boolean
) : BaseGlShaderProgram(useHdr, 1) {

    private val program: GlProgram = try {
        GlProgram(VERTEX, FRAGMENT)
    } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
    }

    init {
        try {
            program.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(inputWidth, inputHeight)

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val pos = (presentationTimeUs + offsetUs - a.startUs).toFloat() / a.stepUs
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uBlurVec", floatArrayOf(sampleAt(vx, pos), sampleAt(vy, pos)))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program.delete()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }
}
