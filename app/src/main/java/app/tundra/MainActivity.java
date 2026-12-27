package app.tundra;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;
import org.json.*;

public class MainActivity extends Activity {
  static volatile boolean working; // a backup or restore is running
  WebView web; ValueCallback<Uri[]> picker; boolean away; // true while a game or file picker is open

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    if (!working) Backup.recover(this); // Tundra was closed in the middle of a restore
    String job = Store.p(this).getString("job", "");
    if (job.isEmpty()) { show(); return; }
    // A backup or restore was asked for: do it now, before the web view opens the save files.
    Store.p(this).edit().remove("job").commit();
    android.widget.TextView wait = new android.widget.TextView(this);
    wait.setText(job.startsWith("backup|") ? "Saving your backup..." : "Restoring your backup...");
    wait.setTypeface(android.graphics.Typeface.createFromAsset(getAssets(), "TundraPeak.ttf"));
    wait.setTextColor(0xFFEAF6FF); wait.setTextSize(22); wait.setGravity(android.view.Gravity.CENTER); wait.setBackgroundColor(0xFF0B1622);
    setContentView(wait);
    working = true;
    new Thread(() -> {
      String said = Backup.run(getApplicationContext(), job);
      working = false;
      runOnUiThread(() -> { if (!isDestroyed()) { show(); toast(said); } });
    }).start();
  }
  void show() {
    web = new WebView(this);
    if (android.os.Build.VERSION.SDK_INT >= 26) web.setDefaultFocusHighlightEnabled(false); // Android would tint the whole screen on a button press
    web.setVerticalScrollBarEnabled(false); web.setHorizontalScrollBarEnabled(false); // back on after the intro
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setAllowFileAccess(true);
    web.getSettings().setMediaPlaybackRequiresUserGesture(false); // menu sounds also play for gamepad buttons
    web.getSettings().setAllowFileAccessFromFileURLs(true);
    web.addJavascriptInterface(new Bridge(), "T");
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (picker != null) picker.onReceiveValue(null);
        picker = cb;
        away = true;
        try { startActivityForResult(p.createIntent(), 1); }
        catch (Exception e) { picker = null; return false; }
        return true;
      }
    });
    setContentView(web);
    web.loadUrl("file:///android_asset/index.html");
    Frontend.WORK.execute(() -> Store.checkNet(getApplicationContext()));
    art(true);
    scan(false);
  }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    Uri u = res == RESULT_OK && data != null ? data.getData() : null;
    if (req == 2) { if (u != null) useFolder(u); return; }
    if (req == 4) { if (u != null) importFile(u); return; }
    if (req == 5) { if (u != null) Backup.schedule(this, "backup", u); return; }
    if (req == 6) { if (u != null) Backup.schedule(this, "restore", u); return; }
    if (req == 3) { if (u != null) prepareIisu(u); return; }
    if (picker != null) picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
    picker = null;
  }
  void useFolder(Uri u) {
    try {
      getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
      Store.p(this).edit().putString("folder", u.toString()).remove("exported").apply();
      sync();
      scan(false);
    } catch (Exception e) { toast("Could not use that folder: " + e.getMessage()); }
  }
  void sync() {
    Frontend.WORK.execute(() -> {
      try { Frontend.sync(getApplicationContext()); toast("Games folder is up to date"); }
      catch (Exception e) { toast("Could not update the games folder. Choose it again."); }
      runOnUiThread(this::refresh);
    });
  }
  /** Adds games found in the player's folder. When quiet, speaks up only if there is news. */
  void scan(boolean asked) {
    if (Store.p(this).getString("folder", "").isEmpty()) return;
    Frontend.WORK.execute(() -> {
      try {
        int[] r = Frontend.scan(getApplicationContext());
        if (r[0] > 0) art(false);
        String bad = r[1] == 0 ? "" : r[1] == 1 ? ". 1 file could not be read" : ". " + r[1] + " files could not be read";
        if (asked || r[0] > 0) toast((r[0] == 0 ? "No new games" : r[0] == 1 ? "Found 1 new game" : "Found " + r[0] + " new games") + bad);
      } catch (Exception e) { if (asked) toast("Could not read your games folder. Tap the Tundra logo to choose it again."); }
      runOnUiThread(() -> web.evaluateJavascript("window.scanned&&scanned()", null));
    });
  }
  void prepareIisu(Uri u) {
    Frontend.WORK.execute(() -> {
      try {
        getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        Frontend.connectIisu(getApplicationContext(), u); iisuDone("");
      }
      catch (Exception e) { iisuDone(e instanceof org.json.JSONException ? "I could not read iiSU's emulator list." : e.getMessage() + "."); }
    });
  }
  void iisuDone(String error) {
    String js = "iisuReady(" + JSONObject.quote(String.valueOf(error)) + ")";
    runOnUiThread(() -> web.evaluateJavascript(js, null));
  }
  void pick(Intent i, int req) {
    away = true;
    runOnUiThread(() -> { try { startActivityForResult(i, req); } catch (Exception e) { toast("This device has no file picker"); } });
  }
  @Override protected void onRestart() {
    super.onRestart();
    if (web == null) return;
    if (!away) web.evaluateJavascript("window.intro&&!document.getElementById('setup')&&intro()", null);
    away = false;
  }
  @Override protected void onResume() { super.onResume(); front = true; refresh(); say("window.away&&away(false)"); }
  @Override protected void onPause() { super.onPause(); front = false; say("window.away&&away(true)"); }
  @Override public void onBackPressed() { if (web != null) web.evaluateJavascript("back()", null); }
  @Override public boolean dispatchKeyEvent(KeyEvent e) {
    int k;
    switch (e.getKeyCode()) {
      case KeyEvent.KEYCODE_BUTTON_A: k = KeyEvent.KEYCODE_ENTER; break;
      case KeyEvent.KEYCODE_BUTTON_B: k = KeyEvent.KEYCODE_ESCAPE; break;
      case KeyEvent.KEYCODE_BUTTON_X: k = KeyEvent.KEYCODE_F1; break;
      case KeyEvent.KEYCODE_BUTTON_Y: k = KeyEvent.KEYCODE_F2; break;
      case KeyEvent.KEYCODE_BUTTON_L1: k = KeyEvent.KEYCODE_PAGE_UP; break;
      case KeyEvent.KEYCODE_BUTTON_R1: k = KeyEvent.KEYCODE_PAGE_DOWN; break;
      default: return super.dispatchKeyEvent(e);
    }
    if (e.getRepeatCount() > 0) return true; // holding a button must not press twice
    return super.dispatchKeyEvent(new KeyEvent(e.getAction(), k));
  }
  @Override public void onWindowFocusChanged(boolean f) {
    super.onWindowFocusChanged(f);
    if (f) getWindow().getDecorView().setSystemUiVisibility(5894);
  }
  void refresh() { if (web != null) web.evaluateJavascript("window.render&&render()", null); }
  boolean front; // Tundra is on screen, so messages can use its own look
  void toast(String s) {
    runOnUiThread(() -> {
      if (front && web != null) web.evaluateJavascript("said(" + JSONObject.quote(s) + ")", null);
      else Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    });
  }

  static String first(String html, String... regex) {
    for (String r : regex) {
      Matcher m = Pattern.compile(r, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
      if (m.find()) return android.text.Html.fromHtml(m.group(1)).toString().trim();
    }
    return "";
  }

  static String title(String html) {
    return first(html, "<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)",
      "<title[^>]*>(.*?)</title>", "<h1[^>]*>([^<]+)</h1>");
  }

  /** An HTML or ZIP file the player picked. */
  void importFile(Uri u) {
    toast("Adding your game...");
    new Thread(() -> {
      try {
        String file = Frontend.nameOf(this, u), base = file.replaceAll("\\.[^.]*$", "").replace('_', ' ').trim();
        BufferedInputStream in = new BufferedInputStream(getContentResolver().openInputStream(u));
        if (!Zips.isZip(in)) {
          String html = Store.read(in);
          if (!html.contains("<")) throw new IOException("that is not an HTML or ZIP file");
          add("", html, title(html).isEmpty() ? base : "", ""); return;
        }
        added(Zips.add(this, in, "g" + System.currentTimeMillis(), "", ""), base);
      } catch (Exception e) { toast("Could not add: " + e.getMessage()); }
    }).start();
  }
  void added(String id, String fallback) {
    JSONObject g = Store.find(this, id);
    if (g != null && g.optString("title").equals("Untitled game") && !fallback.isEmpty()) Store.set(this, id, "title", fallback);
    Frontend.syncLater(this);
    art(false);
    toast("Added " + (g == null ? "your game" : Store.find(this, id).optString("title")));
    runOnUiThread(this::refresh);
  }

  // ---- Updates ----
  static volatile boolean redrawing;
  /** Stores a cover the graphics chip made sharp (data), or makes one here, slowly, without it. */
  void redraw(String id, String raw, String data) {
    if (redrawing) return;
    redrawing = true;
    android.content.Context app = getApplicationContext();
    new Thread(() -> {
      try {
        android.graphics.Bitmap b = null;
        try {
          if (data != null) { byte[] d = android.util.Base64.decode(data.substring(data.indexOf(',') + 1), 0); b = android.graphics.BitmapFactory.decodeByteArray(d, 0, d.length); }
          else {
            android.graphics.Bitmap small = android.graphics.BitmapFactory.decodeFile(new File(getFilesDir(), raw).getPath());
            int w = small.getWidth(), h = small.getHeight();
            int[] px = new int[w * h];
            small.getPixels(px, 0, w, 0, 0, w, h);
            px = new Sharp(getAssets().open("sharp.bin")).grow(px, w, h, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            b = android.graphics.Bitmap.createBitmap(px, w * 4, h * 4, android.graphics.Bitmap.Config.ARGB_8888);
          }
        } catch (Exception | OutOfMemoryError e) { android.util.Log.w("Tundra", "Sharper cover", e); }
        if (Art.sharpened(app, id, raw, b)) Frontend.syncLater(app);
      } catch (Exception | OutOfMemoryError e) { android.util.Log.w("Tundra", "Sharper cover", e); }
      finally { redrawing = false; }
      runOnUiThread(this::refresh);
      say("window.sharpen&&sharpen()");
    }).start();
  }
  void checkUpdate(boolean asked) {
    new Thread(() -> {
      String js;
      try { JSONObject u = Updater.check(this); js = "updateFound(" + (u == null ? "null" : u) + "," + asked + ")"; }
      catch (Exception e) { js = asked ? "updateFailed(" + JSONObject.quote("I could not check for updates. " + e.getMessage()) + ")" : ""; }
      say(js);
    }).start();
  }
  void installUpdate(String url) {
    if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
      away = true;
      startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
      say("updatePermission()"); return;
    }
    new Thread(() -> {
      try { Updater.install(getApplicationContext(), url, n -> say("updateProgress(" + n + ")")); away = true; say("updateReady()"); }
      catch (Exception e) { say("updateFailed(" + JSONObject.quote("The update did not work. " + e.getMessage()) + ")"); }
    }).start();
  }
  void say(String js) { runOnUiThread(() -> { if (web != null && !js.isEmpty()) web.evaluateJavascript(js, null); }); }

  /** Downloads and parses off the UI thread, then adds to the library. */
  void add(String url, String code, String name, String image) {
    new Thread(() -> {
      try {
        String html = code, link = url;
        if (!link.isEmpty()) {
          if (!link.startsWith("http://") && !link.startsWith("https://")) link = "https://" + link;
          HttpURLConnection c = (HttpURLConnection) new URL(link).openConnection();
          c.setConnectTimeout(10000); c.setReadTimeout(20000);
          if (c.getResponseCode() >= 400) throw new IOException("Server said " + c.getResponseCode());
          String type = String.valueOf(c.getContentType());
          link = c.getURL().toString();
          BufferedInputStream in = new BufferedInputStream(c.getInputStream());
          if (Zips.isZip(in)) {
            String made = Zips.add(this, in, "g" + System.currentTimeMillis(), name, image);
            if (!name.isEmpty()) Store.set(this, made, "from", url); // remembers the community game, even if renamed later
            added(made, Uri.decode(link.replaceAll("[?#].*$", "").replaceAll("^.*/", "").replaceAll("\\.[^.]*$", ""))); return;
          }
          html = Store.read(in);
          // Raw code hosts send text/plain: keep a local copy so it runs as a page.
          if (type.startsWith("text/plain")) link = "";
        }
        String title = !name.isEmpty() ? name : title(html);
        String cover = !image.isEmpty() ? image : first(html,
          "<meta[^>]+(?:og:image|twitter:image)[\"'][^>]+content=[\"']([^\"']+)",
          "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:og:image|twitter:image)",
          "<link[^>]+apple-touch-icon[^>]+href=[\"']([^\"']+)");
        if (!cover.isEmpty() && !cover.startsWith("data:")) {
          if (!link.isEmpty()) cover = new URL(new URL(link), cover).toString();
          else if (!cover.startsWith("http")) cover = "";
        }
        String id = "g" + System.currentTimeMillis();
        if (link.isEmpty()) Store.write(this, id, html);
        JSONObject g = new JSONObject().put("id", id).put("url", link)
          .put("title", title.isEmpty() ? "Untitled game" : title).put("cover", cover).put("net", link.isEmpty() ? Store.net(html) : "web");
        if (!name.isEmpty() && !url.isEmpty()) g.put("from", url);
        Store.add(this, g);
        Frontend.syncLater(this);
        art(false);
        toast("Added " + g.getString("title"));
        runOnUiThread(this::refresh);
      } catch (Exception e) { toast("Could not add: " + e.getMessage()); }
    }).start();
  }

  static volatile JSONArray known = new JSONArray(); // the last Community list seen
  static volatile long knownAt;

  /** The Community list: straight from the repository, else the copy made with the latest release, else the last one that worked. */
  static JSONArray loadCommunity(android.content.Context c) throws Exception {
    if (known.length() > 0 && System.currentTimeMillis() - knownAt < 60000) return known; // GitHub limits how often we may ask
    String link = c.getString(R.string.catalog);
    JSONArray all = null; Exception why = null; boolean folder = false;
    try { all = new JSONArray(Store.read(Net.open(link))); } catch (Exception e) { why = e; } // unreachable, or a typo in games.json
    try { JSONArray files = new JSONArray(); shared(link, files); folder = true; if (all == null) all = new JSONArray(); for (int i = 0; i < files.length(); i++) all.put(files.getJSONObject(i)); }
    catch (Exception e) { if (why == null) why = e; }
    if (!folder) try { all = new JSONArray(Store.read(Net.open("https://github.com/" + Updater.releases(c) + "/releases/latest/download/community.json"))); folder = true; } catch (Exception ignored) {}
    File saved = new File(c.getFilesDir(), "community.json");
    if (folder) {
      known = all; knownAt = System.currentTimeMillis();
      try (OutputStream o = new FileOutputStream(saved)) { o.write(all.toString().getBytes(StandardCharsets.UTF_8)); }
      return all;
    }
    if (saved.exists()) return known = new JSONArray(Store.read(new FileInputStream(saved)));
    if (all != null && all.length() > 0) return known = all;
    throw why == null ? new IOException("no answer") : why;
  }
  /** Gives games their Community covers, then updates the frontends. */
  void art(boolean fetch) {
    android.content.Context app = getApplicationContext();
    Frontend.WORK.execute(() -> {
      try { if (fetch) loadCommunity(app); } catch (Exception ignored) {} // offline: keep what we have
      int changed = Art.apply(app, known) + Art.sharpen(app);
      say("window.sharpen&&sharpen()");
      if (changed == 0) return;
      try { Frontend.sync(app); } catch (Exception ignored) {}
      runOnUiThread(this::refresh);
    });
  }

  /** Adds every game in the repository's games folder. Title and cover come from the file names. */
  static void shared(String link, JSONArray all) throws Exception {
    String[] p = link.split("/"); // https://raw.githubusercontent.com/owner/repo/branch/games.json
    JSONArray files = new JSONArray(Store.read(Net.open("https://api.github.com/repos/" + p[3] + "/" + p[4] + "/contents/games?ref=" + p[5])));
    java.util.Map<String, JSONObject> art = new java.util.HashMap<>();
    for (int i = 0; i < files.length(); i++) {
      String n = files.getJSONObject(i).getString("name");
      if (n.matches("(?i).+\\.(png|jpe?g|webp)")) art.put(n.replaceAll("\\.[^.]*$", ""), files.getJSONObject(i));
    }
    for (int i = 0; i < files.length(); i++) {
      String n = files.getJSONObject(i).getString("name"), base = n.replaceAll("\\.[^.]*$", "");
      if (n.matches("(?i).+\\.(html?|zip)")) all.put(new JSONObject().put("title", base.replaceAll("[_-]+", " ").trim())
        .put("url", files.getJSONObject(i).getString("download_url")).put("image", art.containsKey(base) ? art.get(base).getString("download_url") : "").put("sha", art.containsKey(base) ? art.get(base).optString("sha") : ""));
    }
  }

  class Bridge {
    @JavascriptInterface public String games() {
      JSONArray a = Store.games(MainActivity.this);
      String at = Uri.fromFile(getFilesDir()) + "/";
      for (int i = 0; i < a.length(); i++) for (String k : new String[]{"cover", "thumb"}) {
        JSONObject g = a.optJSONObject(i);
        if (g.optString(k).startsWith("covers/")) try { g.put(k, at + g.optString(k)); } catch (JSONException ignored) {}
      }
      return a.toString();
    }
    @JavascriptInterface public void addUrl(String u, String name, String img) { add(u.trim(), "", name, img); }
    @JavascriptInterface public void addHtml(String h) { add("", h, "", ""); }
    @JavascriptInterface public void rename(String id, String t) { Store.set(MainActivity.this, id, "title", t); Frontend.syncLater(MainActivity.this); }
    @JavascriptInterface public void remove(String id) { Frontend.remove(getApplicationContext(), id); }
    @JavascriptInterface public void setCover(String id, String data) {
      Store.set(MainActivity.this, id, "coverBy", "me");
      Frontend.WORK.execute(() -> {
        try {
          if (!Art.save(getApplicationContext(), id, android.util.Base64.decode(data.substring(data.indexOf(',') + 1), 0))) throw new IOException("that is not a picture");
          say("window.sharpen&&sharpen()");
          Frontend.sync(getApplicationContext());
        } catch (Exception | OutOfMemoryError e) { toast("Could not use that picture: " + e.getMessage()); }
        runOnUiThread(MainActivity.this::refresh);
      });
    }
    /** Forgets the chosen cover: Community's is used again, or a new screenshot on the next play. */
    @JavascriptInterface public void autoCover(String id) {
      for (String k : new String[]{"cover", "thumb", "coverBy", "coverFrom", "coverWeb", "raw"}) Store.set(MainActivity.this, id, k, "");
      Frontend.syncLater(MainActivity.this); art(true);
    }
    @JavascriptInterface public void setFavorite(String id, boolean on) { Store.set(MainActivity.this, id, "fav", on ? "1" : ""); }
    @JavascriptInterface public String pref(String k) { return Store.p(MainActivity.this).getString("ui_" + k, ""); }
    @JavascriptInterface public void setPref(String k, String v) { Store.p(MainActivity.this).edit().putString("ui_" + k, v).apply(); }
    @JavascriptInterface public boolean online() { return GameActivity.online(MainActivity.this); }
    @JavascriptInterface public void scrollBar(boolean on) { runOnUiThread(() -> web.setVerticalScrollBarEnabled(on)); }
    @JavascriptInterface public void setDesktop(String id, boolean on) { Store.set(MainActivity.this, id, "desktop", on ? "1" : ""); }
    @JavascriptInterface public void setBoost(String id, String level) { Store.boost(MainActivity.this, id, level); }
    /** The player's own answer to where a game works: "", "off", "both" or "web". */
    @JavascriptInterface public void setNet(String id, String v) { Store.set(MainActivity.this, id, "netBy", v); }
    @JavascriptInterface public boolean front() { return front; }
    @JavascriptInterface public boolean musicBusy() { return ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).isMusicActive(); }

    // ---- Sharper covers: sharp.js does the work on the graphics chip, or Sharp.java when that fails ----
    @JavascriptInterface public String sharpNext() {
      JSONObject g = redrawing ? null : Art.waiting(MainActivity.this);
      if (g == null) return "";
      try { return new JSONObject().put("id", g.getString("id")).put("raw", g.getString("raw")).put("data", base64(new FileInputStream(new File(getFilesDir(), g.getString("raw"))))).toString(); }
      catch (Exception e) { return ""; }
    }
    @JavascriptInterface public String sharpNet() { try { return base64(getAssets().open("sharp.bin")); } catch (IOException e) { return ""; } }
    @JavascriptInterface public void sharpDone(String id, String raw, String data) { redraw(id, raw, data); }
    @JavascriptInterface public void sharpSlow(String id, String raw) { redraw(id, raw, null); }
    String base64(InputStream in) throws IOException { return android.util.Base64.encodeToString(Store.bytes(in), android.util.Base64.NO_WRAP); }
    @JavascriptInterface public String report(String id) { return Store.p(MainActivity.this).getString("log_" + id, ""); }
    @JavascriptInterface public void copy(String text) {
      runOnUiThread(() -> {
        ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Tundra", text));
        toast("Copied");
      });
    }
    @JavascriptInterface public void pickGame() { pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 4); }
    @JavascriptInterface public void backup() {
      pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
        .putExtra(Intent.EXTRA_TITLE, "Tundra-backup-" + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date()) + ".zip"), 5);
    }
    @JavascriptInterface public void restore() { pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 6); }
    @JavascriptInterface public String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }
    @JavascriptInterface public void checkUpdate(boolean asked) { MainActivity.this.checkUpdate(asked); }
    @JavascriptInterface public void installUpdate(String url) { runOnUiThread(() -> MainActivity.this.installUpdate(url)); }
    @JavascriptInterface public void scan() { MainActivity.this.scan(true); }
    @JavascriptInterface public String folder() {
      String f = Store.p(MainActivity.this).getString("folder", "");
      return f.isEmpty() ? "" : String.valueOf(Uri.parse(f).getLastPathSegment()).replaceFirst("^[^:]*:", "");
    }
    @JavascriptInterface public void pickFolder() { pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 2); }
    @JavascriptInterface public boolean seen() { return !Store.p(MainActivity.this).getString("seen", "").isEmpty(); }
    @JavascriptInterface public void setSeen() { Store.p(MainActivity.this).edit().putString("seen", "1").apply(); }
    @JavascriptInterface public void syncNow() { sync(); }
    @JavascriptInterface public void iisu() {
      if (folder().isEmpty()) { toast("Choose your games folder first"); return; }
      // Opens the picker already inside iiSU's folder where Android allows it.
      pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra("android.provider.extra.INITIAL_URI",
        Uri.parse("content://com.android.externalstorage.documents/document/primary%3AAndroid%2Fmedia%2Fcom.iisulauncher%2FiiSULauncher")), 3);
    }
    @JavascriptInterface public void play(String id) { away = true; startActivity(new Intent(MainActivity.this, GameActivity.class).putExtra("id", id)); }
    @JavascriptInterface public String getMap(String id) { return Store.map(MainActivity.this, id).toString(); }
    @JavascriptInterface public void setMap(String id, String json) { Store.p(MainActivity.this).edit().putString("map_" + id, json).apply(); }
    @JavascriptInterface public void community() {
      new Thread(() -> {
        try {
          JSONArray all = loadCommunity(getApplicationContext());
          art(false);
          String list = all.toString();
          runOnUiThread(() -> web.evaluateJavascript("catalog(" + list + ")", null));
        } catch (Exception e) {
          boolean net = GameActivity.online(MainActivity.this);
          say("communityFailed(" + JSONObject.quote(net ? "I could not reach the Community on GitHub (" + e.getMessage() + ")." : "You are offline. Community needs internet the first time.") + ")");
        }
      }).start();
    }
  }
}
