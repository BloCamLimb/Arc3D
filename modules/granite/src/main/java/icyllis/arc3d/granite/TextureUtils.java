/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2024 BloCamLimb <pocamelards@gmail.com>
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

package icyllis.arc3d.granite;

import icyllis.arc3d.core.*;
import icyllis.arc3d.engine.*;
import icyllis.arc3d.granite.task.ImageUploadTask;
import org.jspecify.annotations.Nullable;

public class TextureUtils {

    @ColorInfo.ColorType
    private static int chooseFallback(@ColorInfo.ColorType int ct) {
        return switch (ct) {
            case ColorInfo.CT_R_16            -> ColorInfo.CT_R_F16;
            case ColorInfo.CT_RG_1616         -> ColorInfo.CT_RG_F16;
            case ColorInfo.CT_RGBA_16161616   -> ColorInfo.CT_RGBA_F16;
            case ColorInfo.CT_R_F32           -> ColorInfo.CT_R_F16;
            case ColorInfo.CT_RG_F32          -> ColorInfo.CT_RG_F16;
            case ColorInfo.CT_RGBA_F32        -> ColorInfo.CT_RGBA_F16;
            case ColorInfo.CT_ALPHA_16        -> ColorInfo.CT_ALPHA_F16;
            case ColorInfo.CT_ALPHA_F32       -> ColorInfo.CT_ALPHA_F16;
            case ColorInfo.CT_GRAY_16         -> ColorInfo.CT_GRAY_F16;
            case ColorInfo.CT_GRAY_F32        -> ColorInfo.CT_GRAY_F16;
            case ColorInfo.CT_GRAY_ALPHA_1616 -> ColorInfo.CT_GRAY_ALPHA_F16;
            case ColorInfo.CT_GRAY_ALPHA_F32  -> ColorInfo.CT_GRAY_ALPHA_F16;
            case ColorInfo.CT_BGR_565         -> ColorInfo.CT_RGBA_8888;
            case ColorInfo.CT_BGRA_5551       -> ColorInfo.CT_RGBA_8888;
            case ColorInfo.CT_RGBA_1010102    -> ColorInfo.CT_RGBA_F16;
            case ColorInfo.CT_RGB_111110      -> ColorInfo.CT_RGBA_F16;
            case ColorInfo.CT_RGBE_9995       -> ColorInfo.CT_RGBA_F16;
            default -> ct;
        };
    }

    @Nullable
    public static @SharedPtr ImageProxyView makeGeneratorProxyView(
            RecordingContext context,
            ImageGenerator generator,
            boolean budgeted,
            String label
    ) {
        ImageInfo imageInfo = generator.getInfo();
        if (!imageInfo.isValid()) {
            return null;
        }

        Caps caps = context.getCaps();
        @ColorInfo.ColorType
        int dstCT = imageInfo.colorType();

        var desc = caps.getDefaultColorImageDesc(
                Engine.ImageType.k2D,
                dstCT,
                imageInfo.width(),
                imageInfo.height(),
                1,
                false,
                Engine.ImageUsageFlags.kSampled
        );
        if (desc == null) {
            dstCT = chooseFallback(dstCT);
            desc = caps.getDefaultColorImageDesc(
                    Engine.ImageType.k2D,
                    dstCT,
                    imageInfo.width(),
                    imageInfo.height(),
                    1,
                    false,
                    Engine.ImageUsageFlags.kSampled
            );
        }
        if (desc == null) {
            return null;
        }

        short readSwizzle = Engine.ImageFormat.getReadSwizzle(dstCT, desc.getViewFormat());

        @SharedPtr
        ImageProxy proxy = ImageProxy.make(
                context,
                desc,
                budgeted,
                label
        );

        if (proxy == null) {
            return null;
        }

        @SharedPtr
        var task = ImageUploadTask.make(
                context,
                proxy,  // move
                generator,
                dstCT,
                imageInfo.alphaType(),
                imageInfo.colorSpace(),
                new Rect2i(0, 0, imageInfo.width(), imageInfo.height()),
                ImageUploadTask.uploadOnce()
        );
        if (task == null) {
            context.getLogger().error(GraniteUtil.MARKER, "ImageUtils.makeGeneratorProxyView: Could not create ImageUploadTask");
            return null;
        }

        context.addTask(task); // move

        proxy.ref();
        return new ImageProxyView(proxy, // move
                readSwizzle); // move
    }

