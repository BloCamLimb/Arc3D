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

package icyllis.arc3d.granite.text;

import icyllis.arc3d.sketch.Glyph;
import icyllis.arc3d.sketch.Matrixc;
import icyllis.arc3d.sketch.Paint;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;

/**
 * Determine which text rendering method to use for sub runs.
 * But instances are used to determine SDF.
 */
public class SubRunControl {

    // DF sizes and thresholds for usage of the small and medium sizes. For example, above
    // kSmallDFFontLimit we will use the medium size. The large size is used up until the size at
    // which we switch over to drawing as paths as controlled by Control.
    public static final int
            kSmallDFFontLimit = 32,
            kMediumDFFontLimit = 72,
            kLargeDFFontLimit = 162;

    private final boolean mUseSDFForPerspective;
    private final boolean mUseSDFForNonRightAngleRotation;

    private final float mMinDistanceFieldFontSize;
    private final float mMaxDistanceFieldFontSize;

    public SubRunControl(boolean useSDFForPerspective, boolean useSDFForNonRightAngleRotation,
                         float minDistanceFieldFontSize, float maxDistanceFieldFontSize) {
        mUseSDFForPerspective = useSDFForPerspective;
        mUseSDFForNonRightAngleRotation = useSDFForNonRightAngleRotation;
        assert minDistanceFieldFontSize <= maxDistanceFieldFontSize;
        assert maxDistanceFieldFontSize >= Glyph.kMaxDimensionForAtlas;
        mMinDistanceFieldFontSize = minDistanceFieldFontSize;
        mMaxDistanceFieldFontSize = maxDistanceFieldFontSize;
    }

    public float minSize() {
        return mMinDistanceFieldFontSize;
    }

    public float maxSize() {
        return mMaxDistanceFieldFontSize;
    }

    @Contract(pure = true)
    public static boolean isDirect(float approximateDeviceTextSize,
                                   @NonNull Matrixc matrix) {
        return 0 < approximateDeviceTextSize &&
                approximateDeviceTextSize <= Glyph.kMaxDimensionForAtlas &&
                !matrix.hasPerspective();
    }

    @Contract(pure = true)
    public static boolean isDirect(float approximateDeviceTextSize) {
        return 0 < approximateDeviceTextSize &&
                approximateDeviceTextSize <= Glyph.kMaxDimensionForAtlas;
    }

    public boolean isSDF(float approximateDeviceTextSize,
                         @NonNull Matrixc matrix) {
        if (0 < approximateDeviceTextSize &&
                approximateDeviceTextSize <= mMaxDistanceFieldFontSize) {
            if (approximateDeviceTextSize >= mMinDistanceFieldFontSize) {
                return true;
            }
            if (mUseSDFForPerspective && matrix.hasPerspective()) {
                return true;
            }
            return mUseSDFForNonRightAngleRotation && !isRightAngleRotation(
                    matrix.getScaleX(), matrix.getShearX(),
                    matrix.getShearY(), matrix.getScaleY()
            );
        }
        return false;
    }

    public static boolean isHairline(@NonNull Paint paint) {
        return paint.getStyle() == Paint.STROKE && paint.getStrokeWidth() == 0;
    }

    public static boolean isRightAngleRotation(float a, float b, float c, float d) {
        return a == d && b == -c && a * a + b * b == 1 && (a == 0 || b == 0);
    }
}
