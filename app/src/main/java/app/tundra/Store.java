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
  static File file(Context c, String id) { return new File(c.getFilesDir(), id + ".html"); }
  static String read(InputStream in) throws IOException {
    try (InputStream s = in; ByteArrayOutputStream o = new ByteArrayOutputStream()) {
      byte[] b = new byte[8192]; int n;
      while ((n = s.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 20_000_000) throw new IOException("Game is over 20 MB"); }
      return new String(o.toByteArray(), StandardCharsets.UTF_8);
    }
  }
}
