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

import icyllis.arc3d.core.*;
import icyllis.arc3d.granite.GraniteDevice;
import icyllis.arc3d.sketch.*;
import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;

/**
 * A SubRun represents a method to draw a subregion of a GlyphRun, where
 * GlyphRun represents the shaped text (positioned glyphs) and a strike.
 * SubRun is the basic unit that is ready for GPU task generation, except
 * that it does not contain the current transformation matrix.
 */
public class SubRunContainer {

    /**
     * A set of buffer views to compute sub runs. Source is read-only,
     * so we don't own its memory for the initial run.
     * <p>
     * Glyphs are typeface-specific glyph IDs; positions are pairs of X/Y positions
     * relative to baseline (origin). Source and rejected positions are in local space,
     * accepted positions are in sub run's space, with bearing applied.
     */
    static class Buffers {

        int[] mSourceGlyphs;
        int mSourceGlyphOffset;

        float[] mSourcePositions;
        int mSourcePositionOffset;

        int mSourceGlyphCount;

        // PackedGlyphID
        final int[] mAcceptedGlyphs;
        final float[] mAcceptedPositions;
        // Glyph::Format
        final byte[] mAcceptedFormats;

        int mAcceptedGlyphCount;

        final int[] mRejectedGlyphs;
        final float[] mRejectedPositions;

        int mRejectedGlyphCount;

        Buffers(int maxGlyphRunSize) {
            mAcceptedGlyphs = new int[maxGlyphRunSize];
            mAcceptedPositions = new float[maxGlyphRunSize * 2];
            mAcceptedFormats = new byte[maxGlyphRunSize];
            mRejectedGlyphs = new int[maxGlyphRunSize];
            mRejectedPositions = new float[maxGlyphRunSize * 2];
        }

        // let source points to glyph run buffer
        void setSource(@NonNull GlyphRun glyphRun) {
            mSourceGlyphs = glyphRun.mGlyphs;
            mSourceGlyphOffset = glyphRun.mGlyphOffset;
            mSourcePositions = glyphRun.mPositions;
            mSourcePositionOffset = glyphRun.mPositionOffset;
            mSourceGlyphCount = glyphRun.mGlyphCount;
        }

        // let source points to rejected buffer
        void setSourceToRejected() {
            mSourceGlyphs = mRejectedGlyphs;
            mSourceGlyphOffset = 0;
            mSourcePositions = mRejectedPositions;
            mSourcePositionOffset = 0;
            mSourceGlyphCount = mRejectedGlyphCount;
        }
    }

