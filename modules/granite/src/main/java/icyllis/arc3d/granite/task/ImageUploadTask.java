/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2024-2025 BloCamLimb <pocamelards@gmail.com>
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

package icyllis.arc3d.granite.task;

import icyllis.arc3d.core.*;
import icyllis.arc3d.fastutil.objects.ObjectArrayList;
import icyllis.arc3d.engine.*;
import icyllis.arc3d.granite.GraniteUtil;
import icyllis.arc3d.granite.RecordingContext;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.util.List;
import java.util.function.Predicate;

public class ImageUploadTask extends Task {

    public interface UploadCondition {
        //TODO consider close UploadCondition

        boolean PRESERVE = true;
        boolean DISCARD = false;

        boolean needsUpload(ImmediateContext context);

        default boolean onUploadSubmitted() {
            return PRESERVE;
        }
    }

    static class OnceUploadCondition implements UploadCondition {

        public static final UploadCondition INSTANCE = new OnceUploadCondition();

        @Override
        public boolean needsUpload(ImmediateContext context) {
            return true;
        }

        @Override
        public boolean onUploadSubmitted() {
            return DISCARD;
        }
    }

    public static UploadCondition uploadOnce() {
        return OnceUploadCondition.INSTANCE;
    }

    public static class MipLevel {

        public long mAddress;
        public int mRowBytes;

        public MipLevel() {
        }

        public MipLevel(long address, int rowBytes) {
            mAddress = address;
            mRowBytes = rowBytes;
        }

        public MipLevel(Pixmap pixmap) {
            mAddress = pixmap.getAddress();
            mRowBytes = pixmap.getRowBytes();
        }

        public MipLevel(Pixels pixels) {
            mAddress = pixels.getAddress();
            mRowBytes = pixels.getRowBytes();
        }
    }

    @RawPtr
    private Buffer mBuffer;
    @SharedPtr
    private ImageProxy mImageProxy;
    private List<BufferImageCopyData> mCopyData;
    @Nullable
    private UploadCondition mUploadCondition;

    ImageUploadTask(@RawPtr Buffer buffer,
                    @SharedPtr ImageProxy imageProxy,
                    List<BufferImageCopyData> copyData,
                    @Nullable UploadCondition uploadCondition) {
        mBuffer = buffer;
        mImageProxy = imageProxy;
        mCopyData = copyData;
        mUploadCondition = uploadCondition;
    }

    @Nullable
    @SharedPtr
    public static ImageUploadTask make(RecordingContext recCtx,
                                       @SharedPtr ImageProxy imageProxy,
                                       ImageGenerator imageGenerator,
                                       @ColorInfo.ColorType int dstColorType,
                                       @ColorInfo.AlphaType int dstAlphaType,
                                       ColorSpace dstColorSpace,
                                       Rect2ic dstRect,
                                       UploadCondition condition) {
        assert imageProxy != null;

        if (dstRect.isEmpty()) {
            imageProxy.unref();
            return null;
        }

        if (dstColorType == ColorInfo.CT_UNKNOWN) {
            imageProxy.unref();
            return null;
        }

        if (ColorInfo.colorTypeChannelFlags(dstColorType) ==
                (Color.COLOR_CHANNEL_FLAG_GRAY | Color.COLOR_CHANNEL_FLAG_ALPHA)) {
            dstColorType = Engine.ImageFormat.getDefaultColorType(imageProxy.getDesc().getViewFormat());
        } else {
            assert Engine.ImageFormat.bytesPerBlock(imageProxy.getDesc().getViewFormat()) == ColorInfo.bytesPerPixel(dstColorType);
        }

        int bpp = ColorInfo.bytesPerPixel(dstColorType);

        long[] mipOffsetsAndRowBytes = new long[2 + 2];
        long combinedBufferSize = DataUtils.computeCombinedBufferSize(
                recCtx.getCaps(),
                1,
                bpp,
                dstRect.width(),
                dstRect.height(),
                ColorInfo.COMPRESSION_NONE,
                mipOffsetsAndRowBytes);
        long minTransferBufferAlignment = mipOffsetsAndRowBytes[2 + 1];

        BufferSliceInfo bufferInfo = new BufferSliceInfo();
        long writer = recCtx.getUploadBufferManager().getUploadPointer(
                combinedBufferSize,
                minTransferBufferAlignment,
                bufferInfo
        );
        if (writer == MemoryUtil.NULL) {
            recCtx.getLogger().warn(GraniteUtil.MARKER, "Failed to get write-mapped buffer for pixel upload of size {}",
                    combinedBufferSize);
            imageProxy.unref();
            return null;
        }

        int width = dstRect.width();
        int height = dstRect.height();

        long mipOffset = mipOffsetsAndRowBytes[0];
        long dstRowBytes = mipOffsetsAndRowBytes[1];

        ImageInfo dstImageInfo = ImageInfo.make(width, height, dstColorType, dstAlphaType, dstColorSpace);
        Pixmap dst = new Pixmap(
                dstImageInfo, writer + mipOffset, (int) dstRowBytes
        );
        if (!imageGenerator.getPixels(dst)) {
            imageProxy.unref();
            return null;
        }

        var copyData = new BufferImageCopyData(
                bufferInfo.mOffset + mipOffset,
                dstRowBytes,
                0,
                0, 1,
                dstRect.x(), dstRect.y(), 0,
                width, height, 1
        );

        return new ImageUploadTask(
                bufferInfo.mBuffer,
                imageProxy, // move
                List.of(copyData),
                condition
        );
    }

