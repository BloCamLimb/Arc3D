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

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.NativeType;

import java.lang.ref.Reference;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Immutable structure that pairs ImageInfo with pixels and row bytes.
 * <p>
 * This class does not try to manage the lifetime of pixels, use {@link Pixels}
 * to manage the native pixel memory.
 * <p>
 * Note that only the methods for bulk pixel operations provide safe boundary checks;
 * other methods, including those for individual pixel access as well as constructors,
 * do not perform such checks.
 */
public class Pixmap {

    @NonNull
    protected final ImageInfo mInfo;
    protected final long mAddress;
    protected final int mRowBytes;

    /**
     * Creates {@link Pixmap} from info width, height, ColorType, AlphaType and ColorSpace.
     * <var>rowBytes</var> should be info.width() times info.bytesPerPixel(), or larger.
     * <p>
     * No parameter checking is performed; it is up to the caller to ensure that
     * <var>address</var> and <var>rowBytes</var> agree with <var>info</var>.
     * <p>
     * The memory lifetime of pixels is managed by the caller.
     *
     * @param info     width, height, ColorType, AlphaType and ColorSpace
     * @param address  native memory address; may be NULL
     * @param rowBytes size of one row of buffer; width times bpp, or larger
     */
    public Pixmap(@NonNull ImageInfo info,
                  @NativeType("const void *") long address,
                  int rowBytes) {
        assert ColorInfo.validAlignment(info.colorType(),
                address);
        assert ColorInfo.validAlignment(info.colorType(),
                rowBytes);
        mInfo = Objects.requireNonNull(info);
        mAddress = address;
        mRowBytes = rowBytes;
    }

    /**
     * Adopts the given pixels with info, without lifecycle management.
     */
    public Pixmap(@NonNull ImageInfo info,
                  @RawPtr @NonNull Pixels pixels) {
        this(info, pixels.getAddress(), pixels.getRowBytes());
    }

    /**
     * Reinterprets an existing {@link Pixmap} with <var>newInfo</var>.
     */
    public Pixmap(@NonNull ImageInfo newInfo,
                  @NonNull Pixmap oldPixmap) {
        this(newInfo, oldPixmap.mAddress, oldPixmap.mRowBytes);
    }

    /**
     * Returns width, height, AlphaType, ColorType, and ColorSpace.
     */
    @NonNull
    public ImageInfo getInfo() {
        return mInfo;
    }

    /**
     * Returns pixel count in each pixel row. Should be equal or less than:
     * rowBytes() / info().bytesPerPixel().
     *
     * @return pixel width in ImageInfo
     */
    public int getWidth() {
        return mInfo.width();
    }

    /**
     * Returns pixel row count.
     *
     * @return pixel height in ImageInfo
     */
    public int getHeight() {
        return mInfo.height();
    }

    @ColorInfo.ColorType
    public int getColorType() {
        return mInfo.colorType();
    }

    @ColorInfo.AlphaType
    public int getAlphaType() {
        return mInfo.alphaType();
    }

    /**
     * Returns ColorSpace, the range of colors, associated with ImageInfo.
     */
    @Nullable
    public ColorSpace getColorSpace() {
        return mInfo.colorSpace();
    }

    /**
     * The native memory address, the base address corresponding to the pixel origin;
     * may be NULL.
     */
    public long getAddress() {
        return mAddress;
    }

    /**
     * The size, in bytes, between the start of one pixel row/scanline and the next in buffer,
     * including any unused padding between them. This value must be at least the width multiplied
     * by the bytes-per-pixel, where the bytes-per-pixel depends on the color type.
     * <p>
     * Returns zero if colorType() is unknown. It is up to the caller to ensure that row bytes is
     * a useful value.
     */
    public int getRowBytes() {
        return mRowBytes;
    }

    /**
     * Returns address at (x, y). Returns NULL if {@link #getAddress()} is NULL.
     * <p>
     * Input is not validated, and return value is undefined if ColorType is unknown.
     *
     * @param x column index, zero or greater, and less than width()
     * @param y row index, zero or greater, and less than height()
     * @return readable generic pointer to pixel
     */
    public long getAddress(int x, int y) {
        assert x < getWidth();
        assert y < getHeight();
        long addr = mAddress;
        if (addr == MemoryUtil.NULL) {
            return MemoryUtil.NULL;
        }
        return addr + (long) y * mRowBytes +
                (long) x * mInfo.bytesPerPixel();
    }

