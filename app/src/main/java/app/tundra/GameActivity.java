package app.tundra;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import java.io.*;
import java.util.*;
import org.json.*;

public class GameActivity extends Activity {
  WebView web, menu; FrameLayout root; boolean open; // open: the pause menu is showing
  volatile String id; JSONObject map = new JSONObject(); String mouseJs = "", boostJs = "", boost = "";
  boolean early; androidx.webkit.ScriptHandler boosting; // Tundra Boost's script, while a boosted game runs
  final List<String> log = new ArrayList<>(); long began; // what went wrong, for the problem report
  final Set<String> held = new HashSet<>(), raw = new HashSet<>();
  final Handler handler = new Handler(Looper.getMainLooper());
  final Set<String> parts = Collections.synchronizedSet(new LinkedHashSet<>()); // files the game loaded from the internet
  WebView checker; boolean without; volatile int missing; // without: started with no internet. missing: files it could not get then
  volatile boolean went; int refused; boolean talked, warned; // online: loaded files, servers that did not answer, a server that did
  float stickX, stickY; boolean ticking; // the stick that moves the mouse

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    try { mouseJs = Store.read(getAssets().open("mouse.js")); boostJs = Store.read(getAssets().open("boost.js")); } catch (IOException ignored) {}
    root = new FrameLayout(this);
    web = new WebView(this);
    if (android.os.Build.VERSION.SDK_INT >= 26) web.setDefaultFocusHighlightEnabled(false); // Android would tint the whole screen on a button press
    root.addView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setDatabaseEnabled(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
    s.setAllowFileAccess(false);
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); // many games load from a second site
    early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
    if (early) WebViewCompat.addDocumentStartJavaScript(web, mouseJs, Collections.singleton("*"));
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        String scheme = String.valueOf(r.getUrl().getScheme());
        if (scheme.equals("http") || scheme.equals("https")) return false;
        note("Blocked a link to another app: " + scheme); // app-store links would replace the game with an error page
        return true;
      }
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        String mine = id, host = String.valueOf(r.getUrl().getHost());
        String asked = r.getUrl().toString();
        if (mine != null && asked.startsWith("http") && !host.endsWith(".tundra.invalid") && !Store.extra(asked)) {
          if ("GET".equals(r.getMethod()) && parts.size() < 500) parts.add(asked.replaceFirst("#.*", ""));
          if (!went) { went = true; handler.post(() -> { if (mine.equals(id)) Store.online(GameActivity.this, mine, "web"); }); }
        }
        if (mine == null || !(mine + ".tundra.invalid").equalsIgnoreCase(r.getUrl().getHost()) || !Zips.dir(GameActivity.this, mine).isDirectory()) return null;
        try {
          WebResourceResponse found = Zips.serve(GameActivity.this, mine, r.getUrl(), r.getRequestHeaders());
          if (found != null) return found;
        } catch (IOException ignored) {}
        runOnUiThread(() -> note("Missing from the ZIP: " + r.getUrl().getPath()));
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(), new ByteArrayInputStream(new byte[0]));
      }
      @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
        if (r.isForMainFrame() || !Store.extra(r.getUrl().toString())) missing++;
        parts.remove(r.getUrl().toString());
        note((r.isForMainFrame() ? "PAGE FAILED: " : "Did not load: ") + brief(r.getUrl()) + " (" + e.getDescription() + ")");
      }
      @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse e) {
        parts.remove(r.getUrl().toString()); // not there with internet either, so it says nothing about offline play
        note((r.isForMainFrame() ? "PAGE FAILED: " : "Did not load: ") + brief(r.getUrl()) + " (" + e.getStatusCode() + ")");
      }
      @Override public void onPageFinished(WebView v, String u) {
        note("Page opened: " + brief(Uri.parse(u)));
        if (!early) v.evaluateJavascript(mouseJs, null);
        tellMouse();
      }
      @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
        note(d.didCrash() ? "THE GAME CRASHED" : "THE GAME RAN OUT OF MEMORY");
        Toast.makeText(GameActivity.this, d.didCrash() ? "The game crashed" : "The game ran out of memory", Toast.LENGTH_LONG).show();
        saveReport();
        web = null; root.removeAllViews(); v.destroy(); finish();
        return true; // keeps Tundra itself alive
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onConsoleMessage(ConsoleMessage m) {
        String s = String.valueOf(m.message());
        if (s.startsWith("__tundra:")) { heard(s.substring(9)); return true; }
        if (s.startsWith("__speed:")) { timed(s.substring(8)); return true; }
        if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) note("Error: " + m.message());
        return true;
      }
    });
    setContentView(root);
    web.requestFocus();
    open(getIntent());
  }

  /** Which library game to play. Runs off the UI thread. */
  String resolve(Intent in) { return in.getStringExtra("id"); }

  void open(Intent in) {
    new Thread(() -> {
      String found = resolve(in);
      if (found != null) Store.played(this, found);
      runOnUiThread(() -> { if (!isDestroyed()) start(found); });
    }).start();
  }

  void start(String found) {
    JSONObject g = found == null ? null : Store.find(this, found);
    if (g == null || web == null) {
      Toast.makeText(this, "Tundra could not open this game", Toast.LENGTH_LONG).show();
      finish(); return;
    }
    closeMenu();
    handler.removeCallbacksAndMessages(null); ticking = false;
    releaseAll();
    saveReport();
    without = !online(this); parts.clear(); missing = 0;
    dropChecker();
    // Without internet, older copies of a game's files are better than none.
    web.getSettings().setCacheMode(without ? WebSettings.LOAD_CACHE_ELSE_NETWORK : WebSettings.LOAD_DEFAULT);
    String kind = Store.kind(g);
    if (without && (kind.equals("web") || kind.equals("live")))
      Toast.makeText(this, "This game needs internet, and you are offline", Toast.LENGTH_LONG).show();
    went = talked = warned = false; refused = 0;
    id = found; log.clear(); began = SystemClock.uptimeMillis();
    web.getSettings().setUserAgentString(g.optString("desktop").isEmpty() ? null : desktopAgent());
    boost(Store.boost(g));
    map = Store.map(this, id);
    String url = g.optString("url"), zip = g.optString("zip");
    if (!url.isEmpty()) web.loadUrl(url);
    else if (!zip.isEmpty()) web.loadUrl("https://" + id + ".tundra.invalid/" + Uri.encode(zip, "/"));
    else try {
      web.loadDataWithBaseURL("https://" + id + ".tundra.invalid/", Store.read(new FileInputStream(Store.file(this, id))), "text/html", "utf-8", null);
    } catch (IOException e) { finish(); }
    if (g.optString("cover").isEmpty()) handler.postDelayed(this::snapshot, 8000);
    for (int wait : new int[]{30000, 120000}) handler.postDelayed(this::checkOffline, wait);
  }

  /** Finds out whether this game also works without internet, by looking whether its files are saved on the device. */
  void checkOffline() {
    JSONObject g = Store.find(this, id);
    if (g == null || web == null || Store.kind(g).equals("live") || g.optString("net").isEmpty() && g.optString("url").isEmpty()) return;
    if (without) { // played without internet right now: the best proof there is
      if (!online(this) && missing == 0) saved(id, true); // something missing may be a file that never existed: keep the label
      return;
    }
    JSONArray all = new JSONArray();
    synchronized (parts) { for (String s : parts) all.put(s); }
    if (all.length() == 0 || all.length() >= 500) return;
    String mine = id, url = g.optString("url");
    dropChecker();
    checker = new WebView(this); // never shown. It may only read saved files, so whatever is not saved fails
    checker.getSettings().setJavaScriptEnabled(true);
    checker.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ONLY);
    checker.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onConsoleMessage(ConsoleMessage m) {
        String s = String.valueOf(m.message());
        if (!s.startsWith("__saved:")) return true;
        boolean yes = s.equals("__saved:0");
        if (!yes) note("Not saved for offline play: " + s.substring(8) + " of " + all.length() + " files");
        saved(mine, yes);
        handler.post(GameActivity.this::dropChecker);
        return true;
      }
    });
    checker.loadDataWithBaseURL(url.isEmpty() ? "https://" + mine + ".tundra.invalid/" : url, "<script>Promise.all(" + all.toString().replace("<", "\\u003c")
      + ".map(u=>fetch(u,{mode:'no-cors'}).then(()=>0,()=>1))).then(a=>console.log('__saved:'+a.reduce((x,y)=>x+y,0)))</script>", "text/html", "utf-8", null);
  }
  void saved(String game, boolean yes) {
    JSONObject g = Store.find(this, game);
    if (g != null && g.optString("saved").equals("1") != yes) Store.set(this, game, "saved", yes ? "1" : "");
  }
  void dropChecker() { if (checker != null) { checker.destroy(); checker = null; } }

  boolean measured;
  /** Tundra Boost: "" is off, "balanced" draws fewer pixels and keeps the speed steady, "fast" draws the fewest. Needs a (re)start of the game.
      "auto" uses the one that suits this game: it measures the speed and moves on at the next start (see timed). */
  void boost(String level) {
    boost = level; measured = false;
    boolean auto = level.equals("auto");
    JSONObject g = Store.find(this, id);
    if (auto) level = STEPS[step(g)];
    String js = boostJs.replace("LEVEL", level).replace("WATCH", auto ? "1" : "");
    if (boosting != null) { boosting.remove(); boosting = null; }
    if (!boost.isEmpty() && early) boosting = WebViewCompat.addDocumentStartJavaScript(web, js, Collections.singleton("*"));
    else if (!boost.isEmpty()) note("Tundra Boost needs a newer Android System WebView");
    try { // steady: Android holds a speed the device can keep up without getting too hot
      if (((PowerManager) getSystemService(POWER_SERVICE)).isSustainedPerformanceModeSupported()) getWindow().setSustainedPerformanceMode(level.equals("balanced"));
    } catch (RuntimeException ignored) {}
  }

  static final String[] STEPS = {"", "balanced", "fast"};
  static int step(JSONObject g) { return g == null ? 0 : Math.max(0, Math.min(2, g.optInt("boostAt"))); }
  /** Auto Boost's next step after a run at this step: {step, 1 when it is the final one}. before: the speed one step earlier. */
  static int[] next(int step, int speed, int before) {
    if (step > 0 && speed < before * 1.1) return new int[]{step - 1, 1}; // a softer picture did not help, so take the sharper one back
    return speed < 45 && step < 2 ? new int[]{step + 1, 0} : new int[]{step, 1};
  }
  /** boost.js measured the game's speed, in pictures per second. */
  void timed(String s) {
    int speed;
    try { speed = Integer.parseInt(s); } catch (NumberFormatException e) { return; }
    JSONObject g = Store.find(this, id);
    if (g == null || measured || speed < 1 || speed > 1000 || !boost.equals("auto") || !Store.boost(g).equals("auto")) return;
    measured = true;
    int at = step(g);
    note("Speed: " + speed + " pictures per second, Auto Boost at " + (at == 0 ? "off" : STEPS[at]));
    if (g.optString("boostDone").equals("1")) return;
    int[] n = next(at, speed, g.optInt("boostWas"));
    Store.set(this, id, "boostWas", "" + speed);
    Store.set(this, id, "boostAt", "" + n[0]);
    Store.set(this, id, "boostDone", n[1] == 1 ? "1" : "");
    if (n[0] > at) Toast.makeText(this, "Tundra Boost will make this game lighter the next time it starts", Toast.LENGTH_LONG).show();
  }

  static boolean online(android.content.Context c) {
    try {
      android.net.ConnectivityManager m = (android.net.ConnectivityManager) c.getSystemService(CONNECTIVITY_SERVICE);
      return m.getActiveNetwork() != null;
    } catch (Exception e) { return true; }
  }
  /** Messages from mouse.js about live connections: "live" (trying), "open host", "fail host". */
  void heard(String s) {
    if (id == null) return;
    Store.online(this, id, "live");
    if (s.startsWith("open ")) { talked = true; return; }
    if (!s.startsWith("fail ")) return;
    note("Game server did not answer: " + s.substring(5));
    if (++refused >= 2 && !talked && !warned && online(this)) {
      warned = true;
      Toast.makeText(this, "This game's server is not answering. It may be down or closed for good.", Toast.LENGTH_LONG).show();
    }
  }

  /** The same name Chrome gives when "Desktop site" is ticked. */
  String desktopAgent() {
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/[0-9.]+").matcher(WebSettings.getDefaultUserAgent(this));
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " + (m.find() ? m.group() : "Chrome/140.0.0.0") + " Safari/537.36";
  }

  /** Address without its query, which can hold private tokens. */
  static String brief(Uri u) {
    String s = u.getHost() + u.getPath();
    return s.length() > 110 ? s.substring(0, 110) + "..." : s;
  }
  void note(String s) {
    s = s.replaceAll("\\?[^\\s)\"']*", "").replaceAll("\\s+", " ");
    if (s.length() > 220) s = s.substring(0, 220) + "...";
    if (log.size() < 60 && !log.toString().contains(s)) log.add((SystemClock.uptimeMillis() - began) / 1000 + "s  " + s);
  }
  void saveReport() {
    JSONObject g = id == null ? null : Store.find(this, id);
    if (g == null) return;
    String version = "?", view = "?";
    try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
    try { if (Build.VERSION.SDK_INT >= 26) view = WebView.getCurrentWebViewPackage().versionName; } catch (Exception ignored) {}
    ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
    ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mem);
    StringBuilder o = new StringBuilder(g.optString("title")).append("\nTundra ").append(version).append(", Android ").append(Build.VERSION.RELEASE)
      .append(", ").append(Build.MODEL).append("\nWebView ").append(view).append(", ").append(mem.availMem >> 20).append(" of ").append(mem.totalMem >> 20).append(" MB free")
      .append("\nAdded by ").append(!g.optString("url").isEmpty() ? "link: " + brief(Uri.parse(g.optString("url"))) : g.optString("zip").isEmpty() ? "HTML code or file" : "ZIP")
      .append("\nDesktop site: ").append(g.optString("desktop").isEmpty() ? "off" : "on").append(", internet: ").append(online(this) ? "on" : "off").append(", label: ").append(Store.kind(g).isEmpty() ? "offline" : Store.kind(g)).append(", mouse: ").append(map.optString("_mouse", "off")).append(", boost: ").append(boost.isEmpty() ? "off" : boost)
      .append("\nPlayed for ").append((SystemClock.uptimeMillis() - began) / 1000).append("s\n");
    for (String s : log) o.append("\n").append(s);
    if (log.isEmpty()) o.append("\nNo problems recorded");
    Store.p(this).edit().putString("log_" + id, o.toString()).apply();
  }

  /** No artwork found: use a real screenshot of the game. */
  void snapshot() {
    if (web == null) return;
    if (open) { handler.postDelayed(this::snapshot, 5000); return; }
    Bitmap bmp = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
    if (Build.VERSION.SDK_INT >= 26) PixelCopy.request(getWindow(), bmp, r -> { if (r == PixelCopy.SUCCESS) keep(bmp); }, handler);
    else if (web.getWidth() > 0) {
      Canvas c = new Canvas(bmp);
      c.scale(1920f / web.getWidth(), 1080f / web.getHeight());
      web.draw(c); keep(bmp);
    }
  }
  void keep(Bitmap bmp) {
    String mine = id; android.content.Context app = getApplicationContext();
    Frontend.WORK.execute(() -> {
      JSONObject g = Store.find(app, mine);
      if (g == null || !g.optString("cover").isEmpty()) return; // a better one arrived meanwhile
      try { Art.save(app, mine, bmp); } catch (IOException ignored) {}
    });
    Frontend.syncLater(app);
  }

  // ---- Pause menu ----

  void openMenu() {
    if (open || web == null || id == null) return;
    open = true;
    releaseAll();
    if (menu == null) {
      menu = new WebView(this);
      if (android.os.Build.VERSION.SDK_INT >= 26) menu.setDefaultFocusHighlightEnabled(false); // Android would tint the whole screen on a button press
      WebSettings s = menu.getSettings();
      s.setJavaScriptEnabled(true); s.setAllowFileAccess(true); s.setMediaPlaybackRequiresUserGesture(false); // menu sounds
      menu.setBackgroundColor(0);
      menu.addJavascriptInterface(new Bridge(), "G");
      root.addView(menu);
      menu.loadUrl("file:///android_asset/menu.html");
    } else { menu.setVisibility(View.VISIBLE); menu.evaluateJavascript("opened()", null); }
    menu.requestFocus();
    web.onPause(); // most games stop here
  }
  void closeMenu() {
    if (!open) return;
    open = false;
    menu.setVisibility(View.GONE);
    if (web == null) return;
    web.onResume(); web.requestFocus();
    map = Store.map(this, id);
    tellMouse();
  }
  /** What the menu page can do. */
  class Bridge {
    void ui(Runnable r) { runOnUiThread(() -> { if (!isDestroyed()) r.run(); }); }
    @JavascriptInterface public String title() { JSONObject g = Store.find(GameActivity.this, id); return g == null ? "" : g.optString("title"); }
    @JavascriptInterface public String getMap() { return Store.map(GameActivity.this, id).toString(); }
    @JavascriptInterface public void setMap(String json) { Store.p(GameActivity.this).edit().putString("map_" + id, json).apply(); }
    @JavascriptInterface public void setDefault(String json) { Store.p(GameActivity.this).edit().putString("map_default", json).apply(); }
    @JavascriptInterface public boolean sounds() { return !Store.p(GameActivity.this).getString("ui_sounds", "").equals("off"); }
    @JavascriptInterface public String boost() { JSONObject g = Store.find(GameActivity.this, id); return g == null ? "" : Store.boost(g); }
    @JavascriptInterface public void setBoost(String level) { Store.boost(GameActivity.this, id, level); }
    @JavascriptInterface public void resume() { ui(GameActivity.this::closeMenu); }
    @JavascriptInterface public void restart() { ui(() -> { String now = id; closeMenu(); start(now); }); }
    @JavascriptInterface public void exit() { ui(GameActivity.this::finish); }
  }

  // ---- Buttons, sticks and the mouse ----

  boolean mouse(String stick) { return map.optString("_mouse", "off").equals(stick); }
  void tellMouse() { if (web != null) js("{k:'on',v:" + !map.optString("_mouse", "off").equals("off") + "}"); }
  void js(String act) { web.evaluateJavascript("window.__tundra&&__tundra.act(" + act + ")", null); }

  void releaseAll() {
    for (String h : new ArrayList<>(held)) press(h, false);
    stickX = stickY = 0;
  }
  void press(String input, boolean down) {
    if (web == null) return;
    if (down ? !held.add(input) : !held.remove(input)) return;
    String target = map.optString(input, "None");
    switch (target) {
      case "Menu": if (down) openMenu(); return;
      case "Home": if (down) finish(); return;
      case "Left click": js("{k:'" + (down ? "down" : "up") + "',b:0}"); return;
      case "Right click": js("{k:'" + (down ? "down" : "up") + "',b:2}"); return;
      case "Scroll up": if (down) js("{k:'wheel',d:-120}"); return;
      case "Scroll down": if (down) js("{k:'wheel',d:120}"); return;
    }
    int[] k = Keys.ALL.get(target);
    if (k == null) return;
    long t = SystemClock.uptimeMillis();
    web.dispatchKeyEvent(new KeyEvent(t, t, down ? 0 : 1, k[0], 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, k[1]));
  }

  @Override public boolean dispatchKeyEvent(KeyEvent e) {
    String n = KeyEvent.keyCodeToString(e.getKeyCode()).replace("KEYCODE_", "").replace("BUTTON_", "").replace("DPAD_", "");
    boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
    if (down) raw.add(n); else raw.remove(n);
    // Select + Start opens the menu; the same again leaves the game.
    if (down && e.getRepeatCount() == 0 && (n.equals("SELECT") || n.equals("START")) && raw.contains("SELECT") && raw.contains("START")) {
      if (open) finish(); else openMenu();
      return true;
    }
    if (open) {
      int k = n.equals("A") && KeyEvent.isGamepadButton(e.getKeyCode()) ? KeyEvent.KEYCODE_ENTER : n.equals("B") && KeyEvent.isGamepadButton(e.getKeyCode()) ? KeyEvent.KEYCODE_ESCAPE : 0;
      if (k == 0) return KeyEvent.isGamepadButton(e.getKeyCode()) || super.dispatchKeyEvent(e);
      return e.getRepeatCount() > 0 || menu.dispatchKeyEvent(new KeyEvent(e.getAction(), k));
    }
    boolean pad = (e.getSource() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
      || KeyEvent.isGamepadButton(e.getKeyCode()) || e.getKeyCode() >= 19 && e.getKeyCode() <= 22;
    if (!pad || !map.has(n)) return super.dispatchKeyEvent(e);
    press(n, down);
    return true;
  }
  void axis(float v, String neg, String pos) { press(neg, v < -0.5f); press(pos, v > 0.5f); }
  @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
    if (open || (e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return super.dispatchGenericMotionEvent(e);
    float lx = e.getAxisValue(MotionEvent.AXIS_X), ly = e.getAxisValue(MotionEvent.AXIS_Y), rx = e.getAxisValue(MotionEvent.AXIS_Z), ry = e.getAxisValue(MotionEvent.AXIS_RZ);
    if (mouse("left")) aim(lx, ly); else { axis(lx, "LS_LEFT", "LS_RIGHT"); axis(ly, "LS_UP", "LS_DOWN"); }
    if (mouse("right")) aim(rx, ry); else { axis(rx, "RS_LEFT", "RS_RIGHT"); axis(ry, "RS_UP", "RS_DOWN"); }
    axis(e.getAxisValue(MotionEvent.AXIS_HAT_X), "LEFT", "RIGHT");
    axis(e.getAxisValue(MotionEvent.AXIS_HAT_Y), "UP", "DOWN");
    press("L2", Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f);
    press("R2", Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f);
    return true;
  }
  void aim(float x, float y) {
    stickX = x; stickY = y;
    if (!ticking && Math.hypot(x, y) > 0.12) { ticking = true; handler.post(this::tick); }
  }
  /** Moves the mouse about 60 times a second while the stick is tilted: gentle near the middle, fast at the edge. */
  void tick() {
    double tilt = Math.min(1, Math.hypot(stickX, stickY));
    if (web == null || open || tilt <= 0.12) { ticking = false; return; }
    double push = (tilt - 0.12) / 0.88, speed = push * push * (2 + 3 * map.optInt("_speed", 5)) / tilt;
    js("{k:'move',dx:" + (float) (stickX * speed) + ",dy:" + (float) (stickY * speed) + "}");
    handler.postDelayed(this::tick, 16);
  }

  @Override public void onBackPressed() {
    if (open) menu.evaluateJavascript("back()", null); else openMenu();
  }
  @Override public void onWindowFocusChanged(boolean f) {
    super.onWindowFocusChanged(f);
    if (f) getWindow().getDecorView().setSystemUiVisibility(5894);
  }
  @Override protected void onPause() {
    super.onPause();
    Sharp.pause = false;
    saveReport();
    releaseAll(); raw.clear();
    if (web != null) web.onPause();
  }
  @Override protected void onResume() { super.onResume(); Sharp.pause = true; if (web != null && !open) web.onResume(); }
  @Override protected void onDestroy() {
    handler.removeCallbacksAndMessages(null);
    if (root != null) root.removeAllViews();
    if (menu != null) menu.destroy();
    dropChecker();
    if (web != null) web.destroy();
    super.onDestroy();
  }
}
