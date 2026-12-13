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

import icyllis.arc3d.core.MathUtil;
import icyllis.arc3d.core.RawPtr;
import icyllis.arc3d.core.Rect2f;
import icyllis.arc3d.core.Size;
import icyllis.arc3d.engine.ImageProxy;
import icyllis.arc3d.sketch.Bounded;
import icyllis.arc3d.sketch.RRect;
import org.jspecify.annotations.NonNull;

public final class RRectBlurMask implements Bounded {

    public final float mLeft;
    public final float mTop;
    public final float mRight;
    public final float mBottom;

    /**
     * The corner radii, upper-left, upper-right, lower-right, lower-left, in that order.
     */
    @Size(8)
    public final float[] mRadii;

    public final float localSigmaX;
    public final float localSigmaY;

    @RawPtr
    public final ImageProxy lutTex;

    public RRectBlurMask(@NonNull RRect other, float localSigmaX, float localSigmaY, ImageProxy lutTex) {
        mLeft = other.left();
        mTop = other.top();
        mRight = other.right();
        mBottom = other.bottom();
        mRadii = other.getRadii().clone();
        this.localSigmaX = localSigmaX;
        this.localSigmaY = localSigmaY;
        this.lutTex = lutTex;
    }

    public float width() {
        return mRight - mLeft;
    }

    public float height() {
        return mBottom - mTop;
    }

    public float drawPadX() {
        return (float) Math.ceil(3 * localSigmaX);
    }

    public float drawPadY() {
        return (float) Math.ceil(3 * localSigmaY);
    }

    public float centerX() {
        return (float) (((double) mLeft + mRight) * 0.5);
    }

    public float centerY() {
        return (float) (((double) mTop + mBottom) * 0.5);
    }

    @Override
    public void getBounds(@NonNull Rect2f dest) {
        dest.set(mLeft, mTop, mRight, mBottom);
        dest.outset(drawPadX(), drawPadY());
    }

    public boolean isCircleBlur() {
        if (!MathUtil.isApproxEqual(localSigmaX, localSigmaY) ||
                RRect.isNearlySimpleCircular(mRadii)) {
            return false;
        }

        float diameter = mRadii[0] * 2.0f;
        return MathUtil.isApproxEqual(diameter, width()) &&
                MathUtil.isApproxEqual(diameter, height());
    }

    public float[] getCircleParams() {
        float sigma = localSigmaX;
        float radius = mRadii[0];

        // Map w = sigma / (sigma + radius) in [0, 1] onto the centers of rows [0, kCdfLutHeight - 1].
        // See create_cdf_lut().
        float w = sigma / (sigma + radius);
        float lutRow = (w * (GaussianCdfGenerator.kCdfLutHeight - 1) + 0.5f) / GaussianCdfGenerator.kCdfLutHeight;

        // The coverage at the center of the blurred circle, which the normalized rows are scaled by.
        float r = radius / sigma;
        float centerCoverage = (float) -Math.expm1(-0.5f * r * r);

        return new float[]{lutRow, centerCoverage};
    }
}
