/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2024-2025 BloCamLimb <pocamelards@gmail.com>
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

package icyllis.arc3d.sketch;

import icyllis.arc3d.core.MathUtil;
import icyllis.arc3d.core.PixelUtils;
import icyllis.arc3d.core.Rect2f;
import org.jspecify.annotations.NonNull;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;

/**
 * The ScalerContext controls the rasterization with a specified typeface
 * and rasterization options.
 * <p>
 * This class is not thread safe, even it is stateless.
 */
public abstract class ScalerContext {

    protected final @NonNull StrikeDesc mDesc;

    private final @NonNull Typeface mTypeface;

    // if this is set, we draw the image from a path, rather than
    // calling generateImage.
    private final boolean mGenerateImageFromPath;

    public ScalerContext(@NonNull Typeface typeface,
                         @NonNull StrikeDesc desc) {
        mDesc = desc.immutable();

        mTypeface = typeface;
        // stroking and SDF is generated from vector data
        mGenerateImageFromPath = mDesc.getFrameWidth() >= 0 ||
                mDesc.getMaskFormat() == Glyph.kSDF_Format;
    }

    public final @NonNull Typeface getTypeface() {
        return mTypeface;
    }

    // Glyph::Format
    public final byte getMaskFormat() {
        return mDesc.getMaskFormat();
    }

    public final boolean isSubpixel() {
        return (mDesc.mFlags & StrikeDesc.kSubpixel_Flag) != 0;
    }

    public final boolean isHinting() {
        return (mDesc.mFlags & StrikeDesc.kHinting_Flag) != 0;
    }

    public final int computeAxisAlignmentForHText() {
        return mDesc.computeAxisAlignmentForHText();
    }

    private static void saturate_glyph_bounds(
            Glyph glyph, float left, float top, float right, float bottom) {
        // round out to get grid-fitted bounds
        int l = (int) Math.floor(left);
        int t = (int) Math.floor(top);
        int r = (int) Math.ceil(right);
        int b = (int) Math.ceil(bottom);
        // saturate cast
        glyph.mLeft = (short) MathUtil.clamp(l, Short.MIN_VALUE, Short.MAX_VALUE);
        glyph.mTop = (short) MathUtil.clamp(t, Short.MIN_VALUE, Short.MAX_VALUE);
        glyph.mWidth = (short) MathUtil.clamp(r - l, 0, 0xFFFF);
        glyph.mHeight = (short) MathUtil.clamp(b - t, 0, 0xFFFF);
    }

    @NonNull
    public final Glyph makeGlyph(int packedID) {
        Glyph glyph = new Glyph(packedID);
        // subclass may return a different value
        glyph.mMaskFormat = getMaskFormat();
        GlyphMetrics metrics = generateMetrics(glyph);
        assert !metrics.mNeverRequestPath || !metrics.mComputeFromPath;

        glyph.mMaskFormat = metrics.mMaskFormat;

        if (metrics.mComputeFromPath || (mGenerateImageFromPath && !metrics.mNeverRequestPath)) {
            internalGetPath(glyph);
            Path devPath = glyph.getPath();
            if (devPath != null) {
                switch (glyph.mMaskFormat) {
                    case Glyph.kBW_Format,
                         Glyph.kA8_Format,
                         Glyph.kSDF_Format:
                        break;
                    default:
                        // other formats can not be produced from paths.
                        glyph.mMaskFormat = Glyph.kA8_Format;
                        break;
                }

                //TODO use tight bounds? once we support
                var bounds = new Rect2f();
                devPath.getBounds(bounds);
                if (!bounds.isEmpty() && glyph.getPathIsHairline()) {
                    bounds.outset(1, 1);
                }
                saturate_glyph_bounds(glyph,
                        bounds.left(), bounds.top(),
                        bounds.right(), bounds.bottom());
            } else if (glyph.mMaskFormat == Glyph.kSDF_Format) {
                // SDF should be generated only from path
                glyph.mMaskFormat = Glyph.kA8_Format;
            }
        } else {
            saturate_glyph_bounds(glyph,
                    metrics.mLeft, metrics.mTop,
                    metrics.mRight, metrics.mBottom);
            if (metrics.mNeverRequestPath) {
                glyph.setPath((Path) null, false);
            }
            if (glyph.mMaskFormat == Glyph.kSDF_Format) {
                // SDF should be generated only from path
                glyph.mMaskFormat = Glyph.kA8_Format;
            }
        }

        // if either dimension is empty, zap the image bounds of the glyph
        if (glyph.mWidth == 0 || glyph.mHeight == 0) {
            glyph.mLeft = glyph.mTop = glyph.mWidth = glyph.mHeight = 0;
        } else if (glyph.mMaskFormat == Glyph.kSDF_Format) {
            saturate_glyph_bounds(glyph,
                    glyph.mLeft - Glyph.kSDFPadding,
                    glyph.mTop - Glyph.kSDFPadding,
                    glyph.mLeft + glyph.getWidth() + Glyph.kSDFPadding,
                    glyph.mTop + glyph.getHeight() + Glyph.kSDFPadding);
        }

        return glyph;
    }

