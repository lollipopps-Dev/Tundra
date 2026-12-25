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
  }
  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (picker != null) picker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
    picker = null;
  }
  @Override protected void onRestart() {
    super.onRestart();
    if (!away) web.evaluateJavascript("window.intro&&intro()", null);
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
        String title = !name.isEmpty() ? name : first(html,
          "<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)",
          "<title[^>]*>(.*?)</title>", "<h1[^>]*>([^<]+)</h1>");
        String cover = !image.isEmpty() ? image : first(html,
          "<meta[^>]+(?:og:image|twitter:image)[\"'][^>]+content=[\"']([^\"']+)",
          "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:og:image|twitter:image)",
          "<link[^>]+apple-touch-icon[^>]+href=[\"']([^\"']+)");
        if (!cover.isEmpty() && !cover.startsWith("data:")) {
          if (!link.isEmpty()) cover = new URL(new URL(link), cover).toString();
          else if (!cover.startsWith("http")) cover = "";
        }
        String id = "g" + System.currentTimeMillis();
        if (link.isEmpty()) try (OutputStream o = new FileOutputStream(Store.file(this, id))) {
          o.write(html.getBytes(StandardCharsets.UTF_8));
        }
        JSONObject g = new JSONObject().put("id", id).put("url", link)
          .put("title", title.isEmpty() ? "Untitled game" : title).put("cover", cover);
        synchronized (Store.class) { Store.save(this, Store.games(this).put(g)); }
        toast("Added " + g.getString("title"));
        runOnUiThread(this::refresh);
      } catch (Exception e) { toast("Could not add: " + e.getMessage()); }
    }).start();
  }

  class Bridge {
    @JavascriptInterface public String games() { return Store.games(MainActivity.this).toString(); }
    @JavascriptInterface public void addUrl(String u, String name, String img) { add(u.trim(), "", name, img); }
    @JavascriptInterface public void addHtml(String h) { add("", h, "", ""); }
    @JavascriptInterface public void rename(String id, String t) { Store.set(MainActivity.this, id, "title", t); }
    @JavascriptInterface public void remove(String id) { Store.set(MainActivity.this, id, null, null); Store.file(MainActivity.this, id).delete(); }
    @JavascriptInterface public void play(String id) { away = true; startActivity(new Intent(MainActivity.this, GameActivity.class).putExtra("id", id)); }
    @JavascriptInterface public String getMap(String id) { return Store.p(MainActivity.this).getString("map_" + id, ""); }
    @JavascriptInterface public void setMap(String id, String json) { Store.p(MainActivity.this).edit().putString("map_" + id, json).apply(); }
    @JavascriptInterface public void community() {
      new Thread(() -> {
        try {
          String list = new JSONArray(Store.read(new URL(getString(R.string.catalog)).openStream())).toString();
          runOnUiThread(() -> web.evaluateJavascript("catalog(" + list + ")", null));
        } catch (Exception e) { toast("Community library unavailable"); }
      }).start();
    }
  }
}
