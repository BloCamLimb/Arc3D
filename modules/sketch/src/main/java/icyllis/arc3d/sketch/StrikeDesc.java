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

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Descriptor of font strike.
 * <p>
 * A {@code StrikeDesc} is immutable unless it is a {@link Lookup} subclass.
 */
@NullMarked
public sealed class StrikeDesc {

    public static final int
            kFrameAndFill_Flag = 0x0001,
            kSubpixel_Flag = 0x0010,
            kHinting_Flag = 0x0100,
            kBaselineSnap_Flag = 0x2000;

    public static final int
            kNone_AxisAlignment = 0,
            kX_AxisAlignment = 1,
            kY_AxisAlignment = 2;

    Typeface mTypeface;

    float mTextSize;

    float mPostScaleX;
    float mPostScaleY;
    float mPostShearX;
    float mPostShearY;

    float mFrameWidth;
    float mMiterLimit;

    byte mMaskFormat;
    byte mStroke;
    short mFlags;

    @Nullable
    DashInfo mDashInfo;

    private transient int mHash;

    StrikeDesc() {
    }

    StrikeDesc(StrikeDesc other) {
        mTypeface = other.mTypeface;
        mDashInfo = other.mDashInfo;
        mTextSize = other.mTextSize;
        mPostScaleX = other.mPostScaleX;
        mPostScaleY = other.mPostScaleY;
        mPostShearX = other.mPostShearX;
        mPostShearY = other.mPostShearY;
        mFrameWidth = other.mFrameWidth;
        mMiterLimit = other.mMiterLimit;
        mMaskFormat = other.mMaskFormat;
        mStroke = other.mStroke;
        mFlags = other.mFlags;
        mHash = other.mHash;
    }

    /**
     * Return the scalar with only limited fractional precision. Used to consolidate matrices
     * that vary only slightly when we create our key into the font cache, since the font scaler
     * typically returns the same looking results for tiny changes in the matrix.
     */
    static float relax(float x) {
        return Math.round(x * 1024) * (1/1024.0f);
    }

    public void getLocalMatrix(Matrix dst) {
        dst.setScale(mTextSize, mTextSize);
    }

    public void getDeviceMatrix(Matrix dst) {
        dst.set(mPostScaleX, mPostShearY, 0,
                mPostShearX, mPostScaleY, 0,
                0, 0, 1);
    }

    public void getTotalMatrix(Matrix dst) {
        getDeviceMatrix(dst);
        dst.preScale(mTextSize, mTextSize);
    }

    public float getTextSize() {
        return mTextSize;
    }

    public float getPostScaleX() {
        return mPostScaleX;
    }

    public float getPostScaleY() {
        return mPostScaleY;
    }

    public float getPostShearX() {
        return mPostShearX;
    }

    public float getPostShearY() {
        return mPostShearY;
    }

    public float getFrameWidth() {
        return mFrameWidth;
    }

    public float getMiterLimit() {
        return mMiterLimit;
    }

    // Glyph::Format
    public byte getMaskFormat() {
        return mMaskFormat;
    }

    @Paint.Cap
    @SuppressWarnings("MagicConstant")
    public int getStrokeCap() {
        return mStroke & 0xF;
    }

    @Paint.Join
    @SuppressWarnings("MagicConstant")
    public int getStrokeJoin() {
        return mStroke >>> 4;
    }

    public int getFlags() {
        return mFlags & 0xFFFF;
    }

    public int computeAxisAlignmentForHText() {
        if ((mFlags & kBaselineSnap_Flag) == 0) {
            return kNone_AxisAlignment;
        }

        if (mPostShearY == 0) {
            // The x axis is mapped onto the x axis.
            return kX_AxisAlignment;
        }
        if (mPostScaleX == 0) {
            // The x axis is mapped onto the y axis.
            return kY_AxisAlignment;
        }
        return kNone_AxisAlignment;
    }

    public @Nullable DashInfo getDashInfo() {
        return mDashInfo;
    }

