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

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * Immutable structure that contains dashing effect info.
 */
public final class DashInfo {

    private final float[] mDash;
    private final float mDashPhase;

    DashInfo(float @NonNull [] dash, float dashPhase) {
        mDash = dash;
        mDashPhase = dashPhase;
    }

    public static @Nullable DashInfo make(float @NonNull ... dash) {
        return make(dash, 0, dash.length, 0);
    }

    public static @Nullable DashInfo make(float @NonNull [] dash,
                                          float dashPhase) {
        return make(dash, 0, dash.length, dashPhase);
    }

    public static @Nullable DashInfo make(float @NonNull [] dash,
                                          int start, int end, float dashPhase) {
        if (!(dashPhase >= 0.0f) || !Float.isFinite(dashPhase)) {
            return null;
        }
        float length = 0;
        for (int i = start; i < end; i++) {
            float d = dash[i];
            if (d < 0) {
                return null;
            }
            length += d;
        }
        if (length > 0 && Float.isFinite(length)) {
            return new DashInfo(Arrays.copyOfRange(dash, start, end), dashPhase);
        }
        return null;
    }

    /**
     * Must be read-only!!
     */
    @ApiStatus.Internal
    public float[] getDashArray() {
        return mDash;
    }

    public float getDashPhase() {
        return mDashPhase;
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(mDash);
        result = 31 * result + Float.hashCode(mDashPhase);
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof DashInfo dashInfo)) return false;

        return mDashPhase == dashInfo.mDashPhase &&
                Arrays.equals(mDash, dashInfo.mDash);
    }

    @Override
    public String toString() {
        return "DashInfo{" +
                "mDash=" + Arrays.toString(mDash) +
                ", mDashPhase=" + mDashPhase +
                '}';
    }
}
