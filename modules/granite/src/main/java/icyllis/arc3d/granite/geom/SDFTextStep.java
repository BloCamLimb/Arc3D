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
import icyllis.arc3d.core.RawPtr;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.engine.SamplerDesc;
import icyllis.arc3d.granite.CommonDepthStencilSettings;
import icyllis.arc3d.granite.Draw;
import icyllis.arc3d.granite.GeometryStep;
import icyllis.arc3d.granite.MeshDrawWriter;
import icyllis.arc3d.granite.TextureDataGatherer;
import icyllis.arc3d.granite.UniformDataGatherer;
import icyllis.arc3d.granite.shading.UniformHandler;
import icyllis.arc3d.granite.shading.VaryingHandler;
import icyllis.arc3d.sketch.Matrix;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Formatter;

public class SDFTextStep extends GeometryStep {

    public SDFTextStep() {
        super("SDFTextStep", "",
                null, RasterTextStep.INSTANCE_ATTRIBS,
                FLAG_PERFORM_SHADING | FLAG_HAS_TEXTURES | FLAG_EMIT_COVERAGE,
                Engine.PrimitiveType.kTriangleStrip,
                CommonDepthStencilSettings.kDirectDepthGEqualPass);
    }

    @Override
    public void emitVaryings(VaryingHandler varyingHandler, boolean useStepSolidColor) {
        assert !useStepSolidColor;
        varyingHandler.addVarying("f_TexCoords", ShaderDataType.kFloat2);
        varyingHandler.addVarying("f_IntTexCoords", ShaderDataType.kFloat2);
    }

    @Override
    public void emitUniforms(UniformHandler uniformHandler, boolean mayRequireLocalCoords) {
        // may have perspective
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex,
                ShaderDataType.kFloat3x3, "u_SubRunToDevice", -1);
        if (mayRequireLocalCoords) {
            // no perspective
            uniformHandler.addUniform(Engine.ShaderFlags.kVertex,
                    ShaderDataType.kFloat3x3, "u_SubRunToLocal", -1);
        }
        uniformHandler.addUniform(Engine.ShaderFlags.kVertex,
                ShaderDataType.kFloat2, "u_InvAtlasSize", -1);
        uniformHandler.addUniform(Engine.ShaderFlags.kFragment,
                ShaderDataType.kFloat, "u_ContrastAdjust", -1);
    }

    @Override
    public void emitSamplers(UniformHandler uniformHandler) {
        uniformHandler.addSampler(
                ShaderDataType.kSampler2D, "u_GlyphAtlas", -1);
    }

    @Override
    public void emitVertexGeomCode(Formatter vs,
                                   @NonNull String worldPosVar,
                                   @Nullable String localPosVar,
                                   boolean useStepSolidColor) {
        assert !useStepSolidColor;
        // {(0,0), (0,1), (1,0), (1,1)}
        // corner selector, CCW
        vs.format("vec2 position = vec2(SV_VertexID >> 1, SV_VertexID & 1) * vec2(%s);\n",
                RasterTextStep.SIZE.name());

        vs.format("""
                float2 unormTexCoords = position + vec2(%s);
                f_IntTexCoords = unormTexCoords;
                f_TexCoords = unormTexCoords * u_InvAtlasSize;
                """, RasterTextStep.UV.name());

        // setup sub run position
        vs.format("""
                vec3 pos = vec3(position + %s, 1.0);
                """, RasterTextStep.XY.name());
        vs.format("vec3 devicePos = %s * pos;\n",
                "u_SubRunToDevice");
        vs.format("vec4 %s = vec4(devicePos.xy, %s, devicePos.z);\n",
                worldPosVar,
                DEPTH.name());
        if (localPosVar != null) {
            // no perspective
            vs.format("""
                    %s = (%s * pos).xy;
                    """, localPosVar, "u_SubRunToLocal");
        }
    }

    /**
     * Remember that for DrawAtlas, we do not use texture swizzle, then the
     * corresponding geometry step must handle the swizzle in shader code.
     *
     * @see icyllis.arc3d.granite.DrawAtlas
     */
    @Override
    public void emitFragmentCoverageCode(Formatter fs, String outputCoverage) {
        // See AnalyticSDFGenerator.putDistanceFieldVal()
        // (255 / (256 / (2 * distanceMagnitude))) == 7.96875
        // ScalerContext, setDistanceFieldMagnitude = Glyph.kSDFPadding = 4
        fs.format("""
                float dist = 7.96875 * texture(u_GlyphAtlas, f_TexCoords).r - 4;
                float2 dist_grad = float2(dFdx(dist), dFdy(dist));
                float dg_len2 = dot(dist_grad, dist_grad);
                dist_grad = (dg_len2 >= 0.0001) ? dist_grad * inversesqrt(dg_len2)
                                                : float2(0.7071);
                float2x2 jacobian = float2x2(dFdx(f_IntTexCoords), dFdy(f_IntTexCoords));
                float2 grad = float2(jacobian * dist_grad);
                float a = saturate(dist/length(grad)+0.5+u_ContrastAdjust);
                """);
        fs.format("%s = float4(a);", outputCoverage);
    }

    @Override
    public void writeMesh(MeshDrawWriter writer, Draw draw,
                          float @Nullable [] solidColor,
                          boolean mayRequireLocalCoords) {
        assert solidColor == null;
        var subRunData = (SubRunData) draw.mGeometry;
        // SubRunToDevice
        if (!mayRequireLocalCoords && draw.mTransform.isTranslate()) {
            // if local coordinates are not required and SubRunToDevice is translation only,
            // we can extract translation to XY and reduce uniform binding changes
            subRunData.getSubRun().fillInstanceData(
                    writer,
                    subRunData.getStartGlyphIndex(),
                    subRunData.getGlyphCount(),
                    draw.mTransform.getTranslateX(),
                    draw.mTransform.getTranslateY(),
                    draw.clipDepthAsFloat()
            );
        } else {
            subRunData.getSubRun().fillInstanceData(
                    writer,
                    subRunData.getStartGlyphIndex(),
                    subRunData.getGlyphCount(),
                    draw.clipDepthAsFloat()
            );
        }
    }

    @Override
    public void writeUniformsAndTextures(Draw draw,
                                         UniformDataGatherer uniformDataGatherer,
                                         TextureDataGatherer textureDataGatherer,
                                         boolean mayRequireLocalCoords) {
        var subRunData = (SubRunData) draw.mGeometry;
        @RawPtr
        var textureView = subRunData.getAtlasProvider().getGlyphAtlasManager().getCurrentTextureView(
                subRunData.getSubRun().getMaskFormat()
        );
        assert textureView != null;

        // SubRunToDevice
        if (!mayRequireLocalCoords && draw.mTransform.isTranslate()) {
            // if local coordinates are not required and SubRunToDevice is translation only,
            // we can extract translation to XY and reduce uniform binding changes
            uniformDataGatherer.writeMatrix3f(Matrix.identity());
        } else {
            uniformDataGatherer.writeMatrix3f(draw.mTransform);
        }
        if (mayRequireLocalCoords) {
            uniformDataGatherer.writeMatrix3f(subRunData.getSubRunToLocal());
        }
        uniformDataGatherer.write2f(
                1.f / textureView.getWidth(),
                1.f / textureView.getHeight()
        );
        float c = subRunData.getTextContrast();
        // this is used to fit the RasterTextStep
        uniformDataGatherer.write1f(
                0.6f * c / (2f + c)
        );

        textureDataGatherer.add(textureView, SamplerDesc.make(subRunData.getFilter()));
    }
}