    @Nullable
    public static @SharedPtr ImageProxyView makePixmapProxyView(
            RecordingContext context,
            Pixmap pixmap,
            boolean mipmapped,
            boolean budgeted,
            String label,
            int[] actualColorType
    ) {
        if (!pixmap.getInfo().isValid()) {
            return null;
        }

        Caps caps = context.getCaps();
        @ColorInfo.ColorType
        int srcCT = pixmap.getColorType();
        @ColorInfo.ColorType
        int dstCT = srcCT;

        if (pixmap.getWidth() <= 1 && pixmap.getHeight() <= 1) {
            mipmapped = false;
        }

        var desc = caps.getDefaultColorImageDesc(
                Engine.ImageType.k2D,
                dstCT,
                pixmap.getWidth(),
                pixmap.getHeight(),
                1,
                mipmapped,
                Engine.ImageUsageFlags.kSampled
        );
        if (desc == null) {
            dstCT = chooseFallback(dstCT);
            desc = caps.getDefaultColorImageDesc(
                    Engine.ImageType.k2D,
                    dstCT,
                    pixmap.getWidth(),
                    pixmap.getHeight(),
                    1,
                    mipmapped,
                    Engine.ImageUsageFlags.kSampled
            );
        }
        if (desc == null) {
            return null;
        }

        short readSwizzle = Engine.ImageFormat.getReadSwizzle(dstCT, desc.getViewFormat());

        @SharedPtr
        ImageProxy proxy = ImageProxy.make(
                context,
                desc,
                budgeted,
                label
        );

        if (proxy == null) {
            return null;
        }

        var imageInfo = pixmap.getInfo();
        @SharedPtr
        var task = ImageUploadTask.make(
                context,
                proxy,  // move
                srcCT,
                imageInfo.alphaType(),
                imageInfo.colorSpace(),
                dstCT,
                imageInfo.alphaType(),
                imageInfo.colorSpace(), // src == dst: no conversion
                new ImageUploadTask.MipLevel[]{
                        new ImageUploadTask.MipLevel(pixmap)
                },
                new Rect2i(0, 0, pixmap.getWidth(), pixmap.getHeight()),
                ImageUploadTask.uploadOnce()
        );
        if (task == null) {
            context.getLogger().error(GraniteUtil.MARKER, "ImageUtils.makePixmapProxyView: Could not create ImageUploadTask");
            return null;
        }

        context.addTask(task); // move

        proxy.ref();
        actualColorType[0] = dstCT;
        return new ImageProxyView(proxy, // move
                readSwizzle); // move
    }

    @Nullable
    @SharedPtr
    public static GraniteImage makeFromPixmap(
            RecordingContext context,
            Pixmap pixmap,
            boolean mipmapped,
            boolean budgeted,
            String label
    ) {
        int[] newColorType = {0};
        var result = makePixmapProxyView(context, pixmap, mipmapped, budgeted, label, newColorType);
        if (result == null) {
            return null;
        }

        return new GraniteImage(
                context,
                result,     // move
                newColorType[0],
                pixmap.getAlphaType(),
                pixmap.getColorSpace()
        );
    }

    /**
     * Map <code>size</code> to a larger multiple of 2. Values <= 1024 will pop up to
     * the next power of 2. Those above 1024 will only go up half the floor power of 2.
     * <p>
     * Possible values: 16, 32, 64, 128, 256, 512, 1024, 1536, 2048, 3072, 4096, 6144, 8192,
     * 12288, 16384
     *
     * @see #FLAG_APPROX_FIT
     */
    public static int getApproxSize(int size) {
        final int MIN_SCRATCH_IMAGE_SIZE = 16;
        size = Math.max(MIN_SCRATCH_IMAGE_SIZE, size);

        if (MathUtil.isPow2(size)) {
            return size;
        }

        int ceilPow2 = MathUtil.ceilPow2(size);
        if (size <= 1024) {
            return ceilPow2;
        }

        if (size <= 16384) {
            int floorPow2 = ceilPow2 >> 1;
            int mid = floorPow2 + (floorPow2 >> 1);

            if (size <= mid) {
                return mid;
            }
            return ceilPow2;
        }

        return MathUtil.alignTo(size, 4096);
    }
}
