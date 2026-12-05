package seunggabi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.mac.foundation.Foundation;
import com.intellij.ui.mac.foundation.ID;
import com.intellij.ui.mac.foundation.MacUtil;

import javax.swing.JFrame;
import javax.swing.Timer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Project windows in tab-bar order, and moving release-branch projects behind the rest when merged into macOS tabs. */
final class ProjectTabs {
  record Tab(Project project, JFrame frame, ID window) {}

  private static final int NS_WINDOW_ABOVE = 1, NS_WINDOW_BELOW = -1;
  private static Timer timer;

  private ProjectTabs() {}

  /** One app-wide poller: the tab group is shared by all projects. */
  static synchronized void start() {
    if (timer != null) return;
    timer = new Timer(1000, e -> sortAll());
    timer.start();
    Disposer.register(ApplicationManager.getApplication(), () -> {
      synchronized (ProjectTabs.class) {
        timer.stop();
        timer = null;
      }
    });
  }

  private static List<Tab> openTabs() {
    List<Tab> all = new ArrayList<>();
    WindowManager wm = WindowManager.getInstance();
    for (IdeFrame f : wm.getAllProjectFrames()) {
      Project p = f.getProject();
      if (p == null || p.isDisposed()) continue;
      JFrame jf = wm.getFrame(p);
      if (jf == null || !jf.isDisplayable()) continue;
      ID w = SystemInfo.isMac ? MacUtil.getWindowFromJavaWindow(jf) : null;
      all.add(new Tab(p, jf, w == null || ID.NIL.equals(w) ? null : w));
    }
    return all;
  }

  /** Tabs of the window group `p` is in, in tab-bar order; every project window when it is not in a tab group. */
  static List<Tab> tabs(Project p) {
    List<Tab> all = openTabs();
    for (Tab t : all) {
      if (t.project() == p) {
        List<Tab> group = group(t, all);
        return group.size() > 1 ? group : all;
      }
    }
    return all;
  }

  // NSWindow.tabbedWindows is nil when the window is not tabbed; non-project windows are skipped
  private static List<Tab> group(Tab t, List<Tab> all) {
    List<Tab> out = new ArrayList<>();
    if (t.window() == null) return out;
    ID arr = Foundation.invoke(t.window(), "tabbedWindows");
    if (arr == null || ID.NIL.equals(arr)) return out;
    int n = Foundation.invoke(arr, "count").intValue();
    for (int i = 0; i < n; i++) {
      ID w = Foundation.invoke(arr, "objectAtIndex:", i);
      for (Tab o : all) if (w.equals(o.window())) out.add(o);
    }
    return out;
  }

  static void sortAll() {
    if (!SystemInfo.isMac || !AdvancedSettings.getBoolean("branch.tab.sort")) return;
    Pattern release = releasePattern();
    if (release == null) return;
    List<Tab> all = openTabs();
    Set<Tab> seen = new HashSet<>();
    for (Tab t : all) {
      if (seen.contains(t)) continue;
      List<Tab> current = group(t, all);
      seen.addAll(current);
      if (current.size() < 2) continue;
      // Stable partition keeps the opening (or hand-dragged) order inside each half
      List<Tab> active = new ArrayList<>(), idle = new ArrayList<>();
      for (Tab o : current) (isRelease(o.project(), release) ? idle : active).add(o);
      List<Tab> desired = new ArrayList<>(active);
      desired.addAll(idle);
      if (!desired.equals(current)) reorder(t.window(), desired);
    }
  }

  private static boolean isRelease(Project p, Pattern release) {
    String b = BranchTitleInfoProvider.branch(p);
    return !b.isEmpty() && release.matcher(b).find();
  }

  private static Pattern releasePattern() {
    String re = AdvancedSettings.getString("branch.tab.release.regex");
    if (re.isBlank()) return null;
    try {
      return Pattern.compile(re);
    } catch (PatternSyntaxException e) {
      return null;
    }
  }

  // addTabbedWindow:ordered: moves a window that is already in the group; the selected tab is restored after
  private static void reorder(ID anyWindow, List<Tab> desired) {
    List<ID> ids = new ArrayList<>();
    for (Tab t : desired) ids.add(t.window());
    Foundation.executeOnMainThread(true, false, () -> {
      ID group = Foundation.invoke(anyWindow, "tabGroup");
      if (group == null || ID.NIL.equals(group)) return;
      ID selected = Foundation.invoke(group, "selectedWindow");
      for (int i = 0; i < ids.size(); i++) {
        ID arr = Foundation.invoke(group, "windows");
        if (Foundation.invoke(arr, "count").intValue() != ids.size()) return; // a tab opened or closed meanwhile
        if (Foundation.invoke(arr, "objectAtIndex:", i).equals(ids.get(i))) continue;
        if (i == 0) Foundation.invoke(Foundation.invoke(arr, "objectAtIndex:", 0), "addTabbedWindow:ordered:", ids.get(0), NS_WINDOW_BELOW);
        else Foundation.invoke(ids.get(i - 1), "addTabbedWindow:ordered:", ids.get(i), NS_WINDOW_ABOVE);
      }
      if (selected != null && !ID.NIL.equals(selected)) Foundation.invoke(group, "setSelectedWindow:", selected);
    });
  }
}
