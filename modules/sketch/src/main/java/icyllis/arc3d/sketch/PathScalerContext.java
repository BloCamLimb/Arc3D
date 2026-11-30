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

public class PathScalerContext extends ScalerContext {

    private final @NonNull Matrix mMatrix;

    public PathScalerContext(@NonNull PathTypeface typeface, @NonNull StrikeDesc desc) {
        super(typeface, desc);
        Matrix matrix = new Matrix();
        desc.getTotalMatrix(matrix);
        matrix.getType();
        mMatrix = matrix;
    }

    @Override
    protected @NonNull GlyphMetrics generateMetrics(@NonNull Glyph glyph) {
        GlyphMetrics metrics = new GlyphMetrics(glyph.getMaskFormat());
        metrics.mComputeFromPath = true;
        return metrics;
    }

    @Override
    protected void generateImage(@NonNull Glyph glyph, @Nullable Object imageBase, long imageAddress) {
        assert glyph.setPathHasBeenCalled();
        Path path = glyph.getPath();
        assert path != null;
        generateImageFromPath(glyph, path);
    }

    @Override
    protected boolean generatePath(@NonNull Glyph glyph, @NonNull PathBuilder dst) {
        Path path = ((PathTypeface) getTypeface()).getFactory()
                .apply(glyph.getGlyphID());
        if (path == null) {
            return false;
        }
        dst.addPath(path, mMatrix, PathBuilder.ADD_PATH_APPEND);
        return true;
    }
}