    /**
     * Make a pixmap width, height, pixel address to intersection of this with subset,
     * if intersection is not empty; and return the new pixmap. Otherwise, return null.
     *
     * @param subset bounds to intersect
     * @return a pixmap if intersection of this and subset is not empty
     */
    @Nullable
    public Pixmap makeSubset(@NonNull Rect2ic subset) {
        var r = new Rect2i(0, 0, getWidth(), getHeight());
        if (!r.intersect(subset)) {
            return null;
        }

        assert (r.x() < getWidth());
        assert (r.y() < getHeight());

        return new Pixmap(
                getInfo().makeWH(r.width(), r.height()),
                getAddress(r.x(), r.y()), getRowBytes()
        );
    }

    /**
     * Returns origin of pixels within Pixels pix. Pixmap bounds is always contained
     * by Pixels bounds, which may be the same size or larger. Multiple Pixmap
     * can share the same Pixels instance, where each Pixmap has different bounds.
     * <p>
     * The returned origin added to Pixmap dimensions equals or is smaller than the
     * Pixels dimensions.
     */
    public void getPixelOrigin(long pix,
                               @Size(2) int @NonNull [] origin) {
        long rb = getRowBytes();
        long off = getAddress() - pix;
        if (off < 0 || rb <= 0) {
            origin[0] = 0;
            origin[1] = 0;
        } else {
            origin[0] = (int) ((off % rb) / getInfo().bytesPerPixel());
            origin[1] = (int) (off / rb);
        }
    }

    /**
     * Gets the pixel value at (x, y), and converts it to 0xAARRGGBB format,
     * without alpha type or color space transformation.
     * <p>
     * Input is not validated: out of bounds values of x or y trigger an assertion error;
     * and returns undefined values or may crash. Fails if color type is unknown or
     * pixel data is NULL.
     * <p>
     * If the color type is not one of the followings, cause an {@link UnsupportedOperationException}.
     * <ul>
     *     <li>{@link ColorInfo#CT_BGR_565}</li>
     *     <li>{@link ColorInfo#CT_BGRA_5551}</li>
     *     <li>{@link ColorInfo#CT_RGBA_1010102}</li>
     *     <li>{@link ColorInfo#CT_R_8}</li>
     *     <li>{@link ColorInfo#CT_RG_88}</li>
     *     <li>{@link ColorInfo#CT_RGBA_8888}</li>
     *     <li>{@link ColorInfo#CT_GRAY_8}</li>
     *     <li>{@link ColorInfo#CT_GRAY_ALPHA_88}</li>
     *     <li>{@link ColorInfo#CT_ALPHA_8}</li>
     *     <li>{@link ColorInfo#CT_R_16}</li>
     *     <li>{@link ColorInfo#CT_RG_1616}</li>
     *     <li>{@link ColorInfo#CT_RGBA_16161616}</li>
     *     <li>{@link ColorInfo#CT_GRAY_16}</li>
     *     <li>{@link ColorInfo#CT_GRAY_ALPHA_1616}</li>
     *     <li>{@link ColorInfo#CT_ALPHA_16}</li>
     * </ul>
     *
     * @param x column index, zero or greater, and less than width()
     * @param y row index, zero or greater, and less than height()
     * @return raw pixel value
     * @throws UnsupportedOperationException color type not supported
     * @see #getRawPixel(int, int, float[])
     */
    @ColorInt
    public int getRawPixel(int x, int y) {
        assert getAddress() != MemoryUtil.NULL;
        assert x < getWidth();
        assert y < getHeight();
        return PixelUtils.load(getColorType())
                .load(getAddress(x, y));
    }

