package app.tundra;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Makes a small picture 4 times larger with a small neural network that redraws edges and removes JPEG dirt.
    The network is realesr-animevideov3 from Real-ESRGAN (see assets/licenses.txt). Runs on the device, without internet. */
class Sharp {
  static final int TILE = 160, PAD = 10, F = 64; // worked on in squares, so it needs little memory
  static volatile boolean pause; // a game is running: it needs the power more
  final float[][] weight, bias, slope; // slope: how much of the negative side each layer lets through

  Sharp(InputStream from) throws IOException {
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(from, 65536))) {
      int n = in.readInt();
      if (n < 1 || n > 64) throw new IOException("Not a picture network");
      weight = new float[n + 1][]; bias = new float[n + 1][]; slope = new float[n][];
      for (int i = 0; i <= n; i++) {
        int out = i == n ? 48 : F;
        weight[i] = halves(in, out * (i == 0 ? 3 : F) * 9);
        bias[i] = halves(in, out);
        if (i < n) slope[i] = halves(in, F);
      }
    }
  }
  static float[] halves(DataInputStream in, int n) throws IOException {
    float[] f = new float[n];
    for (int i = 0; i < n; i++) f[i] = half(in.readUnsignedShort());
    return f;
  }
  static float half(int h) {
    int e = h >> 10 & 31, m = h & 1023;
    float v = e == 0 ? m / 16777216f : Float.intBitsToFloat(e + 112 << 23 | m << 13);
    return h >> 15 == 0 ? v : -v;
  }

  /** px: w * h colors. Returns 4w * 4h colors. threads work next to each other. */
  int[] grow(int[] px, int w, int h, int threads) throws Exception {
    int[] out = new int[w * h * 16];
    int across = (w + TILE - 1) / TILE, all = across * ((h + TILE - 1) / TILE);
    AtomicInteger next = new AtomicInteger();
    ExecutorService pool = Executors.newFixedThreadPool(threads, r -> { Thread t = new Thread(r, "sharp"); t.setPriority(Thread.MIN_PRIORITY); return t; });
    try {
      java.util.List<Future<?>> jobs = new java.util.ArrayList<>();
      for (int i = 0; i < threads; i++) jobs.add(pool.submit(() -> {
        float[] a = new float[F * (TILE + 2 * PAD + 2) * (TILE + 2 * PAD + 2)], b = new float[a.length];
        for (int t; (t = next.getAndIncrement()) < all;) { while (pause) Thread.sleep(500); tile(px, w, h, t % across * TILE, t / across * TILE, out, a, b); }
        return null;
      }));
      for (Future<?> j : jobs) j.get();
    } finally { pool.shutdownNow(); }
    return out;
  }

  void tile(int[] px, int w, int h, int x0, int y0, int[] out, float[] a, float[] b) {
    int l = Math.max(0, x0 - PAD), t = Math.max(0, y0 - PAD), tw = Math.min(w, x0 + TILE + PAD) - l, th = Math.min(h, y0 + TILE + PAD) - t;
    int row = tw + 2, plane = row * (th + 2); // one empty pixel around each layer
    java.util.Arrays.fill(a, 0); java.util.Arrays.fill(b, 0);
    for (int c = 0; c < 3; c++) for (int y = 0; y < th; y++) for (int x = 0; x < tw; x++)
      a[c * plane + (y + 1) * row + x + 1] = (px[(t + y) * w + l + x] >> 16 - 8 * c & 255) / 255f;
    int n = slope.length;
    for (int i = 0; i <= n; i++) {
      layer(a, i == 0 ? 3 : F, b, i == n ? 48 : F, tw, th, row, plane, weight[i], bias[i], i == n ? null : slope[i]);
      float[] s = a; a = b; b = s;
    }
    int right = Math.min(w, x0 + TILE), low = Math.min(h, y0 + TILE);
    for (int y = y0; y < low; y++) for (int x = x0; x < right; x++) {
      int p = px[y * w + x], at = (y - t + 1) * row + x - l + 1;
      for (int k = 0; k < 16; k++) { // the network says how each of the 16 new pixels differs from the old one
        int q = p & 0xFF000000;
        for (int c = 0; c < 3; c++) {
          int v = Math.round((p >> 16 - 8 * c & 255) + 255 * a[(c * 16 + k) * plane + at]);
          q |= (v < 0 ? 0 : Math.min(v, 255)) << 16 - 8 * c;
        }
        out[(y * 4 + k / 4) * w * 4 + x * 4 + k % 4] = q;
      }
    }
  }

  static void layer(float[] in, int ins, float[] out, int outs, int w, int h, int row, int plane, float[] weight, float[] bias, float[] slope) {
    for (int o = 0; o < outs; o++) for (int y = 1; y <= h; y++) {
      int to = o * plane + y * row + 1;
      java.util.Arrays.fill(out, to, to + w, bias[o]);
      for (int i = 0; i < ins; i++) add(in, i * plane + y * row + 1, row, out, to, w, weight, (o * ins + i) * 9);
      if (slope != null) { float s = slope[o]; for (int x = to; x < to + w; x++) { float v = out[x]; out[x] = v < 0 ? v * s : v; } }
    }
  }
  /** The busiest loop: adds one 3 x 3 filter along one row. Kept plain so the device can do several pixels at once. */
  static void add(float[] in, int at, int row, float[] out, int to, int w, float[] k, int n) {
    float a = k[n], b = k[n + 1], c = k[n + 2], d = k[n + 3], e = k[n + 4], f = k[n + 5], g = k[n + 6], h = k[n + 7], i = k[n + 8];
    int up = at - row, down = at + row;
    for (int x = 0; x < w; x++)
      out[to + x] += a * in[up + x - 1] + b * in[up + x] + c * in[up + x + 1] + d * in[at + x - 1] + e * in[at + x] + f * in[at + x + 1] + g * in[down + x - 1] + h * in[down + x] + i * in[down + x + 1];
  }
}
