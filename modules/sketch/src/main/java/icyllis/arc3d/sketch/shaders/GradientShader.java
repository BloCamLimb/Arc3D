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

package icyllis.arc3d.sketch.shaders;

import icyllis.arc3d.core.*;
import icyllis.arc3d.fastutil.FloatArrayList;
import icyllis.arc3d.sketch.Matrix;
import icyllis.arc3d.sketch.Matrixc;
import icyllis.arc3d.sketch.Point;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.VisibleForTesting;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.BitSet;

/**
 * Base class for shaders that generate gradient colors. They can be represented
 * by a layout function, which generates one parameter for interpolation:
 * <pre>grad_layout(x,y) -> float</pre>
 * Such as linear gradient, radial gradient, angular gradient.
 */
public abstract sealed class GradientShader implements Shader
        permits LinearGradient, RadialGradient, AngularGradient {

    public static final float kDegenerateTolerance = 1F / (1 << 16);

    /**
     * Color interpolation method, is packed into an int.
     */
    public static final class Interpolation {

        // Interpolation color space.
        /**
         * Interpolate in the color space of the destination surface.
         */
        public static final byte kDestination_ColorSpace = 0;
        /**
         * Interpolate in the source color space: any RGB, CIE XYZ, CIE Lab, Oklab.
         */
        public static final byte kSource_ColorSpace = 1;
        /**
         * Interpolate in HSL color model. This requires the source color space
         * to be an RGB color space, not limited to sRGB.
         */
        public static final byte kHSL_ColorSpace = 2;
        /**
         * Interpolate in HWB color model. This requires the source color space
         * to be an RGB color space, not limited to sRGB.
         */
        public static final byte kHWB_ColorSpace = 3;
        /**
         * Interpolate in LCh/HCL color model. This requires the source color space
         * to be either CIE Lab or Oklab. And colors will be interpolated in
         * CIE LCh and OkLCh, respectively.
         */
        public static final byte kLCH_ColorSpace = 4;
        @ApiStatus.Internal
        public static final byte kLast_ColorSpace = kLCH_ColorSpace;
        @ApiStatus.Internal
        public static final int kColorSpaceCount = kLast_ColorSpace + 1;

        /**
         * Hue angles are interpolated to take the shorter of the two arcs between the
         * starting and ending hues.
         */
        public static final byte kShorter_HueMethod = 0;
        /**
         * Hue angles are interpolated to take the longer of the two arcs between the
         * starting and ending hues.
         */
        public static final byte kLonger_HueMethod = 1;
        /**
         * Hue angles are interpolated so that, as they progress from the first color to
         * the second, the angle is always increasing. If the angle increases to 360 it
         * is reset to zero, and then continues increasing.
         * <p>
         * Depending on the difference between the two angles, this will either look the
         * same as shorter or as longer. However, if one of the hue angles is being animated,
         * and the hue angle difference passes through 180 degrees, the interpolation will
         * not flip to the other arc.
         */
        public static final byte kIncreasing_HueMethod = 2;
        /**
         * Hue angles are interpolated so that, as they progress from the first color to
         * the second, the angle is always decreasing. If the angle decreases to 0 it
         * is reset to 360, and then continues decreasing.
         * <p>
         * Depending on the difference between the two angles, this will either look the
         * same as shorter or as longer. However, if one of the hue angles is being animated,
         * and the hue angle difference passes through 180 degrees, the interpolation will
         * not flip to the other arc.
         */
        public static final byte kDecreasing_HueMethod = 3;
        @ApiStatus.Internal
        public static final byte kLast_HueMethod = kDecreasing_HueMethod;
        @ApiStatus.Internal
        public static final int kHueMethodCount = kLast_HueMethod + 1;

        /**
         * Make a packed color interpolation method.
         * <p>
         * By default, gradients will interpolate their colors in unpremul space
         * and then premultiply each of the results. By setting <var>inPremul</var>
         * to true, the gradients will premultiply their colors first, and then
         * interpolate between them.
         *
         * @param inPremul   whether interpolate colors in premul space
         * @param colorSpace the interpolation color space
         * @param hueMethod  the hue interpolation method, for LCh, OkLCh, HSL, or HWB
         * @return a packed color interpolation method
         */
        public static int make(boolean inPremul,
                               byte colorSpace,
                               byte hueMethod) {
            assert colorSpace >= 0 && colorSpace <= kLast_ColorSpace;
            assert hueMethod >= 0 && hueMethod <= kLast_HueMethod;
            return (inPremul ? 1 : 0) | (colorSpace << 8) | (hueMethod << 16);
        }

        public static boolean isInPremul(int interpolation) {
            return (interpolation & 0x1) != 0;
        }

        public static byte getColorSpace(int interpolation) {
            return (byte) (interpolation >> 8);
        }

        public static byte getHueMethod(int interpolation) {
            return (byte) (interpolation >> 16);
        }
    }

    protected final @NonNull Matrix mPtsToUnit;
    protected final int mTileMode;

    private final float @NonNull [] mColors;
    private final float @Nullable [] mPositions;
    private final int mColorCount;
    private final @NonNull ColorSpace mColorSpace;
    private final int mInterpolation;
    final boolean mFirstStopIsImplicit;
    final boolean mLastStopIsImplicit;

    final boolean mColorsAreOpaque;

    private volatile PreparedData mPreparedData;

    protected GradientShader(float @NonNull[] inColors, @Nullable ColorSpace colorSpace,
                             float @Nullable[] inPositions, int inColorCount,
                             int tileMode, int interpolation,
                             @NonNull Matrix ptsToUnit) {
        ptsToUnit.getType(); // Precache so reads are threadsafe.
        mPtsToUnit = ptsToUnit;

        assert inColorCount > 1;

        mColorSpace = colorSpace != null ? colorSpace : ColorSpaces.SRGB;
        mInterpolation = interpolation;

        assert tileMode >= 0 && tileMode <= LAST_TILE_MODE;
        mTileMode = tileMode;

        /*  Note: we let the caller skip the first and/or last position.
            i.e. pos[0] = 0.3, pos[1] = 0.7
            In these cases, we insert entries to ensure that the final data
            will be bracketed by [0, 1].
            i.e. our_pos[0] = 0, our_pos[1] = 0.3, our_pos[2] = 0.7, our_pos[3] = 1

            Thus inColorCount (the caller's value, and colorCount (our value) may
            differ by up to 2. In the above example:
                inColorCount = 2
                colorCount = 4
         */
        int colorCount = inColorCount;

        boolean firstStopIsImplicit = false;
        boolean lastStopIsImplicit = false;

        // Check if we need to add in start and/or end position/colors
        if (inPositions != null) {
            firstStopIsImplicit = inPositions[0] > 0;
            lastStopIsImplicit = inPositions[inColorCount - 1] != 1;
            colorCount += (firstStopIsImplicit ? 1 : 0) + (lastStopIsImplicit ? 1 : 0);
        }

        float[] colors = new float[colorCount * 4];
        float[] positions = inPositions != null ? new float[colorCount] : null;

        {// Now copy over the colors, adding the duplicates at t=0 and t=1 as needed
            int colorIndex = 0;
            if (firstStopIsImplicit) {
                System.arraycopy(inColors, 0, colors, colorIndex, 4);
                colorIndex += 4;
            }
            System.arraycopy(inColors, 0, colors, colorIndex, inColorCount * 4);

            boolean colorsAreOpaque = true;
            for (int i = 0; i < inColorCount; i++) {
                colorsAreOpaque &= inColors[i * 4 + 3] == 1;
            }
            mColorsAreOpaque = colorsAreOpaque;

            if (lastStopIsImplicit) {
                colorIndex += inColorCount * 4;
                System.arraycopy(inColors, (inColorCount - 1) * 4, colors, colorIndex, 4);
            }
        }

        if (positions != null) {
            float prev = 0;
            int positionIndex = 0;
            positions[positionIndex++] = prev; // force the first pos to 0

            int startIndex = firstStopIsImplicit ? 0 : 1;
            int count = inColorCount + (lastStopIsImplicit ? 1 : 0);

            boolean uniformStops = true;
            final float uniformStep = inPositions[startIndex] - prev;
            for (int i = startIndex; i < count; i++) {
                // Pin the last value to 1.0, and make sure pos is monotonic.
                float curr = 1.0f;
                if (i != inColorCount) {
                    curr = MathUtil.pin(inPositions[i], prev, 1.0f);

                    if (curr == 1.0f && lastStopIsImplicit) {
                        lastStopIsImplicit = false;
                    }
                }

                uniformStops &= Math.abs(curr - prev - uniformStep) <= kDegenerateTolerance;

                positions[positionIndex++] = prev = curr;
            }

            if (uniformStops) {
                // If the stops are uniform, treat them as implicit.
                positions = null;
            } else {
                // Remove duplicate stops with more than two of the same stop,
                // keeping the leftmost and rightmost stop colors.
                // i.e.       0, 0, 0,   0.2, 0.2, 0.3, 0.3, 0.3, 1, 1
                // w/  clamp  0,    0,   0.2, 0.2, 0.3,      0.3, 1, 1
                // w/o clamp        0,   0.2, 0.2, 0.3,      0.3, 1
                int i = 0;
                int dedupedColorCount = 0;
                for (int j = 1; j <= colorCount; j++) {
                    // We can compare the current positions at i and j since once these fPosition
                    // values are overwritten, our i and j pointers will be past the overwritten values.
                    if (j == colorCount || positions[i] != positions[j]) {
                        boolean dupStop = j - i > 1;

                        // Ignore the leftmost stop (i) if it is a non-clamp tilemode with
                        // a duplicate stop on t = 0.
                        boolean ignoreLeftmost = dupStop && tileMode != TILE_MODE_CLAMP
                                && positions[i] == 0;
                        if (!ignoreLeftmost) {
                            positions[dedupedColorCount] = positions[i];
                            System.arraycopy(colors, i * 4, colors, dedupedColorCount * 4, 4);
                            dedupedColorCount++;
                        }

                        // Include the rightmost stop (j-1) only if the stop has a duplicate,
                        // ignoring the rightmost stop if it is a non-clamp tilemode with t = 1.
                        boolean ignoreRightmost = tileMode != TILE_MODE_CLAMP
                                && positions[j - 1] == 1;
                        if (dupStop && !ignoreRightmost) {
                            positions[dedupedColorCount] = positions[j - 1];
                            System.arraycopy(colors, (j - 1) * 4, colors, dedupedColorCount * 4, 4);
                            dedupedColorCount++;
                        }
                        i = j;
                    }
                }
                colorCount = dedupedColorCount;
            }
        }

        mColors = colors;
        mPositions = positions;
        mColorCount = colorCount;

        mFirstStopIsImplicit = firstStopIsImplicit;
        mLastStopIsImplicit = lastStopIsImplicit;
    }

    @Override
    public boolean isOpaque() {
        return mColorsAreOpaque && mTileMode != TILE_MODE_DECAL;
    }

    @VisibleForTesting
    public float @NonNull[] getColors() {
        return mColors;
    }

    @VisibleForTesting
    public float @Nullable[] getPositions() {
        return mPositions;
    }

    public float getPos(int i) {
        assert i < mColorCount;
        return mPositions != null ? mPositions[i] : (float) i / (mColorCount - 1);
    }

    @NonNull
    public ColorSpace getColorSpace() {
        return mColorSpace;
    }

    public int getColorCount() {
        return mColorCount;
    }

    public int getInterpolation() {
        return mInterpolation;
    }

    public int getTileMode() {
        return mTileMode;
    }

    @NonNull
    public Matrixc getGradientMatrix() {
        return mPtsToUnit;
    }

    public boolean colorsAreOpaque() {
        return mColorsAreOpaque;
    }

    @NonNull
    public PreparedData getPreparedData(@Nullable ColorSpace dstCS,
                                        int renderingIntent) {
        if (Interpolation.getColorSpace(mInterpolation) == Interpolation.kDestination_ColorSpace) {
            if (dstCS == null) {
                dstCS = ColorSpaces.SRGB;
            }
            if (!mColorSpace.equals(dstCS)) {
                // this can't be cached because target space is changing
                return new PreparedData(this, dstCS, renderingIntent);
            }
        }
        PreparedData preparedData = mPreparedData;
        if (preparedData != null) {
            return preparedData;
        }
        synchronized (this) {
            preparedData = mPreparedData;
            if (preparedData == null) {
                mPreparedData = preparedData = new PreparedData(this,
                        dstCS, renderingIntent); // <- ignored
            }
        }
        return preparedData;
    }

    protected static boolean checkGradient(float[] colors,
                                           float[] positions,
                                           int colorCount,
                                           int tileMode) {
        return colors != null && colorCount >= 1 &&
                colors.length >= (colorCount * 4) &&
                (positions == null || positions.length >= colorCount) &&
                tileMode >= 0 && tileMode <= LAST_TILE_MODE;
    }

    @Nullable
    @SharedPtr
    protected static Shader makeDegenerateGradient(float[] colors,
                                                   @Nullable ColorSpace colorSpace,
                                                   float[] positions,
                                                   int colorCount,
                                                   int tileMode) {
        switch (tileMode) {
            case TILE_MODE_REPEAT, TILE_MODE_MIRROR -> {
                // repeat and mirror are treated the same: the border colors are never visible,
                // but approximate the final color as infinite repetitions of the colors, so
                // it can be represented as the average color of the gradient.
                //TODO
                return EmptyShader.INSTANCE;
            }
            case TILE_MODE_CLAMP -> {
                // Depending on how the gradient shape degenerates, there may be a more specialized
                // fallback representation for the factories to use, but this is a reasonable default.
                int i = (colorCount - 1) * 4;
                return ColorShader.make(colors[i], colors[i + 1], colors[i + 2], colors[i + 3], colorSpace);
            }
            case TILE_MODE_DECAL -> {
                // normally this would reject the area outside of the interpolation region, so since
                // inside region is empty when the radii are equal, the entire draw region is empty
                return EmptyShader.INSTANCE;
            }
        }
        return null;
    }

    public static void rgb_to_hsl(float[] colors, int colorCount,
                                  BitSet hueIsPowerless) {
        for (int i = 0; i < colorCount; i++) {
            float r = colors[i * 4], g = colors[i * 4 + 1], b = colors[i * 4 + 2];
            float max = Math.max(r, Math.max(g, b));
            float min = Math.min(r, Math.min(g, b));
            float hue = 0, sat = 0, light = (max + min) / 2;
            float delta = max - min;

            if (delta != 0) {
                sat = (light == 0 || light == 1) ? 0 : (max - light) / Math.min(light, 1 - light);
                if (max == r) {
                    hue = (g - b) / delta + (g < b ? 6 : 0);
                } else if (max == g) {
                    hue = (b - r) / delta + 2;
                } else { // max == blue
                    hue = (r - g) / delta + 4;
                }

                hue *= 60;
            }
            if (sat == 0) {
                hueIsPowerless.set(i);
            }
            colors[i * 4] = hue;
            colors[i * 4 + 1] = sat * 100;
            colors[i * 4 + 2] = light * 100;
        }
    }

    public static void rgb_to_hwb(float[] colors, int colorCount,
                                  BitSet hueIsPowerless) {
        for (int i = 0; i < colorCount; i++) {
            float r = colors[i * 4], g = colors[i * 4 + 1], b = colors[i * 4 + 2];
            float max = Math.max(r, Math.max(g, b));
            float min = Math.min(r, Math.min(g, b));
            float hue = 0, sat = 0, light = (max + min) / 2;
            float delta = max - min;

            if (delta != 0) {
                sat = (light == 0 || light == 1) ? 0 : (max - light) / Math.min(light, 1 - light);
                if (max == r) {
                    hue = (g - b) / delta + (g < b ? 6 : 0);
                } else if (max == g) {
                    hue = (b - r) / delta + 2;
                } else { // max == blue
                    hue = (r - g) / delta + 4;
                }

                hue *= 60;
            }
            if (sat == 0) {
                hueIsPowerless.set(i);
            }
            colors[i * 4] = hue;
            colors[i * 4 + 1] = min * 100;
            colors[i * 4 + 2] = (1 - max) * 100;
        }
    }

    public static void lab_to_hcl(float[] colors, int colorCount,
                                  BitSet hueIsPowerless, float powerlessLimit) {
        for (int i = 0; i < colorCount; i++) {
            float hue = (float) Math.toDegrees(Math.atan2(colors[i * 4 + 2], colors[i * 4 + 1]));
            float chroma = Point.length(colors[i * 4 + 1], colors[i * 4 + 2]);
            if (chroma <= powerlessLimit) {
                hueIsPowerless.set(i);
            }
            colors[i * 4 + 2] = colors[i * 4];
            colors[i * 4 + 1] = chroma;
            colors[i * 4] = hue >= 0 ? hue : hue + 360;
        }
    }

    @ApiStatus.Internal
    public static final class PreparedData {

        // only first 'count' entries are meaningful
        public int mColorCount;
        @Size(multiple = 4)
        public float @NonNull[] mColors;
        // unmodifiable view
        public float @Nullable[] mPositions; // unmodifiable view, COW ARRAY for constructor
        @NonNull
        public ColorSpace mIntermediateColorSpace;

        public PreparedData(@NonNull GradientShader shader,
                            @Nullable ColorSpace dstCS,
                            int renderingIntent) {
            int colorCount = shader.mColorCount;
            mColorCount = colorCount;
            var interpolation = shader.mInterpolation;
            var cs = Interpolation.getColorSpace(interpolation);
            boolean isPolarColorSpace = switch (cs) {
                case Interpolation.kHSL_ColorSpace,
                     Interpolation.kHWB_ColorSpace,
                     Interpolation.kLCH_ColorSpace -> true;
                default -> false;
            };

            // 0) Copy the shader's position pointer. Certain interpolation modes might force us to add
            //    new stops, in which case we'll allocate & edit the positions.
            mPositions = shader.mPositions;

            // 1) Determine the color space of our intermediate colors.
            mIntermediateColorSpace = cs == Interpolation.kDestination_ColorSpace
                    // keep consistent with FragmentHelpers when dstCS is null
                    ? dstCS != null ? dstCS : ColorSpaces.SRGB
                    : shader.mColorSpace;

            // 2) Convert all colors to the intermediate color space
            if (shader.mColorSpace.equals(mIntermediateColorSpace)) {
                mColors = Arrays.copyOf(shader.mColors, colorCount * 4);
            } else {
                mColors = new float[colorCount * 4];
                final float[] col = new float[4];
                var transform = new ColorTransform(shader.mColorSpace, mIntermediateColorSpace, renderingIntent);
                for (int i = 0; i < colorCount; i++) {
                    System.arraycopy(shader.mColors, i * 4, col, 0, 4);
                    System.arraycopy(transform.transform(col), 0, mColors, i * 4, 4);
                }
            }

            // 3) Transform to the interpolation color space (if it's special)
            BitSet hueIsPowerless = null;
            switch (cs) {
                case Interpolation.kHSL_ColorSpace -> {
                    hueIsPowerless = new BitSet(colorCount);
                    rgb_to_hsl(mColors, colorCount, hueIsPowerless);
                }
                case Interpolation.kHWB_ColorSpace -> {
                    hueIsPowerless = new BitSet(colorCount);
                    rgb_to_hwb(mColors, colorCount, hueIsPowerless);
                }
                case Interpolation.kLCH_ColorSpace -> {
                    // The color space is technically (Ok)LCh, but we produce HCL, so that all polar spaces have hue in
                    // the first component. This simplifies the hue handling for HueMethod and premul/unpremul.
                    hueIsPowerless = new BitSet(colorCount);
                    float powerlessLimit;
                    if (shader.mColorSpace instanceof LabColorSpace) {
                        powerlessLimit = 1e-2f;
                    } else {
                        // oklab
                        powerlessLimit = 1e-6f;
                    }
                    lab_to_hcl(mColors, colorCount, hueIsPowerless, powerlessLimit);
                }
            }

            if (isPolarColorSpace && !hueIsPowerless.isEmpty()) {
                FloatArrayList newColors = new FloatArrayList();
                FloatArrayList newPositions = new FloatArrayList();

                for (int i = 0; i < colorCount; i++) {
                    float curPos = shader.getPos(i);

                    if (!hueIsPowerless.get(i)) {
                        newColors.addElements(newColors.size(), mColors, i * 4, 4);
                        newPositions.add(curPos);
                        continue;
                    }

                    // In each case, we might be copying a powerless (invalid) hue from the neighbor, but
                    // that should be fine, as it will match that neighbor perfectly, and any hue is ok.
                    if (i != 0) {
                        newPositions.add(curPos);
                        newColors.add(mColors[(i - 1) * 4]); // prev hue
                        newColors.add(mColors[i * 4 + 1]);
                        newColors.add(mColors[i * 4 + 2]);
                        newColors.add(mColors[i * 4 + 3]);
                    }
                    if (i != colorCount - 1) {
                        newPositions.add(curPos);
                        newColors.add(mColors[(i + 1) * 4]); // next hue
                        newColors.add(mColors[i * 4 + 1]);
                        newColors.add(mColors[i * 4 + 2]);
                        newColors.add(mColors[i * 4 + 3]);
                    }
                }

                mColors = newColors.elements();
                mPositions = newPositions.elements();
                assert newColors.size() / 4 == newPositions.size();
                colorCount = newPositions.size();
                mColorCount = colorCount;
            }

            // 4) For polar colors, adjust hue values to respect the hue method. We're using a trick here...
            //    The specification looks at adjacent colors, and adjusts one or the other. Because we store
            //    the stops in uniforms (and our backend conversions normalize the hue angle), we can
            //    instead always apply the adjustment to the *second* color. That lets us keep a running
            //    total, and do a single pass across all the colors to respect the requested hue method,
            //    without needing to do any extra work per-pixel.
            if (isPolarColorSpace) {
                float delta = 0;
                for (int i = 0; i < colorCount - 1; ++i) {
                    final float h1 = mColors[i * 4];
                    final int h2 = (i + 1) * 4;
                    mColors[h2] += delta;
                    switch (Interpolation.getHueMethod(interpolation)) {
                        case Interpolation.kShorter_HueMethod:
                            if (mColors[h2] - h1 > 180) {
                                mColors[h2] -= 360;  // i.e. h1 += 360
                                delta -= 360;
                            } else if (mColors[h2] - h1 < -180) {
                                mColors[h2] += 360;
                                delta += 360;
                            }
                            break;
                        case Interpolation.kLonger_HueMethod:
                            if ((i == 0 && shader.mFirstStopIsImplicit) ||
                                    (i == colorCount - 2 && shader.mLastStopIsImplicit)) {
                                // Do nothing. We don't want to introduce a full revolution for these stops
                                // Full rationale at skbug.com/13941
                            } else if (0 < mColors[h2] - h1 && mColors[h2] - h1 < 180) {
                                mColors[h2] -= 360;  // i.e. h1 += 360
                                delta -= 360;
                            } else if (-180 < mColors[h2] - h1 && mColors[h2] - h1 <= 0) {
                                mColors[h2] += 360;
                                delta += 360;
                            }
                            break;
                        case Interpolation.kIncreasing_HueMethod:
                            if (mColors[h2] < h1) {
                                mColors[h2] += 360;
                                delta += 360;
                            }
                            break;
                        case Interpolation.kDecreasing_HueMethod:
                            if (h1 < mColors[h2]) {
                                mColors[h2] -= 360;  // i.e. h1 += 360;
                                delta -= 360;
                            }
                            break;
                    }
                }
            }

            // 5) Apply premultiplication
            if (Interpolation.isInPremul(interpolation)) {
                if (isPolarColorSpace) {
                    for (int i = 0; i < colorCount; i++) {
                        // hue (R channel) is not premultiplied
                        float a = mColors[i * 4 + 3];
                        mColors[i * 4 + 1] *= a;
                        mColors[i * 4 + 2] *= a;
                    }
                } else {
                    for (int i = 0; i < colorCount; i++) {
                        float a = mColors[i * 4 + 3];
                        mColors[i * 4] *= a;
                        mColors[i * 4 + 1] *= a;
                        mColors[i * 4 + 2] *= a;
                    }
                }
            }
        }
    }
}
