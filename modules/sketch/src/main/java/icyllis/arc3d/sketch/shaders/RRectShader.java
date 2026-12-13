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

package icyllis.arc3d.sketch.shaders;

import icyllis.arc3d.sketch.RRect;
import icyllis.arc3d.core.SharedPtr;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * A shader that produces rounded rectangle effects, only 4-slice circular
 * rounded rect is supported. This shader emits single channel coverage modulated
 * by white alpha values.
 */
@ApiStatus.Experimental
//TODO maybe make this a RuntimeShader, or just delete
public final class RRectShader implements Shader {

    private final float mLeft;
    private final float mTop;
    private final float mRight;
    private final float mBottom;

    private final float mTopLeftRadius;
    private final float mTopRightRadius;
    private final float mBottomRightRadius;
    private final float mBottomLeftRadius;

    private final float mSmoothRadius;
    private final boolean mInverseFill;

    RRectShader(RRect rect, float topLeftRadius, float topRightRadius,
                       float bottomRightRadius, float bottomLeftRadius,
                       float smoothRadius, boolean inverseFill) {
        mLeft = rect.left();
        mTop = rect.top();
        mRight = rect.right();
        mBottom = rect.bottom();
        mTopLeftRadius = topLeftRadius;
        mTopRightRadius = topRightRadius;
        mBottomRightRadius = bottomRightRadius;
        mBottomLeftRadius = bottomLeftRadius;
        mSmoothRadius = smoothRadius;
        mInverseFill = inverseFill;
    }

    /**
     * If smoothRadius > 0, it specifies the value used for smoothstep in local coordinates;
     * if == 0, this produces hard edges; otherwise this produces analytic coverage anti-aliasing.
     */
    @Nullable
    @SharedPtr
    public static Shader make(@NonNull RRect rrect,
                              float smoothRadius,
                              boolean inverseFill) {
        if (rrect.isEmpty() ||
                !Float.isFinite(smoothRadius)) {
            // empty, infinite or NaN
            return EmptyShader.INSTANCE;
        }
        if (!RRect.allCornersAreCircular(rrect.getRadii())) {
            // elliptical corner is not supported
            return null;
        }
        float topLeftRad = rrect.getRadius(RRect.kUpperLeftX);
        float topRightRad = rrect.getRadius(RRect.kUpperRightX);
        float bottomRightRad = rrect.getRadius(RRect.kLowerRightX);
        float bottomLeftRad = rrect.getRadius(RRect.kLowerLeftX);
        if (rrect.getType() >= RRect.kNineSlice_Type) {
            if (topLeftRad + bottomRightRad - 1.0e-5f > rrect.width() ||
                    topRightRad + bottomLeftRad - 1.0e-5f > rrect.width() ||
                    topLeftRad + bottomRightRad - 1.0e-5f > rrect.height() ||
                    topRightRad + bottomLeftRad - 1.0e-5f > rrect.height()) {
                // not 4-slice mesh
                return null;
            }
        }

        return new RRectShader(rrect,
                topLeftRad, topRightRad,
                bottomRightRad, bottomLeftRad,
                smoothRadius, inverseFill);
    }

    public float getLeft() {
        return mLeft;
    }

    public float getTop() {
        return mTop;
    }

    public float getRight() {
        return mRight;
    }

    public float getBottom() {
        return mBottom;
    }

    public float getTopLeftRadius() {
        return mTopLeftRadius;
    }

    public float getTopRightRadius() {
        return mTopRightRadius;
    }

    public float getBottomRightRadius() {
        return mBottomRightRadius;
    }

    public float getBottomLeftRadius() {
        return mBottomLeftRadius;
    }

    /**
     * Returns a center point that can divide the rounded rectangle into
     * 4 slices.
     */
    public float getCenterX() {
        return mLeft + Math.max(mBottomLeftRadius, mTopLeftRadius);
    }

    public float getCenterY() {
        return mTop + Math.max(mTopRightRadius, mTopLeftRadius);
    }

    /**
     * If > 0, it specifies the value used for smoothstep in local coordinates;
     * if == 0, this produces hard edges; otherwise this produces analytic coverage anti-aliasing.
     */
    public float getSmoothRadius() {
        return mSmoothRadius;
    }

    public boolean isInverseFill() {
        return mInverseFill;
    }
}