    public final void getImage(@NonNull Glyph glyph) {
        if (!mGenerateImageFromPath) {
            generateImage(glyph, glyph.getImage(), glyph.getImageOffset());
        } else {
            assert glyph.setPathHasBeenCalled();
            Path devPath = glyph.getPath();
            if (devPath == null) {
                generateImage(glyph, glyph.getImage(), glyph.getImageOffset());
            } else {
                assert glyph.getMaskFormat() != Glyph.kARGB32_Format;
                generateImageFromPath(glyph, devPath);
            }
        }
    }

    //TODO reuse buffered image and sdf generator instance?
    protected void generateImageFromPath(
            @NonNull Glyph glyph, @NonNull Path path) {
        if (glyph.getMaskFormat() == Glyph.kSDF_Format) {
            var generator = new AnalyticSDFGenerator();
            generator.setDistanceFieldMagnitude(Glyph.kSDFPadding);

            java.awt.Shape simplifiedPath;
            if (path.getWindingRule() == PathIterator.WIND_NON_ZERO) {
                // Simplify the contours, making the results of even_odd and non_zero equivalent
                // for self-intersecting contours. Although most fonts do not contain such cases.
                simplifiedPath = new Area(path);
            } else {
                simplifiedPath = path;
            }

            generator.generateDistanceFieldFromPath(
                    simplifiedPath, false,
                    -glyph.getLeft(), -glyph.getTop(),
                    glyph.getWidth(), glyph.getHeight(),
                    glyph.getImage(),
                    glyph.getImageOffset(),
                    glyph.getRowBytes()
            );
        } else {
            assert glyph.getMaskFormat() == Glyph.kBW_Format ||
                    glyph.getMaskFormat() == Glyph.kA8_Format;

            AffineTransform matrix = AffineTransform.getTranslateInstance(-glyph.getLeft(), -glyph.getTop());

            BufferedImage bufferedImage = new BufferedImage(glyph.getWidth(), glyph.getHeight(),
                    BufferedImage.TYPE_BYTE_GRAY);

            var g2d = bufferedImage.createGraphics();

            g2d.setTransform(matrix);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    glyph.getMaskFormat() != Glyph.kBW_Format ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY);
            g2d.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING,
                    RenderingHints.VALUE_COLOR_RENDER_QUALITY);
            g2d.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION,
                    RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
            g2d.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
                    RenderingHints.VALUE_STROKE_PURE);
            g2d.setColor(Color.WHITE);
            g2d.setBackground(Color.BLACK);
            g2d.setComposite(AlphaComposite.Src);
            if (glyph.getPathIsHairline()) {
                var stroke = new BasicStroke(1,
                        BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND);
                g2d.setStroke(stroke);
                g2d.draw(path);
            } else {
                g2d.fill(path);
            }

            var data = ((DataBufferByte) bufferedImage.getRaster().getDataBuffer()).getData();

            switch (glyph.getMaskFormat()) {
                case Glyph.kBW_Format -> {
                    PixelUtils.packA8ToBW(
                            data,
                            0,
                            glyph.getWidth(),
                            glyph.getImage(),
                            glyph.getImageOffset(),
                            glyph.getRowBytes(),
                            glyph.getWidth(),
                            glyph.getHeight()
                    );
                }
                case Glyph.kA8_Format -> {
                    PixelUtils.copyImage(
                            data,
                            0,
                            glyph.getWidth(),
                            glyph.getImage(),
                            glyph.getImageOffset(),
                            glyph.getRowBytes(),
                            glyph.getWidth(),
                            glyph.getHeight()
                    );
                }
            }
        }
    }

    public final void getPath(@NonNull Glyph glyph) {
        internalGetPath(glyph);
    }

    private void internalGetPath(@NonNull Glyph glyph) {
        if (glyph.setPathHasBeenCalled()) {
            return;
        }

        PathBuilder builder = new PathBuilder();
        if (!generatePath(glyph, builder)) {
            glyph.setPath((Path) null, false);
            return;
        }

        if (isSubpixel()) {
            float subX = glyph.getSubX();
            float subY = glyph.getSubY();
            if (subX != 0 || subY != 0) {
                builder.offset(subX, subY);
            }
        }

        if (mDesc.getFrameWidth() <= 0) {
            // fill or hairline, but hairline+fill == fill
            boolean hairline = mDesc.getFrameWidth() == 0 &&
                    (mDesc.getFlags() & StrikeDesc.kFrameAndFill_Flag) == 0;
            if (hairline && mDesc.getDashInfo() != null) {
                // apply dash
                StrokeRec strokeRec = new StrokeRec();
                strokeRec.setHairlineStyle();
                strokeRec.setDashInfo(mDesc.getDashInfo());
                Path localPath = builder.build();
                builder.reset();
                boolean res = strokeRec.applyToPath(localPath, builder);
                assert res;
                // stroker would produce degenerate shapes, so we still want to
                // draw it as hairline
            }
            glyph.setPath(builder.build(), hairline);
            return;
        }

        // need the path in user-space, with only the point-size applied
        // so that our stroking and effects will operate the same way they
        // would if the user had extracted the path themself, and then
        // called drawPath
        Matrix localToDevice = new Matrix();
        Matrix deviceToLocal = new Matrix();

        mDesc.getDeviceMatrix(localToDevice);
        if (!localToDevice.invert(deviceToLocal)) {
            glyph.setPath(new Path(), false);
            return;
        }

        builder.transform(deviceToLocal);
        // now builder holds local path that is only affected by the paint settings,
        // and not the canvas matrix

        StrokeRec strokeRec = new StrokeRec();

        assert mDesc.getFrameWidth() > 0;
        strokeRec.setStrokeStyle(mDesc.getFrameWidth(),
                (mDesc.getFlags() & StrikeDesc.kFrameAndFill_Flag) != 0);
        // Normal glyphs consist of only closed contours, so cap type is ignored.
        // But for user-defined glyphs, and when dashing, cap is used.
        strokeRec.setStrokeParams(
                mDesc.getStrokeCap(),
                mDesc.getStrokeJoin(),
                mDesc.getMiterLimit());
        strokeRec.setDashInfo(mDesc.getDashInfo());

        assert strokeRec.isStrokeStyle();
        // wide strokes
        Path localPath = builder.build();
        builder.reset();
        boolean res = strokeRec.applyToPath(localPath, builder);
        assert res;

        // transform into device space
        builder.transform(localToDevice);
        glyph.setPath(builder.build(), strokeRec.isHairlineStyle());
    }

    public static class GlyphMetrics {
        // CBox (box of all control points, approximate) or
        // BBox (exact bonding box, compute extrema) of the glyph
        public float mLeft;
        public float mTop;
        public float mRight;
        public float mBottom;

        public byte mMaskFormat;

        public boolean mNeverRequestPath;
        public boolean mComputeFromPath;

        public GlyphMetrics(byte maskFormat) {
            mMaskFormat = maskFormat;
        }
    }

    protected abstract @NonNull GlyphMetrics generateMetrics(@NonNull Glyph glyph);

    /**
     * Generates the contents of glyph.fImage.
     * When called, glyph.fImage will be pointing to a pre-allocated,
     * uninitialized region of memory of size glyph.imageSize().
     * This method may not change glyph.fMaskFormat.
     * <p>
     * Because glyph.imageSize() will determine the size of fImage,
     * generateMetrics will be called before generateImage.
     */
    protected abstract void generateImage(@NonNull Glyph glyph, byte @NonNull [] image, int imageOffset);

    /**
     * Appends the glyph's outline to the path builder. The builder
     * is in its <em>initial state</em> when this method is called.
     * <p>
     * A glyph can have an empty outline, but if the glyph cannot be
     * represented as a path (like color emoji), returns false instead.
     * <p>
     * Subclass must NOT apply subpixel positioning to the path.
     *
     * @return false if this glyph does not have any path.
     */
    protected abstract boolean generatePath(@NonNull Glyph glyph, @NonNull PathBuilder dst);
}
