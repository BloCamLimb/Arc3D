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
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.util.Formatter;

import static org.lwjgl.system.MemoryUtil.*;

/**
 * This technology draws zero-area arcs (round cap, butt cap),
 * shaped arcs (round, butt; fill, stroke, stroke and fill; round join, miter join),
 * pies (circular sector) (fill, stroke, stroke and fill; round join, miter join),
 * using analytic distance and gradient.
 * <p>
 * The arc must be circular, not elliptical. Shares many similarities with {@link AnalyticBoxStep}.
 */
public class AnalyticArcStep extends GeometryStep {

    /*
     * Per-vertex attributes.
     */
    public static final Attribute POSITION =
            new Attribute("Position", VertexAttribType.kFloat3, ShaderDataType.kFloat3);

    /*
     * Per-instance attributes.
     */

    /**
     * (center X, center Y, start angle, sweep angle)
     */
    public static final Attribute LOCAL_ARC =
            new Attribute("LocalArc", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    /**
     * X is circle radius.<br>
     * Y is stroke radius if stroked, or -1.0 if filled.<br>
     * Z is local AA radius.
     */
    public static final Attribute RADII =
            new Attribute("Radii", VertexAttribType.kFloat3, ShaderDataType.kFloat3);
    /**
     * W is half width for open arcs.
     */
    public static final Attribute RADII_ARC =
            new Attribute("Radii", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    /**
     * Bitfield: <br>
     * 16-32 bits: painter's depth; <br>
     * 4-5 bits: join; <br>
     * join=0: round, join=1: miter; <br>
     */
    public static final Attribute FLAGS_AND_DEPTH =
            new Attribute("FlagsAndDepth", VertexAttribType.kUInt, ShaderDataType.kUInt);

    public static final AttributeSet VERTEX_ATTRIBS =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_VERTEX,
                    POSITION);
    public static final AttributeSet INSTANCE_ATTRIBS =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_INSTANCE,
                    SOLID_COLOR, LOCAL_ARC, RADII, FLAGS_AND_DEPTH, MODEL_VIEW);
    public static final AttributeSet INSTANCE_ATTRIBS_FOR_ARC =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_INSTANCE,
                    SOLID_COLOR, LOCAL_ARC, RADII_ARC, FLAGS_AND_DEPTH, MODEL_VIEW);

    private final int mType;

    private static final int kVertexCount = 18;
    private final BufferSliceInfo mVertexBuffer;

    public static BufferSliceInfo createVertexBuffer(StaticBufferManager bufferManager) {
        var vertexBuffer = new BufferSliceInfo();
        var vertexWriter = bufferManager.getVertexWriter(4 * 3 * kVertexCount,
                vertexBuffer);
        if (vertexWriter != NULL) {
            final var dst = memFloatBuffer(vertexWriter, 3 * kVertexCount);
            // construct an octagon ring, 16 triangles
            final float kOctOffset = MathUtil.SQRT2 - 1;
            final float kSinPi8 = 0.382683432f;
            final float kCosPi8 = 0.923579533f;
            // TL -> TR -> BR -> BL
            dst
                    .put(-1).put(-kOctOffset).put(1)
                    .put(-kCosPi8).put(-kSinPi8).put(-1)
                    .put(-kOctOffset).put(-1).put(1)
                    .put(-kSinPi8).put(-kCosPi8).put(-1)
                    //
                    .put(kOctOffset).put(-1).put(1)
                    .put(kSinPi8).put(-kCosPi8).put(-1)
                    .put(1).put(-kOctOffset).put(1)
                    .put(kCosPi8).put(-kSinPi8).put(-1)
                    //
                    .put(1).put(kOctOffset).put(1)
                    .put(kCosPi8).put(kSinPi8).put(-1)
                    .put(kOctOffset).put(1).put(1)
                    .put(kSinPi8).put(kCosPi8).put(-1)
                    //
                    .put(-kOctOffset).put(1).put(1)
                    .put(-kSinPi8).put(kCosPi8).put(-1)
                    .put(-1).put(kOctOffset).put(1)
                    .put(-kCosPi8).put(kSinPi8).put(-1)
                    // close
                    .put(-1).put(-kOctOffset).put(1)
                    .put(-kCosPi8).put(-kSinPi8).put(-1);
        }
        return vertexBuffer;
    }

    public AnalyticArcStep(int type, BufferSliceInfo vertexBuffer) {
        super("AnalyticArcStep",
                switch (type) {
                    case ArcShape.kArc_Type -> "butt";
                    case ArcShape.kArcRound_Type -> "round";
                    case ArcShape.kArcSquare_Type -> "square";
                    case ArcShape.kPie_Type -> "pie";
                    case ArcShape.kChord_Type -> "chord";
                    default -> throw new AssertionError();
                },
                VERTEX_ATTRIBS, ArcShape.isOpenArc(type) ? INSTANCE_ATTRIBS_FOR_ARC : INSTANCE_ATTRIBS,
                FLAG_PERFORM_SHADING | FLAG_EMIT_COVERAGE | FLAG_OUTSET_BOUNDS_FOR_AA |
                        FLAG_HANDLE_SOLID_COLOR,
                PrimitiveType.kTriangleStrip,
                CommonDepthStencilSettings.kDirectDepthGreaterPass
        );
        mType = type;
        mVertexBuffer = vertexBuffer;

        assert vertexStride() == 12;
        assert instanceStride() == 84 || instanceStride() == 88;
    }

    @Override
    public void emitVaryings(VaryingHandler varyingHandler, boolean useStepSolidColor) {
        // the local coords, center point is (0,0)
        varyingHandler.addVarying("f_ArcEdge", ShaderDataType.kFloat2);
        // cos(sweepAngle), sin(sweepAngle)
        varyingHandler.addVarying("f_Span", ShaderDataType.kFloat2,
                VaryingHandler.kCanBeFlat_Interpolation);
        if (ArcShape.isOpenArc(mType)) {
            // circle radius, stroke radius, stroke offset, half width
            varyingHandler.addVarying("f_Radii", ShaderDataType.kFloat4,
                    VaryingHandler.kCanBeFlat_Interpolation);
        } else {
            // circle radius, stroke radius, stroke offset
            varyingHandler.addVarying("f_Radii", ShaderDataType.kFloat3,
                    VaryingHandler.kCanBeFlat_Interpolation);
        }
        if (useStepSolidColor) {
            // solid color
            varyingHandler.addVarying("f_Color", ShaderDataType.kFloat4,
                    VaryingHandler.kCanBeFlat_Interpolation);
        }
    }

    @Override
    public void emitVertexGeomCode(Formatter vs,
                                   @NonNull String worldPosVar,
                                   @Nullable String localPosVar,
                                   boolean useStepSolidColor) {
        // center x, center y, start angle, sweep angle
        vs.format("""
                float2 center = %1$s.xy;
                float2 angle = %1$s.zw;
                """, LOCAL_ARC.name());

        vs.format("""
                uint flags = FlagsAndDepth;
                float join = float((flags >> 4u) & 1u);
                float strokeRad = max(Radii.y, 0.0);
                float strokeOffset = join * strokeRad;
                """);
        // miter join requires outset
        vs.format("""
                float strokeOutset = mix(1.0, %f, join);
                """, MathUtil.SQRT2);
        if (ArcShape.isOpenArc(mType)) {
            // for square end, outset is the maximum of sin(x)+cos(x) = sqrt(2)
            vs.format("""
                    const float kOutset = %f;
                    """, mType == ArcShape.kArcSquare_Type ? MathUtil.SQRT2 : 1.0f);
            vs.format("""
                    float e = Radii.w * kOutset + strokeRad * strokeOutset + Radii.z;
                    float2 localEdge = (Radii.x + Position.z * e) * Position.xy;
                    """);
        } else {
            vs.format("""
                    float ring = Position.z;
                    float2 localEdge;
                    if (ring > 0)
                        localEdge = (Radii.x + strokeRad * strokeOutset + Radii.z) * Position.xy;
                    else
                        localEdge = float2(0);
                    """);
        }
        // the rotation is inverted for fragment's local arc
        // we always have a rect in local space
        vs.format("""
                float2 cs = float2(cos(angle.x), sin(angle.x));
                f_ArcEdge = float2x2(cs.x,-cs.y,cs.y,cs.x) * localEdge;
                f_Span = float2(cos(angle.y), sin(angle.y));
                """);
        if (ArcShape.isOpenArc(mType)) {
            vs.format("""
                    f_Radii = float4(Radii.xy, strokeOffset, Radii.w);
                    """);
        } else {
            vs.format("""
                    f_Radii = float3(Radii.xy, strokeOffset);
                    """);
        }

        if (useStepSolidColor) {
            // setup pass through color
            vs.format("%s = %s;\n", "f_Color", SOLID_COLOR.name());
        }

        // setup position
        vs.format("""
                float2 localPos = localEdge + center;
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
                float rad = f_Radii.x;
                float2 p = f_ArcEdge;
                float2 cs = f_Span;
                """);
        if (ArcShape.isOpenArc(mType)) {
            fs.format("""
                    float thick = f_Radii.w;
                    """);
        }

        fs.format("""
                float dis;
                float2 grad;
                
                float2 q = p;
                float sx = sign(p.x); q.x = abs(q.x);
                """);
        if (mType == ArcShape.kArc_Type) {
            fs.format("""
                    float2x2 rot = float2x2(cs.x,cs.y,-cs.y,cs.x);
                    q = rot * q;
                    
                    float lenQ = length(q);
                    float radialDiff = lenQ - rad;
                    
                    float3 sdGradQ1 = float3(
                        abs(radialDiff) - thick,
                        sign(radialDiff) * q / lenQ
                    );
                    
                    float dy = abs(rad - q.y) - thick;
                    float w = max(0.0, dy);
                    float L = length(float2(q.x, w));
                    float sQx = sign(q.x);
                    float sQy = sign(q.y - rad);
                    
                    float3 sdGradQ2 = float3(
                        sQx * L,
                        sQx * (q.x / L),
                        mix(0.0, sQx * (w / L) * sQy, dy > 0.0)
                    );
                    
                    float3 sdGradQ = sdGradQ1.x >= sdGradQ2.x ? sdGradQ1 : sdGradQ2;
                    
                    dis = sdGradQ.x;
                    
                    float2 gradPs = transpose(rot) * sdGradQ.yz;
                    grad = float2(gradPs.x * sx, gradPs.y);
                    """);
        } else if (mType == ArcShape.kArcRound_Type) {
            // the shader code is from IQ's article
            // see https://iquilezles.org/articles/distgradfunctions2d/
            // Arc - exact
            fs.format("""
                    if (cs.x*q.x > cs.y*q.y) {
                        float2 w = q - cs.yx * rad;
                        float d = length(w);
                        dis = d - thick;
                        grad = float2(sx*w.x, w.y) / d;
                    } else {
                        float l = length(p);
                        float w = l - rad;
                        dis = abs(w) - thick;
                        grad = sign(w) * p / l;
                    }
                    """);
        } else if (mType == ArcShape.kArcSquare_Type) {
            fs.format("""
                    float l = length(q);
                    float2x2 rot = float2x2(-cs.x,cs.y,cs.y,cs.x);
                    q = rot * q;
                    
                    bool mx = any(bool2(q.y>0.0, q.x>0.0));
                    bool my = q.x>0.0;
                    
                    float s_neg_cx = sign(-cs.x);
                    float2 q2 = float2(
                        mix(l * s_neg_cx, q.x, mx),
                        my ? q.y : l
                    );
                    
                    float dy = q2.y - rad;
                    float sy = sign(dy);
                    float2 qb = float2(q2.x - thick, abs(dy) - thick);
                    
                    float2 w = max(qb, 0.0);
                    float lw = length(w);
                    float m = max(qb.x, qb.y);
                    
                    dis = min(m, 0.0) + lw;
                    
                    float2 nw = w / lw;
                    float2 g3 = m > 0.0 ? nw : qb.x > qb.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                    float2 g2 = float2(g3.x, g3.y * sy);
                    float2 g1_pass = float2(mx ? g2.x : 0.0, my ? g2.y : 0.0);

                    float sg2x = g2.x * s_neg_cx;
                    float wl = (mx ? 0.0 : sg2x) + (my ? 0.0 : g2.y);
                    float2 g0 = transpose(rot) * g1_pass + wl * q / l;
            
                    grad = float2(g0.x * sx, g0.y);
                    """);
        } else if (mType == ArcShape.kPie_Type) {
            fs.format("""
                    float l = length(q);
                    float n = l - rad;
                    float2 w = q - cs.yx * clamp(dot(q,cs.yx), 0.0, rad);
                    float m = length(w) * sign(cs.x*q.x - cs.y*q.y);
                    float3 sdGrad1 = float3(m, w/m);
                    float3 sdGrad2 = float3(n, q/l);
                    float3 sdGrad = n>m ? sdGrad2 : sdGrad1;
                    dis = sdGrad.x;
                    grad = float2(sdGrad.y * sx, sdGrad.z);
                    """);
        } else if (mType == ArcShape.kChord_Type) {
            // cut disk
            fs.format("""
                    float h = cs.x * rad;
                    float w = sqrt(rad*rad - h*h);
                    float S = max( q.x*q.x*(h-rad) + w*w*(h+rad-2.0*q.y), h*q.x-w*q.y );
                    if (S<0) {
                        float l = length(p);
                        dis = l - rad;
                        grad = p / l;
                    } else if (q.x<w) {
                        dis = h - q.y;
                        grad = float2(0, -1);
                    } else {
                        float2 d = q - float2(w, h);
                        dis = length(d);
                        grad = d / dis;
                        grad.x *= sx;
                    }
                    """);
        } else {
            assert false;
        }

        // apply stroke offset and stroke radius
        // use L2-norm of device gradient and linear interpolation
        fs.format("""
                    float2 strokeParams = f_Radii.yz;
                    float strokeRad = strokeParams.x;
                    dis += strokeParams.y;
                    
                    float2 devGrad = grad * float2x2(dFdx(p), dFdy(p));
                    float invlen = inversesqrt(dot(devGrad, devGrad));
                    float D = dis*invlen;
                    
                    float a,b;
                    if (strokeRad >= 0.0) {
                        float W = mix(strokeRad * invlen, 0.5, strokeRad == 0.0);
                        a = D - W;
                        b = D + W;
                    }
                    """);
        if (ArcShape.isOpenArc(mType)) {
            fs.format("""
                    else {
                        a = D;
                        b = D + 2.0 * thick * invlen;
                    }
                    """);
        } else {
            fs.format("""
                    else {
                        a = D;
                        b = D + 2.0 * rad * invlen;
                    }
                    """);
            // okay, filled pie/chord isn't that accurate when shape is tiny
        }
        assert outputCoverage != null;
        fs.format("%s = float4(saturate(b + 0.5) - saturate(a + 0.5));\n", outputCoverage);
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
        ArcShape shape = (ArcShape) draw.mGeometry;
        MemoryUtil.memPutFloat(instanceData + 16, shape.mCenterX);
        MemoryUtil.memPutFloat(instanceData + 20, shape.mCenterY);
        if (mType == ArcShape.kArcSquare_Type) {
            MemoryUtil.memPutFloat(instanceData + 24,
                    (shape.mSweepAngle * 0.5F + shape.mStartAngle + 90) * MathUtil.DEG_TO_RAD);
            MemoryUtil.memPutFloat(instanceData + 28,
                    (180 - shape.mSweepAngle * 0.5F) * MathUtil.DEG_TO_RAD);
        } else {
            MemoryUtil.memPutFloat(instanceData + 24,
                    (shape.mSweepAngle * 0.5F + shape.mStartAngle - 90) * MathUtil.DEG_TO_RAD);
            MemoryUtil.memPutFloat(instanceData + 28,
                    (shape.mSweepAngle * 0.5F) * MathUtil.DEG_TO_RAD);
        }
        MemoryUtil.memPutFloat(instanceData + 32, shape.mRadius);
        MemoryUtil.memPutFloat(instanceData + 36, draw.mHalfWidth);
        MemoryUtil.memPutFloat(instanceData + 40, draw.mAARadius);
        if (ArcShape.isOpenArc(mType)) {
            MemoryUtil.memPutFloat(instanceData + 44, shape.mHalfWidth);
            instanceData += 4;
        }
        // only butt and square arc can have miter join
        int join = (mType != ArcShape.kArcRound_Type)
                && draw.mJoinLimit >= MathUtil.SQRT2 ? 16 : 0;
        MemoryUtil.memPutInt(instanceData + 44, (draw.clipDepth() << 16) | (join));
        draw.mTransform.store(instanceData + 48);
    }
}
