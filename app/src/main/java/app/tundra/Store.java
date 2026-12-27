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
    if (java.util.regex.Pattern.compile("<(?:script|iframe|link|img|audio|source|embed)\\b[^>]*(?:src|href)\\s*=\\s*[\"']?(?:https?:)?//|UnityLoader\\.instantiate\\([^)]*https?://", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html).find()) return "web";
    return "";
  }
  /** Works out the internet label for games added before Tundra had one. */
  static void checkNet(Context c) {
    JSONArray a = games(c);
    for (int i = 0; i < a.length(); i++) {
      JSONObject g = a.optJSONObject(i);
      String id = g.optString("id");
      if (g.has("net") || !g.optString("url").isEmpty() || !file(c, id).exists()) continue;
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
  /** A game's Tundra Boost: "", "balanced" or "fast". */
  static String boost(JSONObject g) { String b = g.optString("boost"); return b.equals("balanced") || b.equals("fast") ? b : ""; }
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
