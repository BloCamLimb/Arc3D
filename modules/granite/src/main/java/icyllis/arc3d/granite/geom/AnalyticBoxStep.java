/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2024-2026 BloCamLimb <pocamelards@gmail.com>
 *
 * Arc3D is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * Arc3D is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with Arc3D. If not, see <https://www.gnu.org/licenses/>.
 */

package icyllis.arc3d.granite.geom;

import icyllis.arc3d.compiler.ShaderDataType;
import icyllis.arc3d.core.*;
import icyllis.arc3d.engine.Engine.PrimitiveType;
import icyllis.arc3d.engine.Engine.VertexAttribType;
import icyllis.arc3d.engine.*;
import icyllis.arc3d.engine.VertexInputLayout.Attribute;
import icyllis.arc3d.engine.VertexInputLayout.AttributeSet;
import icyllis.arc3d.granite.*;
import icyllis.arc3d.granite.shading.VaryingHandler;
import icyllis.arc3d.sketch.RRect;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.util.Formatter;

import static org.lwjgl.system.MemoryUtil.*;

/**
 * This technology draws zero-area lines (round cap, square cap, butt cap),
 * shaped lines (round, square; fill, stroke, stroke and fill), rectangles
 * (fill, stroke, stroke and fill; round join, miter join), rounded rectangles
 * with circular corners (fill, stroke, stroke and fill; four corners can have
 * different radii), circle (fill, stroke, stroke and fill), using analytic
 * distance and gradient.
 * <p>
 * Always use instanced rendering, without index buffer, without uniforms,
 * emits coverage. Supports solid color, supports over-stroking,
 * supports device-independent antialiasing, supports 32 bit-per-channel color input,
 * support lines in local coordinates, supports any local-to-device transforms.
 */
public class AnalyticBoxStep extends GeometryStep {
    // this renderer is always (GPU side) faster than AnalyticRRectStep

    /*
     * Per-vertex attributes.
     */
    public static final Attribute CORNER_ID =
            new Attribute("CornerID", VertexAttribType.kUInt, ShaderDataType.kUInt);
    public static final Attribute POSITION =
            new Attribute("Position", VertexAttribType.kFloat3, ShaderDataType.kFloat3);

    /*
     * Per-instance attributes.
     */

    /**
     * (left, top, right, bottom) or ((startX, startY), (stopX, stopY))
     */
    public static final Attribute LOCAL_RECT =
            new Attribute("LocalRect", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    /**
     * X is corner radius for rect or half width for line.<br>
     * Y,Z,W are corner radii for TR, BR, BL.
     */
    public static final Attribute RADII =
            new Attribute("Radii", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    /**
     * X is stroke radius if stroked, or -1.0 if filled.<br>
     * Y is local AA radius.
     */
    public static final Attribute STROKE =
            new Attribute("Stroke", VertexAttribType.kFloat2, ShaderDataType.kFloat2);
    /**
     * Bitfield: <br>
     * 16-32 bits: painter's depth; <br>
     * 4-5 bits: join; <br>
     * 0-2 bits: type; <br>
     * join=0: round, join=1: miter; <br>
     * type=0: rect, type=1: butt line, type=2 round line; <br>
     */
    public static final Attribute FLAGS_AND_DEPTH =
            new Attribute("FlagsAndDepth", VertexAttribType.kUInt, ShaderDataType.kUInt);

    public static final AttributeSet VERTEX_ATTRIBS =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_VERTEX,
                    CORNER_ID, POSITION);
    public static final AttributeSet INSTANCE_ATTRIBS =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_INSTANCE,
                    SOLID_COLOR, LOCAL_RECT, RADII, STROKE, FLAGS_AND_DEPTH, MODEL_VIEW);

    private static final int kVertexCount = 18;
    private final BufferSliceInfo mVertexBuffer;

