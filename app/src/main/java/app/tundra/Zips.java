package app.tundra;
import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Games made of many files: unpacked into their own folder and served to the game as if from a website. */
class Zips {
  static final long MAX_BYTES = 2_000_000_000L;
  static final String INFO = "tundra.json";

  static File dir(Context c, String id) { return new File(c.getFilesDir(), "zip_" + id); }

  /** Peeks at the start of a stream without consuming it. */
  static boolean isZip(BufferedInputStream in) throws IOException {
    in.mark(8);
    boolean yes = in.read() == 'P' && in.read() == 'K' && in.read() == 3 && in.read() == 4;
    in.reset();
    return yes;
  }

  static void copy(InputStream in, OutputStream o) throws IOException {
    byte[] b = new byte[65536]; int n;
    while ((n = in.read(b)) > 0) o.write(b, 0, n);
  }
  static void delete(File f) {
    File[] in = f.listFiles();
    if (in != null) for (File x : in) delete(x);
    f.delete();
  }
  /** The file inside root, or an error if the name tries to climb out of it. */
  static File inside(File root, String name) throws IOException {
    File f = new File(root, name);
    if (!f.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) throw new IOException("Unsafe file name in ZIP");
    return f;
  }

  /** Unpacks a game and adds it to the library. Returns its id; a game already there is left alone. */
  static String add(Context c, InputStream in, String id, String title, String cover) throws Exception {
    File tmp = new File(c.getFilesDir(), "tmp_" + System.nanoTime());
    try (ZipInputStream z = new ZipInputStream(in)) {
      tmp.mkdirs();
      long total = 0; int count = 0; String page = null; JSONObject info = null;
      for (ZipEntry e; (e = z.getNextEntry()) != null;) {
        String name = e.getName().replace('\\', '/');
        if (e.isDirectory() || name.startsWith("__MACOSX/") || name.endsWith("/.DS_Store")) continue;
        if (++count > 30000) throw new IOException("That ZIP has too many files");
        if (name.equals(Backup.INFO)) throw new IOException("that is a Tundra backup. Restore it from Settings");
        if (name.equals(INFO)) { // written first by Tundra, so a known game stops here
          info = new JSONObject(new String(Store.bytes(new FilterInputStream(z) { @Override public void close() {} }), StandardCharsets.UTF_8));
          String known = info.optString("id");
          if (known.matches("[A-Za-z0-9]{1,40}")) id = known;
          if (Store.find(c, id) != null) return id;
          continue;
        }
        File f = inside(tmp, name);
        f.getParentFile().mkdirs();
        try (OutputStream o = new FileOutputStream(f)) {
          byte[] b = new byte[65536]; int n;
          while ((n = z.read(b)) > 0) { if ((total += n) > MAX_BYTES) throw new IOException("That game is over 2 GB"); o.write(b, 0, n); }
        }
        if (name.matches("(?i).+\\.html?") && (page == null || rank(name) < rank(page))) page = name;
      }
      if (page == null) throw new IOException("There is no HTML page in that ZIP");
      if (Store.find(c, id) != null) return id;
      if (info != null && !info.optString("title").isEmpty()) title = info.getString("title");
      if (title.isEmpty()) title = MainActivity.title(Store.read(new FileInputStream(new File(tmp, page))));
      File home = dir(c, id);
      delete(home);
      if (!tmp.renameTo(home)) throw new IOException("Not enough space");
      Store.add(c, new JSONObject().put("id", id).put("title", title.isEmpty() ? "Untitled game" : title).put("url", "").put("cover", cover).put("zip", page));
      return id;
    } finally { delete(tmp); }
  }
  /** Lower is better: index.html before other pages, then the one nearest the top. */
  static int rank(String name) {
    int depth = name.length() - name.replace("/", "").length();
    return depth * 2 + (name.toLowerCase(Locale.ROOT).matches("(.*/)?index\\.html?") ? 0 : 1);
  }

