# Tab layout standard

Every tab of a DeXCode window (VS Code, SSH terminal, project files, new tab) uses the layout
below, so switching tabs never moves the tabs or changes the look of the window. The VS Code
header (`ui/WorkspaceHeader.kt`) is the reference. Other tabs build their header with
`ui/TabHeader.kt` and place it with `ConnectionChrome.install` or `CaptionHeader`.

## 1. Window frame

```
┌───────────────────────────────────────────────────────────────┐
│ header band (48dp; on DeX inside the caption bar)             │  picture or header color
├───────────────────────────────────────────────────────────────┤
│                                                               │
│ content, edge to edge                                         │  content color
│                                                               │
└───────────────────────────────────────────────────────────────┘
```

| Item | Rule | Code |
|---|---|---|
| Band height | 48dp, or the caption height if that is larger | `CaptionHeader` |
| Band position | In DeX, in the widest gap between the caption buttons (if ≥ 360dp); otherwise under the status bar | `CaptionHeader`, `WorkspaceHeader.configureCaption` |
| Band background | The connection's header picture, center-cropped, with its dim level; without a picture, `AppSurface.chrome` | `HeaderBandDrawable` |
| Picture extent | Only behind the band, with a sharp edge. It never fades into the content | `HeaderBandDrawable` |
| Content | Starts at the band edge, full width, no outer margin, `AppSurface.background` | — |
| Caption buttons | White over a picture; otherwise follow the theme | `ConnectionChrome.applyWindow` |

## 2. Header row

```
side │ ⊞ │ tab tab tab ……………………………… │ + │   │ tab actions │ state pill │ ⋯ │ side
    windows   tab strip (flex)           new     36dp each      32dp tall    menu
                                         tab
```

| Slot | Size | Behavior |
|---|---|---|
| Side padding | 8dp, or 16dp when the screen's smallest width is ≥ 600dp (tablet, DeX). This matches the editor, whose Toolbar adds the extra 8dp | — |
| Windows | 36dp button, 18dp icon | Opens the window list (`WindowsPanel`): a box per window with its sessions, "Create new window" and a Connections button. Sessions are dragged between boxes to move them, or onto "Create new window" to split them off. Hidden below 400dp, and listed in ⋯ instead |
| Tab strip | Flexible; chips 40dp tall | `TabStrip`: this window's tabs only; other windows are reached from the window list. Click, middle-click, right-click and drag behave as described in `TabStrip` |
| New tab + | 32 × 36dp | Opens a new tab (Ctrl+Alt+T). Hidden below 640dp, and listed in ⋯ instead |
| Tab actions | 36dp buttons, 18dp icons in the ink color, ripple with 8dp corners | Up to about four. Actions not marked `compact` move into ⋯ on narrow windows |
| State pill | 32dp tall, 8dp corners, 12sp bold label on the error color (`HeaderStatus` ERROR), no icon | Only while the user needs to act (reconnect, retry). It keeps its label on narrow windows too, as in the editor |
| ⋯ | 36dp | Always last. Sections, in order: this tab's actions, More tools (keyboard shortcuts), Windows (windows and connections when the Windows button is hidden, new tab, new window, move to new window, close tab) |

Ink is white over a picture and `AppSurface.ink` otherwise; muted text uses 88% white or
`AppSurface.muted`. When a window loses focus, the row fades to 60% opacity. The app's own menus
don't count as losing focus.

**Narrow windows (< 640dp)**: the tab strip is replaced by a compact title: the
28dp connection icon, a 14sp bold name and an 11sp subtitle (host or state).

Each tab kind uses these slots:

| Tab | Tab actions | State pill | Own ⋯ items |
|---|---|---|---|
| VS Code | Back/forward, search pill, panel layout, selection mode, project files | Connection status, reconnect | Editor menu (command palette, terminal, VS Code controls) |
| SSH terminal | Project files, VS Code, paste (compact) | Reconnect | Terminal keyboard shortcuts |
| Project files | Refresh (compact) | — | — |
| New tab | — | — | — |

## 3. Content patterns

Inside the content area, tabs use flat surfaces, like VS Code's own side bar:

| Pattern | Rule |
|---|---|
| Panels side by side | Flat, separated by a 1dp `AppSurface.line` hairline. No cards and no outer margins |
| Panel toolbar | 44dp tall, 4dp side padding: 36dp icon buttons, a 13sp bold title and an 11sp muted path, then a 1dp hairline below |
| List rows | At least 44dp tall, 12dp side padding. A 28dp tinted icon tile (8dp corners, 16dp glyph), 13sp name and 11sp detail. Transparent background; selected rows use `AppSurface.selected`. No borders between rows |
| Selection bar | Bottom of the panel, after a hairline: the primary action as a filled 36dp button, then ⋯ |
| Progress | 2dp indeterminate bar right under the header band |
| Empty / error state | Message at 20dp padding, and the retry pill (`AppSurface.retryButton`) under it |
| Phone layout of side-by-side panels | One panel at a time, with a segmented switch (two 36dp buttons) above it |

## 4. Tokens

All colors come from `AppSurface`: `chrome` (header band), `background` (content), `card`,
`raised` (selected tab chip, segments), `selected` (selected row), `line` (hairlines),
`ink` / `muted` (text), `accent` (icons in content, focus), `accentFill` (filled buttons).
Spacing follows a 4dp grid. Touch targets are at least 36dp in the header and at least 44dp
for list rows.

## Checklist for a new tab kind

1. Subclass `WorkspaceTab`. Build a `TabHeader` and register the tab's actions with `action(...)` and `pill(...)`.
2. Lay out the root as `[header.view (48dp)] [content (weight 1)]`, then call `ConnectionChrome.install(root, header.view)`. If the tab has no connection, use `CaptionHeader` with `HeaderBandDrawable`.
3. Call `header.start()` / `header.stop()` in `onStart` / `onStop`. In `onTabShown`, call `header.render()` and re-apply the window colors.
4. Build content with the patterns in section 3. Don't add your own title row, close button or margins.

## Dialogs

Dialogs are styled by `AppSurface.style`. On windows narrower than 600dp they are action sheets:
full width at the bottom edge, rounded top corners, a grab handle, sliding up, content kept above
the gesture bar. Rows of buttons in dialogs use `FlowRow`, so they wrap instead of running off.
