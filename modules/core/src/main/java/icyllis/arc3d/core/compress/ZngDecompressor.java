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

package icyllis.arc3d.core.compress;

import icyllis.arc3d.core.NotThreadSafe;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ReadOnlyBufferException;
import java.util.zip.DataFormatException;

import static icyllis.arc3d.core.compress.ZlibNG.*;

/**
 * Zlib-ng decompressor.
 * <p>
 * Check {@link ZlibNG#getLibrary()} is non-null first before calling.
 * Input must be direct buffer.
 */
@NotThreadSafe
public class ZngDecompressor implements Decompressor {

    private ZngStream stream;

    private ByteBuffer input;

    private boolean finished;
    private boolean needDict;

    private long bytesRead;
    private long bytesWritten;

    public ZngDecompressor() {
        stream = ZngStream.calloc();
        int ret = zng_inflateInit2(stream.address(), 15);
        if (ret != Z_OK) {
            try {
                checkError(stream, ret);
            } finally {
                stream.free();
                stream = null;
            }
        }
    }

    @Override
    public void setInput(ByteBuffer input) {
        ensureOpen();
        if (!input.isDirect()) {
            throw new IllegalArgumentException("input must be direct buffer");
        }
        this.input = input;
    }

    @Override
    public void setDictionary(ByteBuffer dictionary) {
        ensureOpen();
        if (dictionary.isDirect()) {
            int ret = zng_inflateSetDictionary(stream.address(), MemoryUtil.memAddress(dictionary), dictionary.remaining());
            checkError(stream, ret);
            // Note: this method call also serves to keep the byteBuffer ref alive,
            // no reachabilityFence is required
            dictionary.position(dictionary.position() + dictionary.remaining());
        } else {
            ByteBuffer buf = MemoryUtil.memAlloc(dictionary.remaining());
            try {
                buf.put(dictionary).flip();
                int ret = zng_inflateSetDictionary(stream.address(), MemoryUtil.memAddress(buf), buf.remaining());
                checkError(stream, ret);
            } finally {
                MemoryUtil.memFree(buf);
            }
        }
        needDict = false;
    }

    @Override
    public boolean needsInput() {
        return input == null || !input.hasRemaining();
    }

    @Override
    public boolean needsDictionary() {
        return needDict;
    }

    @Override
    public boolean finished() {
        return finished;
    }

    @Override
    public int decompress(ByteBuffer output) throws DataFormatException {
        if (output.isReadOnly()) {
            throw new ReadOnlyBufferException();
        }
        ensureOpen();

        if (input == null || finished || !output.hasRemaining()) {
            return 0;
        }

        int totalProduced = 0;

        if (output.isDirect()) {
            while (output.hasRemaining() && !finished) {
                int inputRemainingBefore = input.remaining();

                int produced = decompressDirect(output);
                totalProduced += produced;

                if (produced == 0 && input.remaining() == inputRemainingBefore) {
                    break;
                }
            }
        } else {
            try (var stack = MemoryStack.stackPush()) {
                // stack allocated buffer, lwjgl default stack is 64KB, we use 8KB
                int tempCapacity = Math.min(output.remaining(), 8192);
                ByteBuffer temp = stack.malloc(tempCapacity);

                while (output.hasRemaining() && !finished) {
                    int inputRemainingBefore = input.remaining();

                    temp.position(0);
                    temp.limit(Math.min(tempCapacity, output.remaining()));

                    int produced;
                    try {
                        produced = decompressDirect(temp);
                    } finally {
                        temp.flip();
                        output.put(temp);
                    }

                    totalProduced += produced;

                    if (produced == 0 && input.remaining() == inputRemainingBefore) {
                        break;
                    }
                }
            }
        }

        return totalProduced;
    }

    private int decompressDirect(ByteBuffer output) throws DataFormatException {
        if (input == null || finished || !output.hasRemaining()) {
            return 0;
        }

        stream.next_in(MemoryUtil.memAddress(input));
        stream.next_out(MemoryUtil.memAddress(output));
        stream.avail_in(input.remaining());
        stream.avail_out(output.remaining());

        int ret = zng_inflate(stream.address(), Z_SYNC_FLUSH);

        int consumed = input.remaining() - stream.avail_in();
        int produced = output.remaining() - stream.avail_out();

        // Note: this method call also serves to keep the byteBuffer ref alive,
        // no reachabilityFence is required
        input.position(input.position() + consumed);
        output.position(output.position() + produced);

        bytesRead += consumed;
        bytesWritten += produced;

        switch (ret) {
            case Z_OK:
            case Z_BUF_ERROR:
                break;
            case Z_STREAM_END:
                finished = true;
                break;
            case Z_NEED_DICT:
                needDict = true;
                break;
            case Z_DATA_ERROR:
                throw new DataFormatException(MemoryUtil.memUTF8Safe(stream.msg()));
            case Z_MEM_ERROR:
                throw new OutOfMemoryError();
            default:
                checkError(stream, ret);
                break;
        }

        return produced;
    }

    @Override
    public long getBytesRead() {
        return bytesRead;
    }

    @Override
    public long getBytesWritten() {
        return bytesWritten;
    }

    @Override
    public void reset() {
        ensureOpen();
        int ret = zng_inflateReset(stream.address());
        checkError(stream, ret);
        input = null;
        finished = false;
        needDict = false;
        bytesRead = 0;
        bytesWritten = 0;
    }

    @Override
    public void close() {
        input = null;
        if (stream != null) {
            try {
                int ret = zng_inflateEnd(stream.address());
                checkError(stream, ret);
            } finally {
                stream.free();
                stream = null;
            }
        }
    }

    private void ensureOpen() {
        if (stream == null) {
            throw new IllegalStateException("ZngDecompressor has been closed");
        }
    }

    private static void checkError(ZngStream stream, int ret) {
        if (ret != Z_OK) {
            if (ret == Z_MEM_ERROR) {
                throw new OutOfMemoryError();
            } else {
                throw new IllegalStateException(MemoryUtil.memUTF8Safe(stream.msg()));
            }
        }
    }
}
