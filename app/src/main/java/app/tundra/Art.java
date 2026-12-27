package app.tundra;
import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.net.URL;
import java.util.Locale;
import org.json.*;

/** Every cover is stored at 1080p or more, up to 4K. Which one a game gets: one the player chose, else the one in Community, else the automatic one.
    Covers are files in covers/: a full one for big places and a small one for the grid. */
class Art {
  static final int LONG_MAX = 3840, SHORT_MIN = 1080, THUMB = 960; // at most 4K, at least 1080p

  static String plain(String title) { return title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", ""); }

  /** The Community entry for a game: the one it came from, the same link, or the same name. */
  static JSONObject match(JSONObject g, JSONArray list) {
    JSONObject named = null;
    String from = g.optString("from"), url = g.optString("url"), name = plain(g.optString("title")), file = plain(g.optString("base"));
    for (int i = 0; i < list.length(); i++) {
      JSONObject e = list.optJSONObject(i);
      if (e == null) continue;
      String link = e.optString("url"), title = plain(e.optString("title"));
      if (!link.isEmpty() && (link.equals(from) || link.equals(url))) return e;
      if (named == null && !title.isEmpty() && (title.equals(name) || title.equals(file))) named = e;
    }
    return named;
  }
  /** What to remember about a Community picture, so a replaced picture is noticed. */
  static String key(JSONObject e) { return e.optString("image") + "#" + e.optString("sha") + "#ai"; } // the ending changes when covers must be fetched again

  static boolean wants(JSONObject g, JSONObject e) {
    return e != null && !e.optString("image").isEmpty() && !g.optString("coverBy").equals("me") && !g.optString("coverFrom").equals(key(e));
  }

  /** Gives library games their Community cover. Returns how many changed. Runs off the UI thread. */
  static int apply(Context c, JSONArray list) {
    JSONArray games = Store.games(c);
    int changed = 0;
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.optJSONObject(i), e = match(g, list);
      if (!wants(g, e)) continue;
      try {
        String id = g.getString("id");
        byte[] raw = Store.bytes(Net.open(e.getString("image")));
        JSONObject now = Store.find(c, id); // the player may have picked a cover meanwhile
        if (now == null || now.optString("coverBy").equals("me") || !save(c, id, raw)) continue;
        Store.set(c, id, "coverFrom", key(e));
        if (now.optString("from").isEmpty()) Store.set(c, id, "from", e.optString("url")); // still matches after a rename
        changed++;
      } catch (Exception | OutOfMemoryError ignored) {} // try again next time
    }
    return changed;
  }

