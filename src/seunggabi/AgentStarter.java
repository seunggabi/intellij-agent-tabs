package seunggabi;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.plugins.terminal.TerminalToolWindowManager;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Starts the project's Claude Code session in a terminal tab: `claude-dashboard new` (tmux, attaches to the project's
 * session if one is running) when claude-dashboard is installed, else the command set in settings. Loaded only with the
 * terminal plugin (branch-title-terminal.xml).
 */
public final class AgentStarter implements ProjectActivity {
  static final String INSTALL = "brew install seunggabi/tap/claude-dashboard";
  private static boolean hinted;

  // Open project: run it right away when claude-dashboard is installed (setting, on by default)
  @Override public Object execute(Project p, Continuation<? super Unit> c) {
    // Never on its own in a project the user has not trusted: the agent would run its hooks and settings
    if (AdvancedSettings.getBoolean("branch.tab.agent.autostart") && dashboard() != null
        && com.intellij.ide.trustedProjects.TrustedProjects.isProjectTrusted(p)) {
      ApplicationManager.getApplication().invokeLater(() -> start(p), p.getDisposed());
    }
    return Unit.INSTANCE;
  }

  static String dashboard() {
    String home = System.getProperty("user.home");
    for (String c : new String[]{"/opt/homebrew/bin/claude-dashboard", "/usr/local/bin/claude-dashboard",
        home + "/.local/bin/claude-dashboard", home + "/go/bin/claude-dashboard"}) {
      if (Files.isExecutable(Path.of(c))) return c;
    }
    return null;
  }

  /** "Start Agent" button: a new terminal tab in the project folder running the agent command. */
  static void start(Project p) {
    if (p.isDisposed() || p.getBasePath() == null) return;
    String dash = dashboard();
    String cmd = dash != null ? "'" + dash + "' new" : AdvancedSettings.getString("branch.tab.agent.command").trim();
    if (dash == null && !hinted) {
      hinted = true;
      new Notification("Branch Tab Title", "claude-dashboard is not installed",
          "Install it for tmux sessions per tab (/compact and context in Project Tabs): <code>" + INSTALL + "</code>",
          NotificationType.INFORMATION).notify(p);
    }
    if (cmd.isEmpty()) return;
    TerminalToolWindowManager.getInstance(p).createShellWidget(p.getBasePath(), "Claude", true, false)
        .sendCommandToExecute(cmd);
  }
}
