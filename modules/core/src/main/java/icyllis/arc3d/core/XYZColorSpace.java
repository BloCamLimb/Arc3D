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

package icyllis.arc3d.core;

import org.jetbrains.annotations.Range;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;

/**
 * Implementation of the CIE XYZ color space.
 */
public final class XYZColorSpace extends ColorSpace {

    XYZColorSpace(@NonNull String name, float @NonNull [] whitePoint,
                  @Range(from = MIN_ID, to = MAX_ID) int id) {
        super(name, MODEL_XYZ, whitePoint, id);
    }


    @Override
    public float @NonNull [] toXYZ(@Size(min = 3) float @NonNull [] v) {
        return v;
    }


    @Override
    public float @NonNull [] fromXYZ(@Size(min = 3) float @NonNull [] v) {
        return v;
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(mWhitePoint);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        XYZColorSpace xyz = (XYZColorSpace) o;
        for (int i = 0; i < 2; i++) {
            if (mWhitePoint[i] != xyz.mWhitePoint[i]) {
                return false;
            }
        }
        return true;
    }
}