  /** Brings the other covers up to size: downloads the ones that are only a link, and enlarges the ones saved by older versions. Returns how many changed. */
  static int sharpen(Context c) {
    JSONArray games = Store.games(c);
    int changed = 0;
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.optJSONObject(i);
      String id = g.optString("id"), art = g.optString("cover");
      try {
        byte[] raw;
        boolean again = !g.optString("coverV").equals("2") && g.optString("coverWeb").startsWith("http") && !g.optString("coverBy").equals("me");
        if (art.startsWith("covers/") && !again) {
          File f = new File(c.getFilesDir(), art);
          BitmapFactory.Options o = new BitmapFactory.Options();
          o.inJustDecodeBounds = true;
          BitmapFactory.decodeFile(f.getPath(), o);
          if (o.outWidth <= 0 || size(o.outWidth, o.outHeight)[0] <= o.outWidth) continue;
          raw = Store.bytes(new FileInputStream(f));
        } else if (art.startsWith("http") && !art.equals(g.optString("coverBad"))) raw = Store.bytes(Net.open(art));
        else if (g.optString("coverWeb").startsWith("http") && g.optString("raw").isEmpty() && !g.optString("coverBy").equals("me") && !g.optString("coverV").equals("2")) { raw = Store.bytes(Net.open(g.optString("coverWeb"))); art = g.optString("coverWeb"); } // 0.0.11 kept only a blurry large copy
        else if (art.startsWith("data:image") && art.contains(";base64,")) raw = android.util.Base64.decode(art.substring(art.indexOf(',') + 1), 0);
        else continue;
        JSONObject now = Store.find(c, id); // it may have changed meanwhile
        if (now == null || !now.optString("cover").equals(g.optString("cover"))) continue;
        if (!save(c, id, raw)) { if (art.startsWith("http")) Store.set(c, id, "coverBad", art); continue; } // not a picture Android can read
        if (art.startsWith("http")) Store.set(c, id, "coverWeb", art); // still travels in the game's .tundra file
        changed++;
      } catch (Exception | OutOfMemoryError ignored) {} // offline: the link still works later
    }
    return changed;
  }

  /** The size to store a picture at: 1080p or more, up to 4K. */
  static int[] size(int w, int h) {
    double k = 1;
    if (Math.min(w, h) < SHORT_MIN) k = SHORT_MIN / (double) Math.min(w, h);
    if (Math.max(w, h) * k > LONG_MAX) k = LONG_MAX / (double) Math.max(w, h);
    return new int[]{Math.max(1, (int) Math.round(w * k)), Math.max(1, (int) Math.round(h * k))};
  }

  /** Stores a picture as a game's cover. False when it is not a picture. */
  static boolean save(Context c, String id, byte[] raw) throws IOException {
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
    int w = o.outWidth, h = o.outHeight;
    if (w <= 0 || h <= 0) return false;
    int[] to = size(w, h);
    o = new BitmapFactory.Options();
    for (o.inSampleSize = 1; w / (o.inSampleSize * 2) >= to[0] && h / (o.inSampleSize * 2) >= to[1];) o.inSampleSize *= 2; // huge pictures: read them smaller
    Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
    if (b == null) return false;
    synchronized (Art.class) {
      write(c, id, b, to, to[0] == w && to[1] == h ? raw : null); // the right size already: keep the original, untouched
      Store.set(c, id, "coverV", "2");
      if (Math.min(w, h) < SHORT_MIN && w * h <= RAW_MAX && Math.min(w, h) >= 48) { // small: this copy is only for now, a sharp one follows
        String own = "covers/" + id + "_" + System.nanoTime() + ".raw";
        try (OutputStream out = new FileOutputStream(new File(c.getFilesDir(), own))) { out.write(raw); }
        Store.set(c, id, "raw", own);
      }
    }
    return true;
  }
  static final int RAW_MAX = 1_300_000; // pixels: larger pictures are fine as they are

  /** A small cover that waits to be redrawn sharply (see Sharp), or null. */
  static JSONObject waiting(Context c) {
    JSONArray games = Store.games(c);
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.optJSONObject(i);
      String raw = g.optString("raw");
      if (raw.isEmpty()) continue;
      if (new File(c.getFilesDir(), raw).exists()) return g;
      Store.set(c, g.optString("id"), "raw", "");
    }
    return null;
  }
  /** Stores the redrawn cover, unless the game got another cover meanwhile. sharp null: it cannot be redrawn, keep the simple one. */
  static synchronized boolean sharpened(Context c, String id, String raw, Bitmap sharp) throws IOException {
    JSONObject g = Store.find(c, id);
    if (g == null || !g.optString("raw").equals(raw)) return false;
    if (sharp != null) write(c, id, sharp, size(sharp.getWidth(), sharp.getHeight()), null);
    else { Store.set(c, id, "raw", ""); new File(c.getFilesDir(), raw).delete(); }
    return sharp != null;
  }
  static void save(Context c, String id, Bitmap b) throws IOException { write(c, id, b, new int[]{b.getWidth(), b.getHeight()}, null); }

  static synchronized void write(Context c, String id, Bitmap b, int[] to, byte[] original) throws IOException {
    File dir = new File(c.getFilesDir(), "covers");
    dir.mkdirs();
    String name = id + "_" + System.currentTimeMillis(); // a new name each time, so no old picture is remembered
    if (original != null) try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) { o.write(original); }
    else jpeg(scale(b, to), new File(dir, name + ".jpg"), 95);
    float k = Math.min(1f, THUMB / (float) Math.max(to[0], to[1]));
    jpeg(shrink(b, Math.max(1, Math.round(to[0] * k)), Math.max(1, Math.round(to[1] * k))), new File(dir, name + "_s.jpg"), 92);
    clear(c, id, name);
    Store.set(c, id, "raw", "");
    Store.set(c, id, "thumb", "covers/" + name + "_s.jpg");
    Store.set(c, id, "cover", "covers/" + name + ".jpg");
  }
  /** Makes a picture smaller in steps of a half, so no detail is skipped and thin lines stay smooth. */
  static Bitmap shrink(Bitmap b, int w, int h) {
    while (b.getWidth() >= w * 2 && b.getHeight() >= h * 2) b = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
    return Bitmap.createScaledBitmap(b, w, h, true);
  }
  /** Resizes a picture. Enlarged ones get their edges sharpened, or they would look foggy. */
  static Bitmap scale(Bitmap b, int[] to) {
    int w = to[0], h = to[1], far = Math.round(w / (float) b.getWidth());
    boolean grown = w > b.getWidth() * 1.1f;
    if (w < b.getWidth()) return shrink(b, w, h);
    Bitmap big = Bitmap.createScaledBitmap(b, w, h, true);
    if (!grown || (long) w * h > 9_000_000) return big;
    far = Math.max(1, Math.min(far, 8));
    int[] in = new int[w * h], out = new int[w * h];
    big.getPixels(in, 0, w, 0, 0, w, h);
    for (int y = 0; y < h; y++) {
      int up = Math.max(0, y - far) * w, down = Math.min(h - 1, y + far) * w, row = y * w;
      for (int x = 0; x < w; x++) {
        int p = in[row + x], n = in[up + x], s = in[down + x], l = in[row + Math.max(0, x - far)], r = in[row + Math.min(w - 1, x + far)], q = p & 0xFF000000;
        for (int k = 0; k < 24; k += 8) { // blue, green, red: push each away from its neighbours
          int v = p >> k & 255, sum = (n >> k & 255) + (s >> k & 255) + (l >> k & 255) + (r >> k & 255);
          v += (4 * v - sum) / 8;
          q |= (v < 0 ? 0 : Math.min(v, 255)) << k;
        }
        out[row + x] = q;
      }
    }
    Bitmap done = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    done.setPixels(out, 0, w, 0, 0, w, h);
    return done;
  }
  static void jpeg(Bitmap b, File f, int quality) throws IOException {
    try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) { b.compress(Bitmap.CompressFormat.JPEG, quality, o); }
  }
  /** Removes a game's cover files, except those starting with keep. */
  static void clear(Context c, String id, String keep) {
    File[] all = new File(c.getFilesDir(), "covers").listFiles();
    if (all != null) for (File f : all) if (f.getName().startsWith(id + "_") && (keep == null || !f.getName().startsWith(keep))) f.delete();
  }
}