    public Strike findOrCreateStrike() {
        return StrikeCache.getGlobalStrikeCache().findOrCreateStrike(this);
    }

    public ScalerContext createScalerContext() {
        return mTypeface.onCreateScalerContext(this);
    }

    @Override
    public int hashCode() {
        if (mHash == 0) {
            int h = mTypeface.hashCode();
            h = 31 * h + Float.floatToIntBits(mTextSize);
            h = 31 * h + Float.floatToIntBits(mPostScaleX);
            h = 31 * h + Float.floatToIntBits(mPostScaleY);
            h = 31 * h + Float.floatToIntBits(mPostShearX);
            h = 31 * h + Float.floatToIntBits(mPostShearY);
            h = 31 * h + Float.floatToIntBits(mFrameWidth);
            h = 31 * h + Float.floatToIntBits(mMiterLimit);
            h = 31 * h + (int) mMaskFormat;
            h = 31 * h + (int) mStroke;
            h = 31 * h + (int) mFlags;
            h = 31 * h + Objects.hashCode(mDashInfo);
            mHash = h;
        }
        return mHash;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o instanceof StrikeDesc that) {
            return mTextSize == that.mTextSize &&
                    mPostScaleX == that.mPostScaleX &&
                    mPostScaleY == that.mPostScaleY &&
                    mPostShearX == that.mPostShearX &&
                    mPostShearY == that.mPostShearY &&
                    mFrameWidth == that.mFrameWidth &&
                    mMiterLimit == that.mMiterLimit &&
                    mMaskFormat == that.mMaskFormat &&
                    mStroke == that.mStroke &&
                    mFlags == that.mFlags &&
                    mTypeface.equals(that.mTypeface) &&
                    Objects.equals(mDashInfo, that.mDashInfo);
        }
        return false;
    }

    public StrikeDesc immutable() {
        return getClass() == StrikeDesc.class ? this : new StrikeDesc(this);
    }

    public boolean isImmutable() {
        return getClass() == StrikeDesc.class;
    }

    public long getMemorySize() {
        return 64;
    }

    /**
     * A reusable strike desc for lookup.
     */
    public static final class Lookup extends StrikeDesc {

        public Lookup() {
        }

        public Lookup(StrikeDesc other) {
            super(other);
        }

        public StrikeDesc update(Font font, @Nullable Paint paint,
                                  Matrixc deviceMatrix) {
            if (deviceMatrix.hasPerspective()) {
                throw new IllegalArgumentException();
            }

            mTypeface = font.getTypeface();
            mTextSize = font.getSize();

            if (mTypeface.isFixedSize()) {
                updateForFixedSize(mTypeface, mTextSize);
                return this;
            }

            int typeMask = deviceMatrix.getType();
            if ((typeMask & Matrixc.kScale_Mask) != 0) {
                mPostScaleX = relax(deviceMatrix.getScaleX());
                mPostScaleY = relax(deviceMatrix.getScaleY());
            } else {
                mPostScaleX = mPostScaleY = 1;
            }
            if ((typeMask & Matrixc.kAffine_Mask) != 0) {
                mPostShearX = relax(deviceMatrix.getShearX());
                mPostShearY = relax(deviceMatrix.getShearY());
            } else {
                mPostShearX = mPostShearY = 0;
            }

            int style = paint != null ? paint.getStyle() : Paint.FILL;
            float strokeWidth = paint != null ? paint.getStrokeWidth() : 0;

            short flags = 0;

            if (style != Paint.FILL && strokeWidth >= 0) {
                mFrameWidth = strokeWidth;
                if (paint.getStrokeJoin() == Paint.JOIN_MITER) {
                    mMiterLimit = paint.getStrokeMiter();
                } else {
                    mMiterLimit = 0;
                }
                mStroke = (byte) ((paint.getStrokeJoin() << 4) | paint.getStrokeCap());

                if (style == Paint.STROKE_AND_FILL) {
                    flags |= kFrameAndFill_Flag;
                }

                mDashInfo = paint.getStrokeDash();
            } else {
                mFrameWidth = -1;
                mMiterLimit = 0;
                mStroke = 0;
                mDashInfo = null;
            }

            mMaskFormat = switch (font.getEdging()) {
                case Font.kAlias_Edging -> Glyph.kBW_Format;
                case Font.kAntiAlias_Edging -> Glyph.kA8_Format;
                default -> {
                    assert false;
                    yield Glyph.kA8_Format;
                }
            };

            if (font.isSubpixel()) {
                flags |= kSubpixel_Flag;
            }
            if (font.isHinting()) {
                flags |= kHinting_Flag;
            }
            if (font.isBaselineSnap()) {
                flags |= kBaselineSnap_Flag;
            }
            if (font.isDistanceField()) {
                flags &= kFrameAndFill_Flag;
                mMaskFormat = Glyph.kSDF_Format;
            }

            mFlags = flags;

            // Allow the typeface to adjust the rec.
            mTypeface.onFilterStrikeDesc(this);

            // baseline snap is meaningless if not subpixel
            if ((mFlags & kSubpixel_Flag) == 0) {
                mFlags &= ~kBaselineSnap_Flag;
            }

            return this;
        }

        // Create a strike spec for mask style cache entries.
        public void updateForMask(Font font, @Nullable Paint paint,
                                  Matrixc deviceMatrix) {
            update(font, paint, deviceMatrix);
        }

        public void updateForFixedSize(Typeface typeface, float maskSize) {
            if (!typeface.isFixedSize()) {
                throw new IllegalArgumentException();
            }
            mTypeface = typeface;
            mTextSize = maskSize;

            // nothing special for bitmap font, it must be handled by glyph painter
            mPostScaleX = mPostScaleY = 1;
            mPostShearX = mPostShearY = 0;
            mFrameWidth = -1;
            mMiterLimit = 0;
            mStroke = 0;
            mMaskFormat = Glyph.kA8_Format;
            mFlags = 0;
            mDashInfo = null;
        }

        public void updateForSDF(Typeface typeface, float dfMaskSize,
                                 float strikeToSourceScale,
                                 @Nullable Paint paint) {
            if (typeface.isFixedSize()) {
                throw new IllegalArgumentException();
            }
            mTypeface = typeface;
            mTextSize = dfMaskSize;

            mPostScaleX = mPostScaleY = 1;
            mPostShearX = mPostShearY = 0;

            int style = paint != null ? paint.getStyle() : Paint.FILL;
            float strokeWidth = paint != null ? paint.getStrokeWidth() : 0;

            short flags = 0;

            if (style != Paint.FILL && strokeWidth >= 0) {
                // Adjust the stroke width by the scale factor.
                mFrameWidth = strokeWidth / strikeToSourceScale;
                if (paint.getStrokeJoin() == Paint.JOIN_MITER) {
                    mMiterLimit = paint.getStrokeMiter();
                } else {
                    mMiterLimit = 0;
                }
                mStroke = (byte) ((paint.getStrokeJoin() << 4) | paint.getStrokeCap());

                if (style == Paint.STROKE_AND_FILL) {
                    flags |= kFrameAndFill_Flag;
                }

                mDashInfo = paint.getStrokeDash();
                // Check for dashing and adjust the intervals.
                if (mDashInfo != null) {
                    float[] src = mDashInfo.getDashArray();
                    float[] scaledDash = new float[src.length];
                    for (int i = 0; i < src.length; ++i) {
                        scaledDash[i] = src[i] / strikeToSourceScale;
                    }
                    mDashInfo = new DashInfo(scaledDash, mDashInfo.getDashPhase() / strikeToSourceScale);
                }
            } else {
                mFrameWidth = -1;
                mMiterLimit = 0;
                mStroke = 0;
                mDashInfo = null;
            }

            mMaskFormat = Glyph.kSDF_Format;

            mFlags = flags;

            // Allow the typeface to adjust the rec.
            mTypeface.onFilterStrikeDesc(this);
        }

        public void setFlags(int flags) {
            mFlags = (short) flags;
        }
    }
}