    static Rect2f prepare_for_direct_mask_drawing(Strike strike,
                                                  Matrixc creationMatrix,
                                                  Buffers buffers) {
        // Build up the mapping from source space to sub run space. Add the rounding constant,
        // so we just need to floor to get the device result.
        int acceptedSize = 0,
                rejectedSize = 0;
        var runBounds = Rect2f.makeInfiniteInverted();

        float subpixelRoundingX = strike.getSubpixelRoundingX();
        float subpixelRoundingY = strike.getSubpixelRoundingY();
        int subpixelMaskX = strike.getSubpixelMaskX();
        int subpixelMaskY = strike.getSubpixelMaskY();

        var bounds = new Rect2f();
        var mappedPos = new float[2];
        strike.lock();
        try {
            for (int i = buffers.mSourceGlyphOffset, j = buffers.mSourcePositionOffset,
                 e = buffers.mSourceGlyphOffset + buffers.mSourceGlyphCount; i < e; i += 1, j += 2) {
                float posX = buffers.mSourcePositions[j];
                float posY = buffers.mSourcePositions[j + 1];
                if (!Float.isFinite(posX) || !Float.isFinite(posY)) {
                    continue;
                }
                int glyphID = buffers.mSourceGlyphs[i];
                creationMatrix.mapPoints(
                        buffers.mSourcePositions, j,
                        mappedPos, 0, 1
                );
                mappedPos[0] += subpixelRoundingX;
                mappedPos[1] += subpixelRoundingY;
                float roundedPosX = (float) Math.floor(mappedPos[0]);
                float roundedPosY = (float) Math.floor(mappedPos[1]);
                int packedGlyphID = Glyph.packGlyphID(glyphID,
                        subpixelMaskX & (int) ((mappedPos[0] - roundedPosX) * Glyph.kSubPixelPosCount),
                        subpixelMaskY & (int) ((mappedPos[1] - roundedPosY) * Glyph.kSubPixelPosCount)
                );
                var glyph = strike.digestFor(Glyph.kDirectMask, packedGlyphID);
                switch (glyph.actionFor(Glyph.kDirectMask)) {
                    case Glyph.kAccept_Action -> {
                        glyph.getBounds(bounds);
                        bounds.offset(roundedPosX, roundedPosY);
                        runBounds.joinNoCheck(bounds);
                        buffers.mAcceptedGlyphs[acceptedSize] = packedGlyphID;
                        // accepted buffer index starts from zero, it's safe to use OR
                        buffers.mAcceptedPositions[acceptedSize << 1] = bounds.x();
                        buffers.mAcceptedPositions[(acceptedSize << 1) | 1] = bounds.y();
                        buffers.mAcceptedFormats[acceptedSize] = glyph.getMaskFormat();
                        acceptedSize++;
                    }
                    case Glyph.kReject_Action -> {
                        buffers.mRejectedGlyphs[rejectedSize] = glyphID;
                        // rejected buffer index starts from zero, it's safe to use OR
                        buffers.mRejectedPositions[rejectedSize << 1] = posX;
                        buffers.mRejectedPositions[(rejectedSize << 1) | 1] = posY;
                        rejectedSize++;
                    }
                    case Glyph.kDrop_Action -> {
                        // empty glyphs are dropped
                    }
                }
            }
        } finally {
            strike.unlock();
        }

        buffers.mAcceptedGlyphCount = acceptedSize;
        buffers.mRejectedGlyphCount = rejectedSize;
        return runBounds;
    }

    static Rect2f prepare_for_transformed_mask_drawing(Strike strike,
                                                       Matrixc creationMatrix,
                                                       Buffers buffers) {
        int acceptedSize = 0,
                rejectedSize = 0;
        var runBounds = Rect2f.makeInfiniteInverted();
        var bounds = new Rect2f();
        var mappedPos = new float[2];
        strike.lock();
        try {
            for (int i = buffers.mSourceGlyphOffset, j = buffers.mSourcePositionOffset,
                 e = buffers.mSourceGlyphOffset + buffers.mSourceGlyphCount; i < e; i += 1, j += 2) {
                float posX = buffers.mSourcePositions[j];
                float posY = buffers.mSourcePositions[j + 1];
                if (!Float.isFinite(posX) || !Float.isFinite(posY)) {
                    continue;
                }
                int glyphID = buffers.mSourceGlyphs[i];
                var glyph = strike.digestFor(Glyph.kTransformedMask, glyphID);
                switch (glyph.actionFor(Glyph.kTransformedMask)) {
                    case Glyph.kAccept_Action -> {
                        creationMatrix.mapPoints(
                                buffers.mSourcePositions, j,
                                mappedPos, 0, 1
                        );
                        glyph.getBounds(bounds);
                        bounds.offset(mappedPos[0], mappedPos[1]);
                        runBounds.joinNoCheck(bounds);
                        buffers.mAcceptedGlyphs[acceptedSize] = glyphID;
                        // accepted buffer index starts from zero, it's safe to use OR
                        buffers.mAcceptedPositions[acceptedSize << 1] = bounds.x();
                        buffers.mAcceptedPositions[(acceptedSize << 1) | 1] = bounds.y();
                        buffers.mAcceptedFormats[acceptedSize] = glyph.getMaskFormat();
                        acceptedSize++;
                    }
                    case Glyph.kReject_Action -> {
                        buffers.mRejectedGlyphs[rejectedSize] = glyphID;
                        // rejected buffer index starts from zero, it's safe to use OR
                        buffers.mRejectedPositions[rejectedSize << 1] = posX;
                        buffers.mRejectedPositions[(rejectedSize << 1) | 1] = posY;
                        rejectedSize++;
                    }
                    case Glyph.kDrop_Action -> {
                        // empty glyphs are dropped
                    }
                }
            }
        } finally {
            strike.unlock();
        }

        buffers.mAcceptedGlyphCount = acceptedSize;
        buffers.mRejectedGlyphCount = rejectedSize;
        return runBounds;
    }

