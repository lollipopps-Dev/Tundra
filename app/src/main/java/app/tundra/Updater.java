package app.tundra;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Finds the newest release on GitHub and hands it to Android's own installer.
    Android only accepts it when it is signed with the same key as the installed Tundra. */
class Updater {
  interface Progress { void at(int percent); }

  static int mine(Context c) throws Exception { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }

  static String releases(Context c) {
    String[] p = c.getString(R.string.catalog).split("/"); // https://raw.githubusercontent.com/owner/repo/branch/games.json
    return p.length > 4 ? p[3] + "/" + p[4] : "";
  }

  /** {name, url, notes} of a newer release, or null when this is the newest. */
  static JSONObject check(Context c) throws Exception {
    String repo = releases(c);
    if (repo.isEmpty()) throw new IOException("This copy of Tundra does not know where its updates are");
    JSONObject r = new JSONObject(Store.read(connect("https://api.github.com/repos/" + repo + "/releases/latest").getInputStream()));
    String body = r.optString("body");
    // build.sh hides the build number in the release text; version names like 0.3 and 0.0.7 cannot be compared.
    Matcher code = Pattern.compile("versionCode:(\\d+)").matcher(body);
    if (!code.find() || Integer.parseInt(code.group(1)) <= mine(c)) return null;
    JSONArray files = r.getJSONArray("assets");
    for (int i = 0; i < files.length(); i++) {
      JSONObject f = files.getJSONObject(i);
      String url = f.optString("browser_download_url");
      if (!f.optString("name").equals("tundra.apk") || !url.toLowerCase(Locale.ROOT).startsWith(("https://github.com/" + repo + "/releases/download/").toLowerCase(Locale.ROOT))) continue;
      Matcher news = Pattern.compile("## What's New\\s+(.*?)\\s*(?:\\n## |$)", Pattern.DOTALL).matcher(body);
      return new JSONObject().put("name", r.optString("tag_name")).put("url", url).put("notes", news.find() ? news.group(1) : "");
    }
    return null;
  }

  static HttpURLConnection connect(String url) throws IOException {
    HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
    h.setConnectTimeout(15000); h.setReadTimeout(30000);
    h.setRequestProperty("User-Agent", "Tundra");
    if (h.getResponseCode() >= 400) throw new IOException("GitHub said " + h.getResponseCode());
    return h;
  }

  /** Downloads, checks and passes the update to Android, which asks the player to confirm. */
  static void install(Context c, String url, Progress p) throws Exception {
    File apk = new File(c.getCacheDir(), "update.apk");
    try {
      HttpURLConnection h = connect(url);
      long size = h.getContentLength(), got = 0; int last = -1;
      try (InputStream i = h.getInputStream(); OutputStream o = new FileOutputStream(apk)) {
        byte[] b = new byte[65536]; int n;
        while ((n = i.read(b)) > 0) {
          o.write(b, 0, n); got += n;
          int now = size > 0 ? (int) (got * 100 / size) : 0;
          if (now != last) p.at(last = now);
        }
      }
      if (size > 0 && got != size) throw new IOException("The download was cut off");
      PackageInfo info = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
      if (info == null || !c.getPackageName().equals(info.packageName) || info.versionCode <= mine(c)) throw new IOException("The download is not a newer Tundra");
      PackageInstaller to = c.getPackageManager().getPackageInstaller();
      PackageInstaller.SessionParams how = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
      how.setAppPackageName(c.getPackageName());
      int id = to.createSession(how);
      try (PackageInstaller.Session s = to.openSession(id)) {
        try (InputStream i = new FileInputStream(apk); OutputStream o = s.openWrite("tundra", 0, apk.length())) { Zips.copy(i, o); s.fsync(o); }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 1 << 25 : 0); // FLAG_MUTABLE: Android adds the result
        s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Answer.class), flags).getIntentSender());
      }
    } finally { apk.delete(); }
  }

  /** Android's answers while installing. */
  public static class Answer extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
      int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
      if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
        Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
        if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      } else if (status != PackageInstaller.STATUS_SUCCESS)
        android.widget.Toast.makeText(c, "The update was not installed. " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), android.widget.Toast.LENGTH_LONG).show();
    }
  }
}
