package app.tundra;
import android.content.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

class Store {
  static SharedPreferences p(Context c) { return c.getSharedPreferences("tundra", 0); }
  static JSONArray games(Context c) {
    try { return new JSONArray(p(c).getString("games", "[]")); } catch (JSONException e) { return new JSONArray(); }
  }
  static void save(Context c, JSONArray a) { p(c).edit().putString("games", a.toString()).apply(); }
  static JSONObject find(Context c, String id) {
    JSONArray a = games(c);
    for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("id").equals(id)) return a.optJSONObject(i);
    return null;
  }
  /** Changes one field; a null key removes the game. */
  static synchronized void set(Context c, String id, String key, String val) {
    JSONArray a = games(c);
    for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("id").equals(id)) {
      if (key == null) a.remove(i);
      else try { a.optJSONObject(i).put(key, val); } catch (JSONException ignored) {}
      break;
    }
    save(c, a);
  }
  /** The buttons for a game: its own, or the player's default, or Tundra's. */
  static JSONObject map(Context c, String id) {
    try {
      JSONObject base = new JSONObject(read(c.getAssets().open("controls.json")));
      String m = p(c).getString("map_" + id, "");
      if (m.isEmpty()) m = p(c).getString("map_default", "");
      if (m.isEmpty()) return base;
      JSONObject own = new JSONObject(m);
      for (java.util.Iterator<String> it = own.keys(); it.hasNext();) { String k = it.next(); base.put(k, own.get(k)); }
      return base;
    } catch (Exception e) { return new JSONObject(); }
  }
  /** Counts a play, for Recently played and Most played. */
  static synchronized void played(Context c, String id) {
    JSONArray a = games(c);
    for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("id").equals(id)) try {
      a.optJSONObject(i).put("played", String.valueOf(System.currentTimeMillis())).put("plays", a.optJSONObject(i).optInt("plays") + 1);
    } catch (JSONException ignored) {}
    save(c, a);
  }
  /** What a game's code says about the internet: "live" (talks to other players or a server), "web" (loads files) or "". */
  static String net(String html) {
    if (java.util.regex.Pattern.compile("new\\s+WebSocket|wss?://|socket\\.io|RTCPeerConnection|peerjs|colyseus|photon|firebase|playfab", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html).find()) return "live";
    if (java.util.regex.Pattern.compile("UnityLoader\\.instantiate\\([^)]*https?://|<base\\b[^>]*href\\s*=\\s*[\"']?(?:https?:)?//", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html).find()) return "web";
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("<(?:script|iframe|link|img|audio|source|embed)\\b[^>]*?\\b(?:src|href)\\s*=\\s*[\"']?((?:https?:)?//[^\"'\\s>]+)[^>]*>", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
    while (m.find()) if (!extra(m.group(1)) && !m.group().matches("(?is)<link\\b.*\\brel\\s*=\\s*[\"']?(?:shortcut|icon|apple-touch-icon|canonical|alternate|preconnect|dns-prefetch|author|license|manifest).*")) return "web";
    return "";
  }
  /** Counters, ads and the like: a game plays the same without them. */
  static boolean extra(String url) {
    return url.matches("(?i)(?:https?:)?//(?:[^/]*\\.)?(?:google-analytics\\.com|googletagmanager\\.com|googlesyndication\\.com|doubleclick\\.net|adservice\\.google\\.[a-z.]+|googleadservices\\.com|imasdk\\.googleapis\\.com|hotjar\\.com|clarity\\.ms|cloudflareinsights\\.com|statcounter\\.com|gameanalytics\\.com|scorecardresearch\\.com|connect\\.facebook\\.net|sentry\\.io)(?:[/:?#].*)?")
      || url.matches("(?i).*/favicon\\.(?:ico|png)(?:\\?.*)?");
  }
  /** Where a game can be played: "" offline, "both" online or offline, "web" needs internet, "live" online play. The player's own choice wins. */
  static String kind(JSONObject g) {
    String mine = g.optString("netBy"), net = g.optString("net");
    if (mine.equals("off")) return "";
    if (mine.equals("both") || mine.equals("web")) return mine;
    if (net.isEmpty() && !g.optString("url").isEmpty()) net = "web";
    return net.equals("web") && g.optString("saved").equals("1") ? "both" : net;
  }
  /** Works out the internet label for games added before Tundra had one, and once more when the rules got better. */
  static void checkNet(Context c) {
    JSONArray a = games(c);
    boolean again = p(c).getInt("netRules", 0) < 2;
    p(c).edit().putInt("netRules", 2).apply();
    for (int i = 0; i < a.length(); i++) {
      JSONObject g = a.optJSONObject(i);
      String id = g.optString("id");
      if (g.has("net") && !(again && g.optString("net").equals("web")) || !g.optString("url").isEmpty() || !file(c, id).exists()) continue;
      try { set(c, id, "net", net(read(new FileInputStream(file(c, id))))); } catch (IOException ignored) {}
    }
  }
  /** Notes that a game went online. Never takes back what was seen before. */
  static void online(Context c, String id, String kind) {
    JSONObject g = find(c, id);
    if (g == null) return;
    String now = g.optString("net");
    if (now.equals(kind) || now.equals("live")) return;
    set(c, id, "net", kind);
  }
  /** Picks a Boost level. Auto starts measuring from the beginning. */
  static void boost(Context c, String id, String level) {
    for (String k : new String[]{"boostAt", "boostWas", "boostDone"}) set(c, id, k, "");
    set(c, id, "boost", level);
  }
  /** A game's Tundra Boost: "", "auto", "balanced" or "fast". */
  static String boost(JSONObject g) { String b = g.optString("boost"); return b.equals("auto") || b.equals("balanced") || b.equals("fast") ? b : ""; }
  static File file(Context c, String id) { return new File(c.getFilesDir(), id + ".html"); }
  static void write(Context c, String id, String html) throws IOException {
    try (OutputStream o = new FileOutputStream(file(c, id))) { o.write(html.getBytes(StandardCharsets.UTF_8)); }
  }
  static synchronized void add(Context c, JSONObject g) { save(c, games(c).put(g)); }
  static String read(InputStream in) throws IOException { return new String(bytes(in), StandardCharsets.UTF_8); }
  static byte[] bytes(InputStream in) throws IOException {
    if (in == null) throw new IOException("Nothing to read");
    try (InputStream s = in; ByteArrayOutputStream o = new ByteArrayOutputStream()) {
      byte[] b = new byte[8192]; int n;
      while ((n = s.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 20_000_000) throw new IOException("Game is over 20 MB"); }
      return o.toByteArray();
    }
  }
}