    @Nullable
    @SharedPtr
    public static ImageUploadTask make(RecordingContext context,
                                       @SharedPtr ImageProxy imageProxy,
                                       @ColorInfo.ColorType int srcColorType,
                                       @ColorInfo.AlphaType int srcAlphaType,
                                       ColorSpace srcColorSpace,
                                       @ColorInfo.ColorType int dstColorType,
                                       @ColorInfo.AlphaType int dstAlphaType,
                                       ColorSpace dstColorSpace,
                                       MipLevel[] levels,
                                       Rect2ic dstRect,
                                       UploadCondition condition) {
        assert imageProxy != null;

        int mipLevelCount = levels.length;
        // The assumption is either that we have no mipmaps, or that our rect is the entire texture
        assert mipLevelCount == 1 ||
                (dstRect.width() == imageProxy.getWidth() &&
                        dstRect.height() == imageProxy.getHeight());

        if (dstRect.isEmpty()) {
            imageProxy.unref();
            return null;
        }
        for (int i = 0; i < mipLevelCount; i++) {
            // We do not allow any gaps in the mip data
            if (levels[i].mAddress == MemoryUtil.NULL) {
                imageProxy.unref();
                return null;
            }
        }

        if (srcColorType == ColorInfo.CT_UNKNOWN ||
                dstColorType == ColorInfo.CT_UNKNOWN) {
            imageProxy.unref();
            return null;
        }

        if (ColorInfo.colorTypeChannelFlags(dstColorType) ==
                (Color.COLOR_CHANNEL_FLAG_GRAY | Color.COLOR_CHANNEL_FLAG_ALPHA)) {
            dstColorType = Engine.ImageFormat.getDefaultColorType(imageProxy.getDesc().getViewFormat());
        } else {
            assert Engine.ImageFormat.bytesPerBlock(imageProxy.getDesc().getViewFormat()) == ColorInfo.bytesPerPixel(dstColorType);
        }

        int bpp = ColorInfo.bytesPerPixel(dstColorType);

        long[] mipOffsetsAndRowBytes = new long[mipLevelCount * 2 + 2];
        long combinedBufferSize = DataUtils.computeCombinedBufferSize(
                context.getCaps(),
                mipLevelCount,
                bpp,
                dstRect.width(),
                dstRect.height(),
                ColorInfo.COMPRESSION_NONE,
                mipOffsetsAndRowBytes);
        long minTransferBufferAlignment = mipOffsetsAndRowBytes[mipLevelCount * 2 + 1];

        BufferSliceInfo bufferInfo = new BufferSliceInfo();
        long writer = context.getUploadBufferManager().getUploadPointer(
                combinedBufferSize,
                minTransferBufferAlignment,
                bufferInfo
        );
        if (writer == MemoryUtil.NULL) {
            context.getLogger().warn(GraniteUtil.MARKER, "Failed to get write-mapped buffer for pixel upload of size {}",
                    combinedBufferSize);
            imageProxy.unref();
            return null;
        }

        ObjectArrayList<BufferImageCopyData> copyData = new ObjectArrayList<>(mipLevelCount);

        int width = dstRect.width();
        int height = dstRect.height();
        for (int mipLevel = 0; mipLevel < mipLevelCount; mipLevel++) {
            var level = levels[mipLevel];

            int srcRowBytes = level.mRowBytes;

            long mipOffset = mipOffsetsAndRowBytes[mipLevel * 2];
            long dstRowBytes = mipOffsetsAndRowBytes[mipLevel * 2 + 1];

            long srcAddr = level.mAddress;

            ImageInfo srcImageInfo = ImageInfo.make(width, height, srcColorType, srcAlphaType, srcColorSpace);
            ImageInfo dstImageInfo = ImageInfo.make(width, height, dstColorType, dstAlphaType, dstColorSpace);
            boolean res = PixelUtils.convertPixels(
                    srcImageInfo,
                    srcAddr,
                    srcRowBytes,
                    dstImageInfo,
                    writer + mipOffset,
                    dstRowBytes
            );
            assert res;

            copyData.add(new BufferImageCopyData(
                    bufferInfo.mOffset + mipOffset,
                    dstRowBytes,
                    mipLevel,
                    0, 1,
                    dstRect.x(), dstRect.y(), 0,
                    width, height, 1
            ));

            width = Math.max(1, width >> 1);
            height = Math.max(1, height >> 1);
        }

        return new ImageUploadTask(
                bufferInfo.mBuffer,
                imageProxy, // move
                copyData,
                condition
        );
    }

    @Override
    protected void deallocate() {
        mImageProxy = RefCnt.move(mImageProxy);
    }

    @Override
    public int prepare(RecordingContext context) {
        if (!mImageProxy.instantiateIfNonLazy(context.getResourceProvider())) {
            return RESULT_FAILURE;
        }
        return RESULT_SUCCESS;
    }

    @Override
    public int execute(ImmediateContext context, CommandBuffer commandBuffer) {
        assert mImageProxy != null && mImageProxy.isInstantiated();

        if (mUploadCondition != null && !mUploadCondition.needsUpload(context)) {
            return RESULT_SUCCESS;
        }

        if (!commandBuffer.copyBufferToImage(mBuffer,
                mImageProxy.getImage(),
                mCopyData)) {
            return RESULT_FAILURE;
        }

        commandBuffer.trackCommandBufferResource(mImageProxy.refImage());

        if (mUploadCondition != null && mUploadCondition.onUploadSubmitted() == UploadCondition.DISCARD) {
            return RESULT_DISCARD;
        } else {
            return RESULT_SUCCESS;
        }
    }

    @Override
    public boolean visitImages(@NonNull Predicate<ImageProxy> visitor, boolean readsOnly) {
        return visitor.test(mImageProxy);
    }
}
