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
  WebView web; ValueCallback<Uri[]> picker; boolean away; // true while a game or file picker is open

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    web = new WebView(this);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setAllowFileAccess(true);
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
    scan(false);
  }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    Uri u = res == RESULT_OK && data != null ? data.getData() : null;
    if (req == 2) { if (u != null) useFolder(u); return; }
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
    if (!away) web.evaluateJavascript("window.intro&&!document.getElementById('setup')&&intro()", null);
    away = false;
  }
  @Override protected void onResume() { super.onResume(); refresh(); }
  @Override public void onBackPressed() { web.evaluateJavascript("back()", null); }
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
  void refresh() { web.evaluateJavascript("window.render&&render()", null); }
  void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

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
          html = Store.read(c.getInputStream());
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
          .put("title", title.isEmpty() ? "Untitled game" : title).put("cover", cover);
        Store.add(this, g);
        Frontend.syncLater(this);
        toast("Added " + g.getString("title"));
        runOnUiThread(this::refresh);
      } catch (Exception e) { toast("Could not add: " + e.getMessage()); }
    }).start();
  }

  /** Adds every game in the repository's games folder. Title and cover come from the file names. */
  static void shared(String link, JSONArray all) throws Exception {
    String[] p = link.split("/"); // https://raw.githubusercontent.com/owner/repo/branch/games.json
    JSONArray files = new JSONArray(Store.read(new URL("https://api.github.com/repos/" + p[3] + "/" + p[4] + "/contents/games?ref=" + p[5]).openStream()));
    java.util.Map<String, String> art = new java.util.HashMap<>();
    for (int i = 0; i < files.length(); i++) {
      String n = files.getJSONObject(i).getString("name");
      if (n.matches("(?i).+\\.(png|jpe?g|webp)")) art.put(n.replaceAll("\\.[^.]*$", ""), files.getJSONObject(i).getString("download_url"));
    }
    for (int i = 0; i < files.length(); i++) {
      String n = files.getJSONObject(i).getString("name"), base = n.replaceAll("\\.[^.]*$", "");
      if (n.matches("(?i).+\\.html?")) all.put(new JSONObject().put("title", base.replaceAll("[_-]+", " ").trim())
        .put("url", files.getJSONObject(i).getString("download_url")).put("image", art.containsKey(base) ? art.get(base) : ""));
    }
  }

  class Bridge {
    @JavascriptInterface public String games() { return Store.games(MainActivity.this).toString(); }
    @JavascriptInterface public void addUrl(String u, String name, String img) { add(u.trim(), "", name, img); }
    @JavascriptInterface public void addHtml(String h) { add("", h, "", ""); }
    @JavascriptInterface public void rename(String id, String t) { Store.set(MainActivity.this, id, "title", t); Frontend.syncLater(MainActivity.this); }
    @JavascriptInterface public void remove(String id) { Frontend.remove(getApplicationContext(), id); }
    @JavascriptInterface public void setCover(String id, String data) { Store.set(MainActivity.this, id, "cover", data); Frontend.syncLater(MainActivity.this); }
    @JavascriptInterface public void setDesktop(String id, boolean on) { Store.set(MainActivity.this, id, "desktop", on ? "1" : ""); }
    @JavascriptInterface public String report(String id) { return Store.p(MainActivity.this).getString("log_" + id, ""); }
    @JavascriptInterface public void copy(String text) {
      runOnUiThread(() -> {
        ((android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("Tundra", text));
        toast("Copied");
      });
    }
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
    @JavascriptInterface public String getMap(String id) { return Store.p(MainActivity.this).getString("map_" + id, ""); }
    @JavascriptInterface public void setMap(String id, String json) { Store.p(MainActivity.this).edit().putString("map_" + id, json).apply(); }
    @JavascriptInterface public void community() {
      new Thread(() -> {
        try {
          String link = getString(R.string.catalog);
          JSONArray all = new JSONArray(Store.read(new URL(link).openStream()));
          try { shared(link, all); } catch (Exception ignored) {} // games.json still works without the folder
          String list = all.toString();
          runOnUiThread(() -> web.evaluateJavascript("catalog(" + list + ")", null));
        } catch (Exception e) { toast("Community library unavailable"); }
      }).start();
    }
  }
}
