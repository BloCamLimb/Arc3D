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

package icyllis.arc3d.sketch;

import icyllis.arc3d.core.Color;
import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.ColorSpaces;
import icyllis.arc3d.core.ImageInfo;
import icyllis.arc3d.core.Pixmap;
import icyllis.arc3d.core.Rect2i;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

public class BitmapScalerContext extends ScalerContext {

    // integer downsampling factor
    private final int mScale;
    private final StrikeDesc mBaseDesc;

    public BitmapScalerContext(@NonNull BitmapTypeface typeface, @NonNull StrikeDesc desc) {
        super(typeface, desc);
        mScale = Math.max(Math.round(typeface.getFixedSize() / desc.getTextSize()), 1);
        if (mScale == 1) {
            mBaseDesc = desc;
        } else {
            var font = new Font();
            font.setTypeface(typeface);
            font.setSize(typeface.getFixedSize());
            var baseDesc = new StrikeDesc.Lookup();
            baseDesc.updateForMask(font, null, Matrix.identity());
            mBaseDesc = baseDesc;
            assert !baseDesc.equals(desc);
        }
    }

    @Override
    protected @NonNull GlyphMetrics generateMetrics(@NonNull Glyph glyph) {
        GlyphMetrics metrics = new GlyphMetrics(glyph.getMaskFormat());
        if (mScale == 1) {
            Rect2i bounds = new Rect2i();
            metrics.mMaskFormat = ((BitmapTypeface) getTypeface())
                    .getMetrics(glyph.getGlyphID(), bounds);
            metrics.mLeft   = bounds.left();
            metrics.mTop    = bounds.top();
            metrics.mRight  = bounds.right();
            metrics.mBottom = bounds.bottom();
        } else {
            // Request metrics from the base scaler
            Strike strike = mBaseDesc.findOrCreateStrike();
            Glyph baseGlyph;
            strike.lock();
            try {
                baseGlyph = strike.getGlyph(glyph.getPackedID());
            } finally {
                strike.unlock();
            }
            metrics.mMaskFormat = baseGlyph.getMaskFormat();
            metrics.mLeft   = Math.floorDiv(baseGlyph.getLeft(), mScale);
            metrics.mTop    = Math.floorDiv(baseGlyph.getTop(), mScale);
            metrics.mRight  = -Math.floorDiv(-(baseGlyph.getLeft() + baseGlyph.getWidth()), mScale);
            metrics.mBottom = -Math.floorDiv(-(baseGlyph.getTop() + baseGlyph.getHeight()), mScale);
        }
        metrics.mNeverRequestPath = true;
        return metrics;
    }

    @Override
    protected void generateImage(@NonNull Glyph glyph, @Nullable Object imageBase, long imageAddress) {
        if (mScale == 1) {
            // base level
            ImageInfo info = ImageInfo.make(glyph.getWidth(), glyph.getHeight(),
                    glyph.getMaskFormat() == Glyph.kA8_Format
                            ? ColorInfo.CT_ALPHA_8
                            : ColorInfo.CT_BGRA_8888,
                    ColorInfo.AT_PREMUL,
                    glyph.getMaskFormat() == Glyph.kA8_Format
                            ? null
                            : ColorSpaces.SRGB);
            Pixmap pixels = new Pixmap(
                    info,
                    imageBase, imageAddress,
                    glyph.getRowBytes()
            );
            ((BitmapTypeface) getTypeface()).getImage(glyph.getGlyphID(), pixels);
        } else {
            // Request image from the base scaler
            Strike strike = mBaseDesc.findOrCreateStrike();
            Glyph baseGlyph;
            strike.lock();
            try {
                baseGlyph = strike.getGlyph(glyph.getPackedID());
                strike.prepareForImage(baseGlyph);
            } finally {
                strike.unlock();
            }
            // generate sublevel from base level
            if (glyph.getMaskFormat() == Glyph.kA8_Format) {
                downsample(
                        (byte[]) baseGlyph.getImageBase(),
                        (int) baseGlyph.getImageAddress(),
                        baseGlyph.getRowBytes(),
                        (byte[]) imageBase,
                        (int) imageAddress,
                        glyph.getRowBytes(),
                        mScale,
                        baseGlyph.getLeft(),
                        baseGlyph.getTop(),
                        baseGlyph.getLeft() + baseGlyph.getWidth(),
                        baseGlyph.getTop() + baseGlyph.getHeight()
                );
            } else {
                downsample(
                        (int[]) baseGlyph.getImageBase(),
                        (int) baseGlyph.getImageAddress(),
                        baseGlyph.getRowBytes() >> 2,
                        (int[]) imageBase,
                        (int) imageAddress,
                        glyph.getRowBytes() >> 2,
                        mScale,
                        baseGlyph.getLeft(),
                        baseGlyph.getTop(),
                        baseGlyph.getLeft() + baseGlyph.getWidth(),
                        baseGlyph.getTop() + baseGlyph.getHeight()
                );
            }
        }
    }

