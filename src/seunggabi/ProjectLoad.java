package seunggabi;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Rough per-tab load. All projects share one JVM heap, so there is no per-project byte count: open editors, terminals,
 * modules and indexing are what a project adds on top, and closing its editors frees the most without touching terminals.
 */
final class ProjectLoad {
  record Row(Project project, String branch, String status, int editors, int terminals, int modules, boolean indexing,
             long lastActive, boolean release) {}

  private ProjectLoad() {}

  static int editors(Project p) {
    return FileEditorManager.getInstance(p).getOpenFiles().length;
  }

  static int terminals(Project p) {
    ToolWindow tw = ToolWindowManager.getInstance(p).getToolWindow("Terminal");
    return tw == null ? 0 : tw.getContentManager().getContentCount();
  }

  static List<Row> rows(Project any) {
    Pattern release = null;
    try {
      String re = AdvancedSettings.getString("branch.tab.release.regex");
      if (!re.isBlank()) release = Pattern.compile(re);
    } catch (PatternSyntaxException ignored) {
      // invalid regex: no tab counts as release
    }
    List<Row> out = new ArrayList<>();
    for (ProjectTabs.Tab t : ProjectTabs.tabs(any)) {
      Project p = t.project();
      if (p.isDisposed()) continue;
      String b = BranchTitleInfoProvider.cachedBranch(p);
      out.add(new Row(p, b, BranchTitleInfoProvider.status(p), editors(p), terminals(p),
          ModuleManager.getInstance(p).getModules().length, DumbService.getInstance(p).isDumb(),
          BranchTitleInfoProvider.lastActive(p), release != null && !b.isEmpty() && release.matcher(b).find()));
    }
    return out;
  }

  static String heap() {
    Runtime r = Runtime.getRuntime();
    long used = (r.totalMemory() - r.freeMemory()) >> 20, max = r.maxMemory() >> 20;
    return "IDE heap " + used + " / " + max + " MB (shared by all tabs)";
  }

  static String ago(long t) {
    if (t == 0) return "–";
    long s = (System.currentTimeMillis() - t) / 1000;
    return s < 60 ? "now" : s < 3600 ? (s / 60) + "m ago" : (s / 3600) + "h ago";
  }

  /** Ctrl+Cmd+L: the table, and closing the editors of the selected tabs (terminals keep running). */
  public static final class Show extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.EDT;
    }

    @Override public void update(AnActionEvent e) {
      e.getPresentation().setEnabled(e.getProject() != null);
    }

    @Override public void actionPerformed(AnActionEvent e) {
      if (e.getProject() != null) new Dialog(e.getProject()).show();
    }
  }

  static final class Dialog extends DialogWrapper {
    private static final String[] COLUMNS = {"#", "Project", "Branch", "", "Editors", "Terminals", "Modules", "Indexing", "Last seen"};
    private final Project project;
    private List<Row> rows = List.of();
    private final JLabel heapLabel = new JLabel();
    private final Model model = new Model();
    private final JTable table = new JTable(model);

    Dialog(Project project) {
      super(project, false);
      this.project = project;
      setTitle("Project Tabs Load");
      setOKButtonText("Close");
      init();
      reload();
    }

    private void reload() {
      rows = rows(project);
      heapLabel.setText(heap());
      model.fireTableDataChanged();
      // Release tabs other than this one are the usual candidates for freeing editors
      table.clearSelection();
      for (int i = 0; i < rows.size(); i++) {
        if (rows.get(i).release() && rows.get(i).project() != project) table.addRowSelectionInterval(i, i);
      }
    }

    @Override protected JComponent createCenterPanel() {
      table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
      table.getColumnModel().getColumn(0).setMaxWidth(30);
      table.getColumnModel().getColumn(3).setMaxWidth(30);
      table.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent ev) {
          int r = table.rowAtPoint(ev.getPoint());
          if (ev.getClickCount() == 2 && r >= 0) {
            Project target = rows.get(r).project();
            close(OK_EXIT_CODE);
            ProjectTabs.focus(target);
          }
        }
      });
      JPanel p = new JPanel(new BorderLayout(0, 8));
      p.add(heapLabel, BorderLayout.NORTH);
      JScrollPane sp = new JScrollPane(table);
      sp.setPreferredSize(new Dimension(760, 260));
      p.add(sp, BorderLayout.CENTER);
      JLabel hint = new JLabel("Double-click to open a tab. Closing editors keeps terminals and agents running.");
      hint.setEnabled(false);
      p.add(hint, BorderLayout.SOUTH);
      return p;
    }

    @Override protected Action[] createLeftSideActions() {
      return new Action[]{new AbstractAction("Close Editors of Selected") {
        @Override public void actionPerformed(ActionEvent ev) {
          for (int r : table.getSelectedRows()) {
            Project p = rows.get(r).project();
            if (p.isDisposed()) continue;
            FileEditorManager fem = FileEditorManager.getInstance(p);
            for (VirtualFile f : fem.getOpenFiles()) fem.closeFile(f);
          }
          reload();
        }
      }};
    }

    @Override protected Action[] createActions() {
      return new Action[]{getOKAction()};
    }

    private final class Model extends AbstractTableModel {
      @Override public int getRowCount() {
        return rows.size();
      }

      @Override public int getColumnCount() {
        return COLUMNS.length;
      }

      @Override public String getColumnName(int c) {
        return COLUMNS[c];
      }

      @Override public Class<?> getColumnClass(int c) {
        return c == 0 || (c >= 4 && c <= 6) ? Integer.class : String.class;
      }

      @Override public Object getValueAt(int r, int c) {
        Row x = rows.get(r);
        return switch (c) {
          case 0 -> r + 1;
          case 1 -> x.project().getName() + (x.project() == project ? " (this)" : "");
          case 2 -> x.branch();
          case 3 -> x.status();
          case 4 -> x.editors();
          case 5 -> x.terminals();
          case 6 -> x.modules();
          case 7 -> x.indexing() ? "yes" : "";
          default -> ago(x.lastActive());
        };
      }
    }
  }
}
