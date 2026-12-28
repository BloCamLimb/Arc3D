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

import icyllis.arc3d.core.Rect2ic;
import icyllis.arc3d.core.RefCnt;
import icyllis.arc3d.core.SharedPtr;
import icyllis.arc3d.engine.*;
import icyllis.arc3d.granite.DrawPass;
import icyllis.arc3d.granite.RecordingContext;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.Predicate;

public final class RenderPassTask extends Task {

    private DrawPass mDrawPass;
    private final RenderPassDesc mRenderPassDesc;

    @SharedPtr
    private ImageProxy mColorTarget;
    @SharedPtr
    private ImageProxy mResolveTarget;
    @Nullable
    private final ImageDesc mDepthStencilImageDesc;

    private final float[] mClearColor;

    private RenderPassTask(DrawPass drawPass,
                           RenderPassDesc renderPassDesc,
                           @SharedPtr ImageProxy colorTarget,
                           @SharedPtr ImageProxy resolveTarget,
                           @Nullable ImageDesc depthStencilImageDesc,
                           float[] clearColor) {
        mDrawPass = drawPass;
        mRenderPassDesc = renderPassDesc;
        mColorTarget = colorTarget;
        mResolveTarget = resolveTarget;
        mDepthStencilImageDesc = depthStencilImageDesc;
        mClearColor = clearColor;
    }

    /**
     * All arguments must be immutable, except for clearColor.
     * DrawPass is owned by this object.
     */
    @SharedPtr
    public static RenderPassTask make(RecordingContext context,
                                      DrawPass drawPass,
                                      @SharedPtr ImageProxy colorTarget,
                                      @SharedPtr ImageProxy resolveTarget,
                                      byte loadOp, byte storeOp,
                                      float[] clearColor) {
        Objects.requireNonNull(drawPass);
        Objects.requireNonNull(colorTarget);
        assert clearColor.length >= 4;
        var renderPassDesc = new RenderPassDesc();

        var colorDesc = new RenderPassDesc.AttachmentDesc();
        colorDesc.mFormat = colorTarget.getDesc().getViewFormat();
        colorDesc.mLoadOp = loadOp;
        colorDesc.mStoreOp = storeOp;
        renderPassDesc.mColorAttachments = new RenderPassDesc.AttachmentDesc[]{colorDesc};

        int depthStencilFlags = drawPass.getDepthStencilFlags();
        ImageDesc depthStencilImageDesc = null;
        if (depthStencilFlags != Engine.DepthStencilFlags.kNone) {
            int depthBits = (depthStencilFlags & Engine.DepthStencilFlags.kDepth) != 0
                    ? 16 : 0;
            int stencilBits = (depthStencilFlags & Engine.DepthStencilFlags.kStencil) != 0
                    ? 8 : 0;
            depthStencilImageDesc =
                    context.getCaps().getDefaultDepthStencilImageDesc(
                            depthBits, stencilBits,
                            colorTarget.getWidth(), colorTarget.getHeight(),
                            colorTarget.getSampleCount(),
                            Engine.ImageUsageFlags.kRenderable | Engine.ImageUsageFlags.kMemoryless
                    );
            assert depthStencilImageDesc != null;
            var depthStencilDesc = renderPassDesc.mDepthStencilAttachment;
            depthStencilDesc.mFormat = depthStencilImageDesc.getViewFormat();
            // Always clear the depth and stencil to 0 at the start of a DrawPass, but discard at the
            // end since their contents do not affect the next frame.
            depthStencilDesc.mLoadOp = Engine.LoadOp.kClear;
            depthStencilDesc.mStoreOp = Engine.StoreOp.kDiscard;
        }

        //TODO MSAA attachment
        renderPassDesc.mSampleCount = colorTarget.getSampleCount();

        return new RenderPassTask(drawPass,
                renderPassDesc,
                colorTarget,
                resolveTarget,
                depthStencilImageDesc,
                Arrays.copyOf(clearColor, 4));
    }

    @Override
    protected void deallocate() {
        super.deallocate();
        mDrawPass.close();
        mDrawPass = null;
        mColorTarget = RefCnt.move(mColorTarget);
        mResolveTarget = RefCnt.move(mResolveTarget);
    }

