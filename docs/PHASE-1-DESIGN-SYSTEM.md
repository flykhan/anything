# Phase 1: Anything's shared Android UI

Base: `da97fb9d15dae69a38c0b8cca30f2bf5b8fc5a98`. Phase 1 does not add dependencies, permissions, a new storage backend, Bin, or PDF functionality.

## Shared components

- **Existing semantic theme:** keep colors in `UiTheme`, including paper/graphite and AMOLED black. Selection and eligibility always have text, not just a color.
- **Spacing and typography:** reuse 4/8/16 dp spacing roles, 14 dp action corners, and a 48 dp minimum touch target; use Android's text scaling, wrap content and keep Bengali font fallback.
- **State-aware actions:** shared native Button preserves keyboard, TalkBack, disabled, and press behavior. In a stacked action area, prefer a visible labeled primary action to an unlabeled overflow item.
- **Action footer:** optional fixed sibling outside the scrolling body. Its summary is a polite live region. Only one primary action, at the bottom where the thumb can reach.
- **Review panel:** use the existing AppSheet window and add opt-in wrapping headers plus fixed action footers. Reuse the native Android confirmation for operations Android owns.

## First migrated workflow: Cleaner → Exact duplicates

1. Scan with the existing Finder; scan results never select files automatically. Select extra copies while preserving the keeper.
2. The fixed footer shows the selected count and logical size, including hidden-by-filter count. `Review cleanup` opens preflight, not deletion. Clear selection returns to scan. Up to 32 pairs can be checked at once.
3. Review presents each full selected and keeper path, an exact-match recheck result, and whether it will be included. An ineligible or old-Android review has no move action.
4. On Android 11+, eligible MediaStore photos, videos and audio get a `Move to Trash` action. That button authorizes the displayed operation. It repeats the existing safety checks and sends the request through Android, which may present its own prompt. Cancel before dispatch makes no changes; the receipt reports verified moves, not space freed. A failed recheck never falls back to direct delete.
5. New review and footer strings are in English and Bengali. Existing Cleaner text outside the migrated review is not yet fully localized.

## Verification and rollout

- Compile the app and Cleaner instrumentation. Probe synthetic groups for selection, filter persistence, protected keepers, fixed footer, and review-only handling plus both locales at 200% font scale.
- Real device acceptance (synthetic files only): confirm no actions when files are ineligible, close/back without changes, cancel before Android dispatch, then test Android decline/approval if a prompt appears, and verify a prompt-free owned-media handoff when available, verify the keeper and receipt; check large text, TalkBack order, and contrast on dark and light. Do not claim on-device results based only on assembly.
- Next migrate one end-to-end workflow at a time: storage/source picker (compact breadcrumb, visible primary action); file selection/context actions (consistent dismiss and overflow then selection toolbar); previews/tool-to-tool handoffs (consistent header and output actions). Extend reusable primitives when a migrated workflow actually needs them.
- Run manifest comparison and release verification separately. Don't introduce new PDF libraries, anchor features, or the managed Bin on this branch before their own gates.
