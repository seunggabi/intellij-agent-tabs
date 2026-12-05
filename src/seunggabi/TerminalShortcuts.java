package seunggabi;

import com.intellij.terminal.frontend.view.TerminalAllowedActionsProvider;

import java.util.ArrayList;
import java.util.List;

/** The terminal keeps keystrokes for the shell except listed IDE actions; tab switching must work from there too. */
public final class TerminalShortcuts implements TerminalAllowedActionsProvider {
  @Override public List<String> getActionIds() {
    List<String> ids = new ArrayList<>();
    for (int i = 1; i <= 8; i++) ids.add("BranchTab.Tab" + i);
    ids.addAll(List.of("BranchTab.Last", "BranchTab.Next", "BranchTab.Previous", "BranchTab.NextFinished", "BranchTab.Load"));
    return ids;
  }
}
