/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2022-2025 BloCamLimb <pocamelards@gmail.com>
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
import icyllis.arc3d.engine.ImageProxy;
import icyllis.arc3d.fastutil.objects.ObjectArrayList;
import icyllis.arc3d.engine.Context;
import icyllis.arc3d.engine.Device;
import icyllis.arc3d.engine.ImmediateContext;
import icyllis.arc3d.engine.Resource;
import icyllis.arc3d.engine.UploadBufferManager;
import icyllis.arc3d.granite.task.Task;
import icyllis.arc3d.granite.task.TaskList;
import icyllis.arc3d.granite.text.GlyphStrikeCache;
import icyllis.arc3d.granite.text.SubRunControl;
import icyllis.arc3d.granite.text.TextBlobCache;
import icyllis.arc3d.sketch.Glyph;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * A command recording context for Granite Renderer.
 */
public final class RecordingContext extends Context {

    private DrawBufferManager mDrawBufferManager;
    private UploadBufferManager mUploadBufferManager;

    private SubRunControl mSubRunControl;

    private final TaskList mRootTaskList;

    private final AtlasProvider mAtlasProvider;

    private final DrawAtlas.AtlasTokenTracker mAtlasTokenTracker;
    private final GlyphStrikeCache mGlyphStrikeCache;
    private final TextBlobCache mTextBlobCache;

    private final ObjectArrayList<@SharedPtr GraniteDevice> mTrackedDevices =
            new ObjectArrayList<>();

    private RecordingContext(Device device) {
        super(device);

        mRootTaskList = new TaskList();

        mAtlasProvider = new AtlasProvider(this);

        mAtlasTokenTracker = new DrawAtlas.AtlasTokenTracker();
        mGlyphStrikeCache = new GlyphStrikeCache();
        mTextBlobCache = new TextBlobCache();
    }

    @Nullable
    @SharedPtr
    public static RecordingContext makeRecordingContext(ImmediateContext context,
                                                        Options options) {
        RecordingContext rContext = new RecordingContext(context.getDevice());
        if (rContext.init(options)) {
            return rContext;
        }
        rContext.unref();
        return null;
    }

    public static class Options {

        /**
         * The budgeted in bytes for GPU resources allocated and held by the Context.
         */
        public long mMaxResourceBudget = 1 << 28;

        /**
         * Non-null to override the default control.
         */
        public SubRunControl mSubRunControl;
    }

    @Override
    public void freeGpuResources() {
        checkOwnerThread();
        mAtlasProvider.freeGpuResources();
        mResourceProvider.freeGpuResources();
        // This is technically not GPU memory, but there's no other place for the client to tell us to
        // clean this up, and without any cleanup it can grow unbounded.
        mGlyphStrikeCache.clear();
    }

    @Override
    public void performDeferredCleanup(long msNotUsed) {
        checkOwnerThread();
        long timeMillis = System.currentTimeMillis() - msNotUsed;
        mResourceProvider.purgeResourcesNotUsedSince(timeMillis);
    }

    public void clearStrikeCache() {
        mGlyphStrikeCache.clear();
    }

    /**
     * Reports whether the {@link ImmediateContext} associated with this {@link RecordingContext}
     * is discarded. When called on a {@link ImmediateContext} it may actively check whether the
     * underlying 3D API device/context has been disconnected before reporting the status. If so,
     * calling this method will transition the {@link ImmediateContext} to the discarded state.
     */
    public boolean isDiscarded() {
        return mDevice.isDiscarded();
    }

    /*
     * Can a {@link Image} be created with the given color type.
     *
     * @param colorType see {@link ColorInfo}
     */
    /*public final boolean isImageCompatible(int colorType) {
        return getDefaultBackendFormat(colorType, false) != null;
    }*/

    /*
     * Can a {@link Surface} be created with the given color type.
     * To check whether MSAA is supported use {@link #getMaxSurfaceSampleCount(int)}.
     *
     * @param colorType see {@link ColorInfo}
     */
    /*public final boolean isSurfaceCompatible(int colorType) {
        colorType = Engine.colorTypeToPublic(colorType);
        if (ColorInfo.CT_RG_1616 == colorType ||
                ColorInfo.CT_A16_UNORM == colorType ||
                ColorInfo.CT_A16_FLOAT == colorType ||
                ColorInfo.CT_RG_F16 == colorType ||
                ColorInfo.CT_R16G16B16A16_UNORM == colorType ||
                ColorInfo.CT_GRAY_8 == colorType) {
            return false;
        }

        return getMaxSurfaceSampleCount(colorType) > 0;
    }*/

    /*@ApiStatus.Internal
    public final ThreadSafeCache getThreadSafeCache() {
        return mDevice.getThreadSafeCache();
    }*/

    @ApiStatus.Internal
    public final DrawBufferManager getDynamicBufferManager() {
        return mDrawBufferManager;
    }

    @ApiStatus.Internal
    public UploadBufferManager getUploadBufferManager() {
        return mUploadBufferManager;
    }

    @ApiStatus.Internal
    public AtlasProvider getAtlasProvider() {
        return mAtlasProvider;
    }

