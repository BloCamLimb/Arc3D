/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2022-2024 BloCamLimb <pocamelards@gmail.com>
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

import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;
import org.lwjgl.system.MemoryUtil;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * Utilities to access and convert pixels, native memory only.
 */
public class PixelUtils {

    static {
        // our engine assumes little host endianness everywhere,
        // in addition, lwjgl does not support big endian machines at all
        if ((ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN)) {
            throw new RuntimeException("Pixel engine requires little-endian");
        }
    }

    public static final VarHandle BYTE_ARRAY_AS_INT =
            MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.nativeOrder());

    // limit of MemorySegment.asByteBuffer()
    public static final int MAX_BUFFER_SIZE = Integer.MAX_VALUE - 8; // see jdk.internal.util.ArraysSupport.SOFT_MAX_ARRAY_LENGTH

    /**
     * Copy memory row by row.
     */
    public static void copyImage(long srcAddr, long srcRowBytes,
                                 long dstAddr, long dstRowBytes,
                                 long trimRowBytes, int rowCount) {
        copyImage(srcAddr, srcRowBytes,
                dstAddr, dstRowBytes,
                trimRowBytes, rowCount, false);
    }

    /**
     * Copy memory row by row, allowing vertical flip.
     */
    public static void copyImage(long srcAddr, long srcRowBytes,
                                 long dstAddr, long dstRowBytes,
                                 long trimRowBytes, int rowCount, boolean flipY) {
        if (srcRowBytes < trimRowBytes || dstRowBytes < trimRowBytes || trimRowBytes < 0 || trimRowBytes > Integer.MAX_VALUE) {
            throw new IllegalArgumentException();
        }
        if (srcRowBytes == trimRowBytes && dstRowBytes == trimRowBytes && !flipY) {
            MemoryUtil.memCopy(srcAddr, dstAddr, trimRowBytes * rowCount);
        } else {
            if (flipY) {
                dstAddr += dstRowBytes * (rowCount - 1);
                dstRowBytes = -dstRowBytes;
            }
            for (int i = 0; i < rowCount; ++i) {
                MemoryUtil.memCopy(srcAddr, dstAddr, trimRowBytes);
                srcAddr += srcRowBytes;
                dstAddr += dstRowBytes;
            }
        }
    }

    /**
     * Copy memory row by row, allowing heap to off-heap copy.
     */
    public static void copyImage(Object srcBase, long srcAddr, long srcRowBytes,
                                 Object dstBase, long dstAddr, long dstRowBytes,
                                 long trimRowBytes, int rowCount) {
        copyImage(srcBase, srcAddr, srcRowBytes,
                dstBase, dstAddr, dstRowBytes,
                trimRowBytes, rowCount, false);
    }

    /**
     * Copy memory row by row, allowing heap to off-heap copy and vertical flip.
     */
    public static void copyImage(Object srcBase, long srcAddr, long srcRowBytes,
                                 Object dstBase, long dstAddr, long dstRowBytes,
                                 long trimRowBytes, int rowCount, boolean flipY) {
        if (srcBase == null && dstBase == null) {
            // off-heap only
            copyImage(srcAddr, srcRowBytes, dstAddr, dstRowBytes, trimRowBytes, rowCount, flipY);
            return;
        }
        if (srcRowBytes < trimRowBytes || dstRowBytes < trimRowBytes || trimRowBytes < 0 || trimRowBytes > Integer.MAX_VALUE) {
            throw new IllegalArgumentException();
        }
        // mixed heap/off-heap or heap to heap
        if (srcRowBytes == trimRowBytes && dstRowBytes == trimRowBytes && !flipY) {
            mixedMemCopy(srcBase, srcAddr, dstBase, dstAddr, trimRowBytes * rowCount);
        } else {
            if (flipY) {
                dstAddr += dstRowBytes * (rowCount - 1);
                dstRowBytes = -dstRowBytes;
            }
            for (int i = 0; i < rowCount; ++i) {
                mixedMemCopy(srcBase, srcAddr, dstBase, dstAddr, trimRowBytes);
                srcAddr += srcRowBytes;
                dstAddr += dstRowBytes;
            }
        }
    }

    public static void mixedMemCopy(Object srcBase, long srcAddr,
                                    Object dstBase, long dstAddr,
                                    long bytes) {
        //TODO lwjgl 3.4.1 provides faster copy methods for mixed offheap and heap, and it can
        // switch to FFM backend on Java 25+, the FFM backend is faster than Unsafe.
        if (srcBase != null && dstBase != null) {
            // heap to heap, arraycopy is faster than Unsafe at small sizes, unless
            // we do type conversion (byte[] <-> int[])
            Buffer dst = bufferFromArray(dstBase, dstAddr, bytes);
            if (dst instanceof ByteBuffer) {
                if (srcBase instanceof byte[]) {
                    // arraycopy
                    ((ByteBuffer) dst).put((byte[]) srcBase, (int) srcAddr, (int) bytes);
                } else {
                    // unsafe
                    ((ByteBuffer) dst).asIntBuffer().put((int[]) srcBase, (int) (srcAddr>>2), (int) (bytes>>2));
                }
            } else if (dst instanceof ShortBuffer) {
                // arraycopy
                ((ShortBuffer) dst).put((short[]) srcBase, (int) (srcAddr>>1), (int) (bytes>>1));
            } else if (dst instanceof IntBuffer) {
                if (srcBase instanceof byte[]) {
                    // unsafe
                    ByteBuffer src = ByteBuffer.wrap((byte[]) srcBase, (int) srcAddr, (int) bytes)
                            .order(ByteOrder.nativeOrder());
                    ((IntBuffer) dst).put(src.asIntBuffer());
                } else {
                    // arraycopy
                    ((IntBuffer) dst).put((int[]) srcBase, (int) (srcAddr>>2), (int) (bytes>>2));
                }
            } else if (dst instanceof FloatBuffer) {
                // arraycopy
                ((FloatBuffer) dst).put((float[]) srcBase, (int) (srcAddr>>2), (int) (bytes>>2));
            } else {
                throw new IllegalStateException();
            }
        } else if (srcBase != null) {
            // heap to off-heap
            Buffer src = bufferFromArray(srcBase, srcAddr, bytes);
            ByteBuffer dst = MemoryUtil.memByteBuffer(dstAddr, (int) bytes);
            if (src instanceof ByteBuffer) {
                dst.put((ByteBuffer) src);
            } else if (src instanceof ShortBuffer) {
                dst.asShortBuffer().put((ShortBuffer) src);
            } else if (src instanceof IntBuffer) {
                dst.asIntBuffer().put((IntBuffer) src);
            } else if (src instanceof FloatBuffer) {
                dst.asFloatBuffer().put((FloatBuffer) src);
            } else {
                throw new IllegalStateException();
            }
        } else if (dstBase != null) {
            // off-heap to heap
            ByteBuffer src = MemoryUtil.memByteBuffer(srcAddr, (int) bytes);
            Buffer dst = bufferFromArray(dstBase, dstAddr, bytes);
            if (dst instanceof ByteBuffer) {
                ((ByteBuffer) dst).put(src);
            } else if (dst instanceof ShortBuffer) {
                ((ShortBuffer) dst).put(src.asShortBuffer());
            } else if (dst instanceof IntBuffer) {
                ((IntBuffer) dst).put(src.asIntBuffer());
            } else if (dst instanceof FloatBuffer) {
                ((FloatBuffer) dst).put(src.asFloatBuffer());
            } else {
                throw new IllegalStateException();
            }
        } else {
            throw new IllegalStateException();
        }
    }

    // params same as MemorySegment
    public static Buffer bufferFromArray(Object base, long addr, long bytes) {
        if (base instanceof byte[]) {
            return ByteBuffer.wrap((byte[]) base, (int) addr, (int) bytes)
                    .order(ByteOrder.nativeOrder());
        } else if (base instanceof short[]) {
            return ShortBuffer.wrap((short[]) base, (int) (addr>>1), (int) (bytes>>1));
        } else if (base instanceof int[]) {
            return IntBuffer.wrap((int[]) base, (int) (addr>>2), (int) (bytes>>2));
        } else if (base instanceof float[]) {
            return FloatBuffer.wrap((float[]) base, (int) (addr>>2), (int) (bytes>>2));
        } else {
            throw new IllegalArgumentException();
        }
    }

    /**
     * Pack Alpha8 format to B/W format.
     */
    public static void packA8ToBW(byte[] srcBase, long srcAddr, int srcRowBytes,
                                  byte[] dstBase, long dstAddr, int dstRowBytes,
                                  int width, int height) {
        int octets = width >> 3;
        int leftover = width & 7;

        assert (srcRowBytes >= width);
        assert (dstRowBytes >= ((width + 7) >> 3));

        ByteBuffer src = toByteBufferUncapped(srcBase, srcAddr);
        ByteBuffer dst = toByteBufferUncapped(dstBase, dstAddr);

        int srcOffset = 0;
        int dstOffset = 0;

        for (int y = 0; y < height; ++y) {
            int nextSrcOffset = srcOffset + srcRowBytes;
            int nextDstOffset = dstOffset + dstRowBytes;
            for (int i = 0; i < octets; ++i) {
                int bits = 0;
                for (int j = 0; j < 8; ++j) {
                    bits <<= 1;
                    int v = (src.get(srcOffset + j) & 0xFF) >> 7;
                    bits |= v;
                }
                dst.put(dstOffset, (byte) bits);
                srcOffset += 8;
                dstOffset += 1;
            }
            if (leftover > 0) {
                int bits = 0;
                int shift = 7;
                for (int j = 0; j < leftover; ++j, --shift) {
                    bits |= (src.get(srcOffset + j) & 0xFF) >> 7 << shift;
                }
                dst.put(dstOffset, (byte) bits);
            }
            srcOffset = nextSrcOffset;
            dstOffset = nextDstOffset;
        }
    }

    /**
     * Unpack B/W format to Alpha8 format.
     */
    public static void unpackBWToA8(byte[] srcBase, long srcAddr, int srcRowBytes,
                                    byte[] dstBase, long dstAddr, int dstRowBytes,
                                    int width, int height) {
        assert (srcRowBytes >= ((width + 7) >> 3));
        assert (dstRowBytes >= width);

        ByteBuffer src = toByteBufferUncapped(srcBase, srcAddr);
        ByteBuffer dst = toByteBufferUncapped(dstBase, dstAddr);

        int srcOffset = 0;
        int dstOffset = 0;

        for (int y = 0; y < height; ++y) {
            int nextSrcOffset = srcOffset + srcRowBytes;
            int nextDstOffset = dstOffset + dstRowBytes;
            int x = width;
            while (x > 0) {
                int mask = src.get(srcOffset) & 0xFF;
                for (int shift = 7; shift >= 0 && x != 0; --shift, --x) {
                    dst.put(dstOffset, (mask & (1 << shift)) != 0 ? (byte) ~0 : 0);
                    dstOffset += 1;
                }
                srcOffset += 1;
            }
            srcOffset = nextSrcOffset;
            dstOffset = nextDstOffset;
        }
    }

    public static ByteBuffer toByteBufferUncapped(byte[] base, long addr) {
        if (base == null) {
            return MemoryUtil.memByteBuffer(addr, MAX_BUFFER_SIZE);
        } else {
            int index = (int) addr;
            return ByteBuffer.wrap(base, index, base.length - index)
                    .slice()
                    .order(ByteOrder.nativeOrder());
        }
    }

    /**
     * Load pixel value in low precision.
     */
    @FunctionalInterface
    public interface PixelLoad {
        @ColorInt
        int load(long addr);
    }

    //@formatter:off
    public static int load_BGR_565(long addr) {
        int val = MemoryUtil.memGetShort(addr);
        int b = (((val       ) & 31) * 527 + 23) >> 6;
        int g = (((val >>>  5) & 63) * 259 + 33) >> 6;
        int r = (((val >>> 11) & 31) * 527 + 23) >> 6;
        return b | g << 8 | r << 16 | 0xff000000;
    }

    public static int load_BGRA_5551(long addr) {
        int val = MemoryUtil.memGetShort(addr);
        int b = (((val       ) & 31) * 527 + 23) >> 6;
        int g = (((val >>>  5) & 31) * 527 + 23) >> 6;
        int r = (((val >>> 10) & 31) * 527 + 23) >> 6;
        return b | g << 8 | r << 16 | ((val << 9) & 0xff000000);
    }

    public static int load_RGBA_1010102(long addr) {
        int val = MemoryUtil.memGetInt(addr);
        // (x*255+511)/1023 == (x*1021+2047)>>12
        int r = ((val          & 0x3ff) * 1021 + 2047) >> 12;
        int g = (((val >>> 10) & 0x3ff) * 1021 + 2047) >> 12;
        int b = (((val >>> 20) & 0x3ff) * 1021 + 2047) >> 12;
        return b | g << 8 | r << 16 | (val >>> 30) * 0x55000000;
    }

    public static int load_R_8(long addr) {
        int val = MemoryUtil.memGetByte(addr);
        return val << 16 | 0xff000000;
    }

    public static int load_RG_88(long addr) {
        int val = MemoryUtil.memGetShort(addr);
        return (val & 0xff00) | (val & 0xff) << 16 | 0xff000000;
    }

    public static int load_RGBA_8888(long addr) {
        int val = MemoryUtil.memGetInt(addr);
        return Integer.rotateRight(Integer.reverseBytes(val), 8);
    }

    public static int load_GRAY_8(long addr) {
        int val = MemoryUtil.memGetByte(addr) & 0xff;
        return val * 0x010101 | 0xff000000;
    }

    public static int load_GRAY_ALPHA_88(long addr) {
        int val = MemoryUtil.memGetShort(addr);
        return (val << 16) | (val & 0xff) * 0x0101;
    }

    public static int load_ALPHA_8(long addr) {
        return MemoryUtil.memGetByte(addr) << 24;
    }

    public static int load_R_16(long addr) {
        int val = MemoryUtil.memGetShort(addr) & 0xffff;
        return (val * 255 + 32895) & 0xff0000 | 0xff000000;
    }

    public static int load_RG_1616(long addr) {
        int val = MemoryUtil.memGetInt(addr);
        int r = (val & 0xffff) * 255 + 32895;
        int g = (val >>> 16)   * 255 + 32895;
        return (r & 0xff0000) | ((g >>> 8) & 0xff00) | 0xff000000;
    }

    public static int load_RGBA_16161616(long addr) {
        long val = MemoryUtil.memGetLong(addr);
        int lo = (int) val, hi = (int) (val >>> 32);
        int r = (lo & 0xffff) * 255 + 32895;
        int g = (lo >>> 16)   * 255 + 32895;
        int b = (hi & 0xffff) * 255 + 32895;
        int a = (hi >>> 16)   * 255 + 32895;
        return ((a << 8) & 0xff000000) | (r & 0xff0000) | ((g >>> 8) & 0xff00) | (b >>> 16);
    }

    public static int load_GRAY_16(long addr) {
        int val = MemoryUtil.memGetShort(addr) & 0xffff;
        int lum = (val * 255 + 32895) >>> 16;
        return lum * 0x010101 | 0xff000000;
    }

    public static int load_GRAY_ALPHA_1616(long addr) {
        int val = MemoryUtil.memGetInt(addr);
        int lum = ((val & 0xffff) * 255 + 32895) >>> 16;
        int a   = (val >>> 16) * 255 + 32895;
        return ((a << 8) & 0xff000000) | lum * 0x010101;
    }

    public static int load_ALPHA_16(long addr) {
        int val = MemoryUtil.memGetShort(addr) & 0xffff;
        return ((val * 255 + 32895) << 8) & 0xff000000;
    }

    /**
     * Load a pixel value in low precision.
     */
    @NonNull
    @Contract(pure = true)
    public static PixelLoad load(@ColorInfo.ColorType int ct) {
        return switch (ct) {
            case ColorInfo.CT_BGR_565         -> PixelUtils::load_BGR_565         ;
            case ColorInfo.CT_BGRA_5551       -> PixelUtils::load_BGRA_5551       ;
            case ColorInfo.CT_RGBA_1010102    -> PixelUtils::load_RGBA_1010102    ;
            case ColorInfo.CT_R_8             -> PixelUtils::load_R_8             ;
            case ColorInfo.CT_RG_88           -> PixelUtils::load_RG_88           ;
            case ColorInfo.CT_RGBA_8888       -> PixelUtils::load_RGBA_8888       ;
            case ColorInfo.CT_GRAY_8          -> PixelUtils::load_GRAY_8          ;
            case ColorInfo.CT_GRAY_ALPHA_88   -> PixelUtils::load_GRAY_ALPHA_88   ;
            case ColorInfo.CT_ALPHA_8         -> PixelUtils::load_ALPHA_8         ;
            case ColorInfo.CT_R_16            -> PixelUtils::load_R_16            ;
            case ColorInfo.CT_RG_1616         -> PixelUtils::load_RG_1616         ;
            case ColorInfo.CT_RGBA_16161616   -> PixelUtils::load_RGBA_16161616   ;
            case ColorInfo.CT_GRAY_16         -> PixelUtils::load_GRAY_16         ;
            case ColorInfo.CT_GRAY_ALPHA_1616 -> PixelUtils::load_GRAY_ALPHA_1616 ;
            case ColorInfo.CT_ALPHA_16        -> PixelUtils::load_ALPHA_16        ;
            case ColorInfo.CT_R_F16,
                 ColorInfo.CT_RG_F16,
                 ColorInfo.CT_RGBA_F16,
                 ColorInfo.CT_GRAY_F16,
                 ColorInfo.CT_GRAY_ALPHA_F16,
                 ColorInfo.CT_ALPHA_F16,
                 ColorInfo.CT_R_F32,
                 ColorInfo.CT_RG_F32,
                 ColorInfo.CT_RGBA_F32,
                 ColorInfo.CT_GRAY_F32,
                 ColorInfo.CT_GRAY_ALPHA_F32,
                 ColorInfo.CT_ALPHA_F32,
                 ColorInfo.CT_RGB_111110,
                 ColorInfo.CT_RGBE_9995 -> throw new UnsupportedOperationException(
                         ColorInfo.colorTypeToString(ct) + " is not supported by low precision load");
            default -> throw new AssertionError(ct);
        };
    }
    //@formatter:on

    /**
     * Store pixel value in low precision.
     */
    @FunctionalInterface
    public interface PixelStore {
        void store(long addr, @ColorInt int src);
    }

    //@formatter:off
    public static void store_BGR_565(long addr, int src) {
        int r = (src >>> 16) & 0xff;
        int g = (src >>>  8) & 0xff;
        int b = (src       ) & 0xff;
        // Round from [0,255] to [0,31] or [0,63], as if x * (31/255.0f) + 0.5f.
        // (Don't feel like you need to find some fundamental truth in these...
        // they were brute-force searched.)
        r = (r *  9 + 36) / 74; //  9/74 ≈ 31/255, plus 36/74, about half.
        g = (g * 21 + 42) / 85; // 21/85 = 63/255 exactly.
        b = (b *  9 + 36) / 74;
        MemoryUtil.memPutShort(addr, (short) (b | g << 5 | r << 11));
    }

    public static void store_BGRA_5551(long addr, int src) {
        int r = (src >>> 16) & 0xff;
        int g = (src >>>  8) & 0xff;
        int b = (src       ) & 0xff;
        r = (r * 9 + 36) / 74;
        g = (g * 9 + 36) / 74;
        b = (b * 9 + 36) / 74;
        MemoryUtil.memPutShort(addr, (short) (b | g << 5 | r << 10 | ((src >>> 16) & (1 << 15))));
    }

    public static void store_RGBA_1010102(long addr, int src) {
        int r = (((src >>> 16) & 0xff) * 1027 + 129) >> 8;
        int g = (((src >>> 8) & 0xff) * 1027 + 129) >> 8;
        int b = ((src & 0xff) * 1027 + 129) >> 8;
        int a = ((src >>> 24) + 42) / 85;
        MemoryUtil.memPutInt(addr, r | g << 10 | b << 20 | a << 30);
    }

    public static void store_R_8(long addr, int src) {
        MemoryUtil.memPutByte(addr, (byte) (src >>> 16));
    }

    public static void store_RG_88(long addr, int src) {
        // ARGB -> GR
        MemoryUtil.memPutShort(addr, (short) (((src >>> 16) & 0xff) | (src & 0xff00)));
    }

    public static void store_RGBA_8888(long addr, int src) {
        // ARGB -> ABGR
        MemoryUtil.memPutInt(addr, Integer.reverseBytes(Integer.rotateLeft(src, 8)));
    }

    public static void store_GRAY_8(long addr, int src) {
        int g = (src >>> 8) & 0xff;
        MemoryUtil.memPutByte(addr, (byte) g);
    }

    public static void store_GRAY_ALPHA_88(long addr, int src) {
        int g = (src >>> 8) & 0xff;
        MemoryUtil.memPutShort(addr, (short) (g | ((src >>> 16) & 0xff00)));
    }

    public static void store_ALPHA_8(long addr, int src) {
        MemoryUtil.memPutByte(addr, (byte) (src >>> 24));
    }

    public static void store_R_16(long addr, int src) {
        int r = (src >>> 16) & 0xff;
        int val = (r << 8) | r;
        MemoryUtil.memPutShort(addr, (short) val);
    }

    public static void store_RG_1616(long addr, int src) {
        int r = (src >>> 16) & 0xff;
        int g = (src >>> 8) & 0xff;
        int rr = (r << 8) | r;
        int gg = (g << 8) | g;
        MemoryUtil.memPutInt(addr, gg << 16 | rr);
    }

    public static void store_RGBA_16161616(long addr, int src) {
        int r = (src >>> 16) & 0xff;
        int g = (src >>> 8) & 0xff;
        int b = src & 0xff;
        int a = (src >>> 24) & 0xff;
        int rr = (r << 8) | r;
        int gg = (g << 8) | g;
        int bb = (b << 8) | b;
        int aa = (a << 8) | a;
        MemoryUtil.memPutLong(addr,
                (long) aa << 48 | (long) bb << 32 | (long) gg << 16 | rr);
    }

    public static void store_GRAY_16(long addr, int src) {
        int g = (src >>> 8) & 0xff;
        int val = (g << 8) | g;
        MemoryUtil.memPutShort(addr, (short) val);
    }

    public static void store_GRAY_ALPHA_1616(long addr, int src) {
        int g = (src >>> 8) & 0xff;
        int a = (src >>> 24) & 0xff;
        int gg = (g << 8) | g;
        int aa = (a << 8) | a;
        MemoryUtil.memPutInt(addr, aa << 16 | gg);
    }

    public static void store_ALPHA_16(long addr, int src) {
        int a = (src >>> 24) & 0xff;
        int val = (a << 8) | a;
        MemoryUtil.memPutShort(addr, (short) val);
    }

    /**
     * Store a pixel value in low precision.
     */
    @NonNull
    @Contract(pure = true)
    public static PixelStore store(@ColorInfo.ColorType int ct) {
        return switch (ct) {
            case ColorInfo.CT_BGR_565         -> PixelUtils::store_BGR_565         ;
            case ColorInfo.CT_BGRA_5551       -> PixelUtils::store_BGRA_5551       ;
            case ColorInfo.CT_RGBA_1010102    -> PixelUtils::store_RGBA_1010102    ;
            case ColorInfo.CT_R_8             -> PixelUtils::store_R_8             ;
            case ColorInfo.CT_RG_88           -> PixelUtils::store_RG_88           ;
            case ColorInfo.CT_RGBA_8888       -> PixelUtils::store_RGBA_8888       ;
            case ColorInfo.CT_GRAY_8          -> PixelUtils::store_GRAY_8          ;
            case ColorInfo.CT_GRAY_ALPHA_88   -> PixelUtils::store_GRAY_ALPHA_88   ;
            case ColorInfo.CT_ALPHA_8         -> PixelUtils::store_ALPHA_8         ;
            case ColorInfo.CT_R_16            -> PixelUtils::store_R_16            ;
            case ColorInfo.CT_RG_1616         -> PixelUtils::store_RG_1616         ;
            case ColorInfo.CT_RGBA_16161616   -> PixelUtils::store_RGBA_16161616   ;
            case ColorInfo.CT_GRAY_16         -> PixelUtils::store_GRAY_16         ;
            case ColorInfo.CT_GRAY_ALPHA_1616 -> PixelUtils::store_GRAY_ALPHA_1616 ;
            case ColorInfo.CT_ALPHA_16        -> PixelUtils::store_ALPHA_16        ;
            case ColorInfo.CT_R_F16,
                 ColorInfo.CT_RG_F16,
                 ColorInfo.CT_RGBA_F16,
                 ColorInfo.CT_GRAY_F16,
                 ColorInfo.CT_GRAY_ALPHA_F16,
                 ColorInfo.CT_ALPHA_F16,
                 ColorInfo.CT_R_F32,
                 ColorInfo.CT_RG_F32,
                 ColorInfo.CT_RGBA_F32,
                 ColorInfo.CT_GRAY_F32,
                 ColorInfo.CT_GRAY_ALPHA_F32,
                 ColorInfo.CT_ALPHA_F32,
                 ColorInfo.CT_RGB_111110,
                 ColorInfo.CT_RGBE_9995 -> throw new UnsupportedOperationException(
                    ColorInfo.colorTypeToString(ct) + " is not supported by low precision store");
            default -> throw new AssertionError(ct);
        };
    }
    //@formatter:on

    /**
     * Load or store pixel value in high precision.
     */
    @FunctionalInterface
    public interface PixelOp {
        void op(long addr, /*Color4f*/ float[/*4*/] col);
    }

    //---- load ops ----

    //@formatter:off

    public static void load_BGR_565(long addr, float[] dst) {
        int val = MemoryUtil.memGetShort(addr);
        dst[0] = (val & (31<<11)) * (1.0f / (31<<11));
        dst[1] = (val & (63<< 5)) * (1.0f / (63<< 5));
        dst[2] = (val & (31    )) * (1.0f / (31    ));
        dst[3] = 1.0f;
    }

    public static void load_BGRA_5551(long addr, float[] dst) {
        int val = MemoryUtil.memGetShort(addr);
        dst[0] = (val & (31<<10)) * (1.0f / (31<<10));
        dst[1] = (val & (31<< 5)) * (1.0f / (31<< 5));
        dst[2] = (val & (31    )) * (1.0f / (31    ));
        dst[3] = (val & (1 <<15)) != 0 ? 1.0f : 0.0f;
    }

    public static void load_RGBA_1010102(long addr, float[] dst) {
        int val = MemoryUtil.memGetInt(addr);
        dst[0] = ((val       ) & 0x3ff) * (1.0f/1023);
        dst[1] = ((val >>> 10) & 0x3ff) * (1.0f/1023);
        dst[2] = ((val >>> 20) & 0x3ff) * (1.0f/1023);
        dst[3] = ((val >>> 30)        ) * (1.0f/   3);
    }

    public static void load_R_8(long addr, float[] dst) {
        dst[0] = (MemoryUtil.memGetByte(addr) & 0xff) * (1/255.0f);
        dst[1] = dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    public static void load_RG_88(long addr, float[] dst) {
        int val = MemoryUtil.memGetShort(addr);
        dst[0] = ((val      ) & 0xff) * (1/255.0f);
        dst[1] = ((val >>> 8) & 0xff) * (1/255.0f);
        dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    public static void load_RGBA_8888(long addr, float[] dst) {
        int val = MemoryUtil.memGetInt(addr);
        dst[0] = ((val       ) & 0xff) * (1/255.0f);
        dst[1] = ((val >>>  8) & 0xff) * (1/255.0f);
        dst[2] = ((val >>> 16) & 0xff) * (1/255.0f);
        dst[3] = ((val >>> 24)       ) * (1/255.0f);
    }

    public static void load_GRAY_8(long addr, float[] dst) {
        float y = (MemoryUtil.memGetByte(addr) & 0xff) * (1/255.0f);
        dst[0] = dst[1] = dst[2] = y;
        dst[3] = 1.0f;
    }

    public static void load_GRAY_ALPHA_88(long addr, float[] dst) {
        int val = MemoryUtil.memGetShort(addr);
        float y = ((val      ) & 0xff) * (1/255.0f);
        dst[0] = dst[1] = dst[2] = y;
        dst[3] = ((val >>> 8) & 0xff) * (1/255.0f);
    }

    public static void load_ALPHA_8(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = 0.0f;
        dst[3] = (MemoryUtil.memGetByte(addr) & 0xff) * (1/255.0f);
    }

    public static void load_R_16(long addr, float[] dst) {
        dst[0] = (MemoryUtil.memGetShort(addr) & 0xffff) * (1/65535.0f);
        dst[1] = dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    public static void load_RG_1616(long addr, float[] dst) {
        int val = MemoryUtil.memGetInt(addr);
        dst[0] = ((val       ) & 0xffff) * (1/65535.0f);
        dst[1] = ((val >>> 16)         ) * (1/65535.0f);
        dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    public static void load_RGBA_16161616(long addr, float[] dst) {
        long val = MemoryUtil.memGetLong(addr);
        dst[0] = ((val       ) & 0xffff) * (1/65535.0f);
        dst[1] = ((val >>> 16) & 0xffff) * (1/65535.0f);
        dst[2] = ((val >>> 32) & 0xffff) * (1/65535.0f);
        dst[3] = ((val >>> 48)         ) * (1/65535.0f);
    }

    public static void load_GRAY_16(long addr, float[] dst) {
        float y = (MemoryUtil.memGetShort(addr) & 0xffff) * (1/65535.0f);
        dst[0] = dst[1] = dst[2] = y;
        dst[3] = 1.0f;
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void load_GRAY_ALPHA_1616(long addr, float[] dst) {
        float y = (MemoryUtil.memGetShort(addr+0) & 0xffff) * (1/65535.0f);
        dst[0] = dst[1] = dst[2] = y;
        dst[3] = (MemoryUtil.memGetShort(addr+2) & 0xffff) * (1/65535.0f);
    }

    public static void load_ALPHA_16(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = 0.0f;
        dst[3] = (MemoryUtil.memGetShort(addr) & 0xffff) * (1/65535.0f);
    }

    public static void load_R_F16(long addr, float[] dst) {
        dst[0] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr));
        dst[1] = dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void load_RG_F16(long addr, float[] dst) {
        dst[0] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr+0));
        dst[1] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr+2));
        dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    public static void load_RGBA_F16(long addr, float[] dst) {
        for (int i = 0; i < 4; i++) {
            dst[i] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr + (i<<1)));
        }
    }

    public static void load_GRAY_F16(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr));
        dst[3] = 1.0f;
    }

    public static void load_GRAY_ALPHA_F16(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr));
        dst[3] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr+2));
    }

    public static void load_ALPHA_F16(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = 0.0f;
        dst[3] = MathUtil.halfToFloat(MemoryUtil.memGetShort(addr));
    }

    public static void load_R_F32(long addr, float[] dst) {
        dst[0] = MemoryUtil.memGetFloat(addr);
        dst[1] = dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void load_RG_F32(long addr, float[] dst) {
        dst[0] = MemoryUtil.memGetFloat(addr + 0);
        dst[1] = MemoryUtil.memGetFloat(addr + 4);
        dst[2] = 0.0f;
        dst[3] = 1.0f;
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void load_RGBA_F32(long addr, float[] dst) {
        dst[0] = MemoryUtil.memGetFloat(addr +  0);
        dst[1] = MemoryUtil.memGetFloat(addr +  4);
        dst[2] = MemoryUtil.memGetFloat(addr +  8);
        dst[3] = MemoryUtil.memGetFloat(addr + 12);
    }

    public static void load_GRAY_F32(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = MemoryUtil.memGetFloat(addr);
        dst[3] = 1.0f;
    }

    public static void load_GRAY_ALPHA_F32(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = MemoryUtil.memGetFloat(addr);
        dst[3] = MemoryUtil.memGetFloat(addr+4);
    }

    public static void load_ALPHA_F32(long addr, float[] dst) {
        dst[0] = dst[1] = dst[2] = 0.0f;
        dst[3] = MemoryUtil.memGetFloat(addr);
    }

    private static float unpack_ufloat(int raw, int mant_bits) {
        final int mant_mask = (1 << mant_bits) - 1;
        final int exp  = (raw >>> mant_bits) & 0x1F;
        final int mant = raw & mant_mask;

        if (exp == 0) {
            if (mant == 0) return 0.0f;
            // Subnormal: (mant / 2^mant_bits) * 2^-14
            float scale = Float.intBitsToFloat((-(14 + mant_bits) + 127) << 23);
            return mant * scale;
        }
        if (exp == 31) {
            return (mant == 0) ? Float.POSITIVE_INFINITY : Float.NaN;
        }
        // Normal: rebias exponent from bias 15 to IEEE-754 float32 bias 127
        int f32_exp  = exp + (127 - 15);
        int f32_mant = mant << (23 - mant_bits);
        return Float.intBitsToFloat((f32_exp << 23) | f32_mant);
    }

    public static void load_RGB_111110(long addr, float[] dst) {
        int packed = MemoryUtil.memGetInt(addr);
        dst[0] = unpack_ufloat((packed       ) & 0x7FF, 6); // R
        dst[1] = unpack_ufloat((packed >>> 11) & 0x7FF, 6); // G
        dst[2] = unpack_ufloat((packed >>> 22) & 0x3FF, 5); // B
        dst[3] = 1.0f;
    }

    public static void load_RGBE_9995(long addr, float[] dst) {
        int packed = MemoryUtil.memGetInt(addr);
        int r_m = (packed       ) & 0x1FF;
        int g_m = (packed >>> 9 ) & 0x1FF;
        int b_m = (packed >>> 18) & 0x1FF;
        int exp = (packed >>> 27) & 0x1F;

        int scale_exp = exp - 24; // 15 (bias) + 9 (mantissa bits)
        float scale = Float.intBitsToFloat((scale_exp + 127) << 23);

        dst[0] = r_m * scale;
        dst[1] = g_m * scale;
        dst[2] = b_m * scale;
        dst[3] = 1.0f;
    }

    /**
     * Load a pixel value in high precision.
     */
    @NonNull
    @Contract(pure = true)
    public static PixelOp loadOp(@ColorInfo.ColorType int ct) {
        return switch (ct) {
            case ColorInfo.CT_BGR_565         -> PixelUtils::load_BGR_565;
            case ColorInfo.CT_BGRA_5551       -> PixelUtils::load_BGRA_5551;
            case ColorInfo.CT_RGBA_1010102    -> PixelUtils::load_RGBA_1010102;
            case ColorInfo.CT_R_8             -> PixelUtils::load_R_8;
            case ColorInfo.CT_RG_88           -> PixelUtils::load_RG_88;
            case ColorInfo.CT_RGBA_8888       -> PixelUtils::load_RGBA_8888;
            case ColorInfo.CT_GRAY_8          -> PixelUtils::load_GRAY_8;
            case ColorInfo.CT_GRAY_ALPHA_88   -> PixelUtils::load_GRAY_ALPHA_88;
            case ColorInfo.CT_ALPHA_8         -> PixelUtils::load_ALPHA_8;
            case ColorInfo.CT_R_16            -> PixelUtils::load_R_16;
            case ColorInfo.CT_RG_1616         -> PixelUtils::load_RG_1616;
            case ColorInfo.CT_RGBA_16161616   -> PixelUtils::load_RGBA_16161616;
            case ColorInfo.CT_GRAY_16         -> PixelUtils::load_GRAY_16;
            case ColorInfo.CT_GRAY_ALPHA_1616 -> PixelUtils::load_GRAY_ALPHA_1616;
            case ColorInfo.CT_ALPHA_16        -> PixelUtils::load_ALPHA_16;
            case ColorInfo.CT_R_F16           -> PixelUtils::load_R_F16;
            case ColorInfo.CT_RG_F16          -> PixelUtils::load_RG_F16;
            case ColorInfo.CT_RGBA_F16        -> PixelUtils::load_RGBA_F16;
            case ColorInfo.CT_GRAY_F16        -> PixelUtils::load_GRAY_F16;
            case ColorInfo.CT_GRAY_ALPHA_F16  -> PixelUtils::load_GRAY_ALPHA_F16;
            case ColorInfo.CT_ALPHA_F16       -> PixelUtils::load_ALPHA_F16;
            case ColorInfo.CT_R_F32           -> PixelUtils::load_R_F32;
            case ColorInfo.CT_RG_F32          -> PixelUtils::load_RG_F32;
            case ColorInfo.CT_RGBA_F32        -> PixelUtils::load_RGBA_F32;
            case ColorInfo.CT_GRAY_F32        -> PixelUtils::load_GRAY_F32;
            case ColorInfo.CT_GRAY_ALPHA_F32  -> PixelUtils::load_GRAY_ALPHA_F32;
            case ColorInfo.CT_ALPHA_F32       -> PixelUtils::load_ALPHA_F32;
            case ColorInfo.CT_RGB_111110      -> PixelUtils::load_RGB_111110;
            case ColorInfo.CT_RGBE_9995       -> PixelUtils::load_RGBE_9995;
            default -> throw new AssertionError(ct);
        };
    }
    //@formatter:on

    //---- store ops ----

    //@formatter:off

    public static void store_BGR_565(long addr, float[] src) {
        int val = (int) (MathUtil.clamp(src[2], 0.0f, 1.0f) * 31 + .5f)       |
                  (int) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 63 + .5f) << 5  |
                  (int) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 31 + .5f) << 11;
        MemoryUtil.memPutShort(addr, (short) val);
    }

    public static void store_BGRA_5551(long addr, float[] src) {
        int val = (int) (MathUtil.clamp(src[2], 0.0f, 1.0f) * 31 + .5f)       |
                  (int) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 31 + .5f) << 5  |
                  (int) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 31 + .5f) << 10 |
                  (src[3] >= 0.5f ? (1 << 15) : 0); // NaN to 0
        MemoryUtil.memPutShort(addr, (short) val);
    }

    public static void store_RGBA_1010102(long addr, float[] src) {
        int val = (int) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 1023 + .5f)       |
                  (int) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 1023 + .5f) << 10 |
                  (int) (MathUtil.clamp(src[2], 0.0f, 1.0f) * 1023 + .5f) << 20 |
                  (int) (MathUtil.clamp(src[3], 0.0f, 1.0f) *    3 + .5f) << 30;
        MemoryUtil.memPutInt(addr, val);
    }

    public static void store_R_8(long addr, float[] src) {
        byte val = (byte) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 255 + .5f);
        MemoryUtil.memPutByte(addr, val);
    }

    public static void store_RG_88(long addr, float[] src) {
        int val;
        val = (int) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 255 + .5f)      |
              (int) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 255 + .5f) << 8 ;
        MemoryUtil.memPutShort(addr, (short) val);
    }

    public static void store_RGBA_8888(long addr, float[] src) {
        int val;
        val = (int) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 255 + .5f)       |
              (int) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 255 + .5f) <<  8 |
              (int) (MathUtil.clamp(src[2], 0.0f, 1.0f) * 255 + .5f) << 16 |
              (int) (MathUtil.clamp(src[3], 0.0f, 1.0f) * 255 + .5f) << 24 ;
        MemoryUtil.memPutInt(addr, val);
    }

    public static void store_GRAY_8(long addr, float[] src) {
        float y = MathUtil.clamp(src[1], 0.0f, 1.0f);
        byte val = (byte) (y * 255 + .5f);
        MemoryUtil.memPutByte(addr, val);
    }

    public static void store_GRAY_ALPHA_88(long addr, float[] src) {
        float y = MathUtil.clamp(src[1], 0.0f, 1.0f);
        int val;
        val = (int) (y * 255 + .5f)      |
              (int) (MathUtil.clamp(src[3], 0.0f, 1.0f) * 255 + .5f) << 8;
        MemoryUtil.memPutShort(addr, (short) val);
    }

    public static void store_ALPHA_8(long addr, float[] src) {
        byte val = (byte) (MathUtil.clamp(src[3], 0.0f, 1.0f) * 255 + .5f);
        MemoryUtil.memPutByte(addr, val);
    }

    public static void store_R_16(long addr, float[] src) {
        short val = (short) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 65535 + .5f);
        MemoryUtil.memPutShort(addr, val);
    }

    public static void store_RG_1616(long addr, float[] src) {
        int val;
        val = (int) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 65535 + .5f)       |
              (int) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 65535 + .5f) << 16 ;
        MemoryUtil.memPutInt(addr, val);
    }

    public static void store_RGBA_16161616(long addr, float[] src) {
        long val;
        val = (long) (MathUtil.clamp(src[0], 0.0f, 1.0f) * 65535 + .5f)       |
              (long) (MathUtil.clamp(src[1], 0.0f, 1.0f) * 65535 + .5f) << 16 |
              (long) (MathUtil.clamp(src[2], 0.0f, 1.0f) * 65535 + .5f) << 32 |
              (long) (MathUtil.clamp(src[3], 0.0f, 1.0f) * 65535 + .5f) << 48 ;
        MemoryUtil.memPutLong(addr, val);
    }

    public static void store_GRAY_16(long addr, float[] src) {
        float y = MathUtil.clamp(src[1], 0.0f, 1.0f);
        short val = (short) (y * 65535 + .5f);
        MemoryUtil.memPutShort(addr, val);
    }

    public static void store_GRAY_ALPHA_1616(long addr, float[] src) {
        float y = MathUtil.clamp(src[1], 0.0f, 1.0f);
        short r = (short) (y * 65535 + .5f);
        short g = (short) (MathUtil.clamp(src[3], 0.0f, 1.0f) * 65535 + .5f);
        MemoryUtil.memPutShort(addr, r);
        MemoryUtil.memPutShort(addr+2, g);
    }

    public static void store_ALPHA_16(long addr, float[] src) {
        short val = (short) (MathUtil.clamp(src[3], 0.0f, 1.0f) * 65535 + .5f);
        MemoryUtil.memPutShort(addr, val);
    }

    public static void store_R_F16(long addr, float[] src) {
        short val = MathUtil.floatToHalf(src[0]);
        MemoryUtil.memPutShort(addr, val);
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void store_RG_F16(long addr, float[] src) {
        short r = MathUtil.floatToHalf(src[0]);
        short g = MathUtil.floatToHalf(src[1]);
        MemoryUtil.memPutShort(addr+0, r);
        MemoryUtil.memPutShort(addr+2, g);
    }

    public static void store_RGBA_F16(long addr, float[] src) {
        for (int i = 0; i < 4; i++) {
            MemoryUtil.memPutShort(addr + (i<<1), MathUtil.floatToHalf(src[i]));
        }
    }

    public static void store_GRAY_F16(long addr, float[] src) {
        short val = MathUtil.floatToHalf(src[1]);
        MemoryUtil.memPutShort(addr, val);
    }

    public static void store_GRAY_ALPHA_F16(long addr, float[] src) {
        MemoryUtil.memPutShort(addr, MathUtil.floatToHalf(src[1]));
        MemoryUtil.memPutShort(addr+2, MathUtil.floatToHalf(src[3]));
    }

    public static void store_ALPHA_F16(long addr, float[] src) {
        short val = MathUtil.floatToHalf(src[3]);
        MemoryUtil.memPutShort(addr, val);
    }

    public static void store_R_F32(long addr, float[] src) {
        MemoryUtil.memPutFloat(addr, src[0]);
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void store_RG_F32(long addr, float[] src) {
        MemoryUtil.memPutFloat(addr +  0, src[0]);
        MemoryUtil.memPutFloat(addr +  4, src[1]);
    }

    @SuppressWarnings("PointlessArithmeticExpression")
    public static void store_RGBA_F32(long addr, float[] src) {
        MemoryUtil.memPutFloat(addr +  0, src[0]);
        MemoryUtil.memPutFloat(addr +  4, src[1]);
        MemoryUtil.memPutFloat(addr +  8, src[2]);
        MemoryUtil.memPutFloat(addr + 12, src[3]);
    }

    public static void store_GRAY_F32(long addr, float[] src) {
        MemoryUtil.memPutFloat(addr, src[1]);
    }

    public static void store_GRAY_ALPHA_F32(long addr, float[] src) {
        MemoryUtil.memPutFloat(addr, src[1]);
        MemoryUtil.memPutFloat(addr+4, src[3]);
    }

    public static void store_ALPHA_F32(long addr, float[] src) {
        MemoryUtil.memPutFloat(addr, src[3]);
    }

    private static int pack_ufloat(float f, int mant_bits) {
        final int shift      = 23 - mant_bits;
        final int max_finite = (30 << mant_bits) | ((1 << mant_bits) - 1);

        int bits = Float.floatToRawIntBits(f);
        int abs  = bits & 0x7FFFFFFF;

        if (abs > 0x7F800000) return (0x1F << mant_bits) | 1;   // NaN
        if (bits < 0)         return 0;                         // Negative -0 -Inf to 0
        if (abs == 0x7F800000) return 0x1F << mant_bits;        // +Inf

        // Less than 2^-14, subnormal, code = round(f * 2^(14+mant_bits))
        if (abs < 0x38800000) {
            return (int) Math.rint(f * Float.intBitsToFloat((14 + mant_bits + 127) << 23));
        }

        int v = abs - (112 << 23);
        v = (v + ((1 << (shift - 1)) - 1) + ((v >>> shift) & 1)) >>> shift;
        return Math.min(v, max_finite); // clamp
    }

    public static void store_RGB_111110(long addr, float[] src) {
        int packed = pack_ufloat(src[0], 6)
                   | pack_ufloat(src[1], 6) << 11
                   | pack_ufloat(src[2], 5) << 22;
        MemoryUtil.memPutInt(addr, packed);
    }

    private static final float RGB9E5_MAX = 65408.0f;       // (511/512) * 2^16

    private static float rgb9e5_clamp(float x) {
        return x > 0.0f ? Math.min(x, RGB9E5_MAX) : 0.0f;   // NaN to 0
    }

    public static void store_RGBE_9995(long addr, float[] src) {
        float r = rgb9e5_clamp(src[0]);
        float g = rgb9e5_clamp(src[1]);
        float b = rgb9e5_clamp(src[2]);

        float maxrgb = Math.max(r, Math.max(g, b));

        // floor(log2(maxrgb))
        int floor_log2 = ((Float.floatToRawIntBits(maxrgb) >>> 23) & 0xFF) - 127;
        int exp_shared = Math.max(-16, floor_log2) + 16;         // 0..31

        // denom = 2^(exp_shared - 24)
        float inv = Float.intBitsToFloat((24 - exp_shared + 127) << 23);

        // floor(x + 0.5)
        int maxm = (int) ((double) (maxrgb * inv) + 0.5);
        if (maxm == 512) {
            exp_shared++;
            inv *= 0.5f;
        }

        int rm = (int) ((double) (r * inv) + 0.5);
        int gm = (int) ((double) (g * inv) + 0.5);
        int bm = (int) ((double) (b * inv) + 0.5);

        MemoryUtil.memPutInt(addr, rm | gm << 9 | bm << 18 | exp_shared << 27);
    }

    /**
     * Store a pixel value in high precision.
     */
    @NonNull
    @Contract(pure = true)
    public static PixelOp storeOp(@ColorInfo.ColorType int ct) {
        return switch (ct) {
            case ColorInfo.CT_BGR_565         -> PixelUtils::store_BGR_565;
            case ColorInfo.CT_BGRA_5551       -> PixelUtils::store_BGRA_5551;
            case ColorInfo.CT_RGBA_1010102    -> PixelUtils::store_RGBA_1010102;
            case ColorInfo.CT_R_8             -> PixelUtils::store_R_8;
            case ColorInfo.CT_RG_88           -> PixelUtils::store_RG_88;
            case ColorInfo.CT_RGBA_8888       -> PixelUtils::store_RGBA_8888;
            case ColorInfo.CT_GRAY_8          -> PixelUtils::store_GRAY_8;
            case ColorInfo.CT_GRAY_ALPHA_88   -> PixelUtils::store_GRAY_ALPHA_88;
            case ColorInfo.CT_ALPHA_8         -> PixelUtils::store_ALPHA_8;
            case ColorInfo.CT_R_16            -> PixelUtils::store_R_16;
            case ColorInfo.CT_RG_1616         -> PixelUtils::store_RG_1616;
            case ColorInfo.CT_RGBA_16161616   -> PixelUtils::store_RGBA_16161616;
            case ColorInfo.CT_GRAY_16         -> PixelUtils::store_GRAY_16;
            case ColorInfo.CT_GRAY_ALPHA_1616 -> PixelUtils::store_GRAY_ALPHA_1616;
            case ColorInfo.CT_ALPHA_16        -> PixelUtils::store_ALPHA_16;
            case ColorInfo.CT_R_F16           -> PixelUtils::store_R_F16;
            case ColorInfo.CT_RG_F16          -> PixelUtils::store_RG_F16;
            case ColorInfo.CT_RGBA_F16        -> PixelUtils::store_RGBA_F16;
            case ColorInfo.CT_GRAY_F16        -> PixelUtils::store_GRAY_F16;
            case ColorInfo.CT_GRAY_ALPHA_F16  -> PixelUtils::store_GRAY_ALPHA_F16;
            case ColorInfo.CT_ALPHA_F16       -> PixelUtils::store_ALPHA_F16;
            case ColorInfo.CT_R_F32           -> PixelUtils::store_R_F32;
            case ColorInfo.CT_RG_F32          -> PixelUtils::store_RG_F32;
            case ColorInfo.CT_RGBA_F32        -> PixelUtils::store_RGBA_F32;
            case ColorInfo.CT_GRAY_F32        -> PixelUtils::store_GRAY_F32;
            case ColorInfo.CT_GRAY_ALPHA_F32  -> PixelUtils::store_GRAY_ALPHA_F32;
            case ColorInfo.CT_ALPHA_F32       -> PixelUtils::store_ALPHA_F32;
            case ColorInfo.CT_RGB_111110      -> PixelUtils::store_RGB_111110;
            case ColorInfo.CT_RGBE_9995       -> PixelUtils::store_RGBE_9995;
            default -> throw new AssertionError(ct);
        };
    }
    //@formatter:on

    // Do NOT change these flags
    public static final int
            kColorSpaceXformFlagUnpremul = 0x1,
            kColorSpaceXformFlagLinearize = 0x2,
            kColorSpaceXformFlagGamutTransform = 0x4,
            kColorSpaceXformFlagEncode = 0x8,
            kColorSpaceXformFlagPremul = 0x10;

    /**
     * Performs color type, alpha type, and color space conversion.
     * Addresses must be aligned to bytes-per-pixel (except for RGBA_F32),
     * scaling is not allowed.
     */
    public static boolean convertPixels(@NonNull Pixmap src, @NonNull Pixmap dst) {
        return convertPixels(src.getInfo(), src.getAddress(), src.getRowBytes(),
                dst.getInfo(), dst.getAddress(), dst.getRowBytes(), false);
    }

    /**
     * Performs color type, alpha type, color space, and origin conversion.
     * Addresses must be aligned to bytes-per-pixel (except for RGBA_F32),
     * scaling is not allowed.
     */
    public static boolean convertPixels(@NonNull Pixmap src, @NonNull Pixmap dst, boolean flipY) {
        return convertPixels(src.getInfo(), src.getAddress(), src.getRowBytes(),
                dst.getInfo(), dst.getAddress(), dst.getRowBytes(), flipY);
    }

    /**
     * Performs color type, alpha type, and color space conversion.
     * Addresses must be aligned to bytes-per-pixel (except for RGBA_F32),
     * scaling is not allowed.
     */
    public static boolean convertPixels(@NonNull ImageInfo srcInfo,
                                        long srcAddr, long srcRowBytes,
                                        @NonNull ImageInfo dstInfo,
                                        long dstAddr, long dstRowBytes) {
        return convertPixels(srcInfo, srcAddr, srcRowBytes,
                dstInfo, dstAddr, dstRowBytes, false);
    }

    /**
     * Performs color type, alpha type, color space, and origin conversion.
     * Addresses must be aligned to bytes-per-pixel (except for RGBA_F32),
     * scaling is not allowed.
     */
    public static boolean convertPixels(@NonNull ImageInfo srcInfo,
                                        long srcAddr, long srcRowBytes,
                                        @NonNull ImageInfo dstInfo,
                                        long dstAddr, long dstRowBytes,
                                        boolean flipY) {
        return convertPixels(srcInfo, srcAddr, srcRowBytes, dstInfo, dstAddr, dstRowBytes,
                flipY, ColorTransform.RELATIVE_COLORIMETRIC, ChromaticAdaptation.BRADFORD);
    }

    private static int checkAlignment(long addr, long rowBytes, @ColorInfo.ColorType int ct) {
        int bpp = ColorInfo.bytesPerPixel(ct);
        if (!ColorInfo.validAlignment(ct, addr)) {
            return 0;
        }
        if (!ColorInfo.validAlignment(ct, rowBytes)) {
            return 0;
        }
        return bpp;
    }

    private static boolean useLowp(@ColorInfo.ColorType int srcCT, @ColorInfo.ColorType int dstCT) {
        // ensure lowp exactly match highp
        switch (srcCT) {
            case ColorInfo.CT_BGR_565:
            case ColorInfo.CT_BGRA_5551:
            case ColorInfo.CT_R_8:
            case ColorInfo.CT_ALPHA_8:
            case ColorInfo.CT_GRAY_8:
            case ColorInfo.CT_RG_88:
            case ColorInfo.CT_GRAY_ALPHA_88:
            case ColorInfo.CT_RGBA_8888:
                switch (dstCT) {
                    case ColorInfo.CT_BGR_565:
                    case ColorInfo.CT_BGRA_5551:
                    case ColorInfo.CT_R_8:
                    case ColorInfo.CT_ALPHA_8:
                    case ColorInfo.CT_GRAY_8:
                    case ColorInfo.CT_RG_88:
                    case ColorInfo.CT_GRAY_ALPHA_88:
                    case ColorInfo.CT_RGBA_8888:
                    case ColorInfo.CT_RGBA_1010102:
                    case ColorInfo.CT_R_16:
                    case ColorInfo.CT_ALPHA_16:
                    case ColorInfo.CT_GRAY_16:
                    case ColorInfo.CT_RG_1616:
                    case ColorInfo.CT_GRAY_ALPHA_1616:
                    case ColorInfo.CT_RGBA_16161616:
                        return true;
                    default:
                        return false;
                }
            case ColorInfo.CT_RGBA_1010102:
            case ColorInfo.CT_R_16:
            case ColorInfo.CT_ALPHA_16:
            case ColorInfo.CT_GRAY_16:
            case ColorInfo.CT_RG_1616:
            case ColorInfo.CT_GRAY_ALPHA_1616:
            case ColorInfo.CT_RGBA_16161616:
                switch (dstCT) {
                    case ColorInfo.CT_R_8:
                    case ColorInfo.CT_ALPHA_8:
                    case ColorInfo.CT_GRAY_8:
                    case ColorInfo.CT_RG_88:
                    case ColorInfo.CT_GRAY_ALPHA_88:
                    case ColorInfo.CT_RGBA_8888:
                        return true;
                    default:
                        return false;
                }
            default:
                return false;
        }
    }

    /**
     * Performs color type, alpha type, color space, and origin conversion.
     * Addresses must be aligned to bytes-per-pixel (except for RGBA_F32),
     * scaling is not allowed.
     * <p>
     * If destination is gray, then destination color space should use XYZ
     * primaries, for example, {@code new RGBColorSpace(name,
     * new float[]{1.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f}, white point, transfer)}.
     */
    public static boolean convertPixels(@NonNull ImageInfo srcInfo,
                                        long srcAddr, long srcRowBytes,
                                        @NonNull ImageInfo dstInfo,
                                        long dstAddr, long dstRowBytes,
                                        boolean flipY, int renderingIntent,
                                        @NonNull ChromaticAdaptation adaptation) {
        if (!srcInfo.isValid() || !dstInfo.isValid()) {
            return false;
        }
        if (srcInfo.width() != dstInfo.width() ||
                srcInfo.height() != dstInfo.height()) {
            return false;
        }
        if ((srcAddr == MemoryUtil.NULL) ||
                (dstAddr == MemoryUtil.NULL)) {
            return false;
        }
        if (srcRowBytes < srcInfo.minRowBytes() ||
                dstRowBytes < dstInfo.minRowBytes()) {
            return false;
        }
        int srcBpp = checkAlignment(srcAddr, srcRowBytes, srcInfo.colorType());
        int dstBpp = checkAlignment(dstAddr, dstRowBytes, dstInfo.colorType());
        if (srcBpp == 0 || dstBpp == 0) {
            return false;
        }

        ColorSpace srcCS = srcInfo.colorSpace();
        @ColorInfo.ColorType var srcCT = srcInfo.colorType();
        @ColorInfo.AlphaType var srcAT = srcInfo.alphaType();
        ColorSpace dstCS = dstInfo.colorSpace();
        @ColorInfo.ColorType var dstCT = dstInfo.colorType();
        @ColorInfo.AlphaType var dstAT = dstInfo.alphaType();

        // Opaque outputs are treated as the same alpha type as the source input.
        if (dstAT == ColorInfo.AT_OPAQUE) {
            dstAT = srcAT;
        }

        if (srcCS == null) {
            srcCS = ColorSpaces.SRGB;
        }
        if (dstCS == null) {
            dstCS = srcCS;
        }

        boolean csXform = !srcCS.equals(dstCS);

        int flags = 0;

        if (csXform || srcAT != dstAT) {
            if (srcAT == ColorInfo.AT_PREMUL) {
                flags |= kColorSpaceXformFlagUnpremul;
            }
            if (srcAT != ColorInfo.AT_OPAQUE && dstAT == ColorInfo.AT_PREMUL) {
                flags |= kColorSpaceXformFlagPremul;
            }
        }

        if (ColorInfo.colorTypeIsAlphaOnly(srcCT) ||
                ColorInfo.colorTypeIsAlphaOnly(dstCT)) {
            csXform = false;
            flags = 0;
        }

        int width = srcInfo.width();
        int height = srcInfo.height();

        // We can copy the pixels when no color type, alpha type, or color space changes.
        if (srcCT == dstCT && !csXform && flags == 0) {
            copyImage(srcAddr, srcRowBytes,
                    dstAddr, dstRowBytes,
                    srcInfo.minRowBytes(), height, flipY);
            return true;
        }

        if (flipY) {
            dstAddr += dstRowBytes * (height - 1);
            dstRowBytes = -dstRowBytes;
        }

        if (flags == 0 && !csXform && useLowp(srcCT, dstCT)) {
            // low precision pipeline
            final PixelLoad load = load(srcCT);
            final PixelStore store = store(dstCT);

            for (int i = 0; i < height; i++) {
                long nextSrcAddr = srcAddr + srcRowBytes;
                long nextDstAddr = dstAddr + dstRowBytes;
                for (int j = 0; j < width; j++) {
                    store.store(dstAddr, load.load(srcAddr));
                    srcAddr += srcBpp;
                    dstAddr += dstBpp;
                }
                srcAddr = nextSrcAddr;
                dstAddr = nextDstAddr;
            }
        } else {
            // high precision pipeline
            final PixelOp load = loadOp(srcCT);
            final boolean unpremul = (flags & kColorSpaceXformFlagUnpremul) != 0;
            final ColorTransform transform = csXform ? new ColorTransform(srcCS, dstCS, renderingIntent, adaptation) : null;
            final boolean premul = (flags & kColorSpaceXformFlagPremul) != 0;
            final PixelOp store = storeOp(dstCT);

            float[] col = new float[4];
            for (int i = 0; i < height; i++) {
                long nextSrcAddr = srcAddr + srcRowBytes;
                long nextDstAddr = dstAddr + dstRowBytes;
                for (int j = 0; j < width; j++) {
                    load.op(srcAddr, col);
                    if (unpremul) {
                        float scale = 1.0f / col[3];
                        if (!Float.isFinite(scale)) { // NaN or Inf
                            scale = 0;
                        }
                        col[0] *= scale;
                        col[1] *= scale;
                        col[2] *= scale;
                    }
                    if (transform != null) {
                        transform.transform(col);
                    }
                    if (premul) {
                        float scale = col[3];
                        col[0] *= scale;
                        col[1] *= scale;
                        col[2] *= scale;
                    }
                    store.op(dstAddr, col);
                    srcAddr += srcBpp;
                    dstAddr += dstBpp;
                }
                srcAddr = nextSrcAddr;
                dstAddr = nextDstAddr;
            }
        }

        return true;
    }
}
