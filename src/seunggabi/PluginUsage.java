package seunggabi;

import com.intellij.ide.plugins.IdeaPluginDependency;
import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.ide.plugins.cl.PluginAwareClassLoader;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.ex.ToolWindowManagerListener;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.content.Content;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * When each plugin was last used (an action of it ran or a tool window of it was shown), and a dialog to disable the
 * unused ones; Restore enables exactly the set it disabled. Every plugin still loads at startup, so disabling is what
 * frees memory, after a restart.
 */
final class PluginUsage {
  private static final String USED = "branch.tab.used.";
  private static final String SINCE = "branch.tab.used.since";
  private static final String DISABLED = "branch.tab.plugins.disabled";
  private static final Map<String, Long> written = new ConcurrentHashMap<>();

  private PluginUsage() {}

  /** Throttled: at most one write per plugin a minute. */
  static void used(Class<?> c) {
    if (c == null || !(c.getClassLoader() instanceof PluginAwareClassLoader l)) return;
    PluginId id = l.getPluginId();
    if (id == null) return;
    long now = System.currentTimeMillis();
    Long last = written.get(id.getIdString());
    if (last != null && now - last < 60_000) return;
    written.put(id.getIdString(), now);
    PropertiesComponent props = PropertiesComponent.getInstance();
    props.setValue(USED + id.getIdString(), Long.toString(now));
    if (props.getValue(SINCE) == null) props.setValue(SINCE, Long.toString(now));
  }