    @ApiStatus.Internal
    public DrawAtlas.AtlasTokenTracker getAtlasTokenTracker() {
        return mAtlasTokenTracker;
    }

    @ApiStatus.Internal
    public GlyphStrikeCache getGlyphStrikeCache() {
        return mGlyphStrikeCache;
    }

    @ApiStatus.Internal
    public TextBlobCache getTextBlobCache() {
        return mTextBlobCache;
    }

    @ApiStatus.Internal
    public SubRunControl getSubRunControl() {
        return mSubRunControl;
    }

    public void trackDevice(@SharedPtr GraniteDevice device) {
        assert isOwnerThread();
        assert device != null;
        // By taking a ref on tracked devices, the Recorder prevents the Device from being deleted on
        // another thread unless the Recorder has been destroyed or the device has abandoned its
        // recorder (e.g. was marked immutable).
        mTrackedDevices.add(device); // move
    }

    public void untrackDevice(@RawPtr GraniteDevice device) {
        assert isOwnerThread();
        int index = mTrackedDevices.indexOf(device);
        if (index >= 0) {
            // Don't modify the list structure of mTrackedDevices within this loop
            RefCnt.move(mTrackedDevices.set(index, null));
        }
    }

    public void addTask(@SharedPtr Task task) {
        mRootTaskList.appendTask(task);
    }

    public @Nullable Recording snap() {
        assert isOwnerThread();
        flushTrackedDevices();

        // In both the "task failed" case and the "everything is discarded" case, there's no work that
        // needs to be done in insertRecording(). However, we use nullptr as a failure signal, so
        // kDiscard will return a non-null Recording that has no tasks in it.
        if (mDrawBufferManager.hasMappingFailed() ||
                mRootTaskList.prepare(this) == Task.RESULT_FAILURE) {
            // Leaving 'mTrackedDevices' alone since they were flushed earlier and could still be
            // attached to extant Surfaces.
            mAtlasProvider.invalidateAtlases();
            mRootTaskList.reset();
            return null;
        }

        var extraResourceRefs = new ObjectArrayList<@SharedPtr Resource>();
        var finalTaskList = new TaskList();
        mDrawBufferManager.flush(finalTaskList, extraResourceRefs);
        mUploadBufferManager.flush(extraResourceRefs);
        finalTaskList.appendTasks(mRootTaskList);
        var recording = new Recording(finalTaskList, extraResourceRefs);
        mRootTaskList.reset();
        return recording;
    }

    @ApiStatus.Internal
    public void flushTrackedDevices() {
        assert isOwnerThread();

        int index = -1;
        while (index < mTrackedDevices.size() - 1) {
            index++;
            // Entries may be set to null from a call to untrackDevice(), which will be cleaned up
            // along with any immutable or uniquely held Devices once everything is flushed.
            @RawPtr
            GraniteDevice device = mTrackedDevices.get(index);
            if (device != null) {
                device.flushPendingWork();
            }
        }

        // Issue next upload flush token. This is only used by the atlasing code which
        // always uses this method. Calling in Device.flushPendingWork() may
        // miss parent device flushes, increment too often, and lead to atlas corruption.
        mAtlasTokenTracker.issueFlushToken();

        var it = mTrackedDevices.listIterator();
        while (it.hasNext()) {
            @RawPtr
            GraniteDevice device = it.next();
            if (device == null || device.getContext() == null || device.unique()) {
                if (device != null) {
                    device.discardContext();
                    device.unref();
                }
                it.remove();
            }
        }
    }

    public void flushTrackedDevices(@RawPtr @NonNull ImageProxy dependency) {
        int index = -1;
        while (index < mTrackedDevices.size() - 1) {
            index++;
            // Entries may be set to null from a call to untrackDevice(), which will be cleaned up
            // along with any immutable or uniquely held Devices once everything is flushed.
            @RawPtr
            GraniteDevice device = mTrackedDevices.get(index);
            if (device != null && device.hasPendingReads(dependency)) {
                device.flushPendingWork();
            }
        }
    }

    public boolean init(Options options) {
        mResourceProvider = mDevice.makeResourceProvider(this, options.mMaxResourceBudget, true);
        if (!mDevice.isValid()) {
            return false;
        }
        if (getSharedObject(GraniteUtil.RENDERER_PROVIDER) == null) {
            return false;
        }
        mDrawBufferManager = new DrawBufferManager(getCaps(), getResourceProvider());
        mUploadBufferManager = new UploadBufferManager(getCaps(), getResourceProvider());
        mSubRunControl = options.mSubRunControl;
        if (mSubRunControl == null) {
            // by default, do not use SDF
            mSubRunControl = new SubRunControl(false, false, Glyph.kMaxDimensionForAtlas, Glyph.kMaxDimensionForAtlas);
        }
        return true;
    }

    @Override
    protected void deallocate() {
        super.deallocate();

        for (int i = 0; i < mTrackedDevices.size(); i++) {
            GraniteDevice device = mTrackedDevices.get(i);
            if (device != null) {
                device.discardContext();
                device.unref();
            }
        }
        mTrackedDevices.clear();

        mAtlasProvider.close();

        mRootTaskList.close();
    }
}
