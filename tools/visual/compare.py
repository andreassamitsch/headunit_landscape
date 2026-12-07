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
report += ["","## KMP-only deliberate change: settings tab",f"Status: {right.get('vehicle_settings',{}).get('status','missing')}.",
           "", "## Not covered by this first pass", "Real FM/FYT/RDS, physical input and GPU-specific behavior; authenticated YTM songs, populated music queue and playlists, lyrics/video and deep navigation need additional deterministic fixtures and assertions. No release approval.",
           "", "## Required evidence missing", ", ".join(missing) if missing else "None for this initial scope. Manual visual review of all matched pairs remains required."]
if right.get("vehicle_settings",{}).get("status") != "captured": missing.append("vehicle_settings")
body="\n".join(report)+"\n"
(out/"report.md").write_text(body)
if os.getenv("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"],"a") as f: f.write(body)
print(body)
sys.exit(bool(missing))
