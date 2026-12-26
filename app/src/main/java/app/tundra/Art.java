package app.tundra;
import android.content.Context;
import android.graphics.*;
import android.util.Base64;
import java.io.*;
import java.net.URL;
import java.util.Locale;
import org.json.*;

/** Which cover a game gets: one the player chose, else the one in Community, else the automatic one. */
class Art {
  static String plain(String title) { return title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", ""); }

  /** The Community entry for a game: the one it came from, the same link, or the same name. */
  static JSONObject match(JSONObject g, JSONArray list) {
    JSONObject named = null;
    String from = g.optString("from"), url = g.optString("url"), name = plain(g.optString("title")), file = plain(g.optString("base"));
    for (int i = 0; i < list.length(); i++) {
      JSONObject e = list.optJSONObject(i);
      if (e == null) continue;
      String link = e.optString("url"), title = plain(e.optString("title"));
      if (!link.isEmpty() && (link.equals(from) || link.equals(url))) return e;
      if (named == null && !title.isEmpty() && (title.equals(name) || title.equals(file))) named = e;
    }
    return named;
  }
  /** What to remember about a Community picture, so a replaced picture is noticed. */
  static String key(JSONObject e) { return e.optString("image") + "#" + e.optString("sha"); }

  static boolean wants(JSONObject g, JSONObject e) {
    return e != null && !e.optString("image").isEmpty() && !g.optString("coverBy").equals("me") && !g.optString("coverFrom").equals(key(e));
  }

  /** Gives library games their Community cover. Returns how many changed. Runs off the UI thread. */
  static int apply(Context c, JSONArray list) {
    JSONArray games = Store.games(c);
    int changed = 0;
    for (int i = 0; i < games.length(); i++) {
      JSONObject g = games.optJSONObject(i), e = match(g, list);
      if (!wants(g, e)) continue;
      try {
        String id = g.getString("id"), data = small(Store.bytes(new URL(e.getString("image")).openStream()));
        JSONObject now = Store.find(c, id); // the player may have picked a cover meanwhile
        if (data == null || now == null || now.optString("coverBy").equals("me")) continue;
        Store.set(c, id, "cover", data); // kept on the device, so it shows offline too
        Store.set(c, id, "coverFrom", key(e));
        if (now.optString("from").isEmpty()) Store.set(c, id, "from", e.optString("url")); // still matches after a rename
        changed++;
      } catch (Exception ignored) {} // try again next time
    }
    return changed;
  }

  static String small(byte[] raw) {
    Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
    if (b == null) return null;
    float k = Math.min(1f, 960f / Math.max(b.getWidth(), b.getHeight()));
    Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    s.compress(Bitmap.CompressFormat.JPEG, 85, o);
    return "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
  }
}