    /**
     * Sets the pixel value at (x, y), from 0xAARRGGBB to {@link #getColorType()}.
     * This method will not perform alpha type or color space transformation.
     * <p>
     * Input is not validated: out of bounds values of x or y trigger an assertion error;
     * and returns undefined values or may crash. Fails if color type is unknown or
     * pixel data is NULL.
     * <p>
     * If the color type is not one of the followings, cause an {@link UnsupportedOperationException}.
     * <ul>
     *     <li>{@link ColorInfo#CT_BGR_565}</li>
     *     <li>{@link ColorInfo#CT_BGRA_5551}</li>
     *     <li>{@link ColorInfo#CT_RGBA_1010102}</li>
     *     <li>{@link ColorInfo#CT_R_8}</li>
     *     <li>{@link ColorInfo#CT_RG_88}</li>
     *     <li>{@link ColorInfo#CT_RGBA_8888}</li>
     *     <li>{@link ColorInfo#CT_GRAY_8}</li>
     *     <li>{@link ColorInfo#CT_GRAY_ALPHA_88}</li>
     *     <li>{@link ColorInfo#CT_ALPHA_8}</li>
     *     <li>{@link ColorInfo#CT_R_16}</li>
     *     <li>{@link ColorInfo#CT_RG_1616}</li>
     *     <li>{@link ColorInfo#CT_RGBA_16161616}</li>
     *     <li>{@link ColorInfo#CT_GRAY_16}</li>
     *     <li>{@link ColorInfo#CT_GRAY_ALPHA_1616}</li>
     *     <li>{@link ColorInfo#CT_ALPHA_16}</li>
     * </ul>
     *
     * @param x   column index, zero or greater, and less than width()
     * @param y   row index, zero or greater, and less than height()
     * @param src raw pixel to set
     * @throws UnsupportedOperationException color type not supported
     * @see #setRawPixel(int, int, float[])
     */
    public void setRawPixel(int x, int y, @ColorInt int src) {
        assert getAddress() != MemoryUtil.NULL;
        assert x < getWidth();
        assert y < getHeight();
        PixelUtils.store(getColorType())
                .store(getAddress(x, y), src);
    }

    /**
     * Gets the pixel at (x, y), and converts it to {@link ColorInfo#CT_RGBA_F32}.
     * This method will not perform alpha type or color space transformation,
     * the resulting color has {@link #getAlphaType()} and is in {@link #getColorSpace()}.
     * <p>
     * Input is not validated: out of bounds values of x or y trigger an assertion error;
     * and returns undefined values or may crash. Fails if color type is unknown or
     * pixel data is NULL.
     *
     * @param x   column index, zero or greater, and less than width()
     * @param y   row index, zero or greater, and less than height()
     * @param dst pixel converted to float color
     */
    public void getRawPixel(int x, int y, @Size(4) float @NonNull [] dst) {
        assert getAddress() != MemoryUtil.NULL;
        assert x < getWidth();
        assert y < getHeight();
        PixelUtils.loadOp(getColorType())
                .op(getAddress(x, y), dst);
    }

    /**
     * Sets the pixel at (x, y), from {@link ColorInfo#CT_RGBA_F32} to {@link #getColorType()}.
     * This method will not perform alpha type or color space transformation,
     * the given color should have {@link #getAlphaType()} and be in {@link #getColorSpace()}.
     * <p>
     * Input is not validated: out of bounds values of x or y trigger an assertion error;
     * and returns undefined values or may crash. Fails if color type is unknown or
     * pixel data is NULL.
     *
     * @param x   column index, zero or greater, and less than width()
     * @param y   row index, zero or greater, and less than height()
     * @param src float color to set
     */
    public void setRawPixel(int x, int y, @Size(4) float @NonNull [] src) {
        assert getAddress() != MemoryUtil.NULL;
        assert x < getWidth();
        assert y < getHeight();
        PixelUtils.storeOp(getColorType())
                .op(getAddress(x, y), src);
    }

