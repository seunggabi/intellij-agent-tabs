package seunggabi;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import kotlin.Unit;
import kotlin.coroutines.Continuation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * One-click setup: notifications that install claude-dashboard, run its hook setup, and introduce the shortcuts. Each
 * action only runs when the user clicks it; commands run in a visible terminal tab.
 */
public final class Setup implements ProjectActivity {
  static final String VERSION = "0.4.1";
  private static final String MOVED = "branch.tab.moved.shown";
  static final String NEW_HOME = "https://github.com/seunggabi/intellij-agent-tabs";
  private static final String WELCOMED = "branch.tab.welcomed";
  private static final String REPO = "https://github.com/seunggabi/claude-dashboard";
  private static final String TABBING = "AppleWindowTabbingMode";
  private static boolean missingShown, hookShown, welcomeShown;

  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    ApplicationManager.getApplication().invokeLater(() -> {
      if (!moved(p)) welcome(p);
      String dash = dashboard();
      if (dash == null) dashboardMissing(p);
      else if (!hooked()) hookMissing(p, dash);
    }, p.getDisposed());
    return Unit.INSTANCE;
  }

  /** claude-dashboard's path, or null. Here (not in AgentStarter) so it works without the terminal plugin. */
  static String dashboard() {
    String home = System.getProperty("user.home");
    for (String c : new String[]{"/opt/homebrew/bin/claude-dashboard", "/usr/local/bin/claude-dashboard",
        home + "/.local/bin/claude-dashboard", home + "/go/bin/claude-dashboard"}) {
      if (Files.isExecutable(Path.of(c))) return c;
    }
    return null;
  }

  static String brew() {
    for (String b : new String[]{"/opt/homebrew/bin/brew", "/usr/local/bin/brew"}) if (Files.isExecutable(Path.of(b))) return b;
    return null;
  }

  /** claude-dashboard's hooks are in ~/.claude/settings.json once `claude-dashboard setup` ran. */
  static boolean hooked() {
    try {
      return Files.readString(Path.of(System.getProperty("user.home"), ".claude", "settings.json")).contains("claude-dashboard hook");
    } catch (IOException e) {
      return false;
    }
  }

  /** Once per IDE session: Install runs brew in a terminal tab, or opens the project page without Homebrew. */
  static synchronized void dashboardMissing(Project p) {
    if (missingShown || p.isDisposed()) return;
    missingShown = true;
    String brew = brew();
    Notification n = new Notification("Branch Tab Title", "claude-dashboard is not installed",
        "It gives each project tab a tmux Claude session: ⏳ / ❓ / ✓ in the title, context and /compact in Project Tabs.",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring(brew != null ? "Install" : "Open install page", () -> {
      if (brew == null) BrowserUtil.browse(REPO);
      else terminal(p, "'" + brew + "' install seunggabi/tap/claude-dashboard && claude-dashboard setup");
    }));
    n.notify(p);
  }

  static synchronized void hookMissing(Project p, String dash) {
    if (hookShown || p.isDisposed()) return;
    hookShown = true;
    Notification n = new Notification("Branch Tab Title", "claude-dashboard hooks are not set up",
        "Run <code>claude-dashboard setup</code> once so the tabs show when Claude works (⏳) or waits for you (❓).",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimpleExpiring("Run setup", () -> terminal(p, "'" + dash + "' setup")));
    n.notify(p);
  }

  /** Once per installation: this plugin is now published as Agent Tabs. Returns true when shown. */
  static synchronized boolean moved(Project p) {
    PropertiesComponent props = PropertiesComponent.getInstance();
    if (props.getBoolean(MOVED) || p.isDisposed()) return false;
    props.setValue(MOVED, true);
    props.setValue(WELCOMED, VERSION);
    welcomeShown = true;
    Notification n = new Notification("Branch Tab Title", "Branch Tab Title moved to Agent Tabs",
        "This plugin continues as <b>Agent Tabs</b>. Install it, then uninstall Branch Tab Title. This version keeps working.",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimple("Open Agent Tabs", () -> BrowserUtil.browse(NEW_HOME)));
    n.notify(p);
    return true;
  }

  /** Getting started, once per plugin version. */
  static synchronized void welcome(Project p) {
    PropertiesComponent props = PropertiesComponent.getInstance();
    if (welcomeShown || VERSION.equals(props.getValue(WELCOMED)) || p.isDisposed()) return;
    welcomeShown = true;
    props.setValue(WELCOMED, VERSION);
    Notification n = new Notification("Branch Tab Title", "Branch Tab Title " + VERSION,
        "⌘1…⌘8 tab, ⌘9 last, ⌘[ / ⌘] previous / next, ⌘' longest waiting, ⌘0 tab manager, ⌘T terminal.<br>"
            + "Idle projects can hibernate and wake from the Project Tabs window.",
        NotificationType.INFORMATION);
    n.addAction(NotificationAction.createSimple("Open settings",
        () -> ShowSettingsUtil.getInstance().showSettingsDialog(p, BranchTabConfigurable.class)));
    n.addAction(NotificationAction.createSimple("Open Project Tabs", () -> {
      if (p.isDisposed()) return;
      ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow(ProjectLoad.TOOL_WINDOW);
      if (tw != null) tw.show();
    }));
    n.notify(p);
  }

  private static void terminal(Project p, String cmd) {
    if (p.isDisposed()) return;
    try {
      AgentStarter.run(p, System.getProperty("user.home"), "Setup", cmd);
    } catch (NoClassDefFoundError e) {
      Messages.showInfoMessage(p, "The Terminal plugin is disabled. Run this in a terminal:\n" + cmd, "Branch Tab Title");
    }
  }

  // macOS: open new project windows as tabs of the current window (read at IDE start)
  static boolean tabbing() {
    return "always".equals(defaults("read", "com.jetbrains.intellij", TABBING));
  }

  static void setTabbing(boolean on) {
    if (on) defaults("write", "com.jetbrains.intellij", TABBING, "always");
    else defaults("delete", "com.jetbrains.intellij", TABBING);
  }

  private static String defaults(String... args) {
    String[] cmd = new String[args.length + 1];
    cmd[0] = "/usr/bin/defaults";
    System.arraycopy(args, 0, cmd, 1, args.length);
    try {
      Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
      String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      return pr.waitFor(5, TimeUnit.SECONDS) && pr.exitValue() == 0 ? out : "";
    } catch (IOException e) {
      return "";
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "";
    }
  }
}
