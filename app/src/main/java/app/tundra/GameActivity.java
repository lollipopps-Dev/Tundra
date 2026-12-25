package app.tundra;
import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.os.*;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.util.*;
import org.json.*;

public class GameActivity extends Activity {
  WebView web; String id; JSONObject map = new JSONObject();
  final Set<String> held = new HashSet<>();
  final Handler handler = new Handler(Looper.getMainLooper());
  static final Map<String, int[]> KEYS = new HashMap<>(); // name -> {Android keycode, scancode}
  static {
    String letters = "WASDZXCVQERFPM"; int[] scan = {17,30,31,32,44,45,46,47,16,18,19,33,25,50};
    for (int i = 0; i < letters.length(); i++) {
      String l = letters.substring(i, i + 1);
      KEYS.put(l, new int[]{KeyEvent.keyCodeFromString("KEYCODE_" + l), scan[i]});
    }
    KEYS.put("Up", new int[]{19,103}); KEYS.put("Down", new int[]{20,108});
    KEYS.put("Left", new int[]{21,105}); KEYS.put("Right", new int[]{22,106});
    KEYS.put("Space", new int[]{62,57}); KEYS.put("Enter", new int[]{66,28});
    KEYS.put("Escape", new int[]{111,1}); KEYS.put("Shift", new int[]{59,42});
    KEYS.put("Ctrl", new int[]{113,29}); KEYS.put("1", new int[]{8,2}); KEYS.put("2", new int[]{9,3});
  }

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    web = new WebView(this);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setDatabaseEnabled(true);
    s.setMediaPlaybackRequiresUserGesture(false);
    s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
    s.setAllowFileAccess(false);
    web.setWebViewClient(new WebViewClient());
    web.setWebChromeClient(new WebChromeClient());
    setContentView(web);
    web.requestFocus();
    open(getIntent());
  }

  /** Which library game to play. Runs off the UI thread. */
  String resolve(Intent in) { return in.getStringExtra("id"); }

  void open(Intent in) {
    new Thread(() -> {
      String found = resolve(in);
      runOnUiThread(() -> { if (!isDestroyed()) start(found); });
    }).start();
  }

  void start(String found) {
    JSONObject g = found == null ? null : Store.find(this, found);
    if (g == null) {
      Toast.makeText(this, "Tundra could not open this game", Toast.LENGTH_LONG).show();
      finish(); return;
    }
    handler.removeCallbacksAndMessages(null);
    for (String h : new ArrayList<>(held)) press(h, false);
    id = found;
    try {
      String m = Store.p(this).getString("map_" + id, "");
      if (m.isEmpty()) m = Store.p(this).getString("map_default", "");
      if (m.isEmpty()) m = Store.read(getAssets().open("controls.json"));
      map = new JSONObject(m);
    } catch (Exception e) { map = new JSONObject(); }
    String url = g.optString("url");
    if (!url.isEmpty()) web.loadUrl(url);
    else try {
      web.loadDataWithBaseURL("https://" + id + ".tundra.invalid/", Store.read(new FileInputStream(Store.file(this, id))), "text/html", "utf-8", null);
    } catch (IOException e) { finish(); }
    if (g.optString("cover").isEmpty()) handler.postDelayed(this::snapshot, 8000);
  }

  /** No artwork found: use a real screenshot of the game. */
  void snapshot() {
    Bitmap bmp = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888);
    if (Build.VERSION.SDK_INT >= 26) PixelCopy.request(getWindow(), bmp, r -> { if (r == PixelCopy.SUCCESS) keep(bmp); }, handler);
    else if (web.getWidth() > 0) {
      Canvas c = new Canvas(bmp);
      c.scale(960f / web.getWidth(), 540f / web.getHeight());
      web.draw(c); keep(bmp);
    }
  }
  void keep(Bitmap bmp) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    bmp.compress(Bitmap.CompressFormat.JPEG, 75, o);
    Store.set(this, id, "cover", "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP));
    Frontend.syncLater(this);
  }

  void press(String input, boolean down) {
    if (down ? !held.add(input) : !held.remove(input)) return;
    if (held.contains("SELECT") && held.contains("START")) { finish(); return; }
    String target = map.optString(input, "None");
    if (target.equals("Home")) { if (down) finish(); return; }
    int[] k = KEYS.get(target);
    if (k == null) return;
    long t = SystemClock.uptimeMillis();
    web.dispatchKeyEvent(new KeyEvent(t, t, down ? 0 : 1, k[0], 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, k[1]));
  }

  @Override public boolean dispatchKeyEvent(KeyEvent e) {
    String n = KeyEvent.keyCodeToString(e.getKeyCode()).replace("KEYCODE_", "").replace("BUTTON_", "").replace("DPAD_", "");
    boolean pad = (e.getSource() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
      || KeyEvent.isGamepadButton(e.getKeyCode()) || e.getKeyCode() >= 19 && e.getKeyCode() <= 22;
    if (!pad || !map.has(n)) return super.dispatchKeyEvent(e);
    press(n, e.getAction() == KeyEvent.ACTION_DOWN);
    return true;
  }
  void axis(float v, String neg, String pos) { press(neg, v < -0.5f); press(pos, v > 0.5f); }
  @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
    if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return super.dispatchGenericMotionEvent(e);
    axis(e.getAxisValue(MotionEvent.AXIS_X), "LS_LEFT", "LS_RIGHT");
    axis(e.getAxisValue(MotionEvent.AXIS_Y), "LS_UP", "LS_DOWN");
    axis(e.getAxisValue(MotionEvent.AXIS_Z), "RS_LEFT", "RS_RIGHT");
    axis(e.getAxisValue(MotionEvent.AXIS_RZ), "RS_UP", "RS_DOWN");
    axis(e.getAxisValue(MotionEvent.AXIS_HAT_X), "LEFT", "RIGHT");
    axis(e.getAxisValue(MotionEvent.AXIS_HAT_Y), "UP", "DOWN");
    press("L2", Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f);
    press("R2", Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f);
    return true;
  }
  @Override public void onWindowFocusChanged(boolean f) {
    super.onWindowFocusChanged(f);
    if (f) getWindow().getDecorView().setSystemUiVisibility(5894);
  }
  @Override protected void onPause() {
    super.onPause();
    for (String h : new ArrayList<>(held)) press(h, false);
    if (web != null) web.onPause();
  }
  @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }
  @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); if (web != null) web.destroy(); super.onDestroy(); }
}
