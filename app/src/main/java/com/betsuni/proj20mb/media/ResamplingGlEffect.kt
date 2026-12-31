package com.betsuni.proj20mb.media

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.C
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.betsuni.proj20mb.model.ScalingFilter
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.min

/**
 * Factory helper returning the Media3 video effects needed to resize frames to
 * [targetWidth] x [targetHeight] using a separable two-pass anti-aliased filter
 * (Lanczos-3 or Catmull-Rom Bicubic), keeping the pipeline zero-copy on GPU.
 */
@UnstableApi
object ResamplingEffects {

    fun create(
        targetWidth: Int,
        targetHeight: Int,
        filter: ScalingFilter
    ): List<GlEffect> {
        return listOf(
            // Pass 1: Horizontal resample (inW x inH -> targetWidth x inH)
            SeparableResampleEffect(
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                filter = filter,
                isHorizontal = true
            ),
            // Pass 2: Vertical resample (targetWidth x inH -> targetWidth x targetHeight)
            SeparableResampleEffect(
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                filter = filter,
                isHorizontal = false
            )
        )
    }
}

@UnstableApi
private class SeparableResampleEffect(
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val filter: ScalingFilter,
    private val isHorizontal: Boolean
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return SeparableResampleShaderProgram(
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            filter = filter,
            isHorizontal = isHorizontal,
            useHdr = useHdr
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return if (isHorizontal) {
            inputWidth == targetWidth
        } else {
            inputHeight == targetHeight
        }
    }
}

@UnstableApi
private class SeparableResampleShaderProgram(
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val filter: ScalingFilter,
    private val isHorizontal: Boolean,
    useHdr: Boolean
) : BaseGlShaderProgram(/* useHighPrecisionColorComponents= */ useHdr, /* texturePoolCapacity= */ 1) {

    private var glProgram: GlProgram? = null
    private var currentInputWidth = C.LENGTH_UNSET
    private var currentInputHeight = C.LENGTH_UNSET
    private var currentOutputWidth = C.LENGTH_UNSET
    private var currentOutputHeight = C.LENGTH_UNSET

    init {
        val fragmentShader = buildFragmentShader(filter, useHdr)
        glProgram = try {
            GlProgram(VERTEX_SHADER, fragmentShader).apply {
                setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
            }
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        } catch (e: IOException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        currentInputWidth = inputWidth
        currentInputHeight = inputHeight
        currentOutputWidth = if (isHorizontal) targetWidth else inputWidth
        currentOutputHeight = if (isHorizontal) inputHeight else targetHeight
        return Size(currentOutputWidth, currentOutputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: throw VideoFrameProcessingException("GlProgram not initialized")
        try {
            program.use()
            program.setSamplerTexIdUniform(
                "uTexSampler",
                inputTexId,
                /* texUnitIndex= */ 0,
                GLES20.GL_NEAREST
            )

            val inputDim = (if (isHorizontal) currentInputWidth else currentInputHeight).toFloat()
            val outputDim = (if (isHorizontal) currentOutputWidth else currentOutputHeight).toFloat()
            val scale = outputDim / inputDim
            // Widening the filter support when downscaling makes it truly anti-aliased.
            val filterScale = min(1.0f, scale)
            val baseRadius = if (filter == ScalingFilter.LANCZOS3) 3.0f else 2.0f
            val support = (baseRadius / filterScale).coerceAtMost(MAX_SUPPORT_TEXELS.toFloat())
            val halfTaps = ceil(support).toInt().coerceIn(1, MAX_SUPPORT_TEXELS)

            program.setFloatsUniform(
                "uDirection",
                if (isHorizontal) floatArrayOf(1.0f, 0.0f) else floatArrayOf(0.0f, 1.0f)
            )
            program.setFloatUniform("uInputDim", inputDim)
            program.setFloatUniform("uFilterScale", filterScale)
            program.setFloatUniform("uSupport", support)
            program.setIntUniform("uHalfTaps", halfTaps)

            program.bindAttributesAndUniforms()
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram?.delete()
            glProgram = null
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        // Covers up to ~10x downscale ratio with Lanczos-3 (radius 3 * 10 = 30 taps/side).
        private const val MAX_SUPPORT_TEXELS = 32

        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
              gl_Position = aFramePosition;
              vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
            }
        """

        private fun buildFragmentShader(filter: ScalingFilter, useHdr: Boolean): String {
            val kernelFunction = when (filter) {
                ScalingFilter.LANCZOS3 -> """
                    const float PI = 3.14159265358979323846;
                    float sinc(float x) {
                      if (abs(x) < 1e-4) return 1.0;
                      float px = PI * x;
                      return sin(px) / px;
                    }
                    float filterWeight(float x) {
                      float ax = abs(x);
                      if (ax >= 3.0) return 0.0;
                      return sinc(x) * sinc(x / 3.0);
                    }
                """

                ScalingFilter.BICUBIC, ScalingFilter.BILINEAR -> """
                    // Catmull-Rom cubic (B = 0, C = 0.5)
                    float filterWeight(float x) {
                      float ax = abs(x);
                      if (ax < 1.0) {
                        return (1.5 * ax - 2.5) * ax * ax + 1.0;
                      } else if (ax < 2.0) {
                        return ((-0.5 * ax + 2.5) * ax - 4.0) * ax + 2.0;
                      }
                      return 0.0;
                    }
                """
            }

            // Clamp negative ringing lobes while keeping HDR highlights (> 1.0) intact.
            val clampExpression = if (useHdr) {
                "vec4(max(acc.rgb, 0.0), clamp(acc.a, 0.0, 1.0))"
            } else {
                "clamp(acc, 0.0, 1.0)"
            }

            return """
                precision highp float;
                uniform sampler2D uTexSampler;
                uniform vec2 uDirection;
                uniform float uInputDim;
                uniform float uFilterScale;
                uniform float uSupport;
                uniform int uHalfTaps;
                varying vec2 vTexSamplingCoord;

                $kernelFunction

                void main() {
                  float srcCoord = dot(vTexSamplingCoord, uDirection) * uInputDim;
                  float baseCoord = floor(srcCoord - 0.5) + 0.5;
                  float maxCoord = uInputDim - 0.5;
                  vec2 orthoBase = vTexSamplingCoord * (vec2(1.0) - uDirection);

                  vec4 acc = vec4(0.0);
                  float weightSum = 0.0;

                  // Symmetric loop around the nearest input texel center.
                  for (int i = -$MAX_SUPPORT_TEXELS; i <= $MAX_SUPPORT_TEXELS; i++) {
                    if (i < -uHalfTaps || i > uHalfTaps) continue;
                    float sampleTexel = baseCoord + float(i);
                    float dist = sampleTexel - srcCoord;
                    if (abs(dist) > uSupport) continue;

                    float w = filterWeight(dist * uFilterScale);
                    if (w == 0.0) continue;

                    float clampedUv = clamp(sampleTexel, 0.5, maxCoord) / uInputDim;
                    vec2 uv = orthoBase + uDirection * clampedUv;
                    acc += texture2D(uTexSampler, uv) * w;
                    weightSum += w;
                  }

                  if (weightSum > 0.0) {
                    acc /= weightSum;
                  } else {
                    acc = texture2D(uTexSampler, vTexSamplingCoord);
                  }
                  gl_FragColor = $clampExpression;
                }
            """.trimIndent()
        }
    }
}
