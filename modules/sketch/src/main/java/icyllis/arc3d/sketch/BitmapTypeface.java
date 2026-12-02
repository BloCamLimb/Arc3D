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

import icyllis.arc3d.core.Pixmap;
import icyllis.arc3d.core.Rect2i;
import org.jspecify.annotations.NonNull;

/**
 * Custom typeface that consists of user-supplied, fixed-size bitmaps.
 * For single-channel bitmaps, alpha channel is interpreted as coverage mask,
 * for colored bitmaps, the entire color is used and paint color is ignored.
 * The color bitmap requires 0xAARRGGBB, premultiplied color, sRGB color space.
 * It's rescaled in sRGB color space, but may be interpolated in different
 * color space.
 */
public abstract class BitmapTypeface extends Typeface {

    public BitmapTypeface() {
    }

    @Override
    public boolean isFixedSize() {
        return true;
    }

    @Override
    public abstract float getFixedSize();

    /**
     * Returns the bounds (bearing X/Y, pixel width, pixel height) and mask format.
     * Bearing X/Y must fit in 16-bit signed integer, width/height must be less than
     * or equal to 254px. If the glyph is empty, just leave the bounds as empty.
     *
     * @return either {@link Glyph#kA8_Format} or {@link Glyph#kARGB32_Format}.
     */
    public abstract byte getMetrics(int glyphID, @NonNull Rect2i dstBounds);

    public abstract void getImage(int glyphID, @NonNull Pixmap dstPixels);

    @Override
    protected @NonNull ScalerContext onCreateScalerContext(@NonNull StrikeDesc desc) {
        return new BitmapScalerContext(this, desc);
    }

    @Override
    protected void onFilterStrikeDesc(StrikeDesc.@NonNull Lookup desc) {
        // actually dead code
        desc.setFlags(desc.getFlags() & ~(StrikeDesc.kHinting_Flag | StrikeDesc.kSubpixel_Flag));
    }
}
