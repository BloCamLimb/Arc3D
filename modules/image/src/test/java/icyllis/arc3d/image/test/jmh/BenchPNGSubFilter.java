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

package icyllis.arc3d.image.test.jmh;

import jdk.incubator.vector.ByteVector;
import jdk.incubator.vector.VectorShuffle;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.openjdk.jmh.annotations.*;

import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;
import java.util.concurrent.ThreadLocalRandom;

@Fork(1)
@Threads(2)
@Warmup(iterations = 2, time = 1)
@Measurement(iterations = 5, time = 1)
@State(Scope.Thread)
public class BenchPNGSubFilter {

    //Benchmark                                    (bpp)   Mode  Cnt        Score       Error  Units
    //BenchPNGSubFilter.decodeSub_Java                 1  thrpt    5   116727.233 ±  1617.900  ops/s
    //BenchPNGSubFilter.decodeSub_Java                 2  thrpt    5   233541.683 ±  5000.535  ops/s
    //BenchPNGSubFilter.decodeSub_Java                 3  thrpt    5   350469.712 ±  4411.007  ops/s
    //BenchPNGSubFilter.decodeSub_Unsafe               1  thrpt    5   117169.480 ±   837.758  ops/s
    //BenchPNGSubFilter.decodeSub_Unsafe               2  thrpt    5   233177.928 ±  3208.741  ops/s
    //BenchPNGSubFilter.decodeSub_Unsafe               3  thrpt    5   346712.702 ±  6879.650  ops/s
    //BenchPNGSubFilter.decodeSub_UnsafeUnroll         1  thrpt    5   378146.451 ±  4476.404  ops/s
    //BenchPNGSubFilter.decodeSub_UnsafeUnroll         2  thrpt    5   664584.962 ± 12219.072  ops/s
    //BenchPNGSubFilter.decodeSub_UnsafeUnroll         3  thrpt    5   789518.077 ± 40502.206  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128            1  thrpt    5   868672.008 ± 20017.409  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128            2  thrpt    5  1047679.330 ± 67249.492  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128            3  thrpt    5  1029919.970 ± 38354.465  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128Native      1  thrpt    5   958648.456 ±  7506.696  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128Native      2  thrpt    5  1178013.065 ± 12800.562  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128Native      3  thrpt    5  1178039.282 ±  9258.495  ops/s

    // BPP = 4
    //Benchmark                                     Mode  Cnt        Score       Error  Units
    //BenchPNGSubFilter.decodeSub_Java             thrpt    5   466762.280 ±  3822.984  ops/s
    //BenchPNGSubFilter.decodeSub_Unsafe           thrpt    5   452081.921 ± 21937.980  ops/s
    //BenchPNGSubFilter.decodeSub_UnsafeUnroll     thrpt    5   886885.973 ± 84262.965  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128        thrpt    5  1262773.821 ± 61210.817  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128Native  thrpt    5  1567963.681 ± 29957.583  ops/s
    //BenchPNGSubFilter.decodeSub_Vector64         thrpt    5  1002577.366 ± 97494.894  ops/s

    // BPP = 6
    //Benchmark                                     Mode  Cnt        Score       Error  Units
    //BenchPNGSubFilter.decodeSub_Java             thrpt    5   605384.923 ± 48665.097  ops/s
    //BenchPNGSubFilter.decodeSub_Unsafe           thrpt    5   608175.720 ± 26063.367  ops/s
    //BenchPNGSubFilter.decodeSub_UnsafeUnroll     thrpt    5   899678.254 ± 71974.465  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128        thrpt    5  1263571.185 ± 39671.626  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128Native  thrpt    5  1552362.233 ± 36120.221  ops/s

    // BPP = 8
    //Benchmark                                     Mode  Cnt        Score        Error  Units
    //BenchPNGSubFilter.decodeSub_Java             thrpt    5   624354.535 ±  27672.973  ops/s
    //BenchPNGSubFilter.decodeSub_Unsafe           thrpt    5   706183.365 ±  87149.095  ops/s
    //BenchPNGSubFilter.decodeSub_UnsafeUnroll     thrpt    5   889142.409 ±  76552.450  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128        thrpt    5  1743244.859 ± 307794.259  ops/s
    //BenchPNGSubFilter.decodeSub_Vector128Native  thrpt    5  2280890.509 ±  31170.022  ops/s

