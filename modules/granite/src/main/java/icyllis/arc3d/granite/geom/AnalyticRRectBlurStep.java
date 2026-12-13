/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2026 BloCamLimb <pocamelards@gmail.com>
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
import icyllis.arc3d.core.MathUtil;
import icyllis.arc3d.engine.BufferSliceInfo;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.engine.ImageProxyView;
import icyllis.arc3d.engine.SamplerDesc;
import icyllis.arc3d.engine.VertexInputLayout;
import icyllis.arc3d.granite.CommonDepthStencilSettings;
import icyllis.arc3d.granite.Draw;
import icyllis.arc3d.granite.GeometryStep;
import icyllis.arc3d.granite.MeshDrawWriter;
import icyllis.arc3d.granite.StaticBufferManager;
import icyllis.arc3d.granite.TextureDataGatherer;
import icyllis.arc3d.granite.UniformDataGatherer;
import icyllis.arc3d.granite.shading.UniformHandler;
import icyllis.arc3d.granite.shading.VaryingHandler;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import icyllis.arc3d.engine.Engine.PrimitiveType;
import icyllis.arc3d.engine.Engine.VertexAttribType;
import icyllis.arc3d.engine.VertexInputLayout.Attribute;
import icyllis.arc3d.engine.VertexInputLayout.AttributeSet;

import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.Formatter;

import static org.lwjgl.system.MemoryUtil.*;

public class AnalyticRRectBlurStep extends GeometryStep {

    /*
     * Per-vertex attributes.
     */
    public static final Attribute GRID_AND_BEVEL =
            new Attribute("GridAndBevel", VertexAttribType.kInt4, ShaderDataType.kInt4);
    public static final Attribute CELL_ID =
            new Attribute("CellID", VertexAttribType.kUInt, ShaderDataType.kUInt);

