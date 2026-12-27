package app.tundra;
import android.content.*;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** One file with the library, covers, controls and save progress. Website logins (cookies) are left out.
    Runs right after a restart, before any web view opens: the save files must not be in use. */
class Backup {
  static final String INFO = "tundra-backup.json";
  static final String[] SAVES = {"app_webview/Default/Local Storage", "app_webview/Default/IndexedDB", "app_webview/Local Storage", "app_webview/IndexedDB"};

  /** Remembers what to do, then restarts Tundra to do it. */
  static void schedule(android.app.Activity a, String what, Uri file) {
    a.getContentResolver().takePersistableUriPermission(file, what.equals("backup") ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : Intent.FLAG_GRANT_READ_URI_PERMISSION);
    Store.p(a).edit().putString("job", what + "|" + file).commit();
    a.startActivity(Intent.makeRestartActivityTask(new ComponentName(a, MainActivity.class)));
    Runtime.getRuntime().exit(0);
  }

  /** Does the remembered job, if any. Returns what to tell the player. */
  static String run(Context c, String job) {
    boolean save = job.startsWith("backup|");
    Uri file = Uri.parse(job.substring(job.indexOf('|') + 1));
    try {
      if (save) make(c, c.getContentResolver().openOutputStream(file, "wt")); else restore(c, c.getContentResolver().openInputStream(file));
      return save ? "Backup saved" : "Backup restored";
    } catch (Exception e) { return (save ? "Could not save the backup: " : "Could not restore, nothing was changed: ") + e.getMessage(); }
    finally {
      try { c.getContentResolver().releasePersistableUriPermission(file, save ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
    }
  }

  static void make(Context c, OutputStream out) throws Exception {
    if (out == null) throw new IOException("the file could not be opened");
    JSONObject maps = new JSONObject();
    for (Map.Entry<String, ?> e : Store.p(c).getAll().entrySet()) if (e.getKey().startsWith("map_")) maps.put(e.getKey(), String.valueOf(e.getValue()));
    try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(out))) {
      z.setLevel(3);
      z.putNextEntry(new ZipEntry(INFO));
      z.write(new JSONObject().put("tundraBackup", 1).put("games", Store.games(c)).put("maps", maps).toString().getBytes(StandardCharsets.UTF_8));
      z.closeEntry();
      File[] mine = c.getFilesDir().listFiles();
      if (mine != null) for (File f : mine) if (game(f)) Zips.tree(z, f, "files/" + f.getName());
      for (String s : SAVES) { File f = new File(c.getDataDir(), s); if (f.isDirectory()) Zips.tree(z, f, "saves/" + s); }
    }
  }
  static boolean game(File f) { return f.getName().matches("covers|zip_[A-Za-z0-9]+|[A-Za-z0-9]+\\.html"); }

  // ---- Restore: the old library waits in tmp_undo until the new one is completely in place ----
  static File undo(Context c) { return new File(c.getFilesDir(), "tmp_undo"); }
  static void step(Context c, int n) throws IOException { if (!Store.p(c).edit().putInt("undo", n).commit()) throw new IOException("the storage is full"); }
  static void move(File from, File to) throws IOException {
    to.getParentFile().mkdirs();
    if (!from.renameTo(to)) throw new IOException("a file could not be moved");
  }
  /** Puts the old library back if a restore was cut short. "undo" in the settings: 1 while the old files move out, 2 while the new ones move in, none when done. */
  static void recover(Context c) {
    int step = Store.p(c).getInt("undo", 0);
    if (step > 0) {
      if (step == 2) { File[] half = c.getFilesDir().listFiles(); if (half != null) for (File f : half) if (game(f)) Zips.delete(f); }
      File[] old = new File(undo(c), "files").listFiles();
      if (old != null) for (File f : old) f.renameTo(new File(c.getFilesDir(), f.getName()));
      for (String s : SAVES) {
        File from = new File(undo(c), "saves/" + s), to = new File(c.getDataDir(), s);
        if (from.isDirectory()) { Zips.delete(to); to.getParentFile().mkdirs(); from.renameTo(to); }
      }
      Store.p(c).edit().remove("undo").commit();
    }
    Zips.delete(undo(c));
  }

  static void restore(Context c, InputStream in) throws Exception {
    if (in == null) throw new IOException("the file could not be opened");
    File tmp = new File(c.getFilesDir(), "tmp_restore");
    Zips.delete(tmp);
    try {
      JSONObject info = null;
      try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(in))) {
        for (ZipEntry e; (e = z.getNextEntry()) != null;) {
          if (e.isDirectory()) continue;
          File f = Zips.inside(tmp, e.getName());
          f.getParentFile().mkdirs();
          try (OutputStream o = new FileOutputStream(f)) { Zips.copy(z, o); }
          if (e.getName().equals(INFO)) info = new JSONObject(new String(Files.all(f), StandardCharsets.UTF_8));
          else if (info == null) break; // ours always starts with the info file
        }
      }
      if (info == null || !info.has("tundraBackup")) throw new IOException("this is not a Tundra backup");
      JSONArray games = info.getJSONArray("games");
      JSONObject maps = info.getJSONObject("maps");
      for (int i = 0; i < games.length(); i++) if (!games.getJSONObject(i).getString("id").matches("[A-Za-z0-9]{1,40}")) throw new IOException("this backup is damaged");
      for (int i = 0; i < games.length(); i++) games.getJSONObject(i).remove("saved"); // the browser's copies of a game's files are not in the backup
      // Everything was read successfully: swap it in.
      Zips.delete(undo(c));
      step(c, 1);
      File[] mine = c.getFilesDir().listFiles();
      if (mine != null) for (File f : mine) if (game(f)) move(f, new File(undo(c), "files/" + f.getName()));
      for (String s : SAVES) {
        File now = new File(c.getDataDir(), s);
        if (new File(tmp, "saves/" + s).isDirectory() && now.isDirectory()) move(now, new File(undo(c), "saves/" + s));
      }
      step(c, 2);
      File[] fresh = new File(tmp, "files").listFiles();
      if (fresh != null) for (File f : fresh) if (game(f)) move(f, new File(c.getFilesDir(), f.getName()));
      for (String s : SAVES) {
        File from = new File(tmp, "saves/" + s), to = new File(c.getDataDir(), s);
        if (!from.isDirectory()) continue;
        Zips.delete(to); move(from, to);
      }
      SharedPreferences.Editor p = Store.p(c).edit().putString("games", games.toString()).remove("undo");
      for (String k : Store.p(c).getAll().keySet()) if (k.startsWith("map_")) p.remove(k);
      for (Iterator<String> it = maps.keys(); it.hasNext();) { String k = it.next(); if (k.startsWith("map_")) p.putString(k, maps.getString(k)); }
      Map<String, ?> was = new HashMap<>(Store.p(c).getAll());
      if (!p.commit()) { // the settings keep the new values in memory even then: take them back
        for (Iterator<String> it = maps.keys(); it.hasNext();) p.remove(it.next());
        for (Map.Entry<String, ?> e : was.entrySet()) if (e.getKey().startsWith("map_") || e.getKey().equals("games")) p.putString(e.getKey(), String.valueOf(e.getValue()));
        p.putInt("undo", 2).commit();
        throw new IOException("the storage is full");
      }
    } finally { recover(c); Zips.delete(tmp); } // after a problem this puts the old library back
  }

  static class Files {
    static byte[] all(File f) throws IOException {
      try (InputStream i = new FileInputStream(f); ByteArrayOutputStream o = new ByteArrayOutputStream()) { Zips.copy(i, o); return o.toByteArray(); }
    }
  }
}
