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

package icyllis.arc3d.sketch.test;

import icyllis.arc3d.core.ColorInt;
import icyllis.arc3d.core.MathUtil;
import icyllis.arc3d.sketch.BlendMode;
import icyllis.arc3d.core.Color;
import org.jspecify.annotations.NonNull;

import java.util.Arrays;

public class TestBlendMode {

    // blend results (RGB) from Adobe Photoshop
    // layer2 (src) ( 33, 150, 243)  opacity 80%   %mode
    // layer1 (dst) (233,  30,  99)  opacity 100%  normal (src_over)
    public static final int[] PHOTOSHOP_RESULTS = getPhotoshopResults();

    private static int[] getPhotoshopResults() {
        var m = new int[BlendMode.COUNT];
        Arrays.fill(m, -1);
        m[BlendMode.SRC_OVER.ordinal()] = 0x497ed6; // normal src_over
        m[BlendMode.DARKEN.ordinal()] = 0x491e63;
        m[BlendMode.MULTIPLY.ordinal()] = 0x47145f;
        m[BlendMode.COLOR_BURN.ordinal()] = 0x73065d;
        m[BlendMode.LINEAR_BURN.ordinal()] = 0x370659;
        m[BlendMode.DARKER_COLOR.ordinal()] = 0xe91e63;
        m[BlendMode.LIGHTEN.ordinal()] = 0xe97ed6;
        m[BlendMode.SCREEN.ordinal()] = 0xeb88da;
        m[BlendMode.COLOR_DODGE.ordinal()] = 0xfb40e0;
        m[BlendMode.LINEAR_DODGE.ordinal()] = 0xfb96e0;
        m[BlendMode.LIGHTER_COLOR.ordinal()] = 0x497ed6;
        m[BlendMode.OVERLAY.ordinal()] = 0xdc22ab;
        m[BlendMode.SOFT_LIGHT.ordinal()] = 0xdd258e;
        m[BlendMode.HARD_LIGHT.ordinal()] = 0x5f3dd4;
        m[BlendMode.VIVID_LIGHT.ordinal()] = 0xb723e0;
        m[BlendMode.LINEAR_LIGHT.ordinal()] = 0x5141e0;
        m[BlendMode.PIN_LIGHT.ordinal()] = 0x6329cd;
        m[BlendMode.HARD_MIX.ordinal()] = 0xfb06e0;
        m[BlendMode.DIFFERENCE.ordinal()] = 0xcf6687;
        m[BlendMode.EXCLUSION.ordinal()] = 0xd3798f;
        m[BlendMode.SUBTRACT.ordinal()] = 0xcf0614;
        m[BlendMode.DIVIDE.ordinal()] = 0xfb2f67;
        m[BlendMode.HUE.ordinal()] = 0x3668bd;
        m[BlendMode.SATURATION.ordinal()] = 0xec1c62;
        m[BlendMode.COLOR.ordinal()] = 0x3368c1;
        m[BlendMode.LUMINOSITY.ordinal()] = 0xfb3779;
        return m;
    }

    public static void main(String[] args) {
        int src = Color.argb(204, 33, 150, 243);
        int dst = Color.argb(255, 233, 30, 99);
        int i = 0;
        for (; i < BlendMode.COUNT; i++) {
            testBlend(BlendMode.modeAt(i), src, dst);
        }
        System.out.println(i);
        checkBlend();
    }

    public static void checkBlend() {
        int src = Color.argb(0, 210, 200, 150);
        int dst = Color.argb(233, 233, 30, 99);
        for (int i = 0; i < BlendMode.COUNT; i++) {
            var modeA = BlendMode.modeAt(i);
            int resultA = blend(modeA, src, dst);
            if (resultA == dst) {
                System.out.println(modeA);
            }
        }
    }

    public static void testBlend(BlendMode mode, int src, int dst) {
        int result = blend(mode, src, dst);
        int a = Color.alpha(result);
        int Ra = Color.red(result), Ga = Color.green(result), Ba = Color.blue(result);
        System.out.printf("AG %s (%d, %d, %d, %d)\n", mode,
                a, Ra, Ga, Ba);
        result = PHOTOSHOP_RESULTS[mode.ordinal()];
        if (result != -1) {
            assert a == 255;
            int Rb = Color.red(result), Gb = Color.green(result), Bb = Color.blue(result);
            // Photoshop has errors
            if (Math.abs(Ra - Rb) > 1 || Math.abs(Ga - Gb) > 1 || Math.abs(Ba - Bb) > 1) {
                System.err.printf("PS %s mismatch (%d, %d, %d)\n", mode,
                        Rb, Gb, Bb);
            } else {
                System.out.printf("PS %s (%d, %d, %d, %d)\n", mode,
                        a, Rb, Gb, Bb);
            }
        }
    }

    /**
     * Blends the two colors using premultiplied alpha on CPU side. This is to simulate
     * the color blending on GPU side, but this is only used for color filtering (tinting).
     * Do NOT premultiply the src and dst colors with alpha on CPU side. The returned
     * color is un-premultiplied by alpha. This method will not lose precision,
     * color components are still 8-bit.
     *
     * @param src  the source color (straight) to be blended into the destination color
     * @param dst  the destination color (straight) on which the source color is to be blended
     * @return the color (straight) resulting from the color blending
     */
    @ColorInt
    public static int blend(BlendMode mode, @ColorInt int src, @ColorInt int dst) {
        switch (mode) {
            case CLEAR -> {
                return Color.TRANSPARENT;
            }
            case SRC -> {
                return src;
            }
            case DST -> {
                return dst;
            }
        }
        float[] src4 = load_and_premul(src);
        float[] dst4 = load_and_premul(dst);
        mode.apply(src4, dst4, dst4);
        float a = MathUtil.clamp(dst4[3], 0, 1);
        int result = (int) (a * 255.0f + 0.5f) << 24;
        if (result == 0) {
            return Color.TRANSPARENT;
        }
        // unpremul and store
        a = 255.0f / a;
        for (int i = 0; i < 3; i++) {
            result |= (int) MathUtil.clamp(dst4[2 - i] * a + 0.5f, 0, 255) << (i << 3);
        }
        return result;
    }

    public static float @NonNull [] load_and_premul(int col) {
        float[] col4 = new float[4];
        float a = (col4[3] = (col >>> 24) * (1 / 255.0f)) * (1 / 255.0f);
        col4[0] = ((col >> 16) & 0xFF) * a;
        col4[1] = ((col >> 8) & 0xFF) * a;
        col4[2] = (col & 0xFF) * a;
        return col4;
    }
}