    public AnalyticBoxStep(StaticBufferManager bufferManager) {
        super("AnalyticBoxStep",
                "",
                VERTEX_ATTRIBS, INSTANCE_ATTRIBS,
                (FLAG_PERFORM_SHADING | FLAG_EMIT_COVERAGE | FLAG_OUTSET_BOUNDS_FOR_AA |
                        FLAG_USE_NON_AA_INNER_FILL | FLAG_HANDLE_SOLID_COLOR),
                PrimitiveType.kTriangleStrip,
                CommonDepthStencilSettings.kDirectDepthGreaterPass
        );
        // the mesh COULD generate overlapped triangles, so Greater to avoid double blending

        var vertexBuffer = new BufferSliceInfo();
        var vertexWriter = bufferManager.getVertexWriter(4 * 4 * kVertexCount,
                vertexBuffer);
        if (vertexWriter != NULL) {
            final var dst = memByteBuffer(vertexWriter, 4 * 4 * kVertexCount);
            // construct an octagon ring, 16 triangles
            final float kOctOffset = MathUtil.SQRT2 - 1;
            final float kSinPi8 = 0.382683432f;
            final float kCosPi8 = 0.923579533f;
            // TL -> TR -> BR -> BL
            dst
                    .putInt(0).putFloat(-1).putFloat(-kOctOffset).putFloat(1)
                    .putInt(0).putFloat(-kCosPi8).putFloat(-kSinPi8).putFloat(-1)
                    .putInt(0).putFloat(-kOctOffset).putFloat(-1).putFloat(1)
                    .putInt(0).putFloat(-kSinPi8).putFloat(-kCosPi8).putFloat(-1)
                    //
                    .putInt(1).putFloat(kOctOffset).putFloat(-1).putFloat(1)
                    .putInt(1).putFloat(kSinPi8).putFloat(-kCosPi8).putFloat(-1)
                    .putInt(1).putFloat(1).putFloat(-kOctOffset).putFloat(1)
                    .putInt(1).putFloat(kCosPi8).putFloat(-kSinPi8).putFloat(-1)
                    //
                    .putInt(2).putFloat(1).putFloat(kOctOffset).putFloat(1)
                    .putInt(2).putFloat(kCosPi8).putFloat(kSinPi8).putFloat(-1)
                    .putInt(2).putFloat(kOctOffset).putFloat(1).putFloat(1)
                    .putInt(2).putFloat(kSinPi8).putFloat(kCosPi8).putFloat(-1)
                    //
                    .putInt(3).putFloat(-kOctOffset).putFloat(1).putFloat(1)
                    .putInt(3).putFloat(-kSinPi8).putFloat(kCosPi8).putFloat(-1)
                    .putInt(3).putFloat(-1).putFloat(kOctOffset).putFloat(1)
                    .putInt(3).putFloat(-kCosPi8).putFloat(kSinPi8).putFloat(-1)
                    // close
                    .putInt(0).putFloat(-1).putFloat(-kOctOffset).putFloat(1)
                    .putInt(0).putFloat(-kCosPi8).putFloat(-kSinPi8).putFloat(-1);
        }
        mVertexBuffer = vertexBuffer;

        assert vertexStride() == 16;
        assert instanceStride() == 96;
    }

    @Override
    public void emitVaryings(VaryingHandler varyingHandler, boolean useStepSolidColor) {
        // the local coords, center point is (0,0)
        varyingHandler.addVarying("f_RectEdge", ShaderDataType.kFloat2);
        // half width, half height, stroke radius, stroke offset
        varyingHandler.addVarying("f_Size", ShaderDataType.kFloat4,
                VaryingHandler.kCanBeFlat_Interpolation);
        // corner radii
        varyingHandler.addVarying("f_Radii", ShaderDataType.kFloat4,
                VaryingHandler.kCanBeFlat_Interpolation);
        if (useStepSolidColor) {
            // solid color
            varyingHandler.addVarying("f_Color", ShaderDataType.kFloat4,
                    VaryingHandler.kCanBeFlat_Interpolation);
        }
    }

