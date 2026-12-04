/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2024-2026 BloCamLimb <pocamelards@gmail.com>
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

import icyllis.arc3d.granite.DrawAtlas;
import icyllis.arc3d.sketch.Glyph;
import icyllis.arc3d.engine.Engine;
import icyllis.arc3d.sketch.GlyphRunList;
import icyllis.arc3d.sketch.Matrixc;
import icyllis.arc3d.sketch.Paint;
import org.jspecify.annotations.NonNull;

/**
 * This class holds information for a glyph about its location in atlas.
 */
public class BakedGlyph extends DrawAtlas.AtlasLocator {

    public final int key;

    public BakedGlyph(int key) {
        this.key = key;
    }

    public int getPackedID() {
        return key;
    }

    /**
     * Note: Whether to add a 1px border for bilerp depends on the typeface used.
     * Different typefaces produce different glyph strikes, so their BakedGlyph
     * instances also differ. SDF also uses different strike instances. Therefore,
     * neither maskFormat nor bilerpBorder needs to be part of the key: for a given
     * strike and packedGlyphID, their values are always the same.
     *
     * @see SubRunContainer#make(GlyphRunList, Paint, Matrixc, SubRunControl, GlyphStrikeCache)
     */
    public static int packKey(int packedGlyphID) {
        return packedGlyphID;
    }

    public static int chooseMaskFormat(byte mask) {
        // promote B/W to Alpha8
        return switch (mask) {
            case Glyph.kBW_Format,
                 Glyph.kA8_Format,
                 Glyph.kSDF_Format -> Engine.MASK_FORMAT_A8;
            case Glyph.kARGB32_Format -> Engine.MASK_FORMAT_ARGB;
            default -> throw new AssertionError();
        };
    }

    public static int chooseMaskFormat(@NonNull Glyph glyph) {
        return chooseMaskFormat(glyph.getMaskFormat());
    }
}
