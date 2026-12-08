#!/usr/bin/env python3
"""Real APK screenshots; no production signing, accounts, remote media or device required."""
import argparse
import contextlib
import functools
import http.server
import json
import re
import struct
import subprocess
import threading
import time
import traceback
import xml.etree.ElementTree as ET
from pathlib import Path
from PIL import Image, ImageDraw

p = argparse.ArgumentParser()
p.add_argument("--version", choices=("legacy", "kmp"), required=True)
p.add_argument("--apk", type=Path, required=True)
p.add_argument("--out", type=Path, required=True)
a = p.parse_args()
out = a.out.resolve()
out.mkdir(parents=True, exist_ok=True)
package = re.search(r"package: name='([^']+)'", (out / "badging.txt").read_text()).group(1)
assert package in ("com.metrolist.music.dudu7", "com.metrolist.music.dudu7.debug", "com.metrolist.music.dudu7.kmp.preview.debug"), package
activity = "com.metrolist.music.MainActivity" if a.version == "legacy" else "com.metrolist.android.MainActivity"
results = {}
port = 18765

def adb(*args, data=None, check=True, timeout=45):
    r = subprocess.run(["adb", *args], input=data, capture_output=True, timeout=timeout)
    if check and r.returncode:
        raise RuntimeError(f"adb {args}: {r.stderr.decode(errors='replace')} {r.stdout.decode(errors='replace')}")
    return r.stdout

def shell(*args, **kw):
    return adb("shell", *args, **kw).decode(errors="replace").strip()

def seed_file(name, data):
    assert re.fullmatch(r"[a-zA-Z0-9_./-]+", name) and ".." not in name
    directory = name.rsplit("/", 1)[0]
    shell("run-as", package, "mkdir", "-p", directory)
    # shell v2 reports the remote exit status; no PTY or nested shell redirection.
    # tee writes as the debuggable app UID, preserving arbitrary protobuf bytes.
    adb("shell", "-T", "run-as", package, "tee", name, data=data)
    actual = adb("exec-out", "run-as", package, "cat", name)
    if actual != data:
        raise RuntimeError(f"Fixture verification failed for {name}: expected {len(data)} bytes, read {len(actual)}")

def prefs(name, values):
    root = ET.Element("map")
    for k, v in values.items():
        if isinstance(v, bool):
            ET.SubElement(root, "boolean", name=k, value=str(v).lower())
        elif isinstance(v, int):
            ET.SubElement(root, "int", name=k, value=str(v))
        elif isinstance(v, float):
            ET.SubElement(root, "float", name=k, value=str(v))
        else:
            ET.SubElement(root, "string", name=k).text = v
    seed_file(f"shared_prefs/{name}.xml", ET.tostring(root, encoding="utf-8", xml_declaration=True))

# AndroidX Preferences DataStore wire format: map< string, Value >, bool=1, float=2,
# int32=3, string=5. Only synthetic vehicle UI keys; no account or database data.
def varint(n):
    buf = bytearray()
    while n > 127:
        buf.append((n & 127) | 128)
        n >>= 7
    buf.append(n)
    return bytes(buf)

def length_field(n, data):
    return varint(n << 3 | 2) + varint(len(data)) + data

def datastore(values):
    out = bytearray()
    for k, v in values.items():
        if isinstance(v, bool): value = b"\x08" + varint(int(v))
        elif isinstance(v, float): value = b"\x15" + struct.pack("<f", v)
        elif isinstance(v, int): value = b"\x18" + varint(v)
        else: value = length_field(5, v.encode())
        out.extend(length_field(1, length_field(1, k.encode()) + length_field(2, value)))
    return bytes(out)

def fixture():
    folder = out / "fixture"
    folder.mkdir(exist_ok=True)
    for name, bg, fg in [("red", "#971f35", "#f7b76b"), ("blue", "#164795", "#63d9e8")]:
        im = Image.new("RGB", (640, 640), bg)
        d = ImageDraw.Draw(im)
        d.rectangle((15, 15, 240, 560), fill=fg)
        d.ellipse((220, 100, 620, 500), fill=fg)
        d.rectangle((250, 400, 490, 625), fill=bg)
        im.save(folder / (name + ".png"))
    # Finite, local MP3; no dependency on live station or YouTube availability.
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi",
                    "-i", "sine=frequency=440:sample_rate=44100", "-t", "240", "-ac", "2",
                    "-b:a", "96k", str(folder / "fixture.mp3")], check=True, timeout=60)
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(folder))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", port), handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", f"tcp:{port}", f"tcp:{port}")
    return server

