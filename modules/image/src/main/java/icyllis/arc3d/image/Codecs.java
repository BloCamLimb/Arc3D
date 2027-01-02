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

package icyllis.arc3d.image;

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;

import java.nio.ByteBuffer;
import java.util.function.Predicate;

public final class Codecs {

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean test(@NonNull ByteBuffer input,
                               @NonNull Predicate<ByteBuffer> filter) {
        input.mark();
        try {
            return filter.test(input);
        } catch (Exception e) {
            return false;
        } finally {
            input.reset();
        }
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterPNG(@NonNull ByteBuffer input) {
        for (byte b : PNG.FILE_SIGNATURE) {
            if (input.get() != b) {
                return false;
            }
        }
        return true;
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterJPEG(@NonNull ByteBuffer input) {
        for (byte b : JPEG.FILE_SIGNATURE) {
            if (input.get() != b) {
                return false;
            }
        }
        return true;
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterGIF(@NonNull ByteBuffer input) {
        int b;
        return input.get() == (byte) 'G' &&
                input.get() == (byte) 'I' &&
                input.get() == (byte) 'F' &&
                input.get() == (byte) '8' &&
                ((b = input.get()) == '7' || b == '9') &&
                input.get() == (byte) 'a';
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterTIFF(@NonNull ByteBuffer input) {
        byte b0 = input.get();
        byte b1 = input.get();
        byte b2 = input.get();
        byte b3 = input.get();
        return (b0 == (byte) 0x49 && b1 == (byte) 0x49 &&
                b2 == (byte) 0x2a && b3 == (byte) 0x00)
                ||
               (b0 == (byte) 0x4d && b1 == (byte) 0x4d &&
                b2 == (byte) 0x00 && b3 == (byte) 0x2a);
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterPNM(@NonNull ByteBuffer input) {
        int b;
        return input.get() == (byte) 'P' &&
                ((b = input.get()) >= '1' && b <= '6');
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterRadiance(@NonNull ByteBuffer input) {
        return input.get() == (byte) '#' &&
                input.get() == (byte) '?' &&
                input.get() == (byte) 'R' &&
                input.get() == (byte) 'A' &&
                input.get() == (byte) 'D' &&
                input.get() == (byte) 'I' &&
                input.get() == (byte) 'A' &&
                input.get() == (byte) 'N' &&
                input.get() == (byte) 'C' &&
                input.get() == (byte) 'E' &&
                input.get() == (byte) '\n';
    }

    /**
     * @hide
     * @hidden
     */
    @ApiStatus.Internal
    public static boolean filterOpenEXR(@NonNull ByteBuffer input) {
        for (byte b : OpenEXR.FILE_SIGNATURE) {
            if (input.get() != b) {
                return false;
            }
        }
        return true;
    }
}