    /**
     * Gets the alpha component at (x, y), and converts it to {@link ColorInfo#CT_ALPHA_F32}.
     * This is same as {@link #getRawPixel(int, int, float[])}, but faster.
     * <p>
     * Input is not validated: out of bounds values of x or y trigger an assertion error;
     * and returns undefined values or may crash. Fails if color type is unknown or
     * pixel data is NULL.
     *
     * @param x   column index, zero or greater, and less than width()
     * @param y   row index, zero or greater, and less than height()
     * @return the alpha value
     */
    public float getAlpha(int x, int y) {
        assert getAddress() != MemoryUtil.NULL;
        assert x < getWidth();
        assert y < getHeight();

        long addr = getAddress(x, y);
        return switch (getColorType()) {
            case ColorInfo.CT_BGR_565         -> 1;
            case ColorInfo.CT_BGRA_5551       -> {
                int val = MemoryUtil.memGetShort(addr);
                yield (val & (1 <<15)) != 0 ? 1.0f : 0.0f;
            }
            case ColorInfo.CT_RGBA_1010102    -> {
                int val = MemoryUtil.memGetInt(addr);
                yield ((val >>> 30)        ) * (1.0f/   3);
            }
            case ColorInfo.CT_R_8             -> 1;
            case ColorInfo.CT_RG_88           -> 1;
            case ColorInfo.CT_RGBA_8888       -> {
                int val = MemoryUtil.memGetByte(addr + 3) & 0xFF;
                yield val * (1/255.0f);
            }
            case ColorInfo.CT_GRAY_8          -> 1;
            case ColorInfo.CT_GRAY_ALPHA_88   -> {
                int val = MemoryUtil.memGetByte(addr + 1) & 0xFF;
                yield val * (1/255.0f);
            }
            case ColorInfo.CT_ALPHA_8         -> {
                int val = MemoryUtil.memGetByte(addr) & 0xFF;
                yield val * (1/255.0f);
            }
            case ColorInfo.CT_R_16            -> 1;
            case ColorInfo.CT_RG_1616         -> 1;
            case ColorInfo.CT_RGBA_16161616   -> {
                int val = MemoryUtil.memGetShort(addr + 6) & 0xFFFF;
                yield val * (1/65535.0f);
            }
            case ColorInfo.CT_GRAY_16         -> 1;
            case ColorInfo.CT_GRAY_ALPHA_1616 -> {
                int val = MemoryUtil.memGetShort(addr + 2) & 0xFFFF;
                yield val * (1/65535.0f);
            }
            case ColorInfo.CT_ALPHA_16        -> {
                int val = MemoryUtil.memGetShort(addr) & 0xFFFF;
                yield val * (1/65535.0f);
            }
            case ColorInfo.CT_R_F16           -> 1;
            case ColorInfo.CT_RG_F16          -> 1;
            case ColorInfo.CT_RGBA_F16        -> MathUtil.halfToFloat(MemoryUtil.memGetShort(addr+6));
            case ColorInfo.CT_GRAY_F16        -> 1;
            case ColorInfo.CT_GRAY_ALPHA_F16  -> MathUtil.halfToFloat(MemoryUtil.memGetShort(addr+2));
            case ColorInfo.CT_ALPHA_F16       -> MathUtil.halfToFloat(MemoryUtil.memGetShort(addr));
            case ColorInfo.CT_R_F32           -> 1;
            case ColorInfo.CT_RG_F32          -> 1;
            case ColorInfo.CT_RGBA_F32        -> MemoryUtil.memGetFloat(addr+12);
            case ColorInfo.CT_GRAY_F32        -> 1;
            case ColorInfo.CT_GRAY_ALPHA_F32  -> MemoryUtil.memGetFloat(addr+4);
            case ColorInfo.CT_ALPHA_F32       -> MemoryUtil.memGetFloat(addr);
            case ColorInfo.CT_RGB_111110      -> 1;
            case ColorInfo.CT_RGBE_9995       -> 1;
            default -> throw new AssertionError(getColorType());
        };
    }

    /**
     * Copies a rect of pixels from {@code src} into this pixmap, with no vertical flip
     * and default rendering intent / chromatic adaptation.
     *
     * @param src    the source pixmap to copy pixels from
     * @param srcX   x-axis offset into src, may be negative
     * @param srcY   y-axis offset into src, may be negative
     * @param dstX   x-axis offset into this pixmap, may be negative
     * @param dstY   y-axis offset into this pixmap, may be negative
     * @param width  width of the rect to copy, in pixels
     * @param height height of the rect to copy, in pixels
     * @return true if pixels are changed
     * @see #setPixels(Pixmap, int, int, int, int, int, int, boolean, int, ChromaticAdaptation)
     */
    public boolean setPixels(@NonNull Pixmap src, int srcX, int srcY,
                             int dstX, int dstY, int width, int height) {
        return setPixels(src, srcX, srcY, dstX, dstY, width, height, false);
    }

