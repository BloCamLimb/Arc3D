/*
 * This file is part of Arc3D.
 *
 * Copyright (C) 2026 BloCamLimb <pocamelards@gmail.com>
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

package icyllis.arc3d.granite.geom;

import icyllis.arc3d.core.ColorInfo;
import icyllis.arc3d.core.ImageGenerator;
import icyllis.arc3d.core.ImageInfo;
import icyllis.arc3d.core.Pixmap;
import icyllis.arc3d.core.RawPtr;
import icyllis.arc3d.core.SharedPtr;
import icyllis.arc3d.engine.IUniqueKey;
import icyllis.arc3d.engine.ImageProxy;
import icyllis.arc3d.granite.RecordingContext;
import icyllis.arc3d.granite.TextureUtils;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

// modified from Skia
public class GaussianCdfGenerator implements ImageGenerator, IUniqueKey {

    public static final GaussianCdfGenerator INSTANCE = new GaussianCdfGenerator();

    /*
     * This file incorporates work covered by the following copyright and
     * permission notice:
     *
     *   Copyright 2026 Google LLC
     *
     *   Redistribution and use in source and binary forms, with or without
     *   modification, are permitted provided that the following conditions are
     *   met:
     *
     *     * Redistributions of source code must retain the above copyright
     *       notice, this list of conditions and the following disclaimer.
     *
     *     * Redistributions in binary form must reproduce the above copyright
     *       notice, this list of conditions and the following disclaimer in
     *       the documentation and/or other materials provided with the
     *       distribution.
     *
     *     * Neither the name of the copyright holder nor the names of its
     *       contributors may be used to endorse or promote products derived
     *       from this software without specific prior written permission.
     *
     *   THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
     *   "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
     *   LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
     *   A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
     *   OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
     *   SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
     *   LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
     *   DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
     *   THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
     *   (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
     *   OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
     */

    public static final int kCdfLutHeight = 32;
    public static final float kCdfLutRange = 4.f;

    public static float texel_u(int i, int width) {
        return -kCdfLutRange + 2.0f * kCdfLutRange * (i + 0.5f) / width;
    }

    // Abramowitz and Stegun 7.1.26
    // |error| < 1.5e−7
    public static double erf(double x) {
        if (Math.abs(x) < 1e-8) return 2.0 / Math.sqrt(Math.PI) * x;

        final double ax = Math.abs(x);
        final double t = 1.0 / (1.0 + 0.3275911 * ax);
        final double y = ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t
                - 0.284496736) * t + 0.254829592) * t;

        return Math.copySign(1.0 - y * Math.exp(-ax * ax), x);
    }

    // Returns e^-z * I1(z), the exponentially scaled modified Bessel function of the first kind of
    // order one, for z >= 0. This comes from "Handbook of Mathematical Functions" by Abramowitz and
    // Stegun in chapters 9.8.3 and 9.8.4, |error| < 2.2e-7.
    public static double scaled_bessel_i1(double z) {
        assert (z >= 0.0);
        if (z < 3.75) {
            final double y = (z / 3.75) * (z / 3.75);
            return Math.exp(-z) * z *
                    (0.5 + y * (0.87890594 + y * (0.51498869 + y * (0.15084934 +
                            y * (0.02658733 + y * (0.00301532 + y * 0.00032411))))));
        }
        final double y = 3.75 / z;
        final double p = 0.02282967 + y * (-0.02895312 + y * (0.01787654 - y * 0.00420059));
        return (0.39894228 + y * (-0.03988024 + y * (-0.00362018 + y * (0.00163801 +
                y * (-0.01031555 + y * p))))) / Math.sqrt(z);
    }

    public static double neg_dPdt(double r, double s) {
        return r * Math.exp(-0.5 * (s - r) * (s - r)) * scaled_bessel_i1(r * s);
    }

    // Fills `row` (width texels) with the normalized radial profile of a circle of radius `r`,
    // in units of sigma, convolved with a Gaussian. Texel i maps to the signed distance to the edge
    // u = (r - t) / sqrt(2), so t = r - sqrt(2) * u is the distance to the circle's center. sqrt(2)
    // comes from when we sample in the fragment shader, dividing our u sqrt(2) * sigma. Texels
    // with u > r / sqrt(2) would be "past" the center and are only reached by linear filtering.
    // The profile is unnecesary past the center since we rely on distance to the center, so they are
    // clamped to the center's coverage.
    //
    // The coverage at distance t from the center is the CDF of the Rice distribution,
    // P(t) = 1 - Q1(t, r) where Q1 is the Marcum Q-function. It has no closed form, but
    //     P(0)  = 1 - e^(-r^2 / 2)
    //     dP/dt = -r * e^(-(t^2 + r^2) / 2) * I1(r * t)
    //           = -r * e^(-(t - r)^2 / 2) * e^(-rt) * I1(r * t)
    // so the row is computed by integrating dP/dt outward from the center. Each value is normalized by
    // P(0) so that every row uses the full 8 bits, even when the blurred circle's peak coverage is
    // tiny (sigma >> r). The shader scales the normalized value back by P(0).
    public static void fill_circle_profile_row(double r, Pixmap dst, int row, float[] tmp) {
        final double sqrt2 = Math.sqrt(2.0);
        final double centerCoverage = -Math.expm1(-0.5 * r * r); // P(0)

        // Walking from the last texel to the first (center of the circle outwards), so a
        // single pass accumulates the coverage lost so far until we get the peak coverage, P(0).
        // dP/dt is negligible more than 12 sigma inside the circle's edge, so start there.
        // We integrate outwards from the center to ensure any small accumulated error results in the
        // tail of the blur instead of the center, where coverage is already very low.
        double s = Math.max(0.0, r - 12.0);
        double neg_dPdt_at_s = neg_dPdt(r, s);
        double integral = 0.0;
        final int width = dst.getWidth();
        for (int i = width - 1; i >= 0; i--) {
            final double t = Math.max(0.0, r - sqrt2 * texel_u(i, width));
            if (t > s) {
                // Composite Simpson's rule with an even number of steps no larger than 1/32 sigma,
                // approximating the integral from s to t.
                final int n = 2 * Math.max(1, (int) (Math.ceil((t - s) * 16.0)));
                final double h = (t - s) / n;
                final double neg_dPdt_at_t = neg_dPdt(r, t);
                double sum = neg_dPdt_at_s + neg_dPdt_at_t;
                for (int k = 1; k < n; k++) {
                    sum += ((k & 1) != 0 ? 4.0 : 2.0) * neg_dPdt(r, s + k * h);
                }
                integral += sum * h / 3.0;
                s = t;
                neg_dPdt_at_s = neg_dPdt_at_t;
            }
            final float normalizedCoverage = (float) ((centerCoverage - integral) / centerCoverage);
            tmp[0] = normalizedCoverage;
            dst.setRawPixel(i, row, tmp);
        }
    }

    private final ImageInfo mInfo;

    public GaussianCdfGenerator() {
        mInfo = ImageInfo.make(
                256, kCdfLutHeight,
                ColorInfo.CT_R_F16, ColorInfo.AT_OPAQUE,
                null
        );
    }

    @Override
    public @NonNull ImageInfo getInfo() {
        return mInfo;
    }

    @Override
    public boolean getPixels(@NonNull Pixmap dstPixels) {
        final int width = dstPixels.getWidth();
        final int height = dstPixels.getHeight();
        if (height != kCdfLutHeight || width % 2 != 0) {
            return false;
        }

        final float[] col = new float[4];
        // For row 0, we have the gaussian CDF of a straight edge (half-plane) for x in
        // [-kRange, kRange], sampled with a half pixel offset. This is used by rects and rrects, and
        // for circles can be considered the case where radius is very large as taking the limit of
        // radius -> inf then sigma/radius = 0.
        final int halfPlaneRow = 0;
        for (int i = 0; i < width; i++) {
            final float cdf = (float) (0.5 + 0.5 * erf(texel_u(i, width)));
            col[0] = cdf;
            dstPixels.setRawPixel(i, halfPlaneRow, col);
        }

        // Rows [1, height - 2]: blurred circles where row j corresponds to
        // w = sigma / (sigma + radius) = j / (height - 1), i.e. radius / sigma = (1 - w) / w. This
        // spaces the rows linearly in sigma / radius near the half-plane limit and linearly in
        // radius / sigma near the point limit, where the profiles vary the most.
        for (int j = 1; j < height - 1; j++) {
            final double w = (double) j / (height - 1);
            fill_circle_profile_row((1.0 - w) / w, dstPixels, j, col);
        }

        // For the last row, we have the case where the sigma is much larger than the radius, then we
        // can simplify the blur profile by treating it as a blur from a point. So we can treat each
        // u value as the gaussian weight based off of the distance to the center of the circle.
        final int pointRow = height - 1;
        for (int i = 0; i < width; i++) {
            final float u = texel_u(i, width);
            col[0] = (float) Math.exp(-u * u);
            dstPixels.setRawPixel(i, pointRow, col);
        }

        return true;
    }

    @Override
    public void close() {
    }

    @Override
    public IUniqueKey copy() {
        return this;
    }

    @Override
    public String toString() {
        return "GaussianCdfLut";
    }

    @Nullable
    @SharedPtr
    public static ImageProxy makeLutTexture(@NonNull @RawPtr RecordingContext recCtx) {
        var cache = recCtx.getResourceProvider().getImageProxyCache();
        return cache.findOrCreateCachedProxy(
                INSTANCE,
                label -> {
                    var view = TextureUtils.makeGeneratorProxyView(recCtx, INSTANCE, true, label);
                    if (view != null) {
                        return view.getProxy(); // detach
                    }
                    return null;
                },
                null
        );
    }
}
