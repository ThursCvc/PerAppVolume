package com.thurscvc.perappvolume

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val AURORA_SHADER_SRC = """
    uniform float2 uResolution;
    uniform float uAnimTime;
    uniform float4 uBound;
    uniform float uTranslateY;
    uniform float3 uPoints[4];
    uniform float2 uPointsAnim[4];
    uniform float4 uColors[4];
    uniform float uAlphaMulti;
    uniform float uNoiseScale;
    uniform float uPointRadiusMulti;
    uniform float uSaturateOffset;
    uniform float uLightOffset;

    float3 rgb2hsv(float3 c) {
        float4 K = float4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
        float4 p = mix(float4(c.bg, K.wz), float4(c.gb, K.xy), step(c.b, c.g));
        float4 q = mix(float4(p.xyw, c.r), float4(c.r, p.yzx), step(p.x, c.r));
        float d = q.x - min(q.w, q.y);
        float e = 1.0e-10;
        return float3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
    }

    float3 hsv2rgb(float3 c) {
        float4 K = float4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
        float3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
        return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
    }

    float hash(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.13);
        p3 += dot(p3, p3.yzx + 3.333);
        return fract((p3.x + p3.y) * p3.z);
    }

    float perlin(float2 x) {
        float2 i = floor(x);
        float2 f = fract(x);
        float a = hash(i);
        float b = hash(i + float2(1.0, 0.0));
        float c = hash(i + float2(0.0, 1.0));
        float d = hash(i + float2(1.0, 1.0));
        float2 u = f * f * (3.0 - 2.0 * f);
        return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x * u.y;
    }

    float gradientNoise(float2 uv) {
        return fract(52.9829189 * fract(dot(uv, float2(0.06711056, 0.00583715))));
    }

    half4 main(float2 fragCoord) {
        float2 vUv = fragCoord / uResolution;
        vUv.y = 1.0 - vUv.y;
        float2 uv = vUv;
        uv -= float2(0.0, uTranslateY);
        uv -= uBound.xy;
        uv /= uBound.zw;

        float4 color = float4(0.0);
        float noiseValue = perlin(vUv * uNoiseScale + float2(-uAnimTime, -uAnimTime));

        for (int i = 0; i < 4; i++) {
            float4 pointColor = uColors[i];
            pointColor.rgb *= pointColor.a;
            float2 point = uPointsAnim[i];
            float rad = uPoints[i].z * uPointRadiusMulti;

            float d = distance(uv, point);
            float pct = smoothstep(rad, 0.0, d);
            color.rgb = mix(color.rgb, pointColor.rgb, pct);
            color.a = mix(color.a, pointColor.a, pct);
        }

        float oppositeNoise = smoothstep(0.0, 1.0, noiseValue);
        color.rgb /= max(color.a, 0.0001);
        float3 hsv = rgb2hsv(color.rgb);
        hsv.y = mix(hsv.y, 0.0, oppositeNoise * uSaturateOffset);
        color.rgb = hsv2rgb(hsv);
        color.rgb += oppositeNoise * uLightOffset;

        color.a = clamp(color.a, 0.0, 1.0);
        color.a *= uAlphaMulti;

        color += (10.0 / 255.0) * gradientNoise(fragCoord.xy) - (5.0 / 255.0);
        return half4(color.rgb * color.a, color.a);
    }
"""

private val BASE_POINTS = floatArrayOf(
    0.8f, 0.2f, 1.0f,
    0.8f, 0.9f, 1.0f,
    0.2f, 0.9f, 1.0f,
    0.2f, 0.2f, 1.0f,
)

private val LIGHT_PALETTES = arrayOf(
    floatArrayOf(
        1.00f, 0.90f, 0.94f, 1.00f,
        1.00f, 0.84f, 0.89f, 1.00f,
        0.97f, 0.73f, 0.82f, 1.00f,
        0.64f, 0.65f, 0.98f, 1.00f,
    ),
    floatArrayOf(
        0.58f, 0.74f, 1.00f, 1.00f,
        1.00f, 0.90f, 0.93f, 1.00f,
        0.74f, 0.76f, 1.00f, 1.00f,
        0.97f, 0.77f, 0.84f, 1.00f,
    ),
    floatArrayOf(
        0.98f, 0.86f, 0.90f, 1.00f,
        0.60f, 0.73f, 0.98f, 1.00f,
        0.92f, 0.93f, 1.00f, 1.00f,
        0.56f, 0.69f, 1.00f, 1.00f,
    ),
)

