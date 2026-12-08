package `in`.nishantapps.vesper.ui.components



import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

/**
 * Blur and refract only the already-rendered feed underneath the floating capsules.
 * The glass controls themselves are composited afterwards, so glyphs stay sharp.
 */
@Composable
internal fun rememberGlassRefraction(nav: Rect?, mini: Rect?, header: Rect?, drag: Rect?, addWidget: Rect?, done: Rect?, dialog: Rect?, enabled: Boolean, miniCornerRadius:Dp=32.dp): RenderEffect? {
    val density = LocalDensity.current
    val divergence = with(density) { 5.dp.toPx() }
    val blurRadius = with(density) { 28.dp.toPx() }
    val dragRadius = with(density) { 24.dp.toPx() }
    val dialogRadius = with(density) { 28.dp.toPx() }
    val miniRadius=with(density){miniCornerRadius.toPx()}
    return remember(nav, mini, header, drag, addWidget, done, dialog, enabled, divergence, blurRadius, dragRadius, dialogRadius, miniRadius) {
        if (!enabled || Build.VERSION.SDK_INT < 33 || (nav == null && mini == null && header == null && drag == null && addWidget == null && done == null && dialog == null)) null
        else runCatching { createGlassRefraction(nav, mini, header, drag, addWidget, done, dialog, divergence, blurRadius, dragRadius, dialogRadius, miniRadius) }.getOrNull()
    }
}

@RequiresApi(33)
private fun createGlassRefraction(nav: Rect?, mini: Rect?, header: Rect?, drag: Rect?, addWidget: Rect?, done: Rect?, dialog: Rect?, divergence: Float, blurRadius: Float, dragRadius: Float, dialogRadius: Float, miniRadius:Float): RenderEffect {
    val shader = android.graphics.RuntimeShader(GLASS_SHADER)
    fun setBounds(name: String, rect: Rect?) {
        shader.setFloatUniform(name, rect?.left ?: 0f, rect?.top ?: 0f,
            rect?.width ?: 0f, rect?.height ?: 0f)
    }
    setBounds("navRect", nav)
    setBounds("miniRect", mini)
    setBounds("headerRect", header)
    setBounds("dragRect", drag)
    setBounds("addWidgetRect", addWidget)
    setBounds("doneRect", done)
    setBounds("dialogRect", dialog)
    shader.setFloatUniform("dialogRadius", dialogRadius)
    shader.setFloatUniform("miniRadius",miniRadius)
    shader.setFloatUniform("dragRadius", dragRadius)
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
uniform float4 dragRect;
uniform float4 addWidgetRect;
uniform float4 doneRect;
uniform float4 dialogRect;
uniform float dialogRadius;
uniform float miniRadius;
uniform float dragRadius;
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

float roundedCoverage(float2 p, float4 bounds, float radius) {
    if (bounds.z <= 0.0 || bounds.w <= 0.0) return 0.0;
    float r = min(radius, min(bounds.z, bounds.w)*0.5);
    float2 q = abs(p - bounds.xy - bounds.zw*0.5) - (bounds.zw*0.5-r);
    float d = length(max(q, float2(0.0))) + min(max(q.x,q.y),0.0) - r;
    return 1.0-smoothstep(-1.0,0.0,d);
}

float2 roundedLens(float2 p, float4 bounds, float radius) {
    if (bounds.z <= 0.0 || bounds.w <= 0.0) return p;
    float r = min(radius, min(bounds.z, bounds.w)*0.5);
    float2 center=bounds.xy+bounds.zw*0.5;
    float2 inner=max(bounds.zw*0.5-r,float2(0.0));
    float2 v=p-center-clamp(p-center,-inner,inner);
    float d=length(v);
    if(d<=0.001 || d>=r) return p;
    return p+v/d*divergence*smoothstep(0.0,r,d)*smoothstep(0.0,1.5,r-d);
}

half4 main(float2 p) {
    float mask = max(max(max(coverage(p, navRect), roundedCoverage(p, miniRect, miniRadius)), coverage(p, headerRect)),roundedCoverage(p, dragRect, dragRadius));
    mask = max(mask, max(coverage(p, addWidgetRect), coverage(p, doneRect)));
    mask = max(mask, roundedCoverage(p, dialogRect, dialogRadius));
    if (mask <= 0.0) return half4(0.0);
    float2 q = lens(p, navRect);
    q = roundedLens(q, miniRect, miniRadius);
    q = lens(q, headerRect);
    q = roundedLens(q, dragRect, dragRadius);
    q = roundedLens(q, dialogRect, dialogRadius);
    q = lens(q, addWidgetRect);
    q = lens(q, doneRect);
    return feed.eval(q) * half(mask);
}
"""