    @Override
    public void emitVertexDefinitions(Formatter vs) {
        // Checks whether 'q' lies within the shape inset by 'e';
        // 'skip' specifies a corner to skip (or pass 4 to skip nothing)
        // TL TR BR BL
        vs.format("""
                bool insideInset(float2 q, float2 size, float4 radii, float e, uint skip) {
                    if (any(greaterThan(abs(q), size - e)))
                        return false;
                
                    float4 ux = float4(-q.x, q.x, q.x, -q.x) + radii - size.x;
                    float4 uy = float4(-q.y, -q.y, q.y, q.y) + radii - size.y;
                
                    float4 rho = max(radii - e, 0.0);
                    float4 cut = min(min(ux, uy), ux * ux + uy * uy - rho * rho);
                    if (skip < 4u) cut[skip] = -1.0;
                
                    return !any(greaterThan(cut, float4(0.0)));
                }
                """);
    }

    @Override
    public void emitVertexGeomCode(Formatter vs,
                                   @NonNull String worldPosVar,
                                   @Nullable String localPosVar, boolean useStepSolidColor) {
        // scale x, translate x, scale y, translate y
        vs.format("""
                float2 scale = (%1$s.zw - %1$s.xy) * 0.5;
                float2 translate = (%1$s.xy + %1$s.zw) * 0.5;
                """, LOCAL_RECT.name());

        // rect edge = (size + stroke radius + local AA radius) * corner selector

        // for miter join (== 1), always inner stroke and increase size

        // type != 0, handle line
        // cos(atan(x)) = inversesqrt(1+x^2)
        // sin(atan(x)) = cos(atan(x)) * x
        vs.format("""
                    uint flags = FlagsAndDepth;
                    float join = float((flags >> 4u) & 1u);
                    uint type = flags & 3u;
                    
                    float localAARadius = Stroke.y;
                    float strokeRad = max(Stroke.x, 0.0);
                    float2 strokeParams = float2(Stroke.x, join * strokeRad);

                    float2 size;
                    float4 radii;
                    if (type != 0u) {
                        float len = length(scale);
                        size = float2(len, Radii.x);
                        radii = float4(type == 2u ? Radii.x : 0.0);
                    } else {
                        size = scale;
                        radii = Radii;
                    }
                    
                    f_Size = float4(size + strokeParams.y, strokeParams);
                    f_Radii = radii;
                    
                    float ring = Position.z;
                    float2 pos = Position.xy;
                    float2 dir = sign(pos);
                    float R = radii[CornerID];
                    
                    float2 localEdge;
                    if (ring > 0) {
                        float e = strokeRad + localAARadius;
                        // use sharp angles if miter join
                        localEdge = dir * (size - R) + mix(pos, sign(pos), join) * (R + e);
                    } else if (strokeParams.x < 0.0) {
                        localEdge = float2(0);
                    } else {
                        float e = strokeRad + localAARadius;
                        float2 q = dir * (size - max(R, e)) + pos * max(R - e, 0.0);
                        bool ok = insideInset(float2(0), size, radii, e, 4u) &&
                                  insideInset(q, size, radii, e, CornerID);
                        localEdge = ok ? q : float2(0);
                    }
                    
                    f_RectEdge = localEdge;
                    
                    if (type != 0u) {
                        float2 cs = normalize(scale);
                        localEdge = float2x2(cs.x,cs.y,-cs.y,cs.x) * localEdge;
                    }
                    """);

        if (useStepSolidColor) {
            // setup pass through color
            vs.format("%s = %s;\n", "f_Color", SOLID_COLOR.name());
        }

        // setup position
        vs.format("""
                float2 localPos = localEdge + translate;
                """);
        // A float2 is promoted to a float3 if we add perspective via the matrix
        vs.format("float3 devicePos = %s * float3(localPos, 1.0);\n",
                MODEL_VIEW.name());
        vs.format("float4 %s = float4(devicePos.xy, float(FlagsAndDepth >> 16u) / 65535.0, devicePos.z);\n",
                worldPosVar);
        if (localPosVar != null) {
            vs.format("%s = localPos;\n", localPosVar);
        }
    }

    @Override
    public void emitFragmentColorCode(Formatter fs, String outputColor) {
        // setup pass through color
        fs.format("%s = %s;\n", outputColor, "f_Color");
    }