    @Override
    protected boolean generatePath(@NonNull Glyph glyph, @NonNull PathBuilder dst) {
        return false;
    }

    /**
     * Box filter downsampling for A8 or Gray8 image.
     * Border is treated as transparent.
     */
    public static void downsample(byte[] src, int srcOffset,
                                  int srcRowStride,
                                  byte[] dst, int dstOffset,
                                  int dstRowStride,
                                  int scale,
                                  int left, int top, int right, int bottom) {
        assert scale >= 1;
        int width  = right - left;
        int height = bottom - top;
        if (width <= 0 || height <= 0) return;
        assert srcRowStride >= width;

        int outLeft   = Math.floorDiv(left, scale);
        int outTop    = Math.floorDiv(top, scale);
        int outRight  = -Math.floorDiv(-right, scale);
        int outBottom = -Math.floorDiv(-bottom, scale);

        int outW = outRight - outLeft;
        assert dstRowStride >= outW;

        int[] acc = new int[outW];
        int s2 = scale * scale;
        int hs2 = s2 / 2;

        for (int oy = outTop; oy < outBottom; ++oy) {
            Arrays.fill(acc, 0);

            int yAbsStart = Math.max(oy * scale, top);
            int yAbsEnd   = Math.min((oy + 1) * scale, bottom);

            for (int yAbs = yAbsStart; yAbs < yAbsEnd; ++yAbs) {
                int yIn = yAbs - top;
                int rowOff = srcOffset + yIn * srcRowStride;

                for (int ox = outLeft; ox < outRight; ++ox) {
                    int xAbsStart = Math.max(ox * scale, left);
                    int xAbsEnd   = Math.min((ox + 1) * scale, right);

                    int sum = 0;
                    int off = rowOff + (xAbsStart - left);
                    for (int xAbs = xAbsStart; xAbs < xAbsEnd; ++xAbs, ++off) {
                        sum += src[off] & 0xFF;
                    }
                    acc[ox - outLeft] += sum;
                }
            }

            int dstRowOff = dstOffset + (oy - outTop) * dstRowStride;
            for (int ox = 0; ox < outW; ++ox) {
                int a = (acc[ox] + hs2) / s2;
                dst[dstRowOff + ox] = (byte) a;
            }
        }
    }

    /**
     * Box filter downsampling for ARGB premultiplied image.
     * Border is treated as transparent.
     */
    public static void downsample(int[] src, int srcOffset,
                                  int srcRowStride,
                                  int[] dst, int dstOffset,
                                  int dstRowStride,
                                  int scale,
                                  int left, int top, int right, int bottom) {
        assert scale >= 1;
        int width  = right - left;
        int height = bottom - top;
        if (width <= 0 || height <= 0) return;
        assert srcRowStride >= width;

        int outLeft   = Math.floorDiv(left, scale);
        int outTop    = Math.floorDiv(top, scale);
        int outRight  = -Math.floorDiv(-right, scale);
        int outBottom = -Math.floorDiv(-bottom, scale);

        int outW = outRight - outLeft;
        assert dstRowStride >= outW;

        int[] acc = new int[outW * 4]; // 4 for ARGB
        int s2 = scale * scale;
        int hs2 = s2 / 2;

        for (int oy = outTop; oy < outBottom; ++oy) {
            Arrays.fill(acc, 0);

            int yAbsStart = Math.max(oy * scale, top);
            int yAbsEnd   = Math.min((oy + 1) * scale, bottom);

            for (int yAbs = yAbsStart; yAbs < yAbsEnd; ++yAbs) {
                int rowOff = srcOffset + (yAbs - top) * srcRowStride;

                for (int ox = outLeft, j = 0; ox < outRight; ++ox, j += 4) {
                    int xAbsStart = Math.max(ox * scale, left);
                    int xAbsEnd   = Math.min((ox + 1) * scale, right);

                    int sumA = 0, sumR = 0, sumG = 0, sumB = 0;
                    int off = rowOff + (xAbsStart - left);
                    for (int xAbs = xAbsStart; xAbs < xAbsEnd; ++xAbs, ++off) {
                        int pix = src[off];
                        sumA += Color.alpha(pix);
                        sumR += Color.red(pix);
                        sumG += Color.green(pix);
                        sumB += Color.blue(pix);
                    }

                    acc[j]   += sumA;
                    acc[j+1] += sumR;
                    acc[j+2] += sumG;
                    acc[j+3] += sumB;
                }
            }

            int dstRowOff = dstOffset + (oy - outTop) * dstRowStride;
            for (int ox = 0, j = 0; ox < outW; ++ox, j += 4) {
                int a = (acc[j]   + hs2) / s2;
                int r = (acc[j+1] + hs2) / s2;
                int g = (acc[j+2] + hs2) / s2;
                int b = (acc[j+3] + hs2) / s2;
                dst[dstRowOff + ox] = Color.argb(a, r, g, b);
            }
        }
    }
}
