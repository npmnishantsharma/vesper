package com.afterglow.recordroom

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Blur and refract only the already-rendered feed underneath the floating capsules.
 * The glass controls themselves are composited afterwards, so glyphs stay sharp.
 */
@Composable
internal fun rememberGlassRefraction(nav: Rect?, mini: Rect?, header: Rect?, enabled: Boolean): RenderEffect? {
    val density = LocalDensity.current
    val divergence = with(density) { 5.dp.toPx() }
    val blurRadius = with(density) { 28.dp.toPx() }
    return remember(nav, mini, header, enabled, divergence, blurRadius) {
        if (!enabled || Build.VERSION.SDK_INT < 33 || (nav == null && mini == null && header == null)) null
        else runCatching { createGlassRefraction(nav, mini, header, divergence, blurRadius) }.getOrNull()
    }
}

@RequiresApi(33)
private fun createGlassRefraction(nav: Rect?, mini: Rect?, header: Rect?, divergence: Float, blurRadius: Float): RenderEffect {
    val shader = android.graphics.RuntimeShader(GLASS_SHADER)
    fun setBounds(name: String, rect: Rect?) {
        shader.setFloatUniform(name, rect?.left ?: 0f, rect?.top ?: 0f,
            rect?.width ?: 0f, rect?.height ?: 0f)
    }
    setBounds("navRect", nav)
    setBounds("miniRect", mini)
    setBounds("headerRect", header)
    shader.setFloatUniform("divergence", divergence)
    // GPU blur first; the shader masks and refracts that blurred image. Composite it
    // onto an untouched copy of the feed so only the capsule interiors are frosted.
    val blur = android.graphics.RenderEffect.createBlurEffect(
        blurRadius, blurRadius, android.graphics.Shader.TileMode.CLAMP
    )
    val maskedLens = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "feed")
    val frostedGlass = android.graphics.RenderEffect.createChainEffect(maskedLens, blur)
    val original = android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
    return android.graphics.RenderEffect.createBlendModeEffect(
        original, frostedGlass, android.graphics.BlendMode.SRC_OVER
    ).asComposeRenderEffect()
}

// Coordinates are in physical pixels. The capsule's medial axis gives a
// continuous normal at both rounded ends and along its straight sides.
// Sampling farther along that normal creates a mildly diverging lens.
private const val GLASS_SHADER = """
uniform shader feed;
uniform float4 navRect;
uniform float4 miniRect;
uniform float4 headerRect;
uniform float divergence;

float2 lens(float2 p, float4 b) {
    if (b.z <= 0.0 || b.w <= 0.0) return p;
    float r = min(b.z, b.w) * 0.5;
    float2 center = b.xy + b.zw * 0.5;
    float axis = max(b.z * 0.5 - r, 0.0);
    float2 closest = float2(clamp(p.x, center.x - axis, center.x + axis), center.y);
    float2 v = p - closest;
    float d = length(v);
    if (d >= r || d < 0.001) return p;
    float edge = d / r;
    // Smooth interior, stronger curved rim, no discontinuity outside the glass.
    float bend = (0.18 * edge + 0.82 * smoothstep(0.42, 0.94, edge))
        * smoothstep(0.0, 1.5, r - d);
    return p + v / d * divergence * bend;
}

// Antialiased capsule mask. Pixels outside both surfaces are transparent so
// the unfiltered original feed remains visible in the final composition.
float coverage(float2 p, float4 b) {
    if (b.z <= 0.0 || b.w <= 0.0) return 0.0;
    float r = min(b.z, b.w) * 0.5;
    float2 center = b.xy + b.zw * 0.5;
    float axis = max(b.z * 0.5 - r, 0.0);
    float2 closest = float2(clamp(p.x, center.x - axis, center.x + axis), center.y);
    return 1.0 - smoothstep(-1.0, 0.0, length(p - closest) - r);
}

half4 main(float2 p) {
    float mask = max(max(coverage(p, navRect), coverage(p, miniRect)), coverage(p, headerRect));
    if (mask <= 0.0) return half4(0.0);
    float2 q = lens(p, navRect);
    q = lens(q, miniRect);
    q = lens(q, headerRect);
    return feed.eval(q) * half(mask);
}
"""