private val DARK_PALETTES = arrayOf(
    floatArrayOf(
        0.20f, 0.06f, 0.88f, 0.40f,
        0.30f, 0.14f, 0.55f, 0.50f,
        0.00f, 0.64f, 0.96f, 0.50f,
        0.11f, 0.16f, 0.83f, 0.40f,
    ),
    floatArrayOf(
        0.07f, 0.15f, 0.79f, 0.50f,
        0.62f, 0.21f, 0.67f, 0.50f,
        0.06f, 0.25f, 0.84f, 0.50f,
        0.00f, 0.20f, 0.78f, 0.50f,
    ),
    floatArrayOf(
        0.58f, 0.30f, 0.74f, 0.40f,
        0.27f, 0.18f, 0.60f, 0.50f,
        0.66f, 0.26f, 0.62f, 0.50f,
        0.12f, 0.16f, 0.70f, 0.60f,
    ),
)

@Composable
internal fun HyperOsAuroraBackground(
    modifier: Modifier = Modifier,
    alpha: () -> Float = { 1f },
) {
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val shader = remember { RuntimeShader(AURORA_SHADER_SRC) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val animatedPoints = remember { FloatArray(8) }
    val blendedColors = remember { FloatArray(16) }

    var elapsedSeconds by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var startNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos == 0L) startNanos = frameNanos
                elapsedSeconds = (frameNanos - startNanos) / 1_000_000_000f
            }
        }
    }

    val palettes = if (isDark) DARK_PALETTES else LIGHT_PALETTES
    val saturateOffset = if (isDark) 0.17f else 0.20f
    val lightOffset = if (isDark) 0.0f else 0.16f
    val alphaMulti = if (isDark) 0.92f else 0.88f

    Canvas(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha().coerceIn(0f, 1f)
        },
    ) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f) return@Canvas

        val t = elapsedSeconds

        // Gently orbit the 4 soft light points for organic HyperOS-like motion.
        val phase = t * 0.32f
        for (i in 0 until 4) {
            val baseX = BASE_POINTS[i * 3]
            val baseY = BASE_POINTS[i * 3 + 1]
            val offsetAngle = phase + i * (PI.toFloat() * 0.5f)
            animatedPoints[i * 2] = baseX + 0.18f * cos(offsetAngle)
            animatedPoints[i * 2 + 1] = baseY + 0.16f * sin(offsetAngle * 0.85f)
        }

        // Smoothly cross-fade between the 3 color palettes over time.
        val cyclePos = (t / 7.5f) % palettes.size
        val idxA = cyclePos.toInt() % palettes.size
        val idxB = (idxA + 1) % palettes.size
        val frac = cyclePos - cyclePos.toInt()
        val smoothFrac = frac * frac * (3f - 2f * frac)
        val paletteA = palettes[idxA]
        val paletteB = palettes[idxB]
        for (i in 0 until 16) {
            blendedColors[i] = paletteA[i] + (paletteB[i] - paletteA[i]) * smoothFrac
        }

        shader.setFloatUniform("uResolution", width, height)
        shader.setFloatUniform("uAnimTime", t * 0.12f)
        shader.setFloatUniform("uBound", 0f, 0f, 1f, 1f)
        shader.setFloatUniform("uTranslateY", 0f)
        shader.setFloatUniform("uPoints", BASE_POINTS)
        shader.setFloatUniform("uPointsAnim", animatedPoints)
        shader.setFloatUniform("uColors", blendedColors)
        shader.setFloatUniform("uAlphaMulti", alphaMulti)
        shader.setFloatUniform("uNoiseScale", 1.5f)
        shader.setFloatUniform("uPointRadiusMulti", 1.35f)
        shader.setFloatUniform("uSaturateOffset", saturateOffset)
        shader.setFloatUniform("uLightOffset", lightOffset)

        drawRect(brush = brush)
    }
}
