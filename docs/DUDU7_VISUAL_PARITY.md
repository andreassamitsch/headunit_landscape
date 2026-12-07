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