    static float find_max_glyph_dimension(Strike strike, int[] glyphs,
                                          int glyphOffset, int glyphCount) {
        strike.lock();
        try {
            float maxDimension = 0;
            for (int i = glyphOffset, e = glyphOffset + glyphCount; i < e; i++) {
                var glyph = strike.digestFor(Glyph.kTransformedMask, glyphs[i]);
                maxDimension = Math.max(maxDimension, glyph.getMaxDimension());
            }
            return maxDimension;
        } finally {
            strike.unlock();
        }
    }

    static Rect2f prepare_for_sdf_drawing(Strike strike,
                                          Matrixc creationMatrix,
                                          Buffers buffers) {
        int acceptedSize = 0,
                rejectedSize = 0;
        var runBounds = Rect2f.makeInfiniteInverted();
        var bounds = new Rect2f();
        var mappedPos = new float[2];
        strike.lock();
        try {
            for (int i = buffers.mSourceGlyphOffset, j = buffers.mSourcePositionOffset,
                 e = buffers.mSourceGlyphOffset + buffers.mSourceGlyphCount; i < e; i += 1, j += 2) {
                float posX = buffers.mSourcePositions[j];
                float posY = buffers.mSourcePositions[j + 1];
                if (!Float.isFinite(posX) || !Float.isFinite(posY)) {
                    continue;
                }
                int glyphID = buffers.mSourceGlyphs[i];
                var glyph = strike.digestFor(Glyph.kSDF, glyphID);
                switch (glyph.actionFor(Glyph.kSDF)) {
                    case Glyph.kAccept_Action -> {
                        creationMatrix.mapPoints(
                                buffers.mSourcePositions, j,
                                mappedPos, 0, 1
                        );
                        glyph.getBounds(bounds);
                        bounds.inset(Glyph.kSDFInsetting, Glyph.kSDFInsetting);
                        bounds.offset(mappedPos[0], mappedPos[1]);
                        runBounds.joinNoCheck(bounds);
                        buffers.mAcceptedGlyphs[acceptedSize] = glyphID;
                        // accepted buffer index starts from zero, it's safe to use OR
                        buffers.mAcceptedPositions[acceptedSize << 1] = bounds.x();
                        buffers.mAcceptedPositions[(acceptedSize << 1) | 1] = bounds.y();
                        acceptedSize++;
                    }
                    case Glyph.kReject_Action -> {
                        buffers.mRejectedGlyphs[rejectedSize] = glyphID;
                        // rejected buffer index starts from zero, it's safe to use OR
                        buffers.mRejectedPositions[rejectedSize << 1] = posX;
                        buffers.mRejectedPositions[(rejectedSize << 1) | 1] = posY;
                        rejectedSize++;
                    }
                    case Glyph.kDrop_Action -> {
                        // empty glyphs are dropped
                    }
                }
            }
        } finally {
            strike.unlock();
        }

        buffers.mAcceptedGlyphCount = acceptedSize;
        buffers.mRejectedGlyphCount = rejectedSize;
        return runBounds;
    }