    @Override
    public int prepare(RecordingContext context) {
        ResourceProvider resourceProvider = context.getResourceProvider();
        if (!mColorTarget.instantiateIfNonLazy(resourceProvider)) {
            return RESULT_FAILURE;
        }
        if (mResolveTarget != null &&
                !mResolveTarget.instantiateIfNonLazy(resourceProvider)) {
            return RESULT_FAILURE;
        }
        if (!mDrawPass.prepare(resourceProvider, mRenderPassDesc)) {
            return RESULT_FAILURE;
        }
        return RESULT_SUCCESS;
    }

    @Override
    public int execute(ImmediateContext context, CommandBuffer commandBuffer) {
        assert mColorTarget.isInstantiated();
        assert mResolveTarget == null || mResolveTarget.isInstantiated();

        boolean wrapGLDefaultFB = mColorTarget.getWrapGLDefaultFramebuffer();

        Image colorAttachment = mColorTarget.getImage();

        @SharedPtr
        Image depthStencilAttachment = null;
        if (mDepthStencilImageDesc != null && !wrapGLDefaultFB) {
            depthStencilAttachment = context.getResourceProvider().findOrCreateImage(
                    mDepthStencilImageDesc,
                    true,
                    "SharedDSAttachment"
            );
            if (depthStencilAttachment == null) {
                return RESULT_FAILURE;
            }
        }

        // here all attachments are ref-ed
        if (!wrapGLDefaultFB) { // likely
            colorAttachment.ref();
        }
        @SharedPtr
        Image resolveAttachment = mResolveTarget != null ? mResolveTarget.refImage() : null;

        FramebufferDesc framebufferDesc;
        if (!wrapGLDefaultFB) { // likely
            framebufferDesc = new FramebufferDesc(
                    colorAttachment.getWidth(), colorAttachment.getHeight(), 1,
                    new FramebufferDesc.AttachmentDesc(
                            colorAttachment
                    ),
                    new FramebufferDesc.AttachmentDesc(
                            resolveAttachment
                    ),
                    new FramebufferDesc.AttachmentDesc(
                            depthStencilAttachment
                    )
            );
        } else {
            framebufferDesc = new FramebufferDesc(
                    mColorTarget.getWidth(), mColorTarget.getHeight(), 1,
                    FramebufferDesc.UNUSED_ATTACHMENT,
                    FramebufferDesc.UNUSED_ATTACHMENT,
                    FramebufferDesc.UNUSED_ATTACHMENT
            );
            framebufferDesc.mFramebufferFlags = FramebufferDesc.FLAG_GL_WRAP_DEFAULT_FB;
        }

        Rect2ic renderPassBounds;
        if (mRenderPassDesc.mColorAttachments[0].mLoadOp == Engine.LoadOp.kClear) {
            // entire framebuffer
            renderPassBounds = null;
        } else {
            renderPassBounds = mDrawPass.getBounds();
        }

        commandBuffer.setupForShaderRead(mDrawPass.getTextureViews(), v -> v.getProxy().getImage());

        if (commandBuffer.beginRenderPass(
                mRenderPassDesc,
                framebufferDesc,
                renderPassBounds,
                mClearColor,
                0.0f, 0
        )) {
            // matches 2D projection vector
            commandBuffer.setViewport(0, 0, framebufferDesc.mWidth, framebufferDesc.mHeight);
            boolean success = mDrawPass.execute(commandBuffer);
            commandBuffer.endRenderPass();
            if (success) {
                commandBuffer.trackCommandBufferResource(colorAttachment);
                commandBuffer.trackCommandBufferResource(resolveAttachment);
                commandBuffer.trackCommandBufferResource(depthStencilAttachment);
                return RESULT_SUCCESS;
            }
        }
        RefCnt.move(colorAttachment);
        RefCnt.move(resolveAttachment);
        RefCnt.move(depthStencilAttachment);
        return RESULT_FAILURE;
    }

    @Override
    public boolean visitImages(@NonNull Predicate<ImageProxy> visitor, boolean readsOnly) {
        for (var e : mDrawPass.getTextureViews()) {
            if (!visitor.test(e.getProxy())) {
                return false;
            }
        }
        return readsOnly || mColorTarget == null || visitor.test(mColorTarget);
    }
}
