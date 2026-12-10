# Full application responsive layout

All window classes now enter the original RecordRoomContent, rather than
substituting a simplified browser. This preserves access to the original
Home, Search, Library, Browse, Album, Player, Settings and existing sheet
routes (account, downloads, editing, queue, share and audio settings).
Large enough windows add a shared now-playing pane; the main app remains
mounted through in-process breakpoint changes using movable content.

The album header scrolls with tracks in short windows. The playlist header
has a bounded scroll region; narrow playlist actions wrap into a second row.
Short players use a bounded scrollable player surface, not a collapsed artwork
area. Mini-player style is adapted temporarily, without changing the saved
style. Shared glass controls and song rows expose a TV focus outline.
Common modal sheets are capped in width, and short-window modals can use
the full available height.

Very small/round displays use a bounded, vertically scrollable compatibility
surface and limited density adjustment. This is a temporary full-feature
fallback, not a native watch-optimized layout. It does not establish that all
controls are comfortable or reachable on every watch. The existing account,
system picker, sharing and audio device behavior may differ by platform.

## Verification required before claiming whole-app support

Android SDK and device build unavailable in the editing environment.
Build the branch and run unit tests, then test every feature on:
192 and 240 dp round/rectangular Wear, 280 dp split, 360 dp phones,
short landscape, tablets, foldables, TV and 200% font scale.
Exercise every sheet, IME, account flow, downloads, playlist edit, queue,
lyrics, share, EQ, home customization, D-pad, rotary input, Back,
focus and transitions. Check all scroll reachability, drag behavior,
round safe zones, touch target sizing, and device-specific service support.
TV/Wear store certification and hardware testing are pending.
No signed APK was published; main is not changed.
