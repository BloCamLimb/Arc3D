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

package icyllis.arc3d.engine;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Represents GPU image resources, which may be 2D or 3D. This class also represents a
 * default image view, see {@link Engine.ImageType}.
 * <p>
 * {@link Image} can be used for various purposes. It may be used as textures (sampled in
 * fragment shaders), may be used as storage images (load and store in compute shaders),
 * may be used as color and depth/stencil attachments of framebuffers (render targets).
 * See {@link Engine.ImageUsageFlags#kSampled}, {@link Engine.ImageUsageFlags#kStorage} and
 * {@link Engine.ImageUsageFlags#kRenderable}.
 * <p>
 * An {@link Image} is created with device-local memory, its contents may be updated via
 * a staging buffer.
 */
public abstract class Image extends Resource {

    private final ImageDesc mDesc;
    private final ImageMutableState mMutableState;

    /**
     * Only valid when isMipmapped=true.
     * By default, we can't say mipmaps dirty or not, since texel data is undefined.
     */
    private boolean mMipmapsDirty;

    private Runnable mReleaseCallback;

    protected Image(Device device,
                    boolean wrapped,
                    ImageDesc desc,
                    ImageMutableState mutableState) {
        super(device, wrapped, DataUtils.computeSize(desc));
        mDesc = desc;
        mMutableState = mutableState;
    }

    @NonNull
    public final ImageDesc getDesc() {
        return mDesc;
    }

    public final ImageMutableState getMutableState() {
        return mMutableState;
    }

    /**
     * Returns the default image view type.
     *
     * @return see {@link Engine.ImageType}
     */
    public final int getImageType() {
        return mDesc.getViewType();
    }

    /**
     * Returns the default image view format.
     *
     * @return see {@link Engine.ImageFormat}
     */
    public final int getImageFormat() {
        return mDesc.getViewFormat();
    }

    /**
     * @return the width of the image in texels, greater than zero
     */
    public final int getWidth() {
        return mDesc.mWidth;
    }

    /**
     * @return the height of the image in texels, greater than zero
     */
    public final int getHeight() {
        return mDesc.mHeight;
    }

    /**
     * @return the depth of the image in texels, greater than zero
     */
    public final int getDepth() {
        return mDesc.mDepth;
    }

    public final int getArraySize() {
        return mDesc.mArraySize;
    }

    public int getDepthBits() {
        return mDesc.getDepthBits();
    }

    public int getStencilBits() {
        return mDesc.getStencilBits();
    }

    /**
     * @return true if this image has mipmaps and have been allocated
     */
    public final boolean isMipmapped() {
        return mDesc.isMipmapped();
    }

    /**
     * @return true if this image can be used as textures
     */
    public final boolean isSampledImage() {
        return mDesc.isSampledImage();
    }

    /**
     * @return true if this image can be used as storage images.
     */
    public final boolean isStorageImage() {
        return mDesc.isStorageImage();
    }

    /**
     * @return true if this image can be used as color and depth/stencil attachments
     */
    public final boolean isRenderable() {
        return mDesc.isRenderable();
    }

    /**
     * @return number of mipmap levels, greater than 1 if mipmapped
     */
    public final int getMipLevelCount() {
        return mDesc.mMipLevelCount;
    }

    /**
     * Returns the number of samples per pixel.
     *
     * @return the number of samples, greater than (multi-sampled) or equal to one
     */
    public final int getSampleCount() {
        return mDesc.mSampleCount;
    }

    /**
     * @return true if we are working with protected content
     */
    public final boolean isProtected() {
        return mDesc.isProtected();
    }

    /**
     * Return <code>true</code> if mipmaps are dirty and need to regenerate before sampling.
     * The value is valid only when {@link #isMipmapped()} returns <code>true</code>.
     *
     * @return whether mipmaps are dirty
     */
    public final boolean isMipmapsDirty() {
        assert isMipmapped();
        return mMipmapsDirty && isMipmapped();
    }

    /**
     * Set whether mipmaps are dirty or not. Call only when {@link #isMipmapped()} returns <code>true</code>.
     *
     * @param mipmapsDirty whether mipmaps are dirty
     */
    public final void setMipmapsDirty(boolean mipmapsDirty) {
        assert isMipmapped();
        mMipmapsDirty = mipmapsDirty;
    }

    /**
     * Unmanaged backends (e.g. Vulkan) may want to specially handle the release proc in order to
     * ensure it isn't called until GPU work related to the resource is completed.
     */
    public void setReleaseCallback(@Nullable Runnable callback) {
        mReleaseCallback = callback;
    }

    @Override
    protected void onRelease() {
        if (mReleaseCallback != null) {
            mReleaseCallback.run();
        }
        mReleaseCallback = null;
    }
}