  static long lastUsed(String id) {
    try {
      return Long.parseLong(PropertiesComponent.getInstance().getValue(USED + id, "0"));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  static String ago(long t) {
    if (t == 0) return "never";
    long m = (System.currentTimeMillis() - t) / 60_000;
    return m < 1 ? "now" : m < 60 ? m + "m ago" : m < 48 * 60 ? (m / 60) + "h ago" : (m / 1440) + "d ago";
  }

  public static final class Actions implements AnActionListener {
    @Override public void beforeActionPerformed(AnAction action, AnActionEvent event) {
      used(action.getClass());
    }
  }

  public static final class ToolWindows implements ToolWindowManagerListener {
    private final Project project;

    public ToolWindows(Project project) {
      this.project = project;
    }

    @Override public void toolWindowShown(ToolWindow tw) {
      record(tw);
    }

    @Override public void stateChanged(ToolWindowManager m) {
      String id = m.getActiveToolWindowId();
      if (id != null) record(m.getToolWindow(id));
    }

    private static void record(ToolWindow tw) {
      if (tw == null || tw.isDisposed()) return;
      Content c = tw.getContentManager().getContent(0);
      if (c != null && c.getComponent() != null) used(c.getComponent().getClass());
    }
  }

  private static boolean protectedId(String id) {
    String l = id.toLowerCase();
    return id.equals("seunggabi.branch-title") || id.equals("org.jetbrains.plugins.terminal") || id.equals("Git4Idea")
        || id.equals("com.intellij") || id.startsWith("com.intellij.modules.") || id.startsWith("com.intellij.platform")
        || l.startsWith("intellij.") || l.contains("vcs") || l.contains("git") || l.contains("hg4idea")
        || l.contains("subversion") || l.contains("perforce");
  }

  /** Enabled plugins that are safe to offer: not core, VCS, terminal or this one, and nothing enabled needs them. */
  static List<IdeaPluginDescriptor> candidates() {
    List<IdeaPluginDescriptor> enabled = new ArrayList<>();
    for (IdeaPluginDescriptor d : PluginManagerCore.getPlugins()) if (!PluginManagerCore.isDisabled(d.getPluginId())) enabled.add(d);
    Set<String> needed = new HashSet<>();
    for (IdeaPluginDescriptor d : enabled) {
      for (IdeaPluginDependency dep : d.getDependencies()) if (!dep.isOptional()) needed.add(dep.getPluginId().getIdString());
    }
    List<IdeaPluginDescriptor> out = new ArrayList<>();
    for (IdeaPluginDescriptor d : enabled) {
      String id = d.getPluginId().getIdString();
      if (d.getName() == null || protectedId(id) || needed.contains(id)) continue;
      out.add(d);
    }
    out.sort(Comparator.comparingLong((IdeaPluginDescriptor d) -> lastUsed(d.getPluginId().getIdString()))
        .thenComparing(IdeaPluginDescriptor::getName, String.CASE_INSENSITIVE_ORDER));
    return out;
  }

  static List<String> disabledByUs() {
    List<String> out = new ArrayList<>();
    for (String s : PropertiesComponent.getInstance().getValue(DISABLED, "").split(",")) if (!s.isBlank()) out.add(s);
    return out;
  }

  private static void offerRestart(Project p, String what) {
    if (Messages.showYesNoDialog(p, what + "\nRestart the IDE now to apply?", "Plugin Usage", "Restart", "Later", null) == Messages.YES) {
      ApplicationManager.getApplication().restart();
    }
  }

  static final class Dialog extends DialogWrapper {
    private final Project project;
    private final List<IdeaPluginDescriptor> plugins = candidates();
    private final boolean[] checked = new boolean[plugins.size()];

    Dialog(Project project) {
      super(project, true);
      this.project = project;
      setTitle("Plugin Usage");
      setOKButtonText("Disable Selected…");
      init();
    }

    @Override protected JComponent createCenterPanel() {
      JTable table = new JTable(new AbstractTableModel() {
        private final String[] cols = {"", "Plugin", "Last used", "Id"};

        @Override public int getRowCount() {
          return plugins.size();
        }

        @Override public int getColumnCount() {
          return cols.length;
        }

        @Override public String getColumnName(int c) {
          return cols[c];
        }

        @Override public Class<?> getColumnClass(int c) {
          return c == 0 ? Boolean.class : String.class;
        }

        @Override public boolean isCellEditable(int r, int c) {
          return c == 0;
        }

        @Override public void setValueAt(Object v, int r, int c) {
          if (c == 0) checked[r] = Boolean.TRUE.equals(v);
        }

        @Override public Object getValueAt(int r, int c) {
          IdeaPluginDescriptor d = plugins.get(r);
          return switch (c) {
            case 0 -> checked[r];
            case 1 -> d.getName() + (d.isBundled() ? " (bundled)" : "");
            case 2 -> ago(lastUsed(d.getPluginId().getIdString()));
            default -> d.getPluginId().getIdString();
          };
        }
      });
      table.getColumnModel().getColumn(0).setMaxWidth(30);
      JPanel p = new JPanel(new BorderLayout(0, 6));
      String since = PropertiesComponent.getInstance().getValue(SINCE);
      p.add(new JLabel("<html>Usage is recorded " + (since == null ? "from now on" : "since " + ago(Long.parseLong(since)))
          + " (actions run, tool windows shown). Core, VCS, Terminal and plugins others need are not listed.<br>"
          + "Disabled plugins stop loading after a restart; Restore enables exactly what was disabled here.</html>"), BorderLayout.NORTH);
      JBScrollPane scroll = new JBScrollPane(table);
      scroll.setPreferredSize(new Dimension(640, 420));
      p.add(scroll, BorderLayout.CENTER);
      return p;
    }

    @Override protected Action[] createLeftSideActions() {
      List<String> prev = disabledByUs();
      AbstractAction restore = new AbstractAction("Restore (" + prev.size() + ")") {
        @Override public void actionPerformed(ActionEvent e) {
          restore();
        }
      };
      restore.setEnabled(!prev.isEmpty());
      return new Action[]{restore};
    }

    private void restore() {
      List<String> prev = disabledByUs();
      if (prev.isEmpty()) return;
      for (String id : prev) PluginManagerCore.enablePlugin(PluginId.getId(id));
      PropertiesComponent.getInstance().unsetValue(DISABLED);
      close(CANCEL_EXIT_CODE);
      offerRestart(project, "Enabled again: " + String.join(", ", prev));
    }

    @Override protected void doOKAction() {
      List<IdeaPluginDescriptor> pick = new ArrayList<>();
      for (int i = 0; i < plugins.size(); i++) if (checked[i]) pick.add(plugins.get(i));
      if (pick.isEmpty()) {
        Messages.showInfoMessage(project, "Check the plugins to disable first.", "Plugin Usage");
        return;
      }
      List<String> names = new ArrayList<>();
      for (IdeaPluginDescriptor d : pick) names.add(d.getName());
      if (Messages.showYesNoDialog(project, "Disable " + pick.size() + " plugin(s)?\n\n" + String.join("\n", names),
          "Plugin Usage", "Disable", "Cancel", null) != Messages.YES) return;
      List<String> done = new ArrayList<>(disabledByUs());
      for (IdeaPluginDescriptor d : pick) {
        String id = d.getPluginId().getIdString();
        if (PluginManagerCore.disablePlugin(d.getPluginId()) && !done.contains(id)) done.add(id);
      }
      PropertiesComponent.getInstance().setValue(DISABLED, String.join(",", done), "");
      super.doOKAction();
      offerRestart(project, "Disabled: " + String.join(", ", names));
    }
  }

  public static final class Show extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.BGT;
    }

    @Override public void actionPerformed(AnActionEvent e) {
      new Dialog(e.getProject()).show();
    }
  }
}
