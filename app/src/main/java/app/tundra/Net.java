package app.tundra;
import java.io.*;
import java.net.*;

/** Downloads that try again before giving up. */
class Net {
  static InputStream open(String url) throws IOException {
    if (!url.startsWith("http")) return new URL(url).openStream();
    IOException last = null;
    for (int i = 0; i < 3; i++) {
      if (i > 0) try { Thread.sleep(700L * i); } catch (InterruptedException e) { break; }
      try {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(12000); h.setReadTimeout(20000);
        h.setRequestProperty("User-Agent", "Tundra");
        int code = h.getResponseCode();
        if (code < 400) return h.getInputStream();
        last = new IOException("GitHub said " + code);
        if (code == 403 || code == 404) break; // trying again will not help
      } catch (IOException e) { last = e; }
    }
    throw last == null ? new IOException("no answer") : last;
  }
}