def seed(glass=55, blur=12, frost=True, grid=False):
    settings = dict(dudu7AlwaysStartPlayer=True, dudu7StartWithLyrics=False,
                    dudu7PlayerPaneWeight=0.5, dudu7FrostedIce=frost,
                    dudu7FrostedGlassStrength=glass, dudu7FrostedBlurStrength=blur,
                    dudu7FrostTextureEnabled=False, dudu7FrostTextureStrength=35,
                    dudu7BackgroundBlurStrength=120, dudu7BackgroundBottomScrimStrength=35,
                    dudu7AutoCenterQueue=True, dudu7SwipeToRemoveQueue=True,
                    queueEditLock=False, webRadioViewType="GRID" if grid else "LIST")
    shell("am", "force-stop", package)
    if a.version == "legacy":
        seed_file("files/datastore/settings.preferences_pb", datastore({**settings, "playerBackgroundStyle": "BLUR"}))
    else:
        prefs("metrolist_onboarding", {"completed_v1": True})
        prefs("dudu7_vehicle_ui", {**settings, "legacyImported": True})
    prefs("dudu7_vehicle_pane", {"last_main_tab_route": "vehicle_queue"})
    # Match the app's normal persisted-logo cache format, so the visual
    # fixture does not depend on either version's remote image fetcher.
    # Radio audio still uses the identical local HTTP fixture in both APKs.
    logo_root = shell("run-as", package, "pwd")
    if not logo_root.startswith("/data/"):
        raise AssertionError(f"Unexpected private app directory: {logo_root}")
    for name in ("red", "blue"):
        seed_file(f"files/radio_logos/visual-{name}.png", (out / "fixture" / f"{name}.png").read_bytes())
    stations = [dict(uuid=f"visual-{name}", name=f"Fixture {name.title()}",
                     streamUrl=f"http://127.0.0.1:{port}/fixture.mp3?station={name}",
                     favicon=f"file://{logo_root}/files/radio_logos/visual-{name}.png", manualFavicon=True,
                     country="Austria", language="de", tags="Test", codec="MP3", bitrate=96)
                for name in ("red", "blue")]
    prefs("metrolist_webradio", {"stations": json.dumps(stations)})

def screen_size():
    import io
    with Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))) as im:
        return im.size

def assert_display(portrait=False):
    expected = (720, 1280) if portrait else (1280, 720)
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        actual = screen_size()
        if actual == expected:
            return
        time.sleep(1)
    raise AssertionError(f"Display geometry {actual}, expected {expected}; refusing off-screen input")

def focus():
    # API 33's "dumpsys window windows" omits mCurrentFocus. The actual
    # failed-run dumps contain it in "dumpsys activity activities".
    lines = shell("dumpsys", "activity", "activities").splitlines()
    for key in ("mCurrentFocus=", "topResumedActivity=", "mResumedActivity="):
        matches = [line.strip() for line in lines if key in line]
        if matches:
            return matches[0]
    return "No current focus or resumed activity reported"

def app_focused():
    return re.search(r"(?<![\w.])" + re.escape(package) + r"/", focus()) is not None

def wait_for_focus(seconds=25):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if app_focused():
            _, root = xml()
            # Verify the active accessibility window belongs to the test APK.
            first = next(root.iter("node"), None)
            if first is not None and first.get("package") == package:
                return
        time.sleep(1)
    raise AssertionError(f"Test app not focused after launch: {focus()}")