    /**
     * Copies a rect of pixels from {@code src} into this pixmap, with default
     * rendering intent (relative colorimetric) and chromatic adaptation (Bradford).
     *
     * @param src    the source pixmap to copy pixels from
     * @param srcX   x-axis offset into src, may be negative
     * @param srcY   y-axis offset into src, may be negative
     * @param dstX   x-axis offset into this pixmap, may be negative
     * @param dstY   y-axis offset into this pixmap, may be negative
     * @param width  width of the rect to copy, in pixels
     * @param height height of the rect to copy, in pixels
     * @param flipY  if true, flip src vertically while copying
     * @return true if pixels are changed
     * @see #setPixels(Pixmap, int, int, int, int, int, int, boolean, int, ChromaticAdaptation)
     */
    public boolean setPixels(@NonNull Pixmap src, int srcX, int srcY,
                             int dstX, int dstY, int width, int height,
                             boolean flipY) {
        return setPixels(src, srcX, srcY, dstX, dstY, width, height, flipY,
                ColorTransform.RELATIVE_COLORIMETRIC, ChromaticAdaptation.BRADFORD);
    }

    /**
     * Copies a rect of pixels from src into this, performs ColorType, AlphaType,
     * and ColorSpace conversion. Copy starts at (dstX, dstY), and does not exceed
     * (width, height). Addresses must be aligned to bytes-per-pixel
     * (except for RGBA_F32), scaling is not allowed.
     * <p>
     * src specifies width, height, ColorType, AlphaType, ColorSpace, pixel storage,
     * and row bytes of source. src.rowBytes() specifics the gap from one source
     * row to the next. Returns true if pixels are copied. Returns false if:
     * <ul>
     *     <li>pixel storage equals nullptr</li>
     *     <li>rowBytes is less than ImageInfo::minRowBytes()</li>
     *     <li>colorType is unknown</li>
     *     <li>width or height is zero</li>
     *     <li>address or rowBytes is not aligned</li>
     * </ul>
     * <p>
     * Pixels are copied only if pixel conversion is possible. Returns
     * false if pixel conversion is not possible.
     * <p>
     * dstX and dstY may be negative to copy only top or left of source. Returns
     * false if width() or height() is zero or negative.
     * Returns false if dstX >= pixmap width(), or if dstY >= pixmap height().
     * <p>
     * Steps:
     * <ol>
     *     <li>unpack from src color type to RGBA_F32</li>
     *     <li>unpremultiply alpha</li>
     *     <li>linearize (EOTF)</li>
     *     <li>apply src OOTF</li>
     *     <li>convert src to XYZ</li>
     *     <li>chromatic adaptation</li>
     *     <li>convert XYZ to dst</li>
     *     <li>apply dst OOTF</li>
     *     <li>encode (OETF)</li>
     *     <li>premultiply alpha</li>
     *     <li>pack from RGBA_F32 to dst color type</li>
     * </ol>
     *
     * @param src             the source pixmap to copy pixels from
     * @param srcX            x-axis offset into src, may be negative
     * @param srcY            y-axis offset into src, may be negative
     * @param dstX            x-axis offset into this pixmap, may be negative
     * @param dstY            y-axis offset into this pixmap, may be negative
     * @param width           requested width of the rect to copy, in pixels;
     *                        the actual copied width may be smaller after clipping
     *                        against src and dst bounds
     * @param height          requested height of the rect to copy, in pixels;
     *                        the actual copied height may be smaller after clipping
     *                        against src and dst bounds
     * @param flipY           if true, flip src vertically while copying
     * @param renderingIntent the rendering intent used for color space conversion,
     *                        e.g. {@link ColorTransform#RELATIVE_COLORIMETRIC}
     * @param adaptation      the chromatic adaptation method used for color space
     *                        conversion
     * @return true if pixels are changed
     */
    public boolean setPixels(@NonNull Pixmap src, int srcX, int srcY,
                             int dstX, int dstY, int width, int height,
                             boolean flipY, int renderingIntent,
                             @NonNull ChromaticAdaptation adaptation) {
        // compute clip, promote to long first and then do operations to avoid overflow
        long iMin = Math.max(0L, Math.max(-(long) srcX, -(long) dstX));
        long iMax = Math.min(width, Math.min((long) src.getWidth() - srcX, (long) getWidth() - dstX));
        long jMin, jMax;
        if (flipY) {
            jMin = Math.max(0L, Math.max(-(long) dstY, (long) srcY + height - src.getHeight()));
            jMax = Math.min(height, Math.min((long) getHeight() - dstY, (long) srcY + height));
        } else {
            jMin = Math.max(0L, Math.max(-(long) srcY, -(long) dstY));
            jMax = Math.min(height, Math.min((long) src.getHeight() - srcY, (long) getHeight() - dstY));
        }

        if (iMax <= iMin || jMax <= jMin) {
            return false;
        }

        // the following operations should never cause ArithmeticException, just assert
        int w = Math.toIntExact(iMax - iMin);
        int h = Math.toIntExact(jMax - jMin);

        int srcOffX = Math.toIntExact(srcX + iMin);
        int srcOffY = Math.toIntExact(flipY ? srcY + (long) height - jMax : srcY + jMin);
        int dstOffX = Math.toIntExact(dstX + iMin);
        int dstOffY = Math.toIntExact(dstY + jMin);

        long srcAddr = src.getAddress(srcOffX, srcOffY);
        long dstAddr = getAddress(dstOffX, dstOffY);
        ImageInfo srcInfo = src.getInfo().makeWH(w, h);
        ImageInfo dstInfo = getInfo().makeWH(w, h);
        return PixelUtils.convertPixels(
                srcInfo, srcAddr, src.getRowBytes(),
                dstInfo, dstAddr, getRowBytes(),
                flipY, renderingIntent, adaptation
        );
    }

