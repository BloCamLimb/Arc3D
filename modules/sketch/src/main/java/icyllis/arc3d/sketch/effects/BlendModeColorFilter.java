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

package icyllis.arc3d.sketch.effects;

import icyllis.arc3d.core.ColorSpaces;
import icyllis.arc3d.core.ColorTransform;
import icyllis.arc3d.core.MathUtil;
import icyllis.arc3d.sketch.BlendMode;
import icyllis.arc3d.core.ColorSpace;
import icyllis.arc3d.core.Size;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public final class BlendModeColorFilter extends ColorFilter {

    // non-premultiplied blend source color
    private final float mR;
    private final float mG;
    private final float mB;
    private final float mA;
    private final ColorSpace mColorSpace;
    private final BlendMode mMode;

    // staying unpremul and source color space
    // until the final dst color space is known when actually filtering.
    BlendModeColorFilter(float r, float g, float b, float a,
                         @Nullable ColorSpace colorSpace, @NonNull BlendMode mode) {
        mR = r;
        mG = g;
        mB = b;
        mA = a;
        mColorSpace = colorSpace != null ? colorSpace : ColorSpaces.SRGB;
        mMode = mode;
    }

    @Nullable
    public static BlendModeColorFilter make(@Size(4) float[] color,
                                            @Nullable ColorSpace colorSpace,
                                            BlendMode mode) {
        return make(color[0], color[1], color[2], color[3], colorSpace, mode);
    }

    @Nullable
    public static BlendModeColorFilter make(float r, float g, float b, float a,
                                            @Nullable ColorSpace colorSpace,
                                            BlendMode mode) {
        if (mode == null) {
            return null;
        }

        a = MathUtil.pin(a, 0.0f, 1.0f);

        // Next collapse some modes if possible
        if (mode == BlendMode.CLEAR) {
            r = g = b = a = 0;
            mode = BlendMode.SRC;
        } else if (mode == BlendMode.SRC_OVER) {
            if (a == 0.f) {
                mode = BlendMode.DST;
            } else if (a == 1.f) {
                mode = BlendMode.SRC;
            }
            // else just stay src_over
        }

        // Finally weed out combinations that are no-ops, and just return null
        if (mode == BlendMode.DST) {
            return null;
        }
        if (a == 0.f) {
            switch (mode) {
                //case SRC_OVER:
                case DST_OVER:
                case DST_OUT:
                case SRC_ATOP:
                case XOR:
                case PLUS:
                case PLUS_CLAMPED:
                case MINUS:
                case MINUS_CLAMPED:
                    return null;
            }
            // All advanced blend modes are SrcOver-like
            if (mode.isAdvanced()) {
                return null;
            }
        }
        if (a == 1.f && mode == BlendMode.DST_IN) {
            return null;
        }

        return new BlendModeColorFilter(r,g,b,a,colorSpace, mode);
    }

    /**
     * @return a copy of non-premultiplied source color.
     */
    @Contract(value = " -> new", pure = true)
    public float @NonNull [] getColor() {
        return new float[]{mR, mG, mB, mA};
    }

    public @NonNull ColorSpace getColorSpace() {
        return mColorSpace;
    }

    public @NonNull BlendMode getMode() {
        return mMode;
    }

    @Override
    public boolean isAlphaUnchanged() {
        return switch (mMode) {
            case DST, SRC_ATOP -> true;
            default -> false;
        };
    }

    @Override
    public void filterColor4f(float[] col, float[] out, @Nullable ColorSpace dstCS, int renderingIntent) {
        float[] blendColor = getColor();
        if (dstCS != null && !mColorSpace.equals(dstCS)) {
            new ColorTransform(mColorSpace, dstCS, renderingIntent)
                    .transform(blendColor);
        }
        for (int i = 0; i < 3; i++) {
            blendColor[i] *= blendColor[3];
        }
        mMode.apply(blendColor, col, out);
    }
}
