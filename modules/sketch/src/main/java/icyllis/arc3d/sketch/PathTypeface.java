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
import org.jspecify.annotations.Nullable;

import java.util.function.IntFunction;

/**
 * Custom typeface that consists of user-supplied paths.
 */
public class PathTypeface extends Typeface {

    private final @NonNull IntFunction<@Nullable Path> mFactory;

    /**
     * The factory is used to provide a path for a glyph ID, or null
     * if the glyph does not have path data.
     */
    public PathTypeface(@NonNull IntFunction<@Nullable Path> factory) {
        mFactory = factory;
    }

    public @NonNull IntFunction<@Nullable Path> getFactory() {
        return mFactory;
    }

    @Override
    protected @NonNull ScalerContext onCreateScalerContext(@NonNull StrikeDesc desc) {
        return new PathScalerContext(this, desc);
    }

    @Override
    protected void onFilterStrikeDesc(StrikeDesc.@NonNull Lookup desc) {
        desc.setFlags(desc.getFlags() & ~StrikeDesc.kHinting_Flag);
    }
}
