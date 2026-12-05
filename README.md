# Branch Tab Title

[![Release](https://img.shields.io/github/v/release/seunggabi/intellij-branch-tab-title)](https://github.com/seunggabi/intellij-branch-tab-title/releases/latest)
[![Stars](https://img.shields.io/github/stars/seunggabi/intellij-branch-tab-title?style=social)](https://github.com/seunggabi/intellij-branch-tab-title/stargazers)

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/35988?label=Marketplace)](https://plugins.jetbrains.com/plugin/35988-branch-tab-title)

**[Install from Marketplace](https://plugins.jetbrains.com/plugin/35988-branch-tab-title)** · **[⬇ Download latest](https://github.com/seunggabi/intellij-branch-tab-title/releases/latest)** · Settings → Plugins → ⚙ → Install Plugin from Disk

IntelliJ plugin that appends `⏳|❓|✓ <branch>` to the project window title and manages project tabs — useful when project windows are merged into tabs on macOS, each running a coding agent.

Pairs with [claude-dashboard](https://github.com/seunggabi/claude-dashboard) (`brew install seunggabi/tap/claude-dashboard && claude-dashboard setup`): every opened project gets a Claude Code session in tmux, and its state (working / waiting for you / done) shows on the tab. See [Agent status with claude-dashboard](#agent-status-with-claude-dashboard-recommended).

```
d ✓ release          a ⏳ feature/PROJ-123_add-login
```

![Project tabs showing the branch and terminal status](docs/tabs.png)

- Branch: read from `.git/HEAD` (worktrees supported), refreshed every second
- ⏳: any terminal tab of the project whose title starts with `⏳` (set by your shell, below)
- Shorten names: Settings → Advanced Settings → **Branch Title**

| Setting | Default | Example |
|---|---|---|
| Branch regex | empty (full name) | `^feature/([A-Z]+-[0-9]+)_(.+)$` |
| Replacement | `$0` | `$1 $2` → `PROJ-123 add-login` |

Non-matching or invalid regex falls back to the full branch name.

## Tab manager (macOS merged window tabs)

For many projects open as tabs, each running an agent in its terminal:

- **Sorting**: tabs on a release branch (`^release([/-].*)?$`) move to the back; each group is sorted by name. A tab you drag by hand stays put until tabs open/close or a branch changes between release and not; **Re-sort** sorts now.
- **● + notification** when a background tab goes ⏳ → ✓ (finished) or → ❓ (waiting for your input; needs the `Notification` hook below).
- **/compact suggestion**: one notification when an idle agent's context passes 150k (Settings → Advanced Settings → Branch Title; 0 = off); the panel marks it ⚠.
- **Shortcuts** (taken before the terminal; with a single project window only Cmd+T is taken, the others keep their IntelliJ meaning):

| Key | Action |
|---|---|
| Cmd+1 … Cmd+8 | n-th tab |
| Cmd+9 | last tab |
| Cmd+[ / Cmd+] | previous / next tab |
| Cmd+' | tab waiting longest for input (❓); if none, the oldest unseen ● |
| Cmd+0 | Project Tabs panel |
| Cmd+T | show / hide terminal |

- **Project Tabs panel** (bottom): branch, terminal status (❓ with how long it has waited, e.g. `❓ 3m`), PR number and CI (`#123 ✓` / `⏳` / `✗`, via `gh pr view` every 60 s in trusted projects, not on main/master/release; also ` #123✓` in the title; Settings → `branch.tab.pr`), Claude model, context size, in/out tokens (restart from 0 after `/clear`), editors/terminals, last seen. Buttons: Go, Re-sort, Start Agent, `/compact` (tmux pane), Copy Handoff (a prompt with branch, recent prompts, git status/diff/log to continue the work elsewhere), Close Editors, Select Release. The header shows the IDE heap and, from the Claude Code statusLine cache of the HUD (`~/.claude/hud/cache/stdin.*.json`), the plan limits: `5h 34% (resets 2h10m) · 7d 53% (resets 3d4h)`.
- **Agent autostart**: if [`claude-dashboard`](https://github.com/seunggabi/claude-dashboard) is installed (see Setup below), opening a project runs `claude-dashboard new` in a terminal tab.
- Every feature can be turned off in Settings → Tools → **Branch Tab Title**.

## Setup (one click)

1. Install the plugin and open a project. A **Getting started** notification lists the shortcuts, with **Open settings** and **Open Project Tabs**.
2. Without claude-dashboard, a notification offers **Install**: a terminal tab runs `brew install seunggabi/tap/claude-dashboard && claude-dashboard setup` (no Homebrew: it opens the claude-dashboard page).
3. With claude-dashboard but without its hooks in `~/.claude/settings.json`, a notification offers **Run setup** (`claude-dashboard setup` in a terminal tab).
4. Settings → Tools → **Branch Tab Title** → **Open new project windows as tabs** (macOS; runs `defaults write com.jetbrains.intellij AppleWindowTabbingMode always`, unchecking deletes it). Restart the IDE.

Nothing runs until you click.

## Memory

All projects share one IDE heap; these free it without stopping agents:

- **Hibernate idle projects** (off by default; Settings → Tools → Branch Tab Title): a project window not active for 30 min (by default only on a release branch), whose agent is idle (✓), with nothing unsaved and not the last window, is closed. Its tmux Claude session keeps running (closing the terminal only detaches). Project Tabs lists it after the open ones with 💤, its branch and agent status; double-click, **Go** or **Wake** opens it again. When its agent starts waiting for input (❓) a notification offers **Open**. Buttons **Hibernate** / **Wake** in Project Tabs; Find Action: **Hibernate Idle Projects Now** (uses the thresholds even when the setting is off), **Wake Hibernated Projects**.
- **Close editors of idle tabs** (on by default, 60 min): editors of a project window left alone are closed once a minute, except files with unsaved changes and pinned tabs. Terminals and agents are untouched.
- **Plugin usage** (Project Tabs → **Plugins…**, or Find Action **Plugin Usage…**): when each plugin was last used (an action of it ran or its tool window was shown, recorded from the first 0.4.0 start). Check the unused ones → **Disable Selected…** → confirm → restart. **Restore** enables exactly the set disabled there. Core platform modules, VCS plugins, Terminal, this plugin and plugins other enabled plugins need are never listed.

## Agent status with claude-dashboard (recommended)

If agents run under [`claude-dashboard`](https://github.com/seunggabi/claude-dashboard), the plugin reads its per-session state (tmux `@claude_state`) — no terminal title setup needed. Run `claude-dashboard setup` (it registers its hooks in `~/.claude/settings.json`: `UserPromptSubmit`/`PostToolUse` → active, `PermissionRequest` and `Notification` (`elicitation_dialog`) → waiting, `Stop`/`SessionEnd` → idle).

active → ⏳, waiting → ❓, idle → ✓. Without claude-dashboard, use terminal titles:

## Terminal status (⏳/✓)

The plugin only reads terminal tab titles, so the shell has to set them.

1. Settings → Advanced Settings → Terminal → **Show application title**
2. zsh (`~/.zshrc`; with oh-my-zsh add `DISABLE_AUTO_TITLE="true"` before `source $ZSH/oh-my-zsh.sh`):

```zsh
autoload -Uz add-zsh-hook
_tab_branch() { local b; b=$(git branch --show-current 2>/dev/null); print -rn -- "${b:-${PWD:t}}" }
_tab_title() { print -rn -- $'\e]0;'"$1"$'\a' }
_tab_idle() { _tab_title "✓ $(_tab_branch)" }
_tab_busy() { _tab_title "⏳ $(_tab_branch)" }
add-zsh-hook precmd  _tab_idle
add-zsh-hook preexec _tab_busy
```

3. tmux (`~/.tmux.conf`) — pass pane titles to the outer terminal:

```tmux
set -g set-titles on
set -g set-titles-string "#T"
```

4. Claude Code — its own title does not change while working, so turn it off and set ⏳/❓/✓ from hooks (`~/.claude/settings.json`: `"env": {"CLAUDE_CODE_DISABLE_TERMINAL_TITLE": "1"}`, `UserPromptSubmit` and `PostToolUse` → busy, `Notification` → wait (❓: a permission prompt or a question), `Stop` → idle). See [`hooks/claude-tab-title.sh`](hooks/claude-tab-title.sh).

## Build

Compiles against the installed IntelliJ (2025.3+) — no Gradle.

```bash
./build.sh install
```

## Notes

- Tested on IntelliJ IDEA 2025.3 (title) and 2026.3 (title + tab manager), macOS, Classic terminal engine. Tab sorting and shortcuts need macOS merged window tabs.

## Star history

[![Star History Chart](https://api.star-history.com/svg?repos=seunggabi/intellij-branch-tab-title&type=Date)](https://star-history.com/#seunggabi/intellij-branch-tab-title&Date)

## License

MIT