    /**
     * Copy the pixels from the specified buffer into pixmap. The buffer can be a
     * heap buffer, or a direct buffer (by wrapping a native memory address).
     * This method always assumes the byte order is the host endianness, i.e.
     * {@link java.nio.ByteOrder#nativeOrder()}, and reinterpret the data from
     * buffer's basic type.
     * <p>
     * After this method returns, the position of the buffer remains unchanged.
     * <p>
     * May return false if rowBytes is less than the minRowBytes (width * bpp).
     *
     * @param src             the source buffer to copy pixels from
     * @param dstX            x-axis offset into this pixmap, may be negative
     * @param dstY            y-axis offset into this pixmap, may be negative
     * @param width           requested width of the rect to copy, in pixels;
     *                        the actual copied width may be smaller after clipping
     *                        against this bounds
     * @param height          requested height of the rect to copy, in pixels;
     *                        the actual copied height may be smaller after clipping
     *                        against this bounds
     * @param flipY           if true, flip src vertically while copying
     * @return true if pixels are changed
     */
    public boolean copyPixelsFromBuffer(@NonNull ByteBuffer src, int rowBytes,
                                        int dstX, int dstY, int width, int height,
                                        boolean flipY) {
        // compute clip, promote to long first and then do operations to avoid overflow
        long iMin = Math.max(0L, -(long) dstX);
        long iMax = Math.min(width, (long) getWidth() - dstX);
        long jMin = Math.max(0L, -(long) dstY);
        long jMax = Math.min(height, (long) getHeight() - dstY);

        if (iMax <= iMin || jMax <= jMin) {
            return false;
        }

        long bpp = getInfo().bytesPerPixel();
        if (rowBytes < width * bpp) {
            return false;
        }
        if (src.remaining() < (height - 1) * (long) rowBytes + width * bpp) {
            return false;
        }

        int w = Math.toIntExact(iMax - iMin);
        int h = Math.toIntExact(jMax - jMin);

        int dstOffX = Math.toIntExact(dstX + iMin);
        int dstOffY = Math.toIntExact(dstY + jMin);

        long skipRows = flipY ? height - jMax : jMin;
        long offset = skipRows * rowBytes + iMin * bpp;

        byte[] srcBase;
        long srcAddr;
        if (src.isDirect()) {
            srcBase = null;
            srcAddr = MemoryUtil.memAddress(src) + offset;
        } else {
            srcBase = src.array();
            srcAddr = src.arrayOffset() + src.position() + offset;
        }

        try {
            PixelUtils.copyImage(
                    srcBase, srcAddr, rowBytes,
                    null, getAddress(dstOffX, dstOffY), getRowBytes(),
                    w * bpp, h, flipY
            );
        } finally {
            Reference.reachabilityFence(src);
        }
        return true;
    }

