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

import icyllis.arc3d.core.WeakIdentityKey;
import icyllis.arc3d.fastutil.objects.ObjectArrayList;
import icyllis.arc3d.sketch.DashInfo;
import icyllis.arc3d.sketch.GlyphRunList;
import icyllis.arc3d.sketch.Matrixc;
import icyllis.arc3d.sketch.Paint;
import icyllis.arc3d.sketch.TextBlob;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.ref.*;
import java.util.Collection;
import java.util.HashMap;
import java.util.Objects;

/**
 * TextBlobCache reuses data from previous drawing operations using multiple criteria
 * to pick the best data for the draw. In addition, it provides a central service for managing
 * resource usage through a weak reference.
 * <p>
 * The draw data is stored in a three-tiered system. The first tier is keyed by the TextBlob's
 * identity. The second tier uses the {@link FeatureKey} to get a general match for the
 * draw. The last tier queries each sub run using canReuse to determine if each sub run can handle
 * the drawing parameters.
 */
public final class TextBlobCache {

    /**
     * Secondary cache key.
     */
    public static final class FeatureKey {

        public static final int kSizeOf = 56;

        // from position matrix
        private float mScaleX;
        private float mScaleY;
        private float mShearX;
        private float mShearY;
        // fractional part
        private float mTransX;
        private float mTransY;

        private float mFrameWidth;
        private float mMiterLimit;

        private boolean mHasDirectSubRuns;

        private byte mStyle;
        private byte mStrokeJoin;
        private byte mStrokeCap;

        private DashInfo mDashInfo;

        public FeatureKey() {
        }

        public FeatureKey(FeatureKey other) {
            mScaleX = other.mScaleX;
            mScaleY = other.mScaleY;
            mShearX = other.mShearX;
            mShearY = other.mShearY;
            mTransX = other.mTransX;
            mTransY = other.mTransY;
            mFrameWidth = other.mFrameWidth;
            mMiterLimit = other.mMiterLimit;
            mHasDirectSubRuns = other.mHasDirectSubRuns;
            mStyle = other.mStyle;
            mStrokeJoin = other.mStrokeJoin;
            mStrokeCap = other.mStrokeCap;
            mDashInfo = other.mDashInfo;
        }

        // cache uses the same subRunControl, so it's not in cache key
        public void update(GlyphRunList glyphRunList,
                           Paint paint,
                           Matrixc positionMatrix,
                           SubRunControl subRunControl) {
            mStyle = (byte) paint.getStyle();
            if (mStyle != Paint.FILL) {
                mFrameWidth = paint.getStrokeWidth();
                mStrokeJoin = (byte) paint.getStrokeJoin();
                if (mStrokeJoin == Paint.JOIN_MITER) {
                    mMiterLimit = paint.getStrokeMiter();
                } else {
                    mMiterLimit = 0;
                }
                mStrokeCap = (byte) paint.getStrokeCap();
                mDashInfo = paint.getStrokeDash();
            } else {
                mFrameWidth = -1;
                mStrokeJoin = 0;
                mMiterLimit = 0;
                mDashInfo = null;
            }

            mHasDirectSubRuns = false;
            if (!positionMatrix.hasPerspective() && !SubRunControl.isHairline(paint)) {
                float centerX = glyphRunList.mCenterX;
                float centerY = glyphRunList.mCenterY;
                for (int i = 0; i < glyphRunList.mGlyphRunCount; i++) {
                    var font = glyphRunList.mGlyphRuns[i].font();
                    if (font.isDistanceField()) {
                        continue;
                    }
                    float approximateDeviceTextSize = font
                            .approximateTransformedFontSize(positionMatrix, centerX, centerY);
                    if (!subRunControl.isSDF(approximateDeviceTextSize, positionMatrix) &&
                            SubRunControl.isDirect(approximateDeviceTextSize)) {
                        mHasDirectSubRuns = true;
                        break;
                    }
                }
            }
            if (mHasDirectSubRuns) {
                int typeMask = positionMatrix.getType();
                if ((typeMask & Matrixc.kScale_Mask) != 0) {
                    mScaleX = positionMatrix.getScaleX();
                    mScaleY = positionMatrix.getScaleY();
                } else {
                    mScaleX = mScaleY = 1;
                }
                if ((typeMask & Matrixc.kAffine_Mask) != 0) {
                    mShearX = positionMatrix.getShearX();
                    mShearY = positionMatrix.getShearY();
                } else {
                    mShearX = mShearY = 0;
                }
                mTransX = positionMatrix.getTranslateX();
                mTransY = positionMatrix.getTranslateY();
                mTransX = mTransX - (float) Math.floor(mTransX);
                mTransY = mTransY - (float) Math.floor(mTransY);
            } else {
                mScaleX = 1;
                mScaleY = 1;
                mShearX = 0;
                mShearY = 0;
                mTransX = 0;
                mTransY = 0;
            }
        }