def start():
    launch = shell("am", "start", "-W", "-n", f"{package}/{activity}")
    with (out / "launch.log").open("a") as log:
        log.write(launch + "\n")
    time.sleep(8)
    dismiss_initial()
    assert_display()
    wait_for_focus()
    # Record actual startup UI before sending any navigation gesture.
    # Preserve each startup rather than overwriting the first evidence.
    launch_index = len(list(out.glob("launch-*.png")))
    (out / f"launch-{launch_index}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    data, _ = xml()
    (out / f"launch-{launch_index}.xml").write_bytes(data)

def configure(portrait=False):
    shell("input", "keyevent", "KEYCODE_WAKEUP", check=False)
    shell("wm", "dismiss-keyguard", check=False)
    shell("svc", "power", "stayon", "true", check=False)
    shell("settings", "put", "system", "accelerometer_rotation", "0")
    # Match the proven legacy smoke-test geometry. Do not rely on rotation
    # of a portrait-sized phone display: both apps stayed portrait last run.
    shell("settings", "put", "system", "user_rotation", "0")
    shell("wm", "user-rotation", "lock", "0", check=False)
    shell("wm", "set-ignore-orientation-request", "true", check=False)
    shell("wm", "size", "720x1280" if portrait else "1280x720")
    shell("wm", "density", "200")
    shell("settings", "put", "system", "font_scale", "1.0")
    shell("cmd", "uimode", "night", "yes", check=False)
    for key in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        shell("settings", "put", "global", key, "0")
    assert_display(portrait)
    with (out / "geometry.log").open("a") as log:
        log.write(f"portrait={portrait} screenshot={screen_size()}\n")
        log.write(shell("wm", "size") + "\n" + shell("wm", "density") + "\n")

def xml():
    shell("uiautomator", "dump", "/sdcard/visual.xml", timeout=25)
    data = adb("exec-out", "cat", "/sdcard/visual.xml")
    return data, ET.fromstring(data)

def bounds(n):
    m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
    return tuple(map(int, m.groups())) if m else (0,0,0,0)

def nodes(root, labels, region=None):
    labels = {s.casefold() for s in labels}
    for n in root.iter("node"):
        texts = (n.get("text", ""), n.get("content-desc", ""))
        if not any(t.casefold() in labels for t in texts):
            continue
        x1,y1,x2,y2 = bounds(n)
        if x2 <= x1 or y2 <= y1: continue
        if region and not region(x1,y1,x2,y2): continue
        yield n

def wait_node(labels, region=None, seconds=18):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            _, root = xml()
            n = next(nodes(root, labels, region), None)
            if n is not None: return n
        except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired): pass
        time.sleep(1)
    raise AssertionError(f"UI target not reached: {labels}")

def tap(labels, region=None):
    n = wait_node(labels, region)
    x1,y1,x2,y2 = bounds(n)
    shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    time.sleep(1.5)

def landscape_tab(x1,y1,x2,y2):
    return x1 >= 590 and y1 < 150

def open_tab(label, aliases=()):
    assert_display()
    if not app_focused():
        raise AssertionError(f"Cannot navigate {label}: app not focused: {focus()}")
    for attempt in range(5):
        try:
            # Search the current strip, then both ends of the horizontally
            # scrollable strip. Legacy Home and KMP Settings may be clipped.
            n = wait_node((label, *aliases), landscape_tab, seconds=4)
            x1,y1,x2,y2 = bounds(n)
            shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))
            time.sleep(1.5)
            deadline = time.monotonic() + 15
            while time.monotonic() < deadline:
                _, root = xml()
                parents = {child: parent for parent in root.iter() for child in parent}
                for n in nodes(root, (label, *aliases), landscape_tab):
                    current = n
                    for _ in range(4):
                        if current.get("selected") == "true": return
                        current = parents.get(current)
                        if current is None: break
                time.sleep(1)
            raise AssertionError(f"Tab not reported selected after tap: {label}")
        except AssertionError as e:
            # Never swipe against a launcher, dialog or portrait display.
            assert_display()
            if not app_focused():
                raise AssertionError(f"Lost app focus while navigating {label}: {focus()}") from e
            if attempt < 4:
                left, right = ("1190", "690") if attempt in (0, 3) else ("690", "1190")
                shell("input", "swipe", left, "82", right, "82", "400")
            else:
                raise AssertionError(f"Tab not accessible: {label}: {e}") from e