    @Override
    public void emitFragmentCoverageCode(Formatter fs, String outputCoverage) {
        fs.format("""
                float2 p = f_RectEdge;
                float2 size = f_Size.xy;
                float4 radii = f_Radii;
                float s;
                float d;
                float2 grad;
                """);
        // compute distance and gradient
        fs.format("""
                if (all(lessThanEqual(radii, float4(min(size.x, size.y))))) {
                    float2 rr = p.y > 0.0 ? radii.zw : radii.yx;
                    float  r = p.x > 0.0 ? rr.x : rr.y;
                    float2 da = abs(p) - size + r;
                    float  g = max(da.x, da.y);
                    float2 q = max(da, 0.0);
                    float  l = length(q);
                    d = min(g, 0.0) + l - r;
                    s = sign(d);
                    grad = sign(p) * (g>0.0 ? q/l : (da.x>da.y ? float2(1,0) : float2(0,1)));
                } else {
                    float w = size.x, h = size.y;
                
                    float2 sgn[4] = float2[](float2(-1,-1), float2(1,-1), float2(1,1), float2(-1,1));
                
                    float2 lo[4] = float2[](float2(radii.x - w, -h), float2(w, radii.y - h),
                                            float2(radii.w - w,  h), float2(-w, radii.x - h));
                    float2 hi[4] = float2[](float2(w - radii.y, -h), float2(w, h - radii.z),
                                            float2(w - radii.z,  h), float2(-w, h - radii.w));
                    float2 en[4] = float2[](float2(0,-1), float2(1,0), float2(0,1), float2(-1,0));
                
                    float  best = 1e30;
                    float2 diff = float2(0.0), nrm = float2(0.0);
                    bool inside = all(lessThanEqual(abs(p), size));
                
                    for (int i = 0; i < 4; ++i) {
                        float2 v = p - min(max(p, lo[i]), hi[i]);
                        float dist = length(v);
                        if (dist < best) { best = dist; diff = v; nrm = en[i]; }
                
                        float  R = radii[i];
                        float2 q = p - sgn[i] * (size - R);
                        float2 u = q * sgn[i];
                        if (u.x > 0.0 && u.y > 0.0) {
                            float len = length(q);
                            float2 n = q / len;
                            float da = abs(len - R);
                            if (da < best) { best = da; diff = n * (len - R); nrm = n; }
                            if (len > R) inside = false;
                        }
                    }
                
                    s = inside ? -1.0 : 1.0;
                    d = s * best;
                    grad = best > 0.0 ? diff * (s / best) : nrm;
                }
                """);

        // apply stroke offset and stroke radius
        // use L2-norm of device gradient and linear interpolation
        fs.format("""
                    float2 strokeParams = f_Size.zw;
                    float strokeRad = strokeParams.x;
                    d += strokeParams.y;
                    
                    float2 devGrad = grad * float2x2(dFdx(p), dFdy(p));
                    float invlen = inversesqrt(dot(devGrad, devGrad));
                    float D = d*invlen;
                    
                    float a,b;
                    if (strokeRad >= 0.0) {
                        float W = mix(strokeRad * invlen, 0.5, strokeRad == 0.0);
                        a = D - W;
                        b = D + W;
                    } else {
                        a = D;
                        b = D + 2.0 * min(size.x, size.y) * invlen;
                    }
                    """);
        assert outputCoverage != null;
        fs.format("%s = float4(saturate(b + 0.5) - saturate(a + 0.5));\n", outputCoverage);

        if (false) {
            // close to Gaussian
            fs.format("""
                    float base = 1.0-saturate(abs(dis)/radii.y);
                    float edgeAlpha = 0.5*(1.0-sign(dis)*(1.0-base*base*base));
                    float seed1 = SV_FragCoord.x;
                    float seed2 = SV_FragCoord.y;
                    float noise1 = (
                        fract(seed1+12.34567*
                        fract(100.*(abs(seed1*0.91)+seed2+94.68)*
                        fract((abs(seed2*0.41)+45.46)*
                        fract((abs(seed2)+757.21)*
                        fract(seed1*0.0171))))))
                        * 1.0038 - 0.00185;
                    edgeAlpha = saturate(edgeAlpha+edgeAlpha*(noise1-0.5)*radii.z);
                    """);
            assert outputCoverage != null;
            fs.format("""
                        %s = vec4(edgeAlpha);
                        """, outputCoverage);
        }
    }

