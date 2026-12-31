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

package icyllis.arc3d.core.compress;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.APIUtil;
import org.lwjgl.system.Library;
import org.lwjgl.system.Platform;
import org.lwjgl.system.SharedLibrary;
import org.lwjgl.system.ffm.FFMConfig;
import org.lwjgl.system.ffm.FFMPointer;
import org.lwjgl.system.ffm.FFMPrefix;

import java.lang.invoke.MethodHandles;

import static org.lwjgl.system.ffm.FFM.*;

/**
 * Native bindings to zlib-ng (zlib-ng2 / libz-ng).
 */
public class ZlibNG {

    private static final SharedLibrary ZLIB_NG;

    static {
        String name = Platform.get() == Platform.WINDOWS ? "zlib-ng2" : "z-ng";
        SharedLibrary lib = null;
        try {
            lib = Library.loadNative(ZlibNG.class, "org.lwjgl", name);
        } catch (UnsatisfiedLinkError e) {
            APIUtil.apiLog(e.toString());
        }
        ZLIB_NG = lib;
    }

    static final class LazyInit {
        static final FFMConfig CONFIG;

        static {
            var b = ffmConfigBuilder(MethodHandles.lookup());
            if (ZLIB_NG != null) {
                b.withFunctionProvider(ZLIB_NG);
            }
            CONFIG = b.build();
        }
    }

    public static final Binding $ = ffmGenerate(Binding.class, LazyInit.CONFIG);

    @FFMPrefix("zng_")
    public interface Binding {

        int inflate(@FFMPointer long strm, int flush);
        int inflateInit2(@FFMPointer long strm, int windowBits);
        int inflateSetDictionary(@FFMPointer long strm, @FFMPointer long dictionary, /*unsigned*/ int dictLength);
        int inflateEnd(@FFMPointer long strm);
        int inflateReset(@FFMPointer long strm);
    }

    public static @Nullable SharedLibrary getLibrary() {
        return ZLIB_NG;
    }

    public static final int
            Z_NO_FLUSH = 0,
            Z_PARTIAL_FLUSH = 1,
            Z_SYNC_FLUSH = 2,
            Z_FULL_FLUSH = 3,
            Z_FINISH = 4,
            Z_BLOCK = 5,
            Z_TREES = 6;

    public static final int
            Z_OK = 0,
            Z_STREAM_END = 1,
            Z_NEED_DICT = 2,
            Z_ERRNO = (-1),
            Z_STREAM_ERROR = (-2),
            Z_DATA_ERROR = (-3),
            Z_MEM_ERROR = (-4),
            Z_BUF_ERROR = (-5),
            Z_VERSION_ERROR = (-6);

    public static int zng_inflateInit2(long strm, int windowBits) {
        return $.inflateInit2(strm, windowBits);
    }

    public static int zng_inflate(long strm, int flush) {
        return $.inflate(strm, flush);
    }

    public static int zng_inflateSetDictionary(long strm, long dictionary, int dictLength) {
        return $.inflateSetDictionary(strm, dictionary, dictLength);
    }

    public static int zng_inflateEnd(long strm) {
        return $.inflateEnd(strm);
    }

    public static int zng_inflateReset(long strm) {
        return $.inflateReset(strm);
    }
}
