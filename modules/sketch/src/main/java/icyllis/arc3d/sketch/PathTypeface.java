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

import org.jspecify.annotations.NonNull;

/**
 * Custom typeface that consists of user-supplied paths.
 * <p>
 * Font hinting is not supported, use {@link FreetypeTypeface} for that case.
 */
public abstract class PathTypeface extends Typeface {

    public PathTypeface() {
    }

    /**
     * Compute the path for the given glyph ID. Returns false
     * if the glyph does not have path data. Even if this method returns false,
     * the implementation can still modify dst.
     * <p>
     * The path must contain only closed contours, caller must manually close
     * every contour. Self-intersection is allowed, both even-odd and non-zero
     * winding are allowed.
     * <p>
     * This method should not throw an exception, but return false instead.
     */
    public abstract boolean getPath(int glyphID, @NonNull PathBuilder dst);

    @Override
    protected @NonNull ScalerContext onCreateScalerContext(@NonNull StrikeDesc desc) {
        return new PathScalerContext(this, desc);
    }

    @Override
    protected void onFilterStrikeDesc(StrikeDesc.@NonNull Lookup desc) {
        desc.setFlags(desc.getFlags() & ~StrikeDesc.kHinting_Flag);
    }
}