    public byte[] row;
    public long rowNative;
    //@Param({"1", "2", "3", "4", "6", "8"})
    public int bpp;

    @Setup
    public void setup() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        row = new byte[6144];
        for (int i = 0; i < row.length; i++) {
            row[i] = (byte) r.nextInt(256);
        }
        bpp = 8;
        rowNative = MemoryUtil.nmemAlignedAllocChecked(64, row.length);
        MemoryUtil.memCopy(row, rowNative);
    }

    @TearDown
    public void tearDown() {
        row = null;
        MemoryUtil.nmemAlignedFree(rowNative);
    }

    //@Benchmark
    public void decodeSub_Java() {
        int bpp = this.bpp;
        byte[] curr = row;
        int count = row.length;

        for (int i = bpp; i < count; i++) {
            curr[i] = (byte) ((curr[i] & 0xFF) + (curr[i - bpp] & 0xFF));
        }
    }

    static final VectorShuffle<Byte> BROADCAST_HIGH =
            VectorShuffle.fromValues(ByteVector.SPECIES_64, 4,5,6,7, 4,5,6,7);

    //@Benchmark
    public void decodeSub_Vector64() {
        int bpp = this.bpp;
        byte[] curr = row;
        int count = row.length;

        if (bpp == 4) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_64);
            for (int i = 0; i < count; i += 8) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_64, curr, i);
                v = v.add(v.unslice(4));
                v = v.add(carry);
                carry = v.rearrange(BROADCAST_HIGH);
                v.intoArray(curr, i);
            }
        } else {
            for (int i = bpp; i < count; i++) {
                curr[i] = (byte) ((curr[i] & 0xFF) + (curr[i - bpp] & 0xFF));
            }
        }
    }

    @Benchmark
    public void decodeSub_Vector128() {
        int bpp = this.bpp;
        byte[] curr = row;
        int count = row.length;

        if (bpp == 4) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (int i = 0; i < count; i += 16) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_128, curr, i);

                v = v.add(carry);
                v = v.add(v.unslice(4));
                v = v.add(v.unslice(8));

                carry = v.slice(12);
                v.intoArray(curr, i);
            }
        } else if (bpp == 3) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (int i = 0; i < count; i += 16) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_128, curr, i);

                v = v.add(carry);
                v = v.add(v.unslice(3));
                v = v.add(v.unslice(6));
                v = v.add(v.unslice(12));

                carry = v.slice(13);
                v.intoArray(curr, i);
            }
        } else if (bpp == 2) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (int i = 0; i < count; i += 16) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_128, curr, i);

                v = v.add(carry);
                v = v.add(v.unslice(2));
                v = v.add(v.unslice(4));
                v = v.add(v.unslice(8));

                carry = v.slice(14);
                v.intoArray(curr, i);
            }
        } else if (bpp == 1) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (int i = 0; i < count; i += 16) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_128, curr, i);

                v = v.add(carry);
                v = v.add(v.unslice(1));
                v = v.add(v.unslice(2));
                v = v.add(v.unslice(4));
                v = v.add(v.unslice(8));

                carry = v.slice(15);
                v.intoArray(curr, i);
            }
        } else if (bpp == 6) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (int i = 0; i < count; i += 16) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_128, curr, i);

                v = v.add(carry);
                v = v.add(v.unslice(6));
                v = v.add(v.unslice(12));

                carry = v.slice(10);
                v.intoArray(curr, i);
            }
        } else if (bpp == 8) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (int i = 0; i < count; i += 16) {
                ByteVector v = ByteVector.fromArray(ByteVector.SPECIES_128, curr, i);

                v = v.add(carry);
                v = v.add(v.unslice(8));

                carry = v.slice(8);
                v.intoArray(curr, i);
            }
        }
    }

    private static final MemorySegment VIRTUAL_MEMORY = MemorySegment.ofAddress(0).reinterpret(Long.MAX_VALUE);

    @Benchmark
    public void decodeSub_Vector128Native() {
        int bpp = this.bpp;
        long curr = rowNative;
        long count = rowNative + row.length;

        if (bpp == 4) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (long i = curr; i < count; i += 16) {
                ByteVector v = ByteVector.fromMemorySegment(ByteVector.SPECIES_128, VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());

                v = v.add(carry);
                v = v.add(v.unslice(4));
                v = v.add(v.unslice(8));

                carry = v.slice(12);
                v.intoMemorySegment(VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());
            }
        } else if (bpp == 3) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (long i = curr; i < count; i += 16) {
                ByteVector v = ByteVector.fromMemorySegment(ByteVector.SPECIES_128, VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());

                v = v.add(carry);
                v = v.add(v.unslice(3));
                v = v.add(v.unslice(6));
                v = v.add(v.unslice(12));

                carry = v.slice(13);
                v.intoMemorySegment(VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());
            }
        } else if (bpp == 2) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (long i = curr; i < count; i += 16) {
                ByteVector v = ByteVector.fromMemorySegment(ByteVector.SPECIES_128, VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());

                v = v.add(carry);
                v = v.add(v.unslice(2));
                v = v.add(v.unslice(4));
                v = v.add(v.unslice(8));

                carry = v.slice(14);
                v.intoMemorySegment(VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());
            }
        } else if (bpp == 1) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (long i = curr; i < count; i += 16) {
                ByteVector v = ByteVector.fromMemorySegment(ByteVector.SPECIES_128, VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());

                v = v.add(carry);
                v = v.add(v.unslice(1));
                v = v.add(v.unslice(2));
                v = v.add(v.unslice(4));
                v = v.add(v.unslice(8));

                carry = v.slice(15);
                v.intoMemorySegment(VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());
            }
        } else if (bpp == 6) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (long i = curr; i < count; i += 16) {
                ByteVector v = ByteVector.fromMemorySegment(ByteVector.SPECIES_128, VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());

                v = v.add(carry);
                v = v.add(v.unslice(6));
                v = v.add(v.unslice(12));

                carry = v.slice(10);
                v.intoMemorySegment(VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());
            }
        } else if (bpp == 8) {
            ByteVector carry = ByteVector.zero(ByteVector.SPECIES_128);
            for (long i = curr; i < count; i += 16) {
                ByteVector v = ByteVector.fromMemorySegment(ByteVector.SPECIES_128, VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());

                v = v.add(carry);
                v = v.add(v.unslice(8));

                carry = v.slice(8);
                v.intoMemorySegment(VIRTUAL_MEMORY, i, ByteOrder.nativeOrder());
            }
        }
    }

    //@Benchmark
    public void decodeSub_Unsafe() {
        int bpp = this.bpp;
        long curr = rowNative + bpp;
        long count = rowNative + row.length;
        for (long i = curr; i < count; i++) {
            MemoryUtil.memPutByte(i, (byte) ((MemoryUtil.memGetByte(i) & 0xFF) + (MemoryUtil.memGetByte(i - bpp) & 0xFF)));
        }
    }

    //@Benchmark
    public void decodeSub_UnsafeUnroll() {
        long curr = rowNative + bpp;
        long count = rowNative + row.length;
        if (bpp == 4) {
            for (long i = curr; i < count; i += 4) {
                MemoryUtil.memPutByte(i + 0, (byte) ((MemoryUtil.memGetByte(i + 0) & 0xFF) + (MemoryUtil.memGetByte(i - 4) & 0xFF)));
                MemoryUtil.memPutByte(i + 1, (byte) ((MemoryUtil.memGetByte(i + 1) & 0xFF) + (MemoryUtil.memGetByte(i - 3) & 0xFF)));
                MemoryUtil.memPutByte(i + 2, (byte) ((MemoryUtil.memGetByte(i + 2) & 0xFF) + (MemoryUtil.memGetByte(i - 2) & 0xFF)));
                MemoryUtil.memPutByte(i + 3, (byte) ((MemoryUtil.memGetByte(i + 3) & 0xFF) + (MemoryUtil.memGetByte(i - 1) & 0xFF)));
            }
        } else if (bpp == 3) {
            for (long i = curr; i < count; i += 3) {
                MemoryUtil.memPutByte(i + 0, (byte) ((MemoryUtil.memGetByte(i + 0) & 0xFF) + (MemoryUtil.memGetByte(i - 3) & 0xFF)));
                MemoryUtil.memPutByte(i + 1, (byte) ((MemoryUtil.memGetByte(i + 1) & 0xFF) + (MemoryUtil.memGetByte(i - 2) & 0xFF)));
                MemoryUtil.memPutByte(i + 2, (byte) ((MemoryUtil.memGetByte(i + 2) & 0xFF) + (MemoryUtil.memGetByte(i - 1) & 0xFF)));
            }
        } else if (bpp == 2) {
            for (long i = curr; i < count; i += 2) {
                MemoryUtil.memPutByte(i + 0, (byte) ((MemoryUtil.memGetByte(i + 0) & 0xFF) + (MemoryUtil.memGetByte(i - 2) & 0xFF)));
                MemoryUtil.memPutByte(i + 1, (byte) ((MemoryUtil.memGetByte(i + 1) & 0xFF) + (MemoryUtil.memGetByte(i - 1) & 0xFF)));
            }
        } else if (bpp == 1) {
            for (long i = curr; i < count; i++) {
                MemoryUtil.memPutByte(i, (byte) ((MemoryUtil.memGetByte(i) & 0xFF) + (MemoryUtil.memGetByte(i - 1) & 0xFF)));
            }
        } else if (bpp == 6) {
            for (long i = curr; i < count; i += 6) {
                MemoryUtil.memPutByte(i + 0, (byte) ((MemoryUtil.memGetByte(i + 0) & 0xFF) + (MemoryUtil.memGetByte(i - 6) & 0xFF)));
                MemoryUtil.memPutByte(i + 1, (byte) ((MemoryUtil.memGetByte(i + 1) & 0xFF) + (MemoryUtil.memGetByte(i - 5) & 0xFF)));
                MemoryUtil.memPutByte(i + 2, (byte) ((MemoryUtil.memGetByte(i + 2) & 0xFF) + (MemoryUtil.memGetByte(i - 4) & 0xFF)));
                MemoryUtil.memPutByte(i + 3, (byte) ((MemoryUtil.memGetByte(i + 3) & 0xFF) + (MemoryUtil.memGetByte(i - 3) & 0xFF)));
                MemoryUtil.memPutByte(i + 4, (byte) ((MemoryUtil.memGetByte(i + 4) & 0xFF) + (MemoryUtil.memGetByte(i - 2) & 0xFF)));
                MemoryUtil.memPutByte(i + 5, (byte) ((MemoryUtil.memGetByte(i + 5) & 0xFF) + (MemoryUtil.memGetByte(i - 1) & 0xFF)));
            }
        } else if (bpp == 8) {
            for (long i = curr; i < count; i += 8) {
                MemoryUtil.memPutByte(i + 0, (byte) ((MemoryUtil.memGetByte(i + 0) & 0xFF) + (MemoryUtil.memGetByte(i - 8) & 0xFF)));
                MemoryUtil.memPutByte(i + 1, (byte) ((MemoryUtil.memGetByte(i + 1) & 0xFF) + (MemoryUtil.memGetByte(i - 7) & 0xFF)));
                MemoryUtil.memPutByte(i + 2, (byte) ((MemoryUtil.memGetByte(i + 2) & 0xFF) + (MemoryUtil.memGetByte(i - 6) & 0xFF)));
                MemoryUtil.memPutByte(i + 3, (byte) ((MemoryUtil.memGetByte(i + 3) & 0xFF) + (MemoryUtil.memGetByte(i - 5) & 0xFF)));
                MemoryUtil.memPutByte(i + 4, (byte) ((MemoryUtil.memGetByte(i + 4) & 0xFF) + (MemoryUtil.memGetByte(i - 4) & 0xFF)));
                MemoryUtil.memPutByte(i + 5, (byte) ((MemoryUtil.memGetByte(i + 5) & 0xFF) + (MemoryUtil.memGetByte(i - 3) & 0xFF)));
                MemoryUtil.memPutByte(i + 6, (byte) ((MemoryUtil.memGetByte(i + 6) & 0xFF) + (MemoryUtil.memGetByte(i - 2) & 0xFF)));
                MemoryUtil.memPutByte(i + 7, (byte) ((MemoryUtil.memGetByte(i + 7) & 0xFF) + (MemoryUtil.memGetByte(i - 1) & 0xFF)));
            }
        }
    }
}