    @Override
    public void writeMesh(MeshDrawWriter writer, Draw draw,
                          float @Nullable[] solidColor,
                          boolean mayRequireLocalCoords) {
        writer.beginInstances(mVertexBuffer, null, kVertexCount);
        long instanceData = writer.appendInstances(1);
        if (solidColor != null) {
            MemoryUtil.memPutFloat(instanceData, solidColor[0]);
            MemoryUtil.memPutFloat(instanceData + 4, solidColor[1]);
            MemoryUtil.memPutFloat(instanceData + 8, solidColor[2]);
            MemoryUtil.memPutFloat(instanceData + 12, solidColor[3]);
        } else {
            // 0.0F is 0s
            MemoryUtil.memPutInt(instanceData, 0);
            MemoryUtil.memPutInt(instanceData + 4, 0);
            MemoryUtil.memPutInt(instanceData + 8, 0);
            MemoryUtil.memPutInt(instanceData + 12, 0);
        }
        int type;
        boolean isRect;
        if (draw.mGeometry instanceof Rect r) {
            // local rect
            MemoryUtil.memPutFloat(instanceData + 16, r.mLeft);
            MemoryUtil.memPutFloat(instanceData + 20, r.mTop);
            MemoryUtil.memPutFloat(instanceData + 24, r.mRight);
            MemoryUtil.memPutFloat(instanceData + 28, r.mBottom);
            MemoryUtil.memPutFloat(instanceData + 32, 0);
            MemoryUtil.memPutFloat(instanceData + 36, 0);
            MemoryUtil.memPutFloat(instanceData + 40, 0);
            MemoryUtil.memPutFloat(instanceData + 44, 0);
            type = 0;
            isRect = true;
        } else if (draw.mGeometry instanceof BoxShape shape) {
            // local rect
            float radius = shape.mRadius;
            MemoryUtil.memPutFloat(instanceData + 16, shape.mLeft);
            MemoryUtil.memPutFloat(instanceData + 20, shape.mTop);
            MemoryUtil.memPutFloat(instanceData + 24, shape.mRight);
            MemoryUtil.memPutFloat(instanceData + 28, shape.mBottom);
            MemoryUtil.memPutFloat(instanceData + 32, radius);
            MemoryUtil.memPutFloat(instanceData + 36, radius);
            MemoryUtil.memPutFloat(instanceData + 40, radius);
            MemoryUtil.memPutFloat(instanceData + 44, radius);
            type = shape.mType;
            isRect = radius == 0;
        } else {
            RRect rr = (RRect) draw.mGeometry;
            float[] radii = rr.getRadii();
            MemoryUtil.memPutFloat(instanceData + 16, rr.left());
            MemoryUtil.memPutFloat(instanceData + 20, rr.top());
            MemoryUtil.memPutFloat(instanceData + 24, rr.right());
            MemoryUtil.memPutFloat(instanceData + 28, rr.bottom());
            MemoryUtil.memPutFloat(instanceData + 32, radii[RRect.kUpperLeftX]);
            MemoryUtil.memPutFloat(instanceData + 36, radii[RRect.kUpperRightX]);
            MemoryUtil.memPutFloat(instanceData + 40, radii[RRect.kLowerRightX]);
            MemoryUtil.memPutFloat(instanceData + 44, radii[RRect.kLowerLeftX]);
            type = 0;
            isRect = false;
        }
        MemoryUtil.memPutFloat(instanceData + 48, draw.mHalfWidth);
        MemoryUtil.memPutFloat(instanceData + 52, draw.mAARadius);
        // only butt/square line and rect can have miter join
        int join = (type == 2 || isRect) && draw.mJoinLimit >= MathUtil.SQRT2 ? 16 : 0;
        MemoryUtil.memPutInt(instanceData + 56, (draw.clipDepth() << 16) | (join | type));
        draw.mTransform.store(instanceData + 60);
    }
}