  /** Packs a game back into one file. */
  static void pack(Context c, JSONObject g, OutputStream out) throws IOException {
    try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(out))) {
      z.setLevel(1);
      z.putNextEntry(new ZipEntry(INFO));
      try { z.write(new JSONObject().put("tundra", 1).put("id", g.getString("id")).put("title", g.optString("title")).toString().getBytes(StandardCharsets.UTF_8)); }
      catch (JSONException e) { throw new IOException(e); }
      z.closeEntry();
      tree(z, dir(c, g.optString("id")), "");
    }
  }
  static void tree(ZipOutputStream z, File f, String at) throws IOException {
    File[] in = f.listFiles();
    if (in != null) { for (File x : in) tree(z, x, at.isEmpty() ? x.getName() : at + "/" + x.getName()); return; }
    if (!f.isFile()) return;
    z.putNextEntry(new ZipEntry(at));
    try (InputStream i = new FileInputStream(f)) { copy(i, z); }
    z.closeEntry();
  }

  static final Map<String, String> TYPES = new HashMap<>();
  static {
    String[] t = {"html","text/html","htm","text/html","js","text/javascript","mjs","text/javascript","css","text/css","json","application/json",
      "wasm","application/wasm","png","image/png","jpg","image/jpeg","jpeg","image/jpeg","gif","image/gif","webp","image/webp","svg","image/svg+xml","ico","image/x-icon",
      "mp3","audio/mpeg","ogg","audio/ogg","wav","audio/wav","m4a","audio/mp4","mp4","video/mp4","webm","video/webm",
      "woff","font/woff","woff2","font/woff2","ttf","font/ttf","otf","font/otf","txt","text/plain","xml","text/xml"};
    for (int i = 0; i < t.length; i += 2) TYPES.put(t[i], t[i + 1]);
  }

  /** Answers a game's request from its folder. Null when the file is not there. */
  static WebResourceResponse serve(Context c, String id, Uri u, Map<String, String> asked) throws IOException {
    String path = String.valueOf(u.getPath()).replaceFirst("^/+", "");
    if (path.isEmpty() || path.endsWith("/")) path += "index.html";
    File f = inside(dir(c, id), path);
    if (!f.isFile()) return null;
    Map<String, String> h = new HashMap<>();
    h.put("Access-Control-Allow-Origin", "*");
    h.put("Cache-Control", "no-cache");
    boolean gz = path.endsWith(".gz"), br = path.endsWith(".br");
    String plain = gz || br ? path.substring(0, path.length() - 3) : path;
    String type = TYPES.get(plain.substring(plain.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
    if (type == null) type = "application/octet-stream";
    if (gz) return new WebResourceResponse(type, null, 200, "OK", h, new GZIPInputStream(new FileInputStream(f)));
    if (br) h.put("Content-Encoding", "br");
    long size = f.length(), from = 0, to = size - 1;
    String range = null;
    for (Map.Entry<String, String> e : asked.entrySet()) if (e.getKey().equalsIgnoreCase("Range")) range = e.getValue();
    InputStream in = new FileInputStream(f);
    if (range != null && range.matches("bytes=\\d+-\\d*")) { // sound and video ask for pieces
      String[] p = range.substring(6).split("-");
      from = Long.parseLong(p[0]);
      if (p.length > 1) to = Math.min(to, Long.parseLong(p[1]));
      if (from <= to) {
        for (long left = from; left > 0;) { long n = in.skip(left); if (n <= 0) break; left -= n; }
        h.put("Content-Range", "bytes " + from + "-" + to + "/" + size);
        h.put("Content-Length", String.valueOf(to - from + 1));
        final long[] left = {to - from + 1};
        return new WebResourceResponse(type, null, 206, "Partial Content", h, new FilterInputStream(in) {
          @Override public int read() throws IOException { if (left[0] <= 0) return -1; int b = super.read(); if (b >= 0) left[0]--; return b; }
          @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left[0] <= 0) return -1;
            int n = super.read(b, off, (int) Math.min(len, left[0]));
            if (n > 0) left[0] -= n;
            return n;
          }
        });
      }
    }
    h.put("Accept-Ranges", "bytes");
    h.put("Content-Length", String.valueOf(size));
    return new WebResourceResponse(type, null, 200, "OK", h, in);
  }
}
