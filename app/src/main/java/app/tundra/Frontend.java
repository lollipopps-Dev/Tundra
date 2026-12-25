package app.tundra;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Base64;
import java.io.*;
import java.net.URL;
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
  static void put(Context c, Uri tree, String dir, String name, byte[] data, Map<String, String> there) throws IOException {
    Uri u = there.containsKey(name) ? DocumentsContract.buildDocumentUriUsingTree(tree, there.get(name))
      : DocumentsContract.createDocument(c.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, dir), "application/octet-stream", name);
    if (u == null) throw new IOException("Could not create " + name);
    try (OutputStream o = c.getContentResolver().openOutputStream(u, "wt")) {
      if (o == null) throw new IOException("Could not write " + name);
      o.write(data);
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
      String id = g.getString("id"), name = names.get(id), art = g.optString("cover");
      if (name == null) continue;
      JSONObject was = old.optJSONObject(id);
      boolean same = was != null && was.optString("name").equals(name);
      if (!same || !files.containsKey(name + EXT)) {
        JSONObject f = new JSONObject().put("tundra", 1).put("id", id).put("title", g.optString("title")).put("url", g.optString("url"));
        if (art.startsWith("http")) f.put("cover", art);
        // The code travels inside the file, so it still works after a reinstall.
        if (g.optString("url").isEmpty()) f.put("html", Store.read(new FileInputStream(Store.file(c, id))));
        put(c, tree, root, name + EXT, f.toString().getBytes(StandardCharsets.UTF_8), files);
      }
      int hash = art.hashCode();
      if (!art.isEmpty() && !(same && was.optInt("art") == hash && covers.containsKey(name + ".jpg"))) {
        try {
          byte[] raw = art.startsWith("data:") ? Base64.decode(art.substring(art.indexOf(',') + 1), Base64.DEFAULT) : Store.bytes(new URL(art).openStream());
          Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
          if (b != null) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 90, o);
            put(c, tree, coverDir, name + ".jpg", o.toByteArray(), covers);
          }
        } catch (Exception ignored) {} // a missing cover must not stop the games
      }
      now.put(id, new JSONObject().put("name", name).put("art", hash));
    }
    Store.p(c).edit().putString("exported", now.toString()).apply();
  }
  static void syncLater(Context c) {
    Context app = c.getApplicationContext();
    WORK.execute(() -> { try { sync(app); } catch (Exception e) { android.util.Log.w("Tundra", "Sync failed", e); } });
  }

  // ---- iiSU: add an HTML console to a copy of its emulator list ----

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
  static void iisu(Context c, Uri picked) throws Exception {
    Object all = new JSONTokener(Store.read(c.getContentResolver().openInputStream(picked))).nextValue();
    JSONArray list = consoles(all);
    if (list == null) throw new IOException("That is not iiSU's emuladores.json");
    for (int i = list.length() - 1; i >= 0; i--) {
      JSONObject one = list.optJSONObject(i);
      if (one != null && one.optString("shortName").equals("html")) list.remove(i);
    }
    list.put(new JSONObject(Store.read(c.getAssets().open("iisu.json"))));
    Uri tree = Uri.parse(Store.p(c).getString("folder", ""));
    String root = DocumentsContract.getTreeDocumentId(tree), dir = folder(c, tree, root, "setup", children(c, tree, root));
    String text = all instanceof JSONArray ? ((JSONArray) all).toString(2) : ((JSONObject) all).toString(2);
    put(c, tree, dir, "emuladores.json", text.getBytes(StandardCharsets.UTF_8), children(c, tree, dir));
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
    String file = nameOf(c, u), base = file.replaceAll("\\.[^.]*$", ""), text = null;
    try { text = Store.read(c.getContentResolver().openInputStream(u)); } catch (Exception ignored) {}
    try {
      if (text == null) { // no permission to read it: the file name is enough for games already in the library
        JSONObject ex = exported(c);
        for (Iterator<String> it = ex.keys(); it.hasNext();) { String id = it.next(); if (ex.getJSONObject(id).optString("name").equals(base) && Store.find(c, id) != null) return id; }
        String id = "f" + Integer.toHexString(file.hashCode());
        return Store.find(c, id) != null ? id : null;
      }
      JSONObject g = new JSONObject();
      String id, html;
      if (file.toLowerCase(Locale.ROOT).endsWith(EXT)) {
        JSONObject f = new JSONObject(text);
        id = f.optString("id");
        if (!id.matches("[A-Za-z0-9]{1,40}")) id = "f" + Integer.toHexString(file.hashCode()); // ids become file names
        if (Store.find(c, id) != null) return id;
        String url = f.optString("url"), cover = f.optString("cover");
        html = f.optString("html");
        if (!url.matches("(?i)https?://.*")) url = "";
        if (url.isEmpty() && html.isEmpty()) return null;
        g.put("id", id).put("title", f.optString("title", base)).put("url", url).put("cover", cover.startsWith("http") ? cover : "");
      } else {
        id = "f" + Integer.toHexString(file.hashCode());
        html = text;
        String title = MainActivity.title(html);
        g.put("id", id).put("title", title.isEmpty() ? base : title).put("url", "").put("cover", "").put("file", true);
      }
      if (g.getString("url").isEmpty()) Store.write(c, id, html); // refreshed each launch, so edits to the file show up
      if (Store.find(c, id) == null) Store.add(c, g);
      return id;
    } catch (Exception e) { return null; }
  }
}
