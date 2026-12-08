#!/usr/bin/env python3
"""Pair screenshots and UI evidence, never turn a missing screen into a visual pass."""
import json
import sys
import os
from pathlib import Path
from PIL import Image, ImageChops, ImageStat, ImageOps, ImageDraw

old, new, out = map(Path, sys.argv[1:])
out.mkdir(parents=True, exist_ok=True)
required = ["empty_queue","radio_list","radio_grid","radio_red","radio_blue","radio_add_dialog",
            "library","search","history","home","glass_zero","glass_full","glass_off","portrait"]
glass_states = ("zero", "mid", "full", "off")
required += [f"glass_{state}_{area}" for state in glass_states
             for area in ("radio_add", "radio_menu", "radio_edit", "radio_delete", "liked", "history")]
required += ["music_playlist", "music_playlist_tracks", "music_album", "music_album_tracks", "music_artist", "music_artist_tracks", "music_player", "music_queue", "music_skip", "music_lyrics", "music_cover_return"]
required += ["radio_red_active_grid", "radio_blue_active_grid", "glass_mid", "glass_blur_only", "glass_blur_only_radio_menu", "glass_blur_only_radio_edit"]
kmp_only = ["vehicle_settings"] + [f"glass_{state}_{area}" for state in glass_states for area in ("settings", "sleep_timer", "liked_menu")]
def load(folder):
    f = folder / "result.json"
    return json.loads(f.read_text())["scenarios"] if f.is_file() else {}
left, right = load(old), load(new)
report = ["# Dudu7 visual comparison 13.7.83 vs KMP", "",
          "Identical emulator profile, local fixtures, original app UI.",
          "Pixel differences are evidence for review, not a pass/fail threshold. Deliberate UI changes are expected.",
          "", "| Screen | Legacy | KMP | Mean RGB difference |", "|---|---|---|---|"]
missing = []
for name in required:
    a, b = left.get(name,{}), right.get(name,{})
    ls, rs = a.get("status","missing"), b.get("status","missing")
    metric = "—"
    if ls == rs == "captured" and (old/(name+".png")).is_file() and (new/(name+".png")).is_file():
        with Image.open(old/(name+".png")) as im1, Image.open(new/(name+".png")) as im2:
            x,y = im1.convert("RGB"), im2.convert("RGB")
            if x.size != y.size:
                missing.append(name+" (size mismatch)")
            else:
                diff = ImageChops.difference(x,y)
                metric = f"{sum(ImageStat.Stat(diff).mean)/3:.2f} / 255"
                w,h=x.size
                panel=Image.new("RGB",(w*3,h+32),"#151515")
                d=ImageDraw.Draw(panel)
                for i,(label,img) in enumerate((("13.7.83",x),("KMP",y),("Absolute RGB diff",diff))):
                    d.text((i*w+8,8),label,fill="white")
                    panel.paste(img,(i*w,32))
                panel.save(out/(name+"-comparison.png"))
    else:
        missing.append(name)
    report.append(f"| {name} | {ls} | {rs} | {metric} |")
for version, folder in (("legacy", old), ("kmp", new)):
    for name in ("music_player", "music_skip"):
        evidence = folder / (name + "-playback.json")
        samples = [v for v in json.loads(evidence.read_text()) if v is not None] if evidence.is_file() else []
        if len(samples) < 2 or max(samples[1:]) < samples[0] + 500:
            missing.append(f"{version}:{name} advancing playback")
report += ["","## KMP-only capture paths: settings, sleep timer and collection menu"]
for name in kmp_only:
    status = right.get(name,{}).get("status","missing")
    report.append(f"- {name}: {status}")
    if status != "captured" or not (new/(name+".png")).is_file():
        missing.append(name)
# Show the same screen in each state side by side for manual glass review.
# Differences in RGB alone are not proof of actual blur or readability.
report += ["", "## Glass state triptychs (manual review required)"]
for version, folder, records in (("legacy",old,left),("kmp",new,right)):
    areas = ["radio_add","radio_menu","radio_edit","radio_delete","liked","history"]
    if version == "kmp": areas.extend(("settings", "sleep_timer"))
    for area in areas:
        names = [f"glass_{state}_{area}" for state in glass_states]
        if not all(records.get(n,{}).get("status") == "captured" and (folder/(n+".png")).is_file() for n in names):
            continue
        images = [Image.open(folder/(n+".png")).convert("RGB") for n in names]
        w,h = images[0].size
        panel = Image.new("RGB",(len(images)*w,h+32),"#151515")
        draw = ImageDraw.Draw(panel)
        for i,(state,im) in enumerate(zip(glass_states,images)):
            draw.text((i*w+8,8),f"{version}: glass {state}",fill="white")
            panel.paste(im,(i*w,32))
        filename = f"{version}-{area}-glass-states.png"
        panel.save(out/filename)
        report.append(f"- {filename}")
report += ["", "## Isolated blur (same zero tint, 0 vs 24 dp)"]
for version, folder, records in (("legacy",old,left),("kmp",new,right)):
    for suffix in ("", "_radio_menu", "_radio_edit"):
        names = ["glass_zero"+suffix, "glass_blur_only"+suffix]
        if not all(records.get(n,{}).get("status") == "captured" and (folder/(n+".png")).is_file() for n in names):
            continue
        images = [Image.open(folder/(n+".png")).convert("RGB") for n in names]
        w,h = images[0].size
        panel = Image.new("RGB",(2*w,h+32),"#151515")
        draw = ImageDraw.Draw(panel)
        for i,im in enumerate(images):
            draw.text((i*w+8,8),f"{version}: glass tint 0, blur {24*i} dp",fill="white")
            panel.paste(im,(i*w,32))
        filename = f"{version}-blur-only{suffix}.png"
        panel.save(out/filename)
        report.append(f"- {filename}")
report += [
           "", "## Not covered by this first pass", "Real FM/FYT/RDS, physical input and GPU-specific behavior; Authenticated YTM playback, real video stream resolution/long-press switching and hardware FM remain outside this offline fixture. The legacy visual-test APK uses a synthetic audio resolver; KMP uses the existing local download resolver. Queue and lyrics require actual playback evidence. Neither debug APK is a release candidate. No release approval.",
           "", "## Required evidence missing", ", ".join(missing) if missing else "None for this expanded capture scope. Manual visual review of all matched pairs and glass state triptychs remains required."]
body="\n".join(report)+"\n"
(out/"report.md").write_text(body)
if os.getenv("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"],"a") as f: f.write(body)
print(body)
sys.exit(bool(missing))
