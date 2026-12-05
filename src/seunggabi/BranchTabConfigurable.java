package seunggabi;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.advanced.AdvancedSettings;
import com.intellij.openapi.project.DumbAwareAction;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Settings → Tools → Branch Tab Title: one switch per feature. Values live in Advanced Settings (same ids). */
public final class BranchTabConfigurable implements Configurable {
  private final Map<String, JCheckBox> flags = new LinkedHashMap<>();
  private final Map<String, JTextField> texts = new LinkedHashMap<>();

  @Override public String getDisplayName() {
    return "Branch Tab Title";
  }

  @Override public JComponent createComponent() {
    JPanel root = new JPanel();
    root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
    root.add(flag("branch.title.enabled", "Show ⏳|✓ and branch in the window title"));
    root.add(indent(flag("branch.title.load", "Add open editor count (· 12📄); ⌃⌘L shows the load of every tab")));
    root.add(text("branch.title.regex", "Branch regex", "empty = full name, e.g. ^feature/([A-Z]+-[0-9]+)_(.+)$"));
    root.add(text("branch.title.replacement", "Replacement", "e.g. $1 $2"));
    root.add(Box.createVerticalStrut(8));
    root.add(flag("branch.tab.sort", "Move release-branch tabs to the back (macOS window tabs)"));
    root.add(indent(flag("branch.tab.sort.by.name", "By name inside each half (off = keep opening order)")));
    root.add(text("branch.tab.release.regex", "Release branch regex", "e.g. ^(release|main)([/-].*)?$"));
    root.add(Box.createVerticalStrut(8));
    root.add(flag("branch.tab.shortcuts", "Tab shortcuts: ⌘1…⌘8, ⌘9 last, ⌘[ / ⌘] previous / next, ⌘' longest waiting, ⌘0 tab manager"));
    root.add(flag("branch.tab.agent.autostart", "Run claude-dashboard new in a terminal tab when a project opens (if installed)"));
    root.add(text("branch.tab.agent.command", "Start Agent without claude-dashboard", "e.g. claude"));
    root.add(flag("branch.tab.pr", "PR number and CI (#123 ✓ / ⏳ / ✗) per tab via gh, every 60 s (trusted projects only)"));
    root.add(flag("branch.tab.notify", "● and macOS notification when a background terminal goes ⏳ → ✓"));
    JPanel outer = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    outer.add(root);
    reset();
    return outer;
  }

  private JComponent flag(String id, String label) {
    JCheckBox c = new JCheckBox(label);
    c.setAlignmentX(Component.LEFT_ALIGNMENT);
    flags.put(id, c);
    return c;
  }

  private static JComponent indent(JComponent c) {
    c.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
    return c;
  }

  private JComponent text(String id, String label, String hint) {
    JTextField f = new JTextField(32);
    texts.put(id, f);
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    row.setBorder(BorderFactory.createEmptyBorder(0, 24, 0, 0));
    row.add(new JLabel(label));
    row.add(f);
    JLabel h = new JLabel(hint);
    h.setEnabled(false);
    row.add(h);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    return row;
  }

  @Override public boolean isModified() {
    for (var e : flags.entrySet()) if (e.getValue().isSelected() != AdvancedSettings.getBoolean(e.getKey())) return true;
    for (var e : texts.entrySet()) if (!e.getValue().getText().equals(AdvancedSettings.getString(e.getKey()))) return true;
    return false;
  }

  @Override public void apply() throws ConfigurationException {
    for (String id : new String[]{"branch.title.regex", "branch.tab.release.regex"}) {
      try {
        Pattern.compile(texts.get(id).getText());
      } catch (PatternSyntaxException e) {
        throw new ConfigurationException("Invalid regex: " + e.getDescription(), getDisplayName());
      }
    }
    flags.forEach((id, c) -> AdvancedSettings.setBoolean(id, c.isSelected()));
    texts.forEach((id, f) -> AdvancedSettings.setString(id, f.getText()));
  }

  @Override public void reset() {
    flags.forEach((id, c) -> c.setSelected(AdvancedSettings.getBoolean(id)));
    texts.forEach((id, f) -> f.setText(AdvancedSettings.getString(id)));
  }

  /** Find Action → "Branch Tab Title Settings" opens this page directly. */
  public static final class Open extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() {
      return ActionUpdateThread.BGT;
    }

    @Override public void actionPerformed(AnActionEvent e) {
      ShowSettingsUtil.getInstance().showSettingsDialog(e.getProject(), BranchTabConfigurable.class);
    }
  }
}
