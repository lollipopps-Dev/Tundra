package app.tundra;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Base64;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Lets other launchers (Cocoon, iiSU, Daijisho...) list and start games: each game becomes a small .tundra file. */
class Frontend {
  static final String EXT = ".tundra";
  static final ExecutorService WORK = Executors.newSingleThreadExecutor();

  static String clean(String title) {
    String s = title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").replaceAll("^[. ]+", "").trim();
    if (s.length() > 80) s = s.substring(0, 80).trim();
    return s.isEmpty() ? "Game" : s;
  }

  static JSONObject exported(Context c) {
    try { return new JSONObject(Store.p(c).getString("exported", "{}")); } catch (JSONException e) { return new JSONObject(); }
  }

  // ---- Writing the games folder ----

  static Map<String, String> children(Context c, Uri tree, String dir) {
    Map<String, String> out = new HashMap<>();
    Uri u = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir);
    try (Cursor q = c.getContentResolver().query(u, new String[]{Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
      while (q != null && q.moveToNext()) out.put(q.getString(0), q.getString(1));
    }
    return out;
  }
  static String folder(Context c, Uri tree, String parent, String name, Map<String, String> there) throws IOException {
    if (there.containsKey(name)) return there.get(name);
    Uri u = DocumentsContract.createDocument(c.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, parent), Document.MIME_TYPE_DIR, name);
    if (u == null) throw new IOException("Could not create " + name);
    return DocumentsContract.getDocumentId(u);
  }
  interface Body { void write(OutputStream o) throws IOException; }
  static void put(Context c, Uri tree, String dir, String name, byte[] data, Map<String, String> there) throws IOException {
    put(c, tree, dir, name, (Body) o -> o.write(data), there);
  }
  static void put(Context c, Uri tree, String dir, String name, Body body, Map<String, String> there) throws IOException {
    Uri u = there.containsKey(name) ? DocumentsContract.buildDocumentUriUsingTree(tree, there.get(name))
      : DocumentsContract.createDocument(c.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, dir), "application/octet-stream", name);
    if (u == null) throw new IOException("Could not create " + name);
    try (OutputStream o = c.getContentResolver().openOutputStream(u, "wt")) {
      if (o == null) throw new IOException("Could not write " + name);
      body.write(o);
    }
  }
  static void drop(Context c, Uri tree, String name, Map<String, String> there) {
    String doc = there.remove(name);
    if (doc != null) try { DocumentsContract.deleteDocument(c.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, doc)); } catch (Exception ignored) {}
  }

  /** Makes the folder match the library. Only touches files Tundra made. Runs on WORK. */
  static void sync(Context c) throws Exception {
    String saved = Store.p(c).getString("folder", "");
    if (saved.isEmpty()) return;
    Uri tree = Uri.parse(saved);
    String root = DocumentsContract.getTreeDocumentId(tree);
    Map<String, String> files = children(c, tree, root);
    String coverDir = folder(c, tree, root, "covers", files), setupDir = folder(c, tree, root, "setup", files);
    Map<String, String> covers = children(c, tree, coverDir);
    put(c, tree, setupDir, "Tundra-platform.json", Store.bytes(c.getAssets().open("platform.json")), children(c, tree, setupDir));

    JSONObject old = exported(c), now = new JSONObject();
    JSONArray games = Store.games(c);
    Set<String> used = new HashSet<>();
    Map<String, String> names = new LinkedHashMap<>();
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.getJSONObject(i);
      if (g.optBoolean("file")) continue; // came from a file the player already has
      String base = clean(g.optString("title")), name = base;
      for (int n = 2; !used.add(name.toLowerCase(Locale.ROOT)); n++) name = base + " " + n;
      names.put(g.getString("id"), name);
    }
    // Clear renamed and deleted games first, so a freed name can be reused.
    for (Iterator<String> it = old.keys(); it.hasNext();) {
      String id = it.next(), was = old.getJSONObject(id).optString("name");
      if (!was.equals(names.get(id))) { drop(c, tree, was + EXT, files); drop(c, tree, was + ".jpg", covers); }
    }
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.getJSONObject(i);
      String id = g.getString("id"), name = names.get(id), art = g.optString("cover"), link = art.startsWith("http") ? art : g.optString("coverBy").equals("me") ? "" : g.optString("coverWeb");
      if (name == null) continue;
      JSONObject was = old.optJSONObject(id);
      boolean same = was != null && was.optString("name").equals(name);
      if (!g.optString("zip").isEmpty()) { // many files: the .tundra file is the whole ZIP
        if (!same || !files.containsKey(name + EXT)) put(c, tree, root, name + EXT, (Body) o -> Zips.pack(c, g, o), files);
      } else if (!same || !files.containsKey(name + EXT)) {
        JSONObject f = new JSONObject().put("tundra", 1).put("id", id).put("title", g.optString("title")).put("url", g.optString("url"));
        if (!link.isEmpty()) f.put("cover", link);
        // The code travels inside the file, so it still works after a reinstall.
        if (g.optString("url").isEmpty()) f.put("html", Store.read(new FileInputStream(Store.file(c, id))));
        put(c, tree, root, name + EXT, f.toString().getBytes(StandardCharsets.UTF_8), files);
      }
      int hash = art.hashCode();
      if (!art.isEmpty() && !(same && was.optInt("art") == hash && covers.containsKey(name + ".jpg"))) {
        try {
          Bitmap b = picture(c, art);
          if (b != null) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 92, o);
            put(c, tree, coverDir, name + ".jpg", o.toByteArray(), covers);
          }
        } catch (Exception ignored) {} // a missing cover must not stop the games
      }
      now.put(id, new JSONObject().put("name", name).put("art", hash));
    }
    Store.p(c).edit().putString("exported", now.toString()).apply();
    // Never let iiSU trouble (uninstalled, folder moved) stop the games folder.
    try { syncIisu(c, names); } catch (Exception e) { android.util.Log.w("Tundra", "iiSU icons", e); }
  }
  static void syncLater(Context c) {
    Context app = c.getApplicationContext();
    WORK.execute(() -> { try { sync(app); } catch (Exception e) { android.util.Log.w("Tundra", "Sync failed", e); } });
  }

  // ---- iiSU: an HTML console, its icons, and outlined game icons ----

  static JSONArray consoles(Object node) {
    if (node instanceof JSONArray) {
      JSONArray a = (JSONArray) node;
      JSONObject one = a.optJSONObject(0);
      if (one != null && one.has("shortName") && one.has("emulators")) return a;
      for (int i = 0; i < a.length(); i++) { JSONArray r = consoles(a.opt(i)); if (r != null) return r; }
    } else if (node instanceof JSONObject) {
      for (Iterator<String> it = ((JSONObject) node).keys(); it.hasNext();) { JSONArray r = consoles(((JSONObject) node).opt(it.next())); if (r != null) return r; }
    }
    return null;
  }
  /** Walks down folders, creating the missing ones. */
  static String path(Context c, Uri tree, String dir, String... names) throws IOException {
    for (String n : names) dir = folder(c, tree, dir, n, children(c, tree, dir));
    return dir;
  }
  static byte[] asset(Context c, String name) throws IOException { return Store.bytes(c.getAssets().open(name)); }

  /** The player picked iiSU's own folder: register Tundra, add the console icons, then fill in the games. */
  static void connectIisu(Context c, Uri tree) throws Exception {
    String dir = DocumentsContract.getTreeDocumentId(tree);
    Map<String, String> in = children(c, tree, dir);
    if (!in.containsKey("Emuladores") && in.containsKey("iiSULauncher")) { dir = in.get("iiSULauncher"); in = children(c, tree, dir); }
    if (!in.containsKey("Emuladores")) throw new IOException("I could not find iiSU's emulator list there. Please choose the iiSULauncher folder");
    String emu = in.get("Emuladores");
    Map<String, String> files = children(c, tree, emu);
    String from = files.containsKey("emuladores.json") ? "emuladores.json" : "emuladores_default.json";
    if (!files.containsKey(from)) throw new IOException("iiSU has no emulator list yet. Open iiSU once, then try again");
    byte[] before = Store.bytes(c.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, files.get(from))));
    Object all = new JSONTokener(new String(before, StandardCharsets.UTF_8)).nextValue();
    JSONArray list = consoles(all);
    if (list == null) throw new IOException("I could not read iiSU's emulator list");
    for (int i = list.length() - 1; i >= 0; i--) {
      JSONObject one = list.optJSONObject(i);
      if (one != null && one.optString("shortName").equals("html")) list.remove(i);
    }
    list.put(new JSONObject(Store.read(c.getAssets().open("iisu.json"))));
    String text = all instanceof JSONArray ? ((JSONArray) all).toString(2) : ((JSONObject) all).toString(2);
    if (!files.containsKey("emuladores.before-tundra.json")) put(c, tree, emu, "emuladores.before-tundra.json", before, files);
    put(c, tree, emu, "emuladores.json", text.getBytes(StandardCharsets.UTF_8), files);

    Store.p(c).edit().putString("iisu", tree.toString()).putString("iisuDir", dir).remove("iisuArt").remove("iisuLooks").apply();
    consoleIcons(c, tree, dir);
    sync(c);
  }
  /** The light and dark icons of the HTML console, once per icon size. */
  static void consoleIcons(Context c, Uri tree, String dir) throws IOException {
    if (Store.p(c).getInt("iisuLooks", 0) == ICON) return;
    String looks = path(c, tree, dir, "assets", "platforms");
    Map<String, String> there = children(c, tree, looks);
    byte[] light = big(asset(c, "iisu_icon.png")), dark = big(asset(c, "iisu_dark.png"));
    for (String n : new String[]{"html", "html_custom"}) {
      put(c, tree, looks, n + ".png", light, there);
      put(c, tree, looks, "dark_" + n + ".png", dark, there);
    }
    Store.p(c).edit().putInt("iisuLooks", ICON).apply();
  }
  static final int ICON = 1080; // iiSU's icons, in pixels
  static byte[] big(byte[] png) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    Bitmap.createScaledBitmap(BitmapFactory.decodeByteArray(png, 0, png.length), ICON, ICON, true).compress(Bitmap.CompressFormat.PNG, 100, o);
    return o.toByteArray();
  }

  /** Square icon with the Tundra outline. Games without a picture get their first letter. */
  static byte[] framed(Context c, Bitmap art, String title) throws IOException {
    int z = ICON;
    Bitmap out = Bitmap.createBitmap(z, z, Bitmap.Config.ARGB_8888);
    Canvas v = new Canvas(out);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    v.save();
    Path shape = new Path();
    shape.addRoundRect(new RectF(12, 12, z - 12, z - 12), 68, 68, Path.Direction.CW);
    v.clipPath(shape);
    if (art != null) {
      int s = Math.min(art.getWidth(), art.getHeight()), x = (art.getWidth() - s) / 2, y = (art.getHeight() - s) / 2;
      v.drawBitmap(art, new Rect(x, y, x + s, y + s), new Rect(0, 0, z, z), p);
    } else {
      v.drawColor(0xFF132638);
      p.setColor(0xFFBFEAFF); p.setTextSize(520); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.createFromAsset(c.getAssets(), "TundraPeak.ttf"));
      v.drawText(title.substring(0, title.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT), z / 2f, z / 2f + 184, p);
    }
    v.restore();
    byte[] b = asset(c, "iisu_border.png");
    v.drawBitmap(BitmapFactory.decodeByteArray(b, 0, b.length), null, new Rect(0, 0, z, z), p);
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    out.compress(Bitmap.CompressFormat.PNG, 100, o);
    return o.toByteArray();
  }

  /** iiSU only: one framed icon.png per game, in iiSU's artwork folder. */
  static void syncIisu(Context c, Map<String, String> names) throws Exception {
    String saved = Store.p(c).getString("iisu", "");
    if (saved.isEmpty()) return;
    Uri tree = Uri.parse(saved);
    consoleIcons(c, tree, Store.p(c).getString("iisuDir", ""));
    String dir = path(c, tree, Store.p(c).getString("iisuDir", ""), "assets", "media", "roms", "consoles", "html");
    Map<String, String> folders = children(c, tree, dir);
    JSONObject old = new JSONObject(Store.p(c).getString("iisuArt", "{}")), now = new JSONObject();
    for (Iterator<String> it = old.keys(); it.hasNext();) {
      String id = it.next(), was = old.getJSONObject(id).optString("name");
      if (!was.equals(names.get(id)) && folders.containsKey(was)) drop(c, tree, "icon.png", children(c, tree, folders.get(was)));
    }
    JSONArray games = Store.games(c);
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.getJSONObject(i), was = old.optJSONObject(g.getString("id"));
      String id = g.getString("id"), name = names.containsKey(id) ? names.get(id) : g.optString("base"), art = g.optString("cover");
      if (name == null || name.isEmpty()) continue;
      int hash = (art + "#" + ICON).hashCode(); // a new icon size makes them all again
      if (was == null || !was.optString("name").equals(name) || was.optInt("art") != hash) {
        String spot = folder(c, tree, dir, name, folders);
        put(c, tree, spot, "icon.png", framed(c, picture(c, art), name), children(c, tree, spot));
      }
      now.put(id, new JSONObject().put("name", name).put("art", hash));
    }
    Store.p(c).edit().putString("iisuArt", now.toString()).apply();
  }

  /** The cover as a picture, or null when there is none or it cannot be loaded. */
  static Bitmap picture(Context c, String art) {
    try {
      if (art.isEmpty()) return null;
      byte[] raw = art.startsWith("covers/") ? Store.bytes(new FileInputStream(new File(c.getFilesDir(), art))) : art.startsWith("data:") ? Base64.decode(art.substring(art.indexOf(',') + 1), Base64.DEFAULT) : Store.bytes(Net.open(art));
      Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
      return b == null ? null : Art.scale(b, Art.size(b.getWidth(), b.getHeight())); // frontends get 1080p or more too
    } catch (Exception | OutOfMemoryError e) { return null; }
  }

  // ---- Opening a game another launcher sent ----

  static String nameOf(Context c, Uri u) {
    if ("content".equals(u.getScheme())) try (Cursor q = c.getContentResolver().query(u, new String[]{Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
      if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
    } catch (Exception ignored) {}
    String s = String.valueOf(u.getLastPathSegment());
    return s.substring(Math.max(s.lastIndexOf('/'), s.lastIndexOf(':')) + 1);
  }

  /** Returns the library id to play, adding the game first if it is new. Null when it cannot be opened. */
  static String open(Context c, Intent in) {
    Uri u = in.getData();
    for (String k : new String[]{"rom", "path", "uri"}) {
      String s = u == null ? in.getStringExtra(k) : null;
      if (s != null) u = s.startsWith("/") ? Uri.fromFile(new File(s)) : Uri.parse(s);
    }
    if (u == null) return null;
    String file = nameOf(c, u), base = file.replaceAll("\\.[^.]*$", "");
    try {
      // Tundra's own files are known by name, which also works without permission to read them.
      JSONObject ex = exported(c);
      if (file.toLowerCase(Locale.ROOT).endsWith(EXT)) for (Iterator<String> it = ex.keys(); it.hasNext();) { String id = it.next(); if (ex.getJSONObject(id).optString("name").equals(base) && Store.find(c, id) != null) return id; }
      InputStream data = null;
      try { data = c.getContentResolver().openInputStream(u); } catch (Exception ignored) {}
      if (data == null) { String id = fileId(file); return Store.find(c, id) != null ? id : null; }
      int before = Store.games(c).length();
      String id = take(c, file, data);
      if (Store.games(c).length() > before) syncLater(c);
      return id;
    } catch (Exception e) { return null; }
  }

  static String fileId(String file) { return "f" + Integer.toHexString(file.hashCode()); }

  /** Puts a game file in the library unless it is already there. Returns its id, or null when it holds no game. */
  static String take(Context c, String file, InputStream stream) throws Exception {
    BufferedInputStream in = new BufferedInputStream(stream);
    if (Zips.isZip(in)) {
      if (Store.find(c, fileId(file)) != null) { in.close(); return fileId(file); }
      return Zips.add(c, in, fileId(file), file.replaceAll("\\.[^.]*$", "").replace('_', ' ').trim(), "");
    }
    String text = Store.read(in);
    String base = file.replaceAll("\\.[^.]*$", ""), id = fileId(file), html = text;
    JSONObject f = null, g = new JSONObject();
    // A .tundra file is normally Tundra's own format, but plain HTML with that ending works too.
    if (file.toLowerCase(Locale.ROOT).endsWith(EXT)) try { f = new JSONObject(text); } catch (JSONException plainHtml) {}
    if (f != null) {
      if (f.optString("id").matches("[A-Za-z0-9]{1,40}")) id = f.optString("id"); // ids become file names
      if (Store.find(c, id) != null) return id;
      String url = f.optString("url"), cover = f.optString("cover");
      html = f.optString("html");
      if (!url.matches("(?i)https?://.*")) url = "";
      if (url.isEmpty() && html.isEmpty()) return null;
      g.put("id", id).put("title", f.optString("title", base)).put("url", url).put("cover", cover.startsWith("http") ? cover : "");
    } else {
      if (!text.contains("<")) return null;
      String title = MainActivity.title(html);
      g.put("id", id).put("title", title.isEmpty() ? base : title).put("url", "").put("cover", "").put("file", true).put("base", base);
    }
    if (g.getString("url").isEmpty()) g.put("net", Store.net(html));
    if (g.getString("url").isEmpty()) Store.write(c, id, html); // refreshed each time, so edits to the file show up
    if (Store.find(c, id) == null) Store.add(c, g);
    return id;
  }

  /** Looks through the games folder for files that are not in the library yet. Returns {added, unreadable}. Runs on WORK. */
  static int[] scan(Context c) throws Exception {
    Uri tree = Uri.parse(Store.p(c).getString("folder", ""));
    Map<String, String> files = children(c, tree, DocumentsContract.getTreeDocumentId(tree));
    Map<String, String> covers = files.containsKey("covers") ? children(c, tree, files.get("covers")) : new HashMap<>();
    JSONObject ex = exported(c);
    Set<String> known = new HashSet<>();
    for (Iterator<String> it = ex.keys(); it.hasNext();) { String id = it.next(); if (Store.find(c, id) != null) known.add(ex.getJSONObject(id).optString("name") + EXT); }
    int added = 0, bad = 0;
    for (String file : new TreeSet<>(files.keySet())) {
      if (file.startsWith(".") || file.startsWith("Tundra-backup") || known.contains(file) || !file.matches("(?i).+\\.(tundra|html?|zip)") || file.toLowerCase(Locale.ROOT).endsWith(".zip") && Store.find(c, fileId(file)) != null) continue;
      try {
        int before = Store.games(c).length();
        String id = take(c, file, c.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, files.get(file))));
        if (id == null) { bad++; continue; }
        if (Store.games(c).length() == before) continue;
        added++;
        JSONObject g = Store.find(c, id);
        String base = file.replaceAll("\\.[^.]*$", "");
        if (!g.optBoolean("file") && !file.toLowerCase(Locale.ROOT).endsWith(".zip")) ex.put(id, new JSONObject().put("name", base)); // now managed like any exported game
        if (g.optString("cover").isEmpty() && covers.containsKey(base + ".jpg")) {
          byte[] art = Store.bytes(c.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, covers.get(base + ".jpg"))));
          Art.save(c, id, art);
        }
      } catch (Exception e) { bad++; }
    }
    if (added > 0) { Store.p(c).edit().putString("exported", ex.toString()).apply(); sync(c); }
    return new int[]{added, bad};
  }

  /** Deletes a game. Its file goes too, or the next scan would bring it back. */
  static void remove(Context app, String id) {
    Store.set(app, id, null, null);
    Store.file(app, id).delete();
    Art.clear(app, id, null);
    WORK.execute(() -> Zips.delete(Zips.dir(app, id)));
    Store.p(app).edit().remove("map_" + id).remove("log_" + id).apply();
    WORK.execute(() -> {
      try {
        String saved = Store.p(app).getString("folder", "");
        if (!saved.isEmpty()) {
          Uri tree = Uri.parse(saved);
          Map<String, String> files = children(app, tree, DocumentsContract.getTreeDocumentId(tree));
          for (String n : new ArrayList<>(files.keySet())) if (fileId(n).equals(id)) drop(app, tree, n, files);
        }
        sync(app);
      } catch (Exception e) { android.util.Log.w("Tundra", "Delete failed", e); }
    });
  }
}