    /**
     * Copy the pixels from pixmap into the specified buffer. The buffer can be a
     * heap buffer, or a direct buffer (by wrapping a native memory address).
     * This method always assumes the byte order is the host endianness, i.e.
     * {@link java.nio.ByteOrder#nativeOrder()}, and reinterpret the data from
     * buffer's basic type.
     * <p>
     * After this method returns, the position of the buffer remains unchanged.
     * <p>
     * May return false if rowBytes is less than the minRowBytes (width * bpp).
     *
     * @param dst             the destination buffer to copy pixels to
     * @param srcX            x-axis offset into this pixmap, may be negative
     * @param srcY            y-axis offset into this pixmap, may be negative
     * @param width           requested width of the rect to copy, in pixels;
     *                        the actual copied width may be smaller after clipping
     *                        against this bounds
     * @param height          requested height of the rect to copy, in pixels;
     *                        the actual copied height may be smaller after clipping
     *                        against this bounds
     * @param flipY           if true, flip src vertically while copying
     * @return true if pixels are changed
     */
    public boolean copyPixelsToBuffer(@NonNull ByteBuffer dst, int rowBytes,
                                      int srcX, int srcY, int width, int height,
                                      boolean flipY) {
        // compute clip, promote to long first and then do operations to avoid overflow
        long iMin = Math.max(0L, -(long) srcX);
        long iMax = Math.min(width, (long) getWidth() - srcX);
        long jMin = Math.max(0L, -(long) srcY);
        long jMax = Math.min(height, (long) getHeight() - srcY);

        if (iMax <= iMin || jMax <= jMin) {
            return false;
        }

        long bpp = getInfo().bytesPerPixel();
        if (rowBytes < width * bpp) {
            return false;
        }
        if (dst.remaining() < (height - 1) * (long) rowBytes + width * bpp) {
            return false;
        }

        int w = Math.toIntExact(iMax - iMin);
        int h = Math.toIntExact(jMax - jMin);

        int srcOffX = Math.toIntExact(srcX + iMin);
        int srcOffY = Math.toIntExact(srcY + jMin);

        long skipRows = flipY ? height - jMax : jMin;
        long offset = skipRows * rowBytes + iMin * bpp;

        byte[] dstBase;
        long dstAddr;
        if (dst.isDirect()) {
            dstBase = null;
            dstAddr = MemoryUtil.memAddress(dst) + offset;
        } else {
            dstBase = dst.array();
            dstAddr = dst.arrayOffset() + dst.position() + offset;
        }

        try {
            PixelUtils.copyImage(
                    null, getAddress(srcOffX, srcOffY), getRowBytes(),
                    dstBase, dstAddr, rowBytes,
                    w * bpp, h, flipY
            );
        } finally {
            Reference.reachabilityFence(dst);
        }
        return true;
    }