    /*
     * Per-instance attributes.
     */
    // bounds0[0-3] and bounds1[0-1] refer to the x bounds.
    // bounds1[2-3] and bounds2[0-3] refer to the y bounds.
    public static final Attribute BOUNDS0 =
            new Attribute("Bounds0", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    public static final Attribute BOUNDS1 =
            new Attribute("Bounds1", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    public static final Attribute BOUNDS2 =
            new Attribute("Bounds2", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    public static final Attribute CORNER_SAFE_BOUNDS =
            new Attribute("CornerSafeBounds", VertexAttribType.kFloat4, ShaderDataType.kFloat4);
    public static final Attribute CAN_SATURATE_EDGE =
            new Attribute("CanSaturateEdge", VertexAttribType.kUInt, ShaderDataType.kUInt);

    public static final AttributeSet VERTEX_ATTRIBS =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_VERTEX,
                    GRID_AND_BEVEL, CELL_ID);
    public static final AttributeSet INSTANCE_ATTRIBS =
            AttributeSet.make(VertexInputLayout.INPUT_RATE_INSTANCE,
                    SOLID_COLOR, BOUNDS0, BOUNDS1, BOUNDS2, CORNER_SAFE_BOUNDS, CAN_SATURATE_EDGE, DEPTH, MODEL_VIEW);

    public static final int kVertexCount = 104;
    public static final int kIndexCount = 162;

    // The fraction of (corner radius + blur padding) along which the corner cells are beveled.
    public static final float kBevelFrac = 2 - MathUtil.SQRT2;

    //@formatter:off
    private static int[] get_vertices_part1() {
        return new int[]{
                // Corner 0: TL, cell 0.
                0, 0, 1, 0, 0,   // v0
                1, 0, 0, 0, 0,   // v1
                1, 1, 0, 0, 0,   // v2
                0, 1, 0, 0, 0,   // v3
                0, 0, 0, 1, 0,   // v4

                // Corner 1: TR, cell 4.
                4, 0, 0, 0, 4,   // v5
                5, 0, -1, 0, 4,   // v6
                5, 0, 0, 1, 4,   // v7
                5, 1, 0, 0, 4,   // v8
                4, 1, 0, 0, 4,   // v9

                // Corner 2: BR, cell 24.
                4, 4, 0, 0, 24,  // v10
                5, 4, 0, 0, 24,  // v11
                5, 5, 0, -1, 24,  // v12
                5, 5, -1, 0, 24,  // v13
                4, 5, 0, 0, 24, // v14

                // Corner 3: BL, cell 20.
                0, 4, 0, 0, 20,  // v15
                1, 4, 0, 0, 20,  // v16
                1, 5, 0, 0, 20,  // v17
                0, 5, 1, 0, 20,  // v18
                0, 5, 0, -1, 20, // v19
        };
    }

    private static void write_vertices_part2(IntBuffer out) {
        // 21 quads for the remaining cells.
        for (int row = 0; row < 5; row++) {
            for (int col = 0; col < 5; col++) {
                // Skip corners.
                if ((row == 0 && col == 0) || (row == 0 && col == 4) ||
                        (row == 4 && col == 0) || (row == 4 && col == 4)) {
                    continue;
                }

                int cId = row * 5 + col;
                int x0 = col;
                int x1 = col + 1;
                int y0 = row;
                int y1 = row + 1;

                // Encode the corner safe edge bit.
                if (row == 2) {
                    if (col == 0) {
                        cId |= 1 << 28;  // Left
                    } else if (col == 4) {
                        cId |= 1 << 29;  // Right
                    }
                } else if (col == 2) {
                    if (row == 0) {
                        cId |= 1 << 30;  // Top
                    } else if (row == 4) {
                        cId |= 1 << 31;  // Bottom
                    }
                }

                out.put(x0).put(y0).put(0).put(0).put(cId)
                   .put(x1).put(y0).put(0).put(0).put(cId)
                   .put(x1).put(y1).put(0).put(0).put(cId)
                   .put(x0).put(y1).put(0).put(0).put(cId);
            }
        }
    }

    private static void write_index_buffer(ShortBuffer out) {
        // Corner 0: TL Corner, fan from v2.
        out.put((short) 2).put((short) 0).put((short) 1)
           .put((short) 2).put((short) 4).put((short) 0)
           .put((short) 2).put((short) 3).put((short) 4);

        // Corner 1: TR Corner, fan from v9.
        out.put((short) 9).put((short) 5).put((short) 6)
           .put((short) 9).put((short) 6).put((short) 7)
           .put((short) 9).put((short) 7).put((short) 8);

        // Corner 2: BR Corner, fan from v10.
        out.put((short) 10).put((short) 11).put((short) 12)
           .put((short) 10).put((short) 12).put((short) 13)
           .put((short) 10).put((short) 13).put((short) 14);

        // Corner 3: BL Corner, fan from v16.
        out.put((short) 16).put((short) 17).put((short) 18)
           .put((short) 16).put((short) 18).put((short) 19)
           .put((short) 16).put((short) 19).put((short) 15);

        // Create remaining quads.
        int base = 20;
        for (int i = 0; i < 21; i++) {
            out.put((short) (base + 0)).put((short) (base + 1)).put((short) (base + 3))
               .put((short) (base + 1)).put((short) (base + 2)).put((short) (base + 3));
            base += 4;
        }
    }
    //@formatter:on

    private final BufferSliceInfo mVertexBuffer;
    private final BufferSliceInfo mIndexBuffer;

    public AnalyticRRectBlurStep(StaticBufferManager bufferManager) {
        super("AnalyticRRectBlurStep",
                "",
                VERTEX_ATTRIBS,
                INSTANCE_ATTRIBS,
                FLAG_PERFORM_SHADING | FLAG_HAS_TEXTURES | FLAG_EMIT_COVERAGE | FLAG_HANDLE_SOLID_COLOR,
                PrimitiveType.kTriangleList,
                CommonDepthStencilSettings.kDirectDepthGreaterPass
        );

        var vertexBuffer = new BufferSliceInfo();
        var vertexWriter = bufferManager.getVertexWriter(4 * 5 * kVertexCount,
                vertexBuffer);
        if (vertexWriter != NULL) {
            final int[] part1 = get_vertices_part1();
            final var dst = memIntBuffer(vertexWriter, 4 * 5 * kVertexCount);
            dst.put(part1);
            write_vertices_part2(dst);
        }
        mVertexBuffer = vertexBuffer;

        var indexBuffer = new BufferSliceInfo();
        var indexWriter = bufferManager.getIndexWriter(2 * kIndexCount,
                indexBuffer);
        if (indexWriter != NULL) {
            final var dst = memShortBuffer(indexWriter, 2 * kIndexCount);
            write_index_buffer(dst);
        }
        mIndexBuffer = indexBuffer;

        assert vertexStride() == 4 * 5;
        assert instanceStride() == 124;
    }

    @Override
    public void emitVaryings(VaryingHandler varyingHandler, boolean useStepSolidColor) {
        varyingHandler.addVarying("f_ScaledShapeCoords", ShaderDataType.kFloat2);
        varyingHandler.addVarying("f_Flags", ShaderDataType.kFloat4);
        if (useStepSolidColor) {
            // solid color
            varyingHandler.addVarying("f_Color", ShaderDataType.kFloat4,
                    VaryingHandler.kCanBeFlat_Interpolation);
        }
    }

    @Override
    public void emitUniforms(UniformHandler uniformHandler, boolean mayRequireLocalCoords) {
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex | Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat4, "u_Rect", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex,
                ShaderDataType.kFloat2, "u_DrawPad", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat, "u_DoFastPath", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat2, "u_SqrtHalfOverSigma", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex | Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat4, "u_RectRadii0", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex | Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat4, "u_RectRadii1", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat2, "u_BlurRadius", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex | Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat2, "u_CircleParams", -1);
    }

    @Override
    public void emitSamplers(UniformHandler uniformHandler) {
        uniformHandler.addSampler(
                ShaderDataType.kSampler2D, "u_CdfLut", -1);
    }

    @Override
    public void emitVertexGeomCode(Formatter vs,
                                   @NonNull String worldPosVar,
                                   @Nullable String localPosVar,
                                   boolean useStepSolidColor) {
        vs.format("""
                uint cellIndex = CellID & 31;
                uint cornerSafeEdgeMask = (CellID >> 28) & 15;
            
                float2 rad = (cellIndex == 0) ? u_RectRadii0.xy :
                                 (cellIndex == 4) ? u_RectRadii0.zw :
                                     (cellIndex == 24) ? u_RectRadii1.xy : u_RectRadii1.zw;
                float2 b = (rad + u_DrawPad) * %f;
            
                // The amount which we should bevel along the axis, in the case of a very small sigma but large
                // corner radius, our edge inset bounds will be very small. Bevel could then exceed the current
                // cells bounds due to the small edge inset so in that case we just clamp to the cell's bounds.
                float cx = min(b.x, (cellIndex == 0 || cellIndex == 20) ? (Bounds0[1] - Bounds0[0])
                                                            : (Bounds1[1] - Bounds1[0]));
                float cy = min(b.y, (cellIndex <= 4) ? (Bounds1[3] - Bounds1[2])
                                               : (Bounds2[3] - Bounds2[2]));
            
                float posX = GridAndBevel.x < 4 ? Bounds0[GridAndBevel.x] : Bounds1[GridAndBevel.x - 4];
                float posY = GridAndBevel.y < 2 ? Bounds1[GridAndBevel.y + 2] : Bounds2[GridAndBevel.y - 2];
                posX += float(GridAndBevel.z) * cx;
                posY += float(GridAndBevel.w) * cy;
                float2 position = float2(posX, posY);
                f_ScaledShapeCoords = position;
                float3 devicePos = ModelView * float3(position, 1.0);
                """, kBevelFrac);
        vs.format("""
                float4 %s = float4(devicePos.xy, Depth, devicePos.z);
                """, worldPosVar);
        if (localPosVar != null) {
            vs.format("%s = position;\n", localPosVar);
        }
        if (useStepSolidColor) {
            // setup pass through color
            vs.format("%s = %s;\n", "f_Color", SOLID_COLOR.name());
        }
        vs.format("""
                // We treat the circle case as a subset of the edge case since it allows us to branch similarly
                // in the fragment shader. This flag is constant for all vertices if it is the circle case.
                const float kCircle = -2.0;
                if (u_CircleParams.x >= 0.0) {
                    f_Flags = float4(kCircle);
                } else {
                    uint col = cellIndex %% 5;
                    uint row = cellIndex / 5;
                    float cellX0 = col < 4 ? Bounds0[col] : Bounds1[col - 4];
                    float cellX1 = col < 3 ? Bounds0[col + 1] : Bounds1[col - 3];
                    float cellY0 = row < 2 ? Bounds1[row + 2] : Bounds2[row - 2];
                    float cellY1 = row == 0 ? Bounds1[3] : Bounds2[row - 1];
                
                    // Saturate our bounds when we are far enough from the edge and within the corner safe bounds
                    // of the other axis. This should usually result in the center cell and the 4 adjacent cells
                    // being fully saturated.
                    bool isHorizontalEdgeInsideSaturated = cellX0 >= Bounds0[1] && cellX1 <= Bounds1[0] &&
                                                    cellY0 >= CornerSafeBounds.y && cellY1 <= CornerSafeBounds.w;
                    bool isVerticalEdgeInsideSaturated = cellY0 >= Bounds1[3] && cellY1 <= Bounds2[2] &&
                                                    cellX0 >= CornerSafeBounds.x && cellX1 <= CornerSafeBounds.z;
                
                    const float kCornerActive = 1.0;
                    const float kCornerInactive = 0.0;
                    const float kInside = 0.5;
                    // Determines if we can skip CDF checks for an edge, resulting in only 1 sample instead of 4.
                    const float kEdgeSaturated = -1.0;
                
                    if ((cornerSafeEdgeMask & CanSaturateEdge) > 0) {
                        f_Flags = float4(kEdgeSaturated);
                    } else if (isHorizontalEdgeInsideSaturated || isVerticalEdgeInsideSaturated) {
                        f_Flags = float4(kInside);
                    } else {
                        // Determine which corner which may affect the blur for the current cell.
                        float doTL = (u_RectRadii0.x > 0.0 && u_RectRadii0.y > 0.0 &&
                                     cellX0 < u_Rect.x + u_RectRadii0.x + u_DrawPad.x &&
                                     cellY0 < u_Rect.y + u_RectRadii0.y + u_DrawPad.y)
                                            ? kCornerActive : kCornerInactive;
                        float doTR = (u_RectRadii0.z > 0.0 && u_RectRadii0.w > 0.0 &&
                                     cellX1 > u_Rect.z - u_RectRadii0.z - u_DrawPad.x &&
                                     cellY0 < u_Rect.y + u_RectRadii0.w + u_DrawPad.y)
                                            ? kCornerActive : kCornerInactive;
                        float doBR = (u_RectRadii1.x > 0.0 && u_RectRadii1.y > 0.0 &&
                                     cellX1 > u_Rect.z - u_RectRadii1.x - u_DrawPad.x &&
                                     cellY1 > u_Rect.w - u_RectRadii1.y - u_DrawPad.y)
                                            ? kCornerActive : kCornerInactive;
                        float doBL = (u_RectRadii1.z > 0.0 && u_RectRadii1.w > 0.0 &&
                                     cellX0 < u_Rect.x + u_RectRadii1.z + u_DrawPad.x &&
                                     cellY1 > u_Rect.w - u_RectRadii1.w - u_DrawPad.y)
                                            ? kCornerActive : kCornerInactive;
                        f_Flags = float4(doTL, doTR, doBR, doBL);
                    }
                }
                """);
    }

    @Override
    public void emitFragmentColorCode(Formatter fs, String outputColor) {
        // setup pass through color
        fs.format("%s = %s;\n", outputColor, "f_Color");
    }

    @Override
    public void emitFragmentDefinitions(Formatter fs) {
        fs.format("""
                // Sampled the CDF LUT where u is the the x coordinate of the CDF, and v is the normalized y
                // coordinate which determines the corresponding radial CDF to use.
                float cdf(float2 uv, sampler2D cdfLut) {
                    // KEEP IN SYNC with kCdfLutRange = 4.0 in GaussianCdfGenerator:
                    // (u + 4.0) / 8.0 == u * 0.125 + 0.5
                    float coord = float(uv.x * 0.125 + 0.5);
                
                    // Row 0 of the LUT holds the half-plane 1D Gaussian CDF.
                    return texture(cdfLut, float2(coord, uv.y)).r;
                }
                
                // CDF of the Gaussian at a spatial offset from the coordinate center.
                float spatial_cdf(float offset, float one_over_sqrt2_sigma, sampler2D cdfLut) {
                    return cdf(float2(offset * one_over_sqrt2_sigma, 0.0), cdfLut);
                }
                
                // Unnormalized Gaussian weight exp(-u^2) at spatial offset from coordinate center.
                float gauss_weight(float offset, float one_over_sqrt2_sigma) {
                    float u = offset * one_over_sqrt2_sigma;
                    return exp(-u * u);
                }
                
                // Compute the corner correction via Gauss-Legendre 4 point quadrature.
                // Returns the amount to add to the rect base blur.
                //
                // Always evaluates in "TL-equivalent" space: the arc indents in +x from
                // left_x, and sweeps in +y (down) from top_y. Callers reflect pos and cdf_left
                // so that every corner looks like a TL corner to this function.
                //
                // The correction is the integral of g(y) * (cdf_left - CDF(edge_x(y))) dy
                // where g(y) is the normalized gaussian kernel weight at y.
                //
                // We define edge_x(y) as the x-offset to the rounded corners edge at our current y coordinate.
                //
                // We call the horizontal offset between the bounding rect's left edge and
                // the corner arc at a particular y offset from top_y the "indent".
                // indent(dy) = rx at dy=0 and decreases to 0 at dy=ry. This gives
                // up to three ranges in y:
                //   1. Near y_start (max indent):
                //      If pos.x is far enough away from corner in x then
                //      CDF(edge) ~= 1 -> correction ~= cdf_left - 1
                //   2. Transition: y range where the corner arc passes through pos.x +/- radius.x
                //   3. Near y_end (small indent):
                //      If pos.x is far enough inside the corner then
                //      edge ~= left_x -> CDF ~= cdf_left -> correction ~= 0
                // We focus GL4 on the transition region (2) and add region (1) analytically.
                float eval_corner(float2 pos, float top_y, float left_x,
                                  float rx, float ry, float cdf_left,
                                  float2 one_over_sqrt2_sigma, float2 blurRadius,
                                  sampler2D cdfLut) {
                    float y_start = top_y - pos.y;
                    float y_end = y_start + ry;
                
                    float cdf_y_lo;
                    float cdf_y_hi;
                    float y_lo;
                    float y_hi;
                    if (y_start < -blurRadius.y) {
                        y_lo = -blurRadius.y;
                        cdf_y_lo = 0;
                    } else {
                        y_lo = y_start;
                        cdf_y_lo = spatial_cdf(y_lo, one_over_sqrt2_sigma.y, cdfLut);
                    }
                
                    if (y_end > blurRadius.y) {
                        y_hi = blurRadius.y;
                        cdf_y_hi = 1;
                    } else {
                        y_hi = y_end;
                        cdf_y_hi = spatial_cdf(y_hi, one_over_sqrt2_sigma.y, cdfLut);
                    }
                
                    if (cdf_y_hi - cdf_y_lo < 0.001) return 0.0;
                
                    float rx_over_ry = rx / ry;
                
                    // Find the y range where the corner edge is within pos.x +/- blurRadius.
                    // horizontal indent decreases with dy: rx at dy=0, 0 at dy=ry.
                    float dist = pos.x - left_x;
                    float indent_lo = max(0.0, dist - blurRadius.x);
                    float indent_hi = min(rx, dist + blurRadius.x);
                
                    if (indent_lo >= indent_hi) {
                        return 0.0;
                    }
                
                    // Convert indent bounds to dy (arc distance from y_start).
                    // indent = rx - (rx/ry)*sqrt(dy*(2ry-dy))
                    // Solving: t = (rx - indent)/rx, dy = ry*(1 - sqrt(1 - t*t))
                    // Larger indent -> smaller dy (closer to y_start).
                    float dy_at_indent_hi = 0.0;  // closer to y_start
                    if (indent_hi < rx) {
                        float t = (rx - indent_hi) / rx;
                        dy_at_indent_hi = ry * (1.0 - sqrt(max(0.0, 1.0 - t * t)));
                    }
                
                    float dy_at_indent_lo = ry;  // closer to y_end
                    if (indent_lo > 0.0) {
                        float t = (rx - indent_lo) / rx;
                        dy_at_indent_lo = ry * (1.0 - sqrt(max(0.0, 1.0 - t * t)));
                    }
                
                    // Convert dy to pixel-relative y, clamp to visible range, and compute cdfs.
                    float gl4_lo = y_start + dy_at_indent_hi;
                    float cdf_gl4_lo;
                    if (gl4_lo < y_lo) {
                        gl4_lo = y_lo;
                        cdf_gl4_lo = cdf_y_lo;
                    } else {
                        cdf_gl4_lo = spatial_cdf(float(gl4_lo), one_over_sqrt2_sigma.y, cdfLut);
                    }
                
                    float gl4_hi = y_start + dy_at_indent_lo;
                    float cdf_gl4_hi;
                    if (gl4_hi > y_hi) {
                        gl4_hi = y_hi;
                        cdf_gl4_hi = cdf_y_hi;
                    } else {
                        cdf_gl4_hi = spatial_cdf(float(gl4_hi), one_over_sqrt2_sigma.y, cdfLut);
                    }
                
                    float gl4_range = cdf_gl4_hi - cdf_gl4_lo;
                    float result = 0.0;
                    // Saturated correction for the region near y_start (large indent).
                    // The edge is far to the right of pos.x, so CDF(edge) ~= 1.
                    // This region is [y_lo, gl4_lo].
                    float beyond_range = cdf_gl4_lo - cdf_y_lo;
                    if (beyond_range > 0) {
                        result += (cdf_left - 1.0) * beyond_range;
                    }
                
                    // GL4 quadrature over the transition region.
                    if (gl4_range < 0.001) {
                        return result;
                    }
                
                    // Gaussian-Legendre 4 point constants:
                    const float4 qn = float4(-0.8611363, -0.3399810, 0.3399810, 0.8611363);
                    const float4 qw = float4( 0.3478548,  0.6521452, 0.6521452, 0.3478548);
                
                    float center   = 0.5 * (gl4_lo + gl4_hi);
                    float half_len = 0.5 * (gl4_hi - gl4_lo);
                
                    float weighted_edge = 0.0;
                    float total_weight  = 0.0;
                    for (int i = 0; i < 4; i++) {
                        float y  = center + half_len * qn[i];
                        float dy = y - y_start;
                        float indent = rx - rx_over_ry *
                            sqrt(max(0.0, dy * (2.0 * ry - dy)));
                        float edge_cdf = spatial_cdf(left_x + indent - pos.x,
                                                     one_over_sqrt2_sigma.x, cdfLut);
                        float w = gauss_weight(y, one_over_sqrt2_sigma.y) * qw[i];
                        weighted_edge += w * edge_cdf;
                        total_weight  += w;
                    }
                    if (total_weight >= 0.001) {
                        float avg_edge = weighted_edge / total_weight;
                        result += gl4_range * (cdf_left - avg_edge);
                    }
                    return result;
                }
                
                float4 analytic_rrect_blur_coverage(float2 pos,
                                                           float4 rect,
                                                           float4 f,
                                                           float4 rrectRadii0,
                                                           float4 rrectRadii1,
                                                           float2 one_over_sqrt2_sigma,
                                                           float2 blurRadius,
                                                           float doFastPath,
                                                           float2 circleParams,
                                                           sampler2D cdfLut) {
                    // Corners encoded as 0.0 (inactive), 0.5 (inside), 1.0 (active).
                    // When encoded as inside, all corner flags are inside.
                    // x=doTL, y=doTR, z=doBR, w=doBL
                    //
                    // Edge fast-path encoded as -1.0, disjoint from corner flags.
                    // x=left, y=right, z=top, w=bottom
                    //
                    // Circles encoded as -2.0 for every cell.
                
                    // Fully inside: all CDFs saturated, no corners needed.
                    if (f.x > 0.25 && f.x < 0.75) {
                        return float4(1);
                    }
                
                    // Single CDF lookup paths.
                    if (f.x < -0.5) {
                        if (f.x < -1.5) {
                            // Circle: We look up our CDF coverage in the LUT by using the the signed distance to
                            // the edge for our x-axis. We then use the sigma/radius ratio to sample our
                            // y-axis.
                            float distToCenter = length(pos - 0.5 * (rect.xy + rect.zw));
                
                            // All of a circle's corner radii are equal to its radius.
                            float u = (rrectRadii0.x - distToCenter) * float(one_over_sqrt2_sigma.x);
                            // The circle rows are normalized by the coverage at the circle's center, so scale the
                            // sampled profile back by it.
                            return float4(cdf(float2(u, circleParams.x), cdfLut) * circleParams.y);
                        }
                
                        // Set for edges not affected by corners or the area past the opposite edge, and fully
                        // saturated on the other axis.
                        float2 d = min(pos - rect.xy, rect.zw - pos) * float2(one_over_sqrt2_sigma);
                        return float4(cdf(float2(min(d.x, d.y), 0.0), cdfLut));
                    }
                
                    float cdf_l;
                    float cdf_r;
                    float v;
                    if (doFastPath != 0.0) {
                        // Fast rect base: opposite edges do not overlap, only 2 CDF lookups needed.
                        float2 d = min(pos - rect.xy, rect.zw - pos);
                        float cx = spatial_cdf(d.x, one_over_sqrt2_sigma.x, cdfLut);
                        float cy = spatial_cdf(d.y, one_over_sqrt2_sigma.y, cdfLut);
                        v = cx * cy;
                        bool isLeft = (pos.x - rect.x) < (rect.z - pos.x);
                        cdf_l = isLeft ? (1.0 - cx) : 0.0;
                        cdf_r = isLeft ? 1.0 : cx;
                    } else {
                        // Rect base: 4 CDF lookups
                        cdf_l = spatial_cdf(rect.x - pos.x, one_over_sqrt2_sigma.x, cdfLut);
                        cdf_r = spatial_cdf(rect.z - pos.x, one_over_sqrt2_sigma.x, cdfLut);
                        float cdf_t = spatial_cdf(rect.y - pos.y, one_over_sqrt2_sigma.y, cdfLut);
                        float cdf_b = spatial_cdf(rect.w - pos.y, one_over_sqrt2_sigma.y, cdfLut);
                        v = (cdf_r - cdf_l) * (cdf_b - cdf_t);
                    }
                
                    // Per-corner corrections, gated by individual corner flags.
                    // Each call reflects pos into TL-equivalent space so eval_corner
                    // always sees the arc indenting in +x and sweeping in +y.
                    // X-reflection: pos.x -> 2*left_x - pos.x, cdf_l -> 1 - cdf_r.
                    // Y-reflection: pos.y -> 2*top_y - pos.y (cdf_left unchanged).
                    if (f.x > 0.5) {  // TL: no reflection
                        v += eval_corner(pos, rect.y, rect.x,
                                         rrectRadii0.x, rrectRadii0.y, cdf_l,
                                         one_over_sqrt2_sigma, blurRadius, cdfLut);
                    }
                    if (f.y > 0.5) {  // TR: reflect X
                        float2 p = float2(2.0 * rect.z - pos.x, pos.y);
                        v += eval_corner(p, rect.y, rect.z,
                                         rrectRadii0.z, rrectRadii0.w, 1.0 - cdf_r,
                                         one_over_sqrt2_sigma, blurRadius, cdfLut);
                    }
                    if (f.z > 0.5) {  // BR: reflect X and Y
                        float2 p = float2(2.0 * rect.z - pos.x, 2.0 * rect.w - pos.y);
                        v += eval_corner(p, rect.w, rect.z,
                                         rrectRadii1.x, rrectRadii1.y, 1.0 - cdf_r,
                                         one_over_sqrt2_sigma, blurRadius, cdfLut);
                    }
                    if (f.w > 0.5) {  // BL: reflect Y
                        float2 p = float2(pos.x, 2.0 * rect.w - pos.y);
                        v += eval_corner(p, rect.w, rect.x,
                                         rrectRadii1.z, rrectRadii1.w, cdf_l,
                                         one_over_sqrt2_sigma, blurRadius, cdfLut);
                    }
                
                    return float4(v);
                }
                """);
    }

    @Override
    public void emitFragmentCoverageCode(Formatter fs, String outputCoverage) {
        fs.format("""
                %s = analytic_rrect_blur_coverage(f_ScaledShapeCoords,
                                                  u_Rect,
                                                  f_Flags,
                                                  u_RectRadii0,
                                                  u_RectRadii1,
                                                  u_SqrtHalfOverSigma,
                                                  u_BlurRadius,
                                                  u_DoFastPath,
                                                  u_CircleParams,
                                                  u_CdfLut);
                """, outputCoverage);
    }

    @Override
    public void writeMesh(MeshDrawWriter writer, Draw draw,
                          float @Nullable [] solidColor,
                          boolean mayRequireLocalCoords) {
        writer.beginInstances(mVertexBuffer, mIndexBuffer, kIndexCount);
        var instanceData = writer.appendInstances(1);

        if (solidColor != null) {
            memPutFloat(instanceData, solidColor[0]);
            memPutFloat(instanceData + 4, solidColor[1]);
            memPutFloat(instanceData + 8, solidColor[2]);
            memPutFloat(instanceData + 12, solidColor[3]);
        } else {
            // 0.0F is 0s
            memPutInt(instanceData, 0);
            memPutInt(instanceData + 4, 0);
            memPutInt(instanceData + 8, 0);
            memPutInt(instanceData + 12, 0);
        }

        RRectBlurMask blur = (RRectBlurMask) draw.mGeometry;
        float[] radii = blur.mRadii;

        float drawPadX = blur.drawPadX();
        float drawPadY = blur.drawPadY();

        // Bounds mapping to each row and columns of our 5x5 vertex grid.
        float cornerSafeXMin, cornerSafeXMax, cornerSafeYMin, cornerSafeYMax;

        // Bitmask determining which edges we can assume are fully saturated by the opposite edge.
        // Dependent on the current edge cell's blur not going past the opposite edge of the rect.
        // In order from least significant to most significant: left, right, top, and bottom.
        int canSaturateEdge = 0;

        if (blur.isCircleBlur()) {
            // Every cell of a circle is affected by the blur, this means we have no inside cell
            // optimizations to worry about so we size the corner cells to exactly their bevel.
            float bevelX = (radii[0] + drawPadX) * kBevelFrac;
            float bevelY = (radii[1] + drawPadY) * kBevelFrac;
            float centerX = blur.centerX();
            float centerY = blur.centerY();
            memPutFloat(instanceData + 16, blur.mLeft - drawPadX);
            memPutFloat(instanceData + 20, blur.mLeft - drawPadX + bevelX);
            memPutFloat(instanceData + 24, centerX);
            memPutFloat(instanceData + 28, centerX);
            memPutFloat(instanceData + 32, blur.mRight + drawPadX - bevelX);
            memPutFloat(instanceData + 36, blur.mRight + drawPadX);
            memPutFloat(instanceData + 40, blur.mTop - drawPadY);
            memPutFloat(instanceData + 44, blur.mTop - drawPadY + bevelY);
            memPutFloat(instanceData + 48, centerY);
            memPutFloat(instanceData + 52, centerY);
            memPutFloat(instanceData + 56, blur.mBottom + drawPadY - bevelY);
            memPutFloat(instanceData + 60, blur.mBottom + drawPadY);
            cornerSafeXMin = cornerSafeXMax = centerX;
            cornerSafeYMin = cornerSafeYMax = centerY;
        } else {
            // Calculate distance from edge where the corner curvature has ended and is saturated.
            float safeOffsetLeft = Math.max(radii[0], radii[6]) + drawPadX;
            float safeOffsetRight = Math.max(radii[2], radii[4]) + drawPadX;
            float safeOffsetTop = Math.max(radii[1], radii[3]) + drawPadY;
            float safeOffsetBottom = Math.max(radii[5], radii[7]) + drawPadY;

            // Innermost safe bounds that we define as our fully saturated bounds.
            cornerSafeXMin = blur.mLeft + safeOffsetLeft;
            cornerSafeXMax = blur.mRight - safeOffsetRight;
            cornerSafeYMin = blur.mTop + safeOffsetTop;
            cornerSafeYMax = blur.mBottom - safeOffsetBottom;

            // Snap innermost inset bounds to the center if they are overlapping.
            if (cornerSafeXMin >= cornerSafeXMax) {
                cornerSafeXMin = cornerSafeXMax = blur.centerX();
            }
            if (cornerSafeYMin >= cornerSafeYMax) {
                cornerSafeYMin = cornerSafeYMax = blur.centerY();
            }

            // Our outermost edge safe inset bounds. This allows us to assume full coverage when we are
            // far enough from an edge on one axis and within the corner radius safe limits on the
            // other axis.
            float edgeInsXMin = Math.min(cornerSafeXMin, blur.mLeft + drawPadX);
            float edgeInsXMax = Math.max(cornerSafeXMax, blur.mRight - drawPadX);
            float edgeInsYMin = Math.min(cornerSafeYMin, blur.mTop + drawPadY);
            float edgeInsYMax = Math.max(cornerSafeYMax, blur.mBottom - drawPadY);

            memPutFloat(instanceData + 16, blur.mLeft - drawPadX);
            memPutFloat(instanceData + 20, edgeInsXMin);
            memPutFloat(instanceData + 24, cornerSafeXMin);
            memPutFloat(instanceData + 28, cornerSafeXMax);
            memPutFloat(instanceData + 32, edgeInsXMax);
            memPutFloat(instanceData + 36, blur.mRight + drawPadX);
            memPutFloat(instanceData + 40, blur.mTop - drawPadY);
            memPutFloat(instanceData + 44, edgeInsYMin);
            memPutFloat(instanceData + 48, cornerSafeYMin);
            memPutFloat(instanceData + 52, cornerSafeYMax);
            memPutFloat(instanceData + 56, edgeInsYMax);
            memPutFloat(instanceData + 60, blur.mBottom + drawPadY);

            if (edgeInsXMin + drawPadX < blur.mRight) {
                canSaturateEdge |= 1;
            }
            if (edgeInsXMax - drawPadX > blur.mLeft) {
                canSaturateEdge |= 2;
            }
            if (edgeInsYMin + drawPadY < blur.mBottom) {
                canSaturateEdge |= 4;
            }
            if (edgeInsYMax - drawPadY > blur.mTop) {
                canSaturateEdge |= 8;
            }
        }

        memPutFloat(instanceData + 64, cornerSafeXMin);
        memPutFloat(instanceData + 68, cornerSafeYMin);
        memPutFloat(instanceData + 72, cornerSafeXMax);
        memPutFloat(instanceData + 76, cornerSafeYMax);
        memPutInt(instanceData + 80, canSaturateEdge);
        memPutFloat(instanceData + 84, draw.clipDepthAsFloat());
        draw.mTransform.store(instanceData + 88);
    }

    @Override
    public void writeUniformsAndTextures(Draw draw,
                                         UniformDataGatherer uniformDataGatherer,
                                         TextureDataGatherer textureDataGatherer,
                                         boolean mayRequireLocalCoords) {
        RRectBlurMask blur = (RRectBlurMask) draw.mGeometry;
        float[] radii = blur.mRadii;

        float blurRadiusX = 3.f * blur.localSigmaX;
        float blurRadiusY = 3.f * blur.localSigmaY;
        // When the blur radius doesn't exceed the halfway point of the rect starting from the edge,
        // we know we can perform a fast path for evaluating the blur due to the rect by only sampling
        // the CDF against the closest edge for each axis.
        float doFastPath = (blur.width() >= 2.f * blurRadiusX &&
                blur.height() >= 2.f * blurRadiusY) ? 1.f : 0.f;

        uniformDataGatherer.write4f(
                blur.mLeft, blur.mTop, blur.mRight, blur.mBottom
        );
        uniformDataGatherer.write2f(
                blur.drawPadX(), blur.drawPadY()
        );
        uniformDataGatherer.write1f(
                doFastPath
        );
        uniformDataGatherer.write2f(
                MathUtil.INV_SQRT2 / blur.localSigmaX,
                MathUtil.INV_SQRT2 / blur.localSigmaY
        );
        uniformDataGatherer.write4f(
                radii[0], radii[1], radii[2], radii[3]
        );
        uniformDataGatherer.write4f(
                radii[4], radii[5], radii[6], radii[7]
        );
        uniformDataGatherer.write2f(
                blurRadiusX, blurRadiusY
        );
        if (blur.isCircleBlur()) {
            var params = blur.getCircleParams();
            uniformDataGatherer.write2f(params[0], params[1]);
        } else {
            // A negative LUT row signals to the shaders that this isn't a circle.
            uniformDataGatherer.write2f(-1.f, 0.f);
        }

        //TODO remove ImageView concept from backend
        textureDataGatherer.add(
                new ImageProxyView(blur.lutTex), // trick, raw ptr
                SamplerDesc.DEFAULT
        );
    }
}
