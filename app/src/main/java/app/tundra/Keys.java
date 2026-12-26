package app.tundra;
import java.util.*;

/** Every keyboard key a button can press: name -> {Android key code, Linux scan code}. Names match assets/ui.js. */
class Keys {
  static final Map<String, int[]> ALL = new HashMap<>();
  static {
    String rows = "QWERTYUIOP|ASDFGHJKL|ZXCVBNM"; int[] first = {16, 30, 44}; int row = 0, col = 0;
    for (char ch : rows.toCharArray()) {
      if (ch == '|') { row++; col = 0; continue; }
      ALL.put(String.valueOf(ch), new int[]{29 + ch - 'A', first[row] + col++});
    }
    for (int i = 0; i < 10; i++) ALL.put(String.valueOf(i), new int[]{7 + i, i == 0 ? 11 : i + 1});
    for (int i = 1; i <= 12; i++) ALL.put("F" + i, new int[]{130 + i, i <= 10 ? 58 + i : 76 + i});
    Object[] t = {"Up",19,103, "Down",20,108, "Left",21,105, "Right",22,106, "Space",62,57, "Enter",66,28, "Escape",111,1, "Tab",61,15,
      "Backspace",67,14, "Shift",59,42, "Ctrl",113,29, "Alt",57,56, ",",55,51, ".",56,52, "/",76,53, ";",74,39, "'",75,40, "-",69,12, "=",70,13,
      "[",71,26, "]",72,27, "\\",73,43, "`",68,41};
    for (int i = 0; i < t.length; i += 3) ALL.put((String) t[i], new int[]{(Integer) t[i + 1], (Integer) t[i + 2]});
  }
}