        @Override
        public int hashCode() {
            int h = Float.floatToIntBits(mScaleX);
            h = 31 * h + Float.floatToIntBits(mScaleY);
            h = 31 * h + Float.floatToIntBits(mShearX);
            h = 31 * h + Float.floatToIntBits(mShearY);
            h = 31 * h + Float.floatToIntBits(mTransX);
            h = 31 * h + Float.floatToIntBits(mTransY);
            h = 31 * h + Float.floatToIntBits(mFrameWidth);
            h = 31 * h + Float.floatToIntBits(mMiterLimit);
            h = 31 * h + (mHasDirectSubRuns ? 1 : 0);
            h = 31 * h + (int) mStyle;
            h = 31 * h + (int) mStrokeJoin;
            h = 31 * h + (int) mStrokeCap;
            h = 31 * h + Objects.hashCode(mDashInfo);
            return h;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o instanceof FeatureKey that) {
                return mStyle == that.mStyle &&
                        mStrokeJoin == that.mStrokeJoin &&
                        mStrokeCap == that.mStrokeCap &&
                        mHasDirectSubRuns == that.mHasDirectSubRuns &&
                        mScaleX == that.mScaleX &&
                        mScaleY == that.mScaleY &&
                        mShearX == that.mShearX &&
                        mShearY == that.mShearY &&
                        mTransX == that.mTransX &&
                        mTransY == that.mTransY &&
                        mFrameWidth == that.mFrameWidth &&
                        mMiterLimit == that.mMiterLimit &&
                        Objects.equals(mDashInfo, that.mDashInfo);
            }
            return false;
        }
    }

    private final Object mLock = new Object();

    /**
     * Primary cache key, identity weak reference, see {@link TextBlob#equals(Object)}
     */
    private final HashMap<Object, Bucket> mMap = new HashMap<>();
    private final ReferenceQueue<TextBlob> mQueue = new ReferenceQueue<>();

    private BakedTextBlob mHead;
    private BakedTextBlob mTail;

    private long mSizeBudget = 1 << 22;
    private long mCurrentSize;

    @Nullable
    public BakedTextBlob find(@NonNull TextBlob blob, @NonNull FeatureKey key) {
        synchronized (mLock) {
            Bucket bucket = mMap.get(blob);
            if (bucket == null) {
                return null;
            }
            BakedTextBlob entry = bucket.find(key);
            if (entry != null) {
                moveToHead(entry);
            }
            return entry;
        }
    }

    @NonNull
    public BakedTextBlob insert(@NonNull TextBlob blob, @NonNull FeatureKey key,
                                @NonNull BakedTextBlob entry) {
        synchronized (mLock) {
            return internalInsert(blob, key, entry);
        }
    }

    public void remove(@NonNull BakedTextBlob entry) {
        synchronized (mLock) {
            internalRemove(entry);
        }
    }

    public void purgeStaleEntries() {
        synchronized (mLock) {
            internalPurgeStaleEntries();
        }
    }

    @NonNull
    private BakedTextBlob internalInsert(@NonNull TextBlob blob, @NonNull FeatureKey key,
                                         @NonNull BakedTextBlob entry) {
        Bucket bucket = mMap.get(blob);
        if (bucket == null) {
            WeakIdentityKey<TextBlob> primaryKey = new WeakIdentityKey<>(blob, mQueue);
            bucket = new Bucket(primaryKey);
            mMap.put(primaryKey, bucket);
            assert mMap.get(blob) == bucket;
        }

        BakedTextBlob existing = bucket.find(key);
        if (existing != null) {
            entry = existing;
        } else {
            FeatureKey copiedKey = new FeatureKey(key);
            entry.mPrimaryKey = bucket.mPrimaryKey;
            entry.mFeatureKey = copiedKey;
            addToHead(entry);
            mCurrentSize += entry.getMemorySize();
            bucket.insertEntry(entry);
        }

        internalCheckPurge(entry);
        return entry;
    }

    private void internalRemove(@NonNull BakedTextBlob entry) {
        Bucket bucket = mMap.get(entry.mPrimaryKey);

        if (bucket != null) {
            var old = bucket.find(entry.mFeatureKey);
            if (entry == old) {
                mCurrentSize -= entry.getMemorySize();
                unlink(entry);
                bucket.removeEntry(entry);
                if (bucket.isEmpty()) {
                    mMap.remove(entry.mPrimaryKey);
                }
            }
        }
    }

    private void internalCheckPurge(BakedTextBlob mru) {
        internalPurgeStaleEntries();

        if (mCurrentSize > mSizeBudget) {
            for (var lru = mTail; lru != null && lru != mru && mCurrentSize > mSizeBudget; lru = lru.mPrev) {
                internalRemove(lru);
            }
        }
    }

    private void internalPurgeStaleEntries() {
        Object r;
        while ((r = mQueue.poll()) != null) {
            Bucket bucket = mMap.remove(r);
            if (bucket == null) {
                continue;
            }
            for (var e : bucket.entries()) {
                mCurrentSize -= e.getMemorySize();
                unlink(e);
            }
        }
    }

    private void unlink(@NonNull BakedTextBlob entry) {
        BakedTextBlob prev = entry.mPrev;
        BakedTextBlob next = entry.mNext;

        if (prev != null) {
            prev.mNext = next;
        } else {
            mHead = next;
        }
        if (next != null) {
            next.mPrev = prev;
        } else {
            mTail = prev;
        }

        entry.mPrev = null;
        entry.mNext = null;
    }

    private void addToHead(@NonNull BakedTextBlob entry) {
        entry.mPrev = null;
        entry.mNext = mHead;
        if (mHead != null) {
            mHead.mPrev = entry;
        }
        mHead = entry;
        if (mTail == null) {
            mTail = entry;
        }
    }

    private void moveToHead(@NonNull BakedTextBlob entry) {
        assert mHead != null && mTail != null;
        if (mHead == entry) {
            return;
        }

        BakedTextBlob prev = entry.mPrev;
        BakedTextBlob next = entry.mNext;

        if (prev != null) {
            prev.mNext = next;
        } else {
            mHead = next;
        }
        if (next != null) {
            next.mPrev = prev;
        } else {
            mTail = prev;
        }

        entry.mPrev = null;
        entry.mNext = mHead;
        if (mHead != null) {
            mHead.mPrev = entry;
        }
        mHead = entry;
        if (mTail == null) {
            mTail = entry;
        }
    }

    private static class Bucket {

        final WeakIdentityKey<TextBlob> mPrimaryKey;

        // If there are not too many entries, use linear search, otherwise use HashMap
        private ObjectArrayList<BakedTextBlob> mList = new ObjectArrayList<>(8);
        private HashMap<FeatureKey, BakedTextBlob> mMap;

        Bucket(WeakIdentityKey<TextBlob> primaryKey) {
            mPrimaryKey = primaryKey;
        }

        @Nullable
        BakedTextBlob find(@NonNull FeatureKey key) {
            if (mMap != null) {
                return mMap.get(key);
            } else {
                for (BakedTextBlob e : mList) {
                    if (key.equals(e.mFeatureKey)) {
                        return e;
                    }
                }
                return null;
            }
        }

        void insertEntry(@NonNull BakedTextBlob entry) {
            if (mMap != null) {
                mMap.put(entry.mFeatureKey, entry);
            } else if (mList.size() >= 8) {
                mMap = new HashMap<>();
                for (var e : mList) {
                    mMap.put(e.mFeatureKey, e);
                }
                mList = null;
                mMap.put(entry.mFeatureKey, entry);
            } else {
                mList.add(entry);
            }
        }

        void removeEntry(@NonNull BakedTextBlob entry) {
            if (mMap != null) {
                var old = mMap.remove(entry.mFeatureKey);
                assert old == entry;
            } else {
                for (int i = 0; i < mList.size(); i++) {
                    if (entry.mFeatureKey.equals(mList.get(i).mFeatureKey)) {
                        mList.remove(i);
                        return;
                    }
                }
            }
        }

        boolean isEmpty() {
            if (mMap != null) {
                return mMap.isEmpty();
            } else {
                return mList.isEmpty();
            }
        }

        Collection<BakedTextBlob> entries() {
            if (mMap != null) {
                return mMap.values();
            } else {
                return mList;
            }
        }
    }
}
