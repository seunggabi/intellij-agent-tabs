package seunggabi;

import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;
import java.util.List;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.startup.ProjectActivity;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.ui.SystemNotifications;
import com.intellij.ui.content.Content;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

import javax.swing.JFrame;
import javax.swing.Timer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Appends `[●] ⏳|❓|✓ <branch>` to the project frame title. ⏳/❓ come from terminal tab titles set by the shell or Claude Code hooks. */
public final class BranchTitleInfoProvider implements ProjectActivity {
  /** Per project: the suffix last applied, the last status, and whether a ⏳→✓ finish has not been looked at yet. */
  static final class State {
    String applied = "";
    String status = "";
    String branch = "";
    boolean unseen;
    long lastActive;
    long context; // Claude context of the last turn, read every 30 s
    boolean compactHinted;
    int tick;
  }

  private static final Key<State> STATE = Key.create("branch.title.state");

  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    State s = new State();
    p.putUserData(STATE, s);
    // The IDE rewrites the frame title on its own events, so poll and re-apply instead of subscribing to them.
    Timer t = new Timer(1000, e -> refresh(p, s));
    t.start();
    Disposer.register(p, t::stop);
    ProjectTabs.start();
    return Unit.INSTANCE;
  }

  /** Branch read by the last refresh, so other pollers do not re-read `.git/HEAD`. */
  static String cachedBranch(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? "" : s.branch;
  }

  /** True once the first refresh has read the branch. */
  static boolean ready(Project p) {
    State s = p.getUserData(STATE);
    return s != null && !s.status.isEmpty();
  }

  static long lastActive(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? 0 : s.lastActive;
  }

  static boolean unseen(Project p) {
    State s = p.getUserData(STATE);
    return s != null && s.unseen;
  }

  private static void refresh(Project p, State s) {
    if (p.isDisposed()) return;
    JFrame f = WindowManager.getInstance().getFrame(p);
    if (f == null) return;
    String b = branch(p);
    s.branch = b;
    String st = status(p);
    if (f.isActive()) {
      s.unseen = false;
      s.lastActive = System.currentTimeMillis();
    }
    else if ("⏳".equals(s.status) && "✓".equals(st)) finished(p, s, b, "✓", "Finished");
    else if (!"❓".equals(s.status) && "❓".equals(st)) finished(p, s, b, "❓", "Waiting for your input");
    s.status = st;
    if (s.tick++ % 30 == 0) checkContext(p, s, st);
    String suffix = b.isEmpty() || !AdvancedSettings.getBoolean("branch.title.enabled") ? "" : " — " + (s.unseen ? "● " : "") + st + " " + alias(b) + load(p);
    String title = f.getTitle() == null ? "" : f.getTitle();
    String base = !s.applied.isEmpty() && title.endsWith(s.applied)
        ? title.substring(0, title.length() - s.applied.length()) : title;
    s.applied = suffix;
    if (!title.equals(base + suffix)) f.setTitle(base + suffix);
  }

  /**
   * An idle agent past the context threshold: one notification suggesting /compact (the Project Tabs panel sends it).
   * Never while it works; again only after the context drops below the threshold (a /compact or /clear).
   */
  private static void checkContext(Project p, State s, String st) {
    int k = AdvancedSettings.getInt("branch.tab.compact.threshold");
    if (k <= 0 || p.getBasePath() == null) return;
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      long ctx = ClaudeSessions.info(p.getBasePath(), List.of()).context();
      s.context = ctx;
      if (ctx < k * 1000L) { s.compactHinted = false; return; }
      if (s.compactHinted || !"✓".equals(st) || !AdvancedSettings.getBoolean("branch.tab.notify")) return;
      s.compactHinted = true;
      SystemNotifications.getInstance().notify("Branch Tab Title", "/compact? " + p.getName(),
          "Context " + ClaudeSessions.tokens(ctx) + " — Cmd+0 → /compact");
    });
  }

  static long context(Project p) {
    State s = p.getUserData(STATE);
    return s == null ? 0 : s.context;
  }

  // A background project's agent finished (✓) or stopped for input (❓): mark the tab and, if enabled, raise a macOS notification that opens it
  private static void finished(Project p, State s, String branch, String mark, String what) {
    s.unseen = true;
    if (!AdvancedSettings.getBoolean("branch.tab.notify")) return;
    String title = mark + " " + p.getName(), text = what + (branch.isEmpty() ? "" : " · " + alias(branch));
    SystemNotifications n = SystemNotifications.getInstance();
    try { // 2025.3 has no click callback: plain notification there
      n.getClass().getMethod("notify", String.class, String.class, String.class, Runnable.class)
          .invoke(n, "Branch Tab Title", title, text, (Runnable) () -> ProjectTabs.focus(p));
    } catch (ReflectiveOperationException e) {
      n.notify("Branch Tab Title", title, text);
    }
  }

  // Settings → Advanced Settings → Branch Title. Empty, non-matching or invalid regex → full branch name
  private static String alias(String b) {
    String re = AdvancedSettings.getString("branch.title.regex");
    if (re.isBlank()) return b;
    try {
      Matcher m = Pattern.compile(re).matcher(b);
      return m.find() ? m.replaceFirst(AdvancedSettings.getString("branch.title.replacement")) : b;
    } catch (RuntimeException e) {
      return b;
    }
  }

  // Opt-in: open editor count, the main per-project memory cost that can be freed without stopping terminals
  private static String load(Project p) {
    if (!AdvancedSettings.getBoolean("branch.title.load")) return "";
    int n = ProjectLoad.editors(p);
    return n == 0 ? "" : " · " + n + "📄";
  }

  static String status(Project p) {
    ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow("Terminal");
    if (tw == null) return "✓";
    String dash = ClaudeSessions.dashboardStatus(p.getBasePath()); // claude-dashboard hooks, no terminal title setup needed
    if (dash != null) return dash;
    String st = "✓"; // ❓ (an agent waits for input) wins over ⏳ (working)
    for (Content c : tw.getContentManager().getContents()) {
      String n = c.getDisplayName();
      if (n == null) continue;
      if (n.startsWith("❓")) return "❓";
      if (n.startsWith("⏳")) st = "⏳";
    }
    return st;
  }

  // Read HEAD directly to avoid a git4idea dependency. In a worktree `.git` is a `gitdir: …` file
  static String branch(Project p) {
    try {
      Path git = Path.of(p.getBasePath(), ".git");
      if (Files.isRegularFile(git)) {
        String s = Files.readString(git).trim();
        if (s.startsWith("gitdir:")) git = git.getParent().resolve(s.substring(7).trim());
      }
      String head = Files.readString(git.resolve("HEAD")).trim();
      return head.startsWith("ref: refs/heads/") ? head.substring(16) : head.substring(0, Math.min(7, head.length()));
    } catch (Exception e) {
      return "";
    }
  }
}