def capture(name, *, require=(), region=None, portrait=False, note=""):
    data = adb("exec-out", "screencap", "-p")
    path = out / (name + ".png")
    path.write_bytes(data)
    with Image.open(path) as im:
        expected = (720,1280) if portrait else (1280,720)
        assert im.size == expected, f"wrong screenshot resolution {im.size}, expected {expected}"
    data, root = xml()
    (out / (name + ".xml")).write_bytes(data)
    first = next(root.iter("node"), None)
    if first is None or first.get("package") != package or not app_focused():
        raise AssertionError(f"Foreground isn't test app: {focus()}")
    if require and not list(nodes(root, require, region)):
        raise AssertionError(f"{name}: required landmark missing: {require}")
    results[name] = {"status": "captured", "note": note, "landmark": list(require)}

def scenario(name, fn):
    try:
        fn()
    except Exception as e:
        results[name] = {"status": "failed", "error": str(e)}
        with contextlib.suppress(Exception):
            (out / (name + "-failure.png")).write_bytes(adb("exec-out", "screencap", "-p"))
        with contextlib.suppress(Exception):
            data, _ = xml()
            (out / (name + "-failure.xml")).write_bytes(data)
        with contextlib.suppress(Exception):
            (out / (name + "-focus.txt")).write_text(focus())
        print(f"FAILED {name}: {e}", flush=True)

def dismiss_initial():
    for _ in range(3):
        try:
            _, root = xml()
            n = next(nodes(root, ("Später", "Nicht jetzt", "Later", "Not now", "Schließen", "Close", "Skip", "Überspringen", "Allow", "Zulassen", "While using the app", "Bei Nutzung der App")), None)
            if n is None: return
            x1,y1,x2,y2 = bounds(n)
            shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
            time.sleep(1)
        except Exception: return

def empty_queue():
    open_tab("Warteschlange", ("Queue",))
    capture("empty_queue", require=("Warteschlange", "Queue"), region=landscape_tab)
    _, root = xml()
    left = lambda x1,y1,x2,y2: x2 <= 660
    for label in ("Noch keine Wiedergabe", "Songs, die ich mag", "Musik suchen", "Mediathek öffnen"):
        assert list(nodes(root, (label,), left)), f"Missing empty-player action: {label}"
    title = next(nodes(root, ("Noch keine Wiedergabe",), left))
    assert 340 <= bounds(title)[1] <= 470, f"Empty player title not in legacy lower area: {bounds(title)}"
    forbidden = ("Keine Wiedergabe", "Vorheriger Titel", "Nächster Titel", "Wiedergabe", "Play", "Previous", "Next")
    assert not list(nodes(root, forbidden, left)), "Transport controls visible in empty player"

def artwork_visible(label, seconds=25):
    # The fixture has two saturated colored shapes, unlike any dark
    # fallback background. Check the artwork itself, not just station text.
    import io
    expected = ((151,31,53),(247,183,107)) if label.endswith("Red") else ((22,71,149),(99,217,232))
    deadline = time.monotonic() + seconds
    fraction = 0.0
    while time.monotonic() < deadline:
        with Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))) as im:
            pixels = list(im.convert("RGB").crop((100, 100, 540, 430)).resize((88, 66)).getdata())
        fraction = sum(any(max(abs(v-c) for v,c in zip(px,color)) < 36 for color in expected) for px in pixels) / len(pixels)
        if fraction >= 0.40:
            return fraction
        time.sleep(2)
    raise AssertionError(f"Expected {label} artwork missing from player (matching pixels {fraction:.1%})")

def radio_list():
    open_tab("WebRadio")
    wait_node(("Fixture Red",))
    capture("radio_list", require=("Fixture Red",))

def radio_grid():
    tap(("Kachelansicht", "Grid view"))
    capture("radio_grid", require=("Fixture Blue", "Fixture Red"))
    tap(("Listenansicht", "List view"))

def station(name, label):
    open_tab("WebRadio")
    tap((label,), lambda x1,y1,x2,y2: x1 >= 590 and y1 >= 110)
    wait_node((label,), lambda x1,y1,x2,y2: x2 <= 660, seconds=45)
    fraction = artwork_visible(label)
    capture(name, require=(label,), region=lambda x1,y1,x2,y2: x2 <= 660,
            note=f"Local MP3 and cached fixture logo ({fraction:.0%} matching pixels); no physical FM or music account")