    @NonNull
    public static SubRunContainer make(
            @NonNull GlyphRunList glyphRunList,
            @NonNull Paint paint,
            @NonNull Matrixc positionMatrix,
            @NonNull SubRunControl subRunControl,
            @NonNull GlyphStrikeCache strikeCache
    ) {
        SubRunContainer container = new SubRunContainer();

        Buffers buffers = new Buffers(
                glyphRunList.maxGlyphRunSize()
        );

        float glyphRunListX = glyphRunList.mCenterX;
        float glyphRunListY = glyphRunList.mCenterY;

        var strikeDesc = new StrikeDesc.Lookup();

        // Handle all the runs in the glyphRunList
        for (int i = 0; i < glyphRunList.mGlyphRunCount; i++) {
            var glyphRun = glyphRunList.mGlyphRuns[i];
            var runFont = glyphRun.font();

            float approximateDeviceFontSize =
                    runFont.approximateTransformedFontSize(positionMatrix,
                            glyphRunListX, glyphRunListY);
            if (approximateDeviceFontSize <= 0 || !Float.isFinite(approximateDeviceFontSize)) {
                // Drop infinity, NaN, negative, zero, singular matrix
                continue;
            }

            buffers.setSource(glyphRun);

            // Handle bitmap-only font.
            // This scales out of the atlas to the screen, so quality will suffer.
            if (runFont.getTypeface().isFixedSize()) {
                if (!(approximateDeviceFontSize > MathUtil.PATH_TOLERANCE)) {
                    continue;
                }
                // Our bitmap scaler can only generate mip chains at exact 0.5x downscaling
                float fixedSize = runFont.getTypeface().getFixedSize();
                assert fixedSize > 0;

                float maskSize = fixedSize;
                float minScaleFactor;
                float maxScaleFactor;
                if (approximateDeviceFontSize >= fixedSize * 0.5f) {
                    // If the metric is too large, then we remove the upper limit.
                    maxScaleFactor = Float.POSITIVE_INFINITY;
                } else {
                    // compute the downsampling factor, and guard not too small
                    int scale = MathUtil.ceilLog2(maskSize /
                            Math.max(approximateDeviceFontSize * 2.0f, 10.0f));
                    maskSize = Math.scalb(maskSize, -scale);

                    maxScaleFactor = maskSize / runFont.getSize();
                }
                minScaleFactor = maskSize * 0.5f / runFont.getSize();

                float creationScale = maskSize / runFont.getSize();
                Matrix creationMatrix = Matrix.makeScale(creationScale, creationScale);

                strikeDesc.updateForFixedSize(
                        runFont.getTypeface(), maskSize
                );

                Strike strike = strikeDesc.findOrCreateStrike();

                var creationBounds = prepare_for_transformed_mask_drawing(
                        strike, creationMatrix, buffers
                );
                buffers.setSourceToRejected();

                if (buffers.mAcceptedGlyphCount > 0) {
                    byte[] masks = buffers.mAcceptedFormats;
                    int prevFormat = BakedGlyph.chooseMaskFormat(masks[0]);
                    int prevIndex = 0;
                    for (int index = 1; index <= buffers.mAcceptedGlyphCount; index++) {
                        int format = index < buffers.mAcceptedGlyphCount
                                ? BakedGlyph.chooseMaskFormat(masks[index])
                                : -1; // invalid value as sentinel
                        if (prevFormat != format) {
                            container.append(
                                    new TransformedMaskSubRun(
                                            strikeDesc,
                                            creationMatrix,
                                            creationBounds,
                                            prevFormat,
                                            buffers.mAcceptedGlyphs,
                                            prevIndex,
                                            buffers.mAcceptedPositions,
                                            prevIndex * 2,
                                            index - prevIndex,
                                            minScaleFactor,
                                            maxScaleFactor,
                                            strikeCache
                                    )
                            );
                            prevFormat = format;
                            prevIndex = index;
                        }
                    }
                }
            } else {
                // Handle outline font
                // Atlas mask cases - SDF and direct mask
                // Only consider using direct or SDF drawing if not drawing hairlines and not too big.
                if (!SubRunControl.isHairline(paint) &&
                        approximateDeviceFontSize < subRunControl.maxSize()) {
                    // SDF case
                    if (runFont.isDistanceField() || subRunControl.isSDF(
                            approximateDeviceFontSize, positionMatrix
                    )) {
                        float dfMaskScaleFloor;
                        float dfMaskScaleCeil;
                        float dfMaskSize;
                        if (approximateDeviceFontSize <= SubRunControl.kSmallDFFontLimit) {
                            dfMaskScaleFloor = subRunControl.minSize();
                            dfMaskScaleCeil = SubRunControl.kSmallDFFontLimit;
                            dfMaskSize = SubRunControl.kSmallDFFontLimit;
                        } else if (approximateDeviceFontSize <= SubRunControl.kMediumDFFontLimit) {
                            dfMaskScaleFloor = SubRunControl.kSmallDFFontLimit;
                            dfMaskScaleCeil = SubRunControl.kMediumDFFontLimit;
                            dfMaskSize = SubRunControl.kMediumDFFontLimit;
                        } else {
                            dfMaskScaleFloor = SubRunControl.kMediumDFFontLimit;
                            dfMaskScaleCeil = subRunControl.maxSize();
                            dfMaskSize = SubRunControl.kLargeDFFontLimit;
                        }
                        float strikeToSourceScale = runFont.getSize() / dfMaskSize;
                        strikeDesc.updateForSDF(
                                runFont.getTypeface(), dfMaskSize, strikeToSourceScale,
                                paint
                        );

                        float creationScale = 1.f / strikeToSourceScale;
                        Matrix creationMatrix = Matrix.makeScale(creationScale, creationScale);

                        Strike strike = strikeDesc.findOrCreateStrike();

                        var creationBounds = prepare_for_sdf_drawing(
                                strike, creationMatrix, buffers
                        );
                        buffers.setSourceToRejected();

                        if (buffers.mAcceptedGlyphCount > 0) {
                            container.append(
                                    new SDFSubRun(
                                            strikeDesc,
                                            creationMatrix,
                                            creationBounds,
                                            buffers.mAcceptedGlyphs,
                                            0,
                                            buffers.mAcceptedPositions,
                                            0,
                                            buffers.mAcceptedGlyphCount,
                                            dfMaskScaleFloor / runFont.getSize(),
                                            dfMaskScaleCeil / runFont.getSize(),
                                            strikeCache
                                    )
                            );
                        }
                    }

                    // Direct Mask case
                    // Handle all the directly mapped mask subruns.
                    if (buffers.mSourceGlyphCount > 0 &&
                            SubRunControl.isDirect(approximateDeviceFontSize, positionMatrix)) {
                        strikeDesc.updateForMask(
                                runFont, paint, positionMatrix
                        );

                        Strike strike = strikeDesc.findOrCreateStrike();

                        var creationBounds = prepare_for_direct_mask_drawing(
                                strike, positionMatrix, buffers
                        );
                        buffers.setSourceToRejected();

                        if (buffers.mAcceptedGlyphCount > 0) {
                            byte[] masks = buffers.mAcceptedFormats;
                            int prevFormat = BakedGlyph.chooseMaskFormat(masks[0]);
                            int prevIndex = 0;
                            for (int index = 1; index <= buffers.mAcceptedGlyphCount; index++) {
                                int format = index < buffers.mAcceptedGlyphCount
                                        ? BakedGlyph.chooseMaskFormat(masks[index])
                                        : -1; // invalid value as sentinel
                                if (prevFormat != format) {
                                    container.append(
                                            new DirectMaskSubRun(
                                                    strikeDesc,
                                                    positionMatrix,
                                                    creationBounds,
                                                    prevFormat,
                                                    buffers.mAcceptedGlyphs,
                                                    prevIndex,
                                                    buffers.mAcceptedPositions,
                                                    prevIndex * 2,
                                                    index - prevIndex,
                                                    strikeCache
                                            )
                                    );
                                    prevFormat = format;
                                    prevIndex = index;
                                }
                            }
                        }
                    }
                }

                //TODO Path case
                // Handle path subruns. Mainly, large or large perspective glyphs with no color.
            }
        }

        return container;
    }

    private SubRun mHead;
    private SubRun mTail;

    public SubRunContainer() {
    }

    public void draw(float originX, float originY,
                     Paint paint, GraniteDevice device) {
        for (var subRun = mHead; subRun != null; subRun = subRun.mNext) {
            subRun.draw(originX, originY, paint, device);
        }
    }

    public boolean isEmpty() {
        return mHead == null;
    }

    @Contract(pure = true)
    public boolean canReuse(@NonNull Paint paint, @NonNull Matrixc positionMatrix,
                            float glyphRunListX, float glyphRunListY) {
        for (var subRun = mHead; subRun != null; subRun = subRun.mNext) {
            if (!subRun.canReuse(paint, positionMatrix, glyphRunListX, glyphRunListY)) {
                return false;
            }
        }
        return true;
    }

    public long getMemorySize() {
        long size = 16 + 8 + 8;
        for (var subRun = mHead; subRun != null; subRun = subRun.mNext) {
            size += subRun.getMemorySize();
        }
        return size;
    }

    void append(SubRun entry) {
        SubRun tail = mTail;
        mTail = entry;
        if (tail == null) {
            mHead = entry;
        } else {
            tail.mNext = entry;
        }
    }
}
