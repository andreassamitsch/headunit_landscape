# Visual parity #244 — actual emulator screenshots

Baseline: published Dudu7 13.7.83 / e1d64136. Candidate: exact KMP branch SHA; currently 1410036 plus UI test infrastructure. Both temporary x86_64 builds use their real app UI and synthetic local WebRadio stations with identical colored images and audio. No accounts, production signing, or real device. Each result contains screenshots, XML hierarchy, display details and logs; the compare job provides side-by-side image and RGB diff. Failed/missing scenarios are not accepted. The initial workflow is a first coverage tranche, NOT complete UI acceptance.

## Review checklist

| Area | Expected reference / deliberate exception | Evidence |
| --- | --- | --- |
| Player pane ratio and orientation | Legacy fixed 50:50, landscape and portrait | empty_queue, radio_red, portrait |
| Background and Frosted Glass | Legacy appearance plus software fallback; real device graphics still separate | radio_red, radio_blue, glass_zero, glass_full, glass_off |
| Artwork colors | hue-adaptive, readable; intentional dynamic fix #242 | radio_red, radio_blue |
| Radio UI | saved list, grid, add dialog, logo/player | radio_list, radio_grid, radio_add_dialog, radio_red, radio_blue |
| Queue | no redundant header, lock in pills #240 | empty_queue (populated queue still pending) |
| Navigation | home/library/search/history actual selected tabs | home, library, search, history |
| Settings | intentional sortable Settings tab, #235/#239 | vehicle_settings (KMP-only) |
| Playlist details | compact header #238 | pending populated fixture |
| Music player | controls, lyrics, swipe, video #236 | pending controlled music fixture |
| Menus / dialogs | legibility at multiple glass strengths | radio_add_dialog; others pending |
| Physical FM UI | emulator lacks FYT; need non-publishing mock/fixture | pending |
| Screen sizes / typography | 1280x720, 200 dpi, API33; portrait 720x1280 | display.txt and PNG dimensions |

Explicit scope: visual inspection and interaction assertions are required; pixel difference magnitude is diagnostic, not an automatic equivalence proof. No screenshots of login or failed target may count. No production APK, app signing, main update or automatic release from this branch. Real hardware-specific graphics and FM remain outside emulator proof. Next step after first successful screenshots: evaluate each pair, classify intentional deviations, record each actionable bug and fix on linked branch; extend deterministic music/library/lyrics fixtures and verify actual coverage before final acceptance.


## Extended glass acceptance #249 (08.12.2026)

Capture with the same production-style cached red logo and identical emulator geometry, glass enabled at strength/blur 0, enabled at strength 100/blur 24, and disabled. Required paired captures expand from 14 to 32; 4 KMP-only settings captures. Each popup is opened through its real UI; editor and delete confirmation are dismissed without modifying the station. A selected tab alone is not evidence of a detail view.

| Surface | Automated evidence | Visual acceptance |
| --- | --- | --- |
| Radio add, edit, delete confirmation | 3 states per dialog | pending |
| Radio actions dropdown | 3 states | pending |
| Liked playlist detail, listening history | 3 states each | pending |
| Dudu7 settings | 3 states, KMP only | pending |
| Other playlist/album/artist details, search results, populated queue, context menus, bottom sheets, lyrics/video, FM, timer, updater, general settings | additional fixtures/navigation needed | pending |

Review state triptychs for actual backdrop blur versus flat tint, card and popup transparency, local contrast and text legibility, correctly anchored artwork, and disabled-mode appearance. At strength 100 a deliberately opaque tint can be expected; this is not evidence of missing blur. Strength zero is enabled without additional glass tint/blur; off is a separate state. Do not equate RGB difference or screenshot count with design acceptance.

Current architectural finding: Dudu7VehicleScaffold applies the blurred crop inside the right pane; RadioStationEditorDialog, delete confirmation and DropdownMenu use Material3 window/surface defaults. A theme override alone does not guarantee real blur in independent popup windows. Preserve readability and upstream security; do not globally make standard/TV surfaces translucent. Scope product fixes only after verifying actual screens. Existing issues #241/#242 remain open. No signed APK/checksum/device test in this stage.