def dialog():
    open_tab("WebRadio")
    tap(("Sender per URL hinzufügen", "Add station by URL"))
    capture("radio_add_dialog", require=("Stream-, M3U- oder PLS-Adresse", "Stream URL", "Sender hinzufügen", "Radiosender hinzufügen"))
    shell("input","keyevent","KEYCODE_BACK")

def basic_tab(label, aliases, name, landmarks):
    open_tab(label, aliases)
    time.sleep(3)
    capture(name, require=landmarks)

server = None
try:
    shell("getprop","ro.build.version.sdk")
    configure()
    adb("install","-g",str(a.apk.resolve()),timeout=180)
    shell("pm","clear",package)
    # pm clear can reset permissions granted during install.
    for permission in ("POST_NOTIFICATIONS", "RECORD_AUDIO"):
        shell("pm", "grant", package, "android.permission." + permission, check=False)
    server = fixture()
    seed()
    adb("logcat","-c")
    start()
    scenario("empty_queue", empty_queue)
    scenario("radio_list", radio_list)
    scenario("radio_grid", radio_grid)
    scenario("radio_red", lambda: station("radio_red", "Fixture Red"))
    scenario("radio_blue", lambda: station("radio_blue", "Fixture Blue"))
    scenario("radio_add_dialog", dialog)
    scenario("library", lambda: basic_tab("Bibliothek", ("Library",), "library",
             ("Playlists", "Alben", "Albums", "Songs", "Titel", "Künstler", "Artists",
              "Tracks, chip", "Playlists, chip", "Artists, chip", "Albums, chip")))
    scenario("search", lambda: basic_tab("Suche", ("Search",), "search",
             ("Suchen", "Search", "Suche", "Suche in YouTube Music")))
    scenario("history", lambda: basic_tab("Hörverlauf", ("History",), "history",
             ("Hörverlauf", "History", "Heute", "Today")))
    scenario("home", lambda: basic_tab("Home", ("Startseite",), "home", ("Home", "Startseite")))
    if a.version == "kmp":
        scenario("vehicle_settings", lambda: basic_tab("Einstellungen", ("Settings",), "vehicle_settings", ("Dudu7-Oberfläche",)))
    # Isolate preference changes by restarting the app, not by using hidden test UI.
    seed(glass=0, blur=0, frost=True)
    start()
    scenario("glass_zero", lambda: station("glass_zero", "Fixture Red"))
    seed(glass=100, blur=24, frost=True)
    start()
    scenario("glass_full", lambda: station("glass_full", "Fixture Red"))
    seed(frost=False)
    start()
    scenario("glass_off", lambda: station("glass_off", "Fixture Red"))
    configure(portrait=True)
    time.sleep(3)
    wait_for_focus()
    scenario("portrait", lambda: capture("portrait", require=("WebRadio", "Warteschlange", "Queue"), portrait=True))
except Exception as e:
    results["fatal"] = {"status":"failed","error":str(e)}
    traceback.print_exc()
    with contextlib.suppress(Exception):
        (out / "fatal.png").write_bytes(adb("exec-out", "screencap", "-p"))
    with contextlib.suppress(Exception):
        data, _ = xml()
        (out / "fatal.xml").write_bytes(data)
        (out / "fatal-focus.txt").write_text(focus())
finally:
    (out / "result.json").write_text(json.dumps({"version": a.version, "package": package, "scenarios":results}, indent=2))
    with contextlib.suppress(Exception):
        (out / "logcat.txt").write_bytes(adb("logcat","-d","-v","threadtime"))
        (out / "display.txt").write_text(shell("wm","size") + "\n" + shell("wm","density"))
        (out / "activities.txt").write_text(shell("dumpsys","activity","activities"))
        (out / "windows.txt").write_text(shell("dumpsys","window","windows"))
        (out / "display-details.txt").write_text(shell("dumpsys","display"))
    if server: server.shutdown()
    # Do not let a screenshot of a failed target silently count as a pass.
    if not results or any(r["status"] != "captured" for r in results.values()):
        raise SystemExit(1)
