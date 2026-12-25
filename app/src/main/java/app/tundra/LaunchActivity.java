package app.tundra;
import android.content.Intent;

/** The door for other launchers. It has its own task, so leaving the game returns to whoever started it. */
public class LaunchActivity extends GameActivity {
  @Override String resolve(Intent in) { return Frontend.open(this, in); }
  @Override protected void onNewIntent(Intent in) {
    super.onNewIntent(in);
    // Same game picked again: carry on where the player left off.
    boolean same = in.getData() != null && getIntent() != null && in.getData().equals(getIntent().getData());
    setIntent(in);
    if (!same) open(in);
  }
  @Override public void finish() { finishAndRemoveTask(); }
}
