### PNG Decoding Benchmarks

> Note: All benchmark scores include I/O overhead.
> - `_buffer`: Opens a `FileChannel` and reads the entire file into a direct `ByteBuffer` before decoding. The score includes the full file-loading time.
> - `_stream`: Reads directly from a `FileChannel` using a fixed 8KB stream buffer without backtracking.
> - `_file`: Reads from a `RandomAccessFile` (because Java ImageIO does not support streaming).

- stb_image and spng are compiled with O3.
- 
  * stb_image uses stb_zlib
  * spng uses miniz
  * arc3d and imageio use zlib
  * arc3d with zng suffix uses zlib-ng

test images are compressed using zlib compression level >= 6

#### Case 1 — 1368×2189, RGB, 8bpc, 3bpp (SUB filter only)

| Benchmark | Throughput (ops/s) |
|:---|---:|
| arc3d_decode_buffer_zng | 26.023 ± 1.659 |
| arc3d_decode_stream_zng | 24.879 ± 0.548 |
| arc3d_decode_buffer | 18.238 ± 0.511 |
| arc3d_decode_stream | 17.810 ± 0.424 |
| imageio_decode_file | 10.771 ± 1.988 |
| spng_decode_buffer | 15.826 ± 0.142 |
| stb_image_decode_buffer | 15.667 ± 0.306 |
| stb_image_decode_stream | 15.296 ± 0.183 |

#### Case 2 — 1054×1492, RGB, 8bpc, 3bpp (Mixed filters)

| Benchmark | Throughput (ops/s) |
|:---|---:|
| arc3d_decode_buffer_zng | 34.765 ± 0.925 |
| arc3d_decode_stream_zng | 33.782 ± 0.706 |
| arc3d_decode_buffer | 27.301 ± 0.488 |
| arc3d_decode_stream | 26.997 ± 0.751 |
| imageio_decode_file | 12.219 ± 1.714 |
| spng_decode_buffer | 25.602 ± 0.847 |
| stb_image_decode_buffer | 21.973 ± 0.606 |
| stb_image_decode_stream | 22.812 ± 0.391 |

#### Case 3 — 6080×3680, RGB, 8bpc, 3bpp (Mixed filters)

| Benchmark | Throughput (ops/s) |
|:---|---:|
| arc3d_decode_buffer_zng | 2.673 ± 0.016 |
| arc3d_decode_stream_zng | 2.634 ± 0.062 |
| arc3d_decode_buffer | 2.013 ± 0.145 |
| arc3d_decode_stream | 1.987 ± 0.026 |
| imageio_decode_file | 0.954 ± 0.010 |
| spng_decode_buffer | 1.881 ± 0.054 |
| stb_image_decode_buffer | 1.566 ± 0.025 |
| stb_image_decode_stream | 1.595 ± 0.037 |

#### Case 4 — 1920×1080, RGB_ALPHA, 8bpc, 4bpp (Mixed filters)

| Benchmark | Throughput (ops/s) |
|:---|---:|
| arc3d_decode_buffer_zng | 31.022 ± 1.935 |
| arc3d_decode_stream_zng | 29.517 ± 1.624 |
| arc3d_decode_buffer | 21.055 ± 0.670 |
| arc3d_decode_stream | 20.092 ± 0.570 |
| imageio_decode_file | 9.732 ± 1.206 |
| spng_decode_buffer | 18.538 ± 0.599 |
| stb_image_decode_buffer | 17.008 ± 0.237 |
| stb_image_decode_stream | 17.150 ± 0.149 |

#### Case 5 — 1920×1080, RGB, 16bpc, 6bpp (Mixed filters)

| Benchmark | Throughput (ops/s) |
|:---|---:|
| arc3d_decode_buffer_zng | 26.360 ± 2.632 |
| arc3d_decode_stream_zng | 25.206 ± 2.342 |
| arc3d_decode_buffer | 17.741 ± 0.782 |
| arc3d_decode_stream | 17.313 ± 0.397 |
| imageio_decode_file | 6.548 ± 0.197 |
| spng_decode_buffer | 7.851 ± 0.097 |
| stb_image_decode_buffer | 12.639 ± 0.165 |
| stb_image_decode_stream | 12.724 ± 0.173 |

#### Case 6 — 1200×1800, RGB_ALPHA, 16bpc, 8bpp (Mixed filters)

| Benchmark | Throughput (ops/s) |
|:---|---:|
| arc3d_decode_buffer_zng | 13.891 ± 0.697 |
| arc3d_decode_stream_zng | 13.407 ± 0.304 |
| arc3d_decode_buffer | 10.084 ± 0.238 |
| arc3d_decode_stream | 9.710 ± 0.312 |
| imageio_decode_file | 4.084 ± 0.205 |
| spng_decode_buffer | 5.300 ± 0.055 |
| stb_image_decode_buffer | 7.632 ± 0.151 |
| stb_image_decode_stream | 7.658 ± 0.135 |