    /**
     * Writes color to pixels bounded by subset; returns true on success.
     * if subset is null, writes colors pixels inside bounds(). Returns false if
     * {@link #getColorType()} is unknown, if subset is not null and does
     * not intersect bounds(), or if subset is null and bounds() is empty.
     * <p>
     * This method will not perform alpha type or color space transformation,
     * the given color should have {@link #getAlphaType()} and be in {@link #getColorSpace()}.
     *
     * @param color  float color to write
     * @param subset bounding box of pixels to write; may be null
     * @return true if pixels are changed
     */
    public boolean clear(@Size(4) float @NonNull [] color,
                         @Nullable Rect2ic subset) {
        var ct = getColorType();
        if (ct == ColorInfo.CT_UNKNOWN) {
            return false;
        }

        var clip = new Rect2i(0, 0, getWidth(), getHeight());
        if (subset != null && !clip.intersect(subset)) {
            return false;
        }

        int bpp = ColorInfo.bytesPerPixel(ct);

        // RGBA_F32 is the only type with a bpp of 16
        if (ct == ColorInfo.CT_RGBA_F32) {
            assert bpp == 16;
            int c0 = Float.floatToRawIntBits(color[0]);
            int v0 = (c0 & 0xFF) * 0x01010101;
            if (c0 == v0 &&
                    Float.floatToRawIntBits(color[1]) == v0 &&
                    Float.floatToRawIntBits(color[2]) == v0 &&
                    Float.floatToRawIntBits(color[3]) == v0) {
                // fill with value
                long rowBytes = (long) clip.width() * 16;
                for (int y = clip.mTop; y < clip.mBottom; ++y) {
                    MemoryUtil.memSet(
                            getAddress(clip.x(), y), v0 & 0xFF, rowBytes);
                }
            } else {
                for (int y = clip.mTop; y < clip.mBottom; ++y) {
                    long addr = getAddress(clip.x(), y);
                    for (int i = 0, e = clip.width(); i < e; ++i) {
                        PixelUtils.store_RGBA_F32(addr, color);
                        addr += 16;
                    }
                }
            }
            return true;
        }

        assert bpp >= 1 && bpp <= 8;

        try (var stack = MemoryStack.stackPush()) {
            // convert to ct
            long dst = stack.nmalloc(8, 8);
            PixelUtils.storeOp(ct)
                    .op(dst, color);

            boolean fast = true;
            byte v0 = MemoryUtil.memGetByte(dst);
            for (int i = 1; i < bpp; ++i) {
                byte v = MemoryUtil.memGetByte(dst + i);
                if (v != v0) {
                    fast = false;
                    break;
                }
            }
            if (fast) {
                // fill with value
                long rowBytes = (long) clip.width() * bpp;
                for (int y = clip.mTop; y < clip.mBottom; ++y) {
                    MemoryUtil.memSet(
                            getAddress(clip.x(), y), v0 & 0xFF, rowBytes);
                }

                return true;
            }

            // vectorized

            if (bpp == 2) {
                short value = MemoryUtil.memGetShort(dst);
                for (int y = clip.mTop; y < clip.mBottom; ++y) {
                    long addr = getAddress(clip.x(), y);
                    setPixel16(addr, value, clip.width());
                }
            } else if (bpp == 4) {
                int value = MemoryUtil.memGetInt(dst);
                for (int y = clip.mTop; y < clip.mBottom; ++y) {
                    long addr = getAddress(clip.x(), y);
                    setPixel32(addr, value, clip.width());
                }
            } else if (bpp == 8) {
                long value = MemoryUtil.memGetLong(dst);
                for (int y = clip.mTop; y < clip.mBottom; ++y) {
                    long addr = getAddress(clip.x(), y);
                    setPixel64(addr, value, clip.width());
                }
            } else {
                assert false;
            }

            return true;
        }
    }

    // vectorized memory fill

    private static void setPixel16(long addr,
                                   short value, int count) {
        assert count > 0;
        long wideValue = (long) value << 16 | value;
        wideValue |= wideValue << 32;
        assert MathUtil.isAlign2(addr);
        long pad = (-addr) & 7;
        while (pad > 0 && count != 0) {
            MemoryUtil.memPutShort(addr, value);
            addr += 2;
            count--;
            pad -= 2;
        }
        assert count == 0 || pad == 0;
        assert count == 0 || MathUtil.isAlign8(addr);
        while (count >= 4) {
            MemoryUtil.memPutLong(addr, wideValue);
            addr += 8;
            count -= 4;
        }
        while (count-- != 0) {
            MemoryUtil.memPutShort(addr, value);
            addr += 2;
        }
    }

    private static void setPixel32(long addr,
                                   int value, int count) {
        assert count > 0;
        long wideValue = (long) value << 32 | value;
        assert MathUtil.isAlign4(addr);
        if (!MathUtil.isAlign8(addr)) {
            MemoryUtil.memPutInt(addr, value);
            addr += 4;
            count--;
        }
        assert MathUtil.isAlign8(addr);
        while (count >= 2) {
            MemoryUtil.memPutLong(addr, wideValue);
            addr += 8;
            count -= 2;
        }
        if (count != 0) {
            assert count == 1;
            MemoryUtil.memPutInt(addr, value);
        }
    }

    private static void setPixel64(long addr,
                                   long value, int count) {
        assert MathUtil.isAlign8(addr);
        for (int i = 0; i < count; i++) {
            MemoryUtil.memPutLong(addr, value);
            addr += 8;
        }
    }

    @Override
    public String toString() {
        return "Pixmap{" +
                "mInfo=" + mInfo +
                ", mAddress=0x" + Long.toHexString(mAddress) +
                ", mRowBytes=" + mRowBytes +
                '}';
    }
}
