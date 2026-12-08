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
from music_fixture import populate, FIXTURE_IDS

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

class EmulatorTransportLost(Exception):
    """Infrastructure failure; never count disconnected-device errors as UI failures."""

def adb(*args, data=None, check=True, timeout=45):
    r = subprocess.run(["adb", *args], input=data, capture_output=True, timeout=timeout)
    if r.returncode:
        error = r.stderr.decode(errors="replace") + " " + r.stdout.decode(errors="replace")
        if re.search(r"device offline|device ['\"][^'\"]+['\"] not found|no devices/emulators found|device not found|transport (?:error|is closing)", error, re.I):
            raise EmulatorTransportLost(f"adb {args}: {error.strip()}")
        if check:
            raise RuntimeError(f"adb {args}: {error.strip()}")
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

def read_varint(data, offset):
    value = 0
    for shift in range(0, 70, 7):
        assert offset < len(data), "Truncated DataStore varint"
        byte = data[offset]
        offset += 1
        value |= (byte & 127) << shift
        if byte < 128:
            return value, offset
    raise AssertionError("Invalid DataStore varint")

def replace_datastore_entry(data, key, value):
    # Preferences proto has a repeated length-delimited map field. Preserve
    # every unmodified entry byte-for-byte; never replace the whole settings file.
    output = bytearray()
    offset = 0
    while offset < len(data):
        start = offset
        tag, offset = read_varint(data, offset)
        assert tag == 10, "Unreviewed DataStore map field"
        length, offset = read_varint(data, offset)
        end = offset + length
        assert end <= len(data), "Truncated DataStore entry"
        entry = data[offset:end]
        field, pos = read_varint(entry, 0)
        assert field == 10, "Unreviewed DataStore map key"
        size, pos = read_varint(entry, pos)
        assert pos + size <= len(entry), "Truncated DataStore key"
        if entry[pos:pos+size].decode() != key:
            output.extend(data[start:end])
        offset = end
    return bytes(output) + datastore({key: value})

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
    # Production manual logos are normalized into app-private radio_logos PNGs.
    # Upstream Coil's public artwork DNS rejects loopback; keep that protection
    # intact and use the same local-file representation as real saved logos.
    for name in ("red", "blue"):
        seed_file(f"files/radio_logos/visual-{name}_fixture.png", (out / "fixture" / f"{name}.png").read_bytes())
    stations = [dict(uuid=f"visual-{name}", name=f"Fixture {name.title()}",
                     streamUrl=f"http://127.0.0.1:{port}/fixture.mp3?station={name}",
                     favicon=f"file:///data/user/0/{package}/files/radio_logos/visual-{name}_fixture.png", manualFavicon=True,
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

def popup_focused(root):
    # Compose PopupWindow has no package in its window title (verified in
    # run 48017010317). Require both an app-owned accessibility tree and
    # the exact tested package as resumed activity. No general focus bypass.
    first = next(root.iter("node"), None)
    if first is None or first.get("package") != package:
        return False
    if any(n.get("package") != package for n in root.iter("node")):
        return False
    if not re.fullmatch(r"mCurrentFocus=Window\{[^}]* u0 Pop-Up Window\}", focus()):
        return False
    activities = shell("dumpsys", "activity", "activities").splitlines()
    return any(re.search(r"(?<![\w.])" + re.escape(package) + r"/", line)
               for line in activities if "topResumedActivity=" in line or "mResumedActivity=" in line)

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

def recover_systemui_anr(attempt):
    # Confirm the exact OS dialog from run 48014933591. Never dismiss an
    # ANR/crash belonging to the tested app or mark it as a valid screen.
    if "Application Not Responding: com.android.systemui" not in focus():
        return False
    data, root = xml()
    wait = next((n for n in root.iter("node")
                 if n.get("package") == "android" and n.get("resource-id") == "android:id/aerr_wait"), None)
    if wait is None:
        return False
    index = len(list(out.glob("systemui-anr-*.xml")))
    (out / f"systemui-anr-{index}.xml").write_bytes(data)
    (out / f"systemui-anr-{index}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    x1,y1,x2,y2 = bounds(wait)
    if x2 <= x1 or y2 <= y1:
        return False
    shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    print(f"SystemUI ANR: Wait selected; bounded retry {attempt+1}/2", flush=True)
    time.sleep(20)
    return True

def start():
    for attempt in range(3):
        launch = shell("am", "start", "-W", "-n", f"{package}/{activity}")
        with (out / "launch.log").open("a") as log:
            log.write(launch + "\n")
        time.sleep(8)
        dismiss_initial()
        assert_display()
        try:
            wait_for_focus()
            break
        except AssertionError:
            if attempt >= 2 or not recover_systemui_anr(attempt):
                raise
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
    # Keep the last successfully parsed tree even if the device dies while
    # searching for the next screen. This is diagnostic only, never evidence.
    ET.fromstring(data)
    (out / "last-live-ui.xml").write_bytes(data)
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

def capture(name, *, require=(), region=None, portrait=False, note="", popup=False):
    data = adb("exec-out", "screencap", "-p")
    path = out / (name + ".png")
    path.write_bytes(data)
    with Image.open(path) as im:
        expected = (720,1280) if portrait else (1280,720)
        assert im.size == expected, f"wrong screenshot resolution {im.size}, expected {expected}"
    data, root = xml()
    (out / (name + ".xml")).write_bytes(data)
    first = next(root.iter("node"), None)
    if first is None or first.get("package") != package or not (app_focused() or (popup and popup_focused(root))):
        raise AssertionError(f"Foreground isn't test app: {focus()}")
    if require and not list(nodes(root, require, region)):
        raise AssertionError(f"{name}: required landmark missing: {require}")
    results[name] = {"status": "captured", "note": note, "landmark": list(require)}

def scenario(name, fn):
    try:
        fn()
    except EmulatorTransportLost:
        raise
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

def radio_list():
    open_tab("WebRadio")
    wait_node(("Fixture Red",))
    capture("radio_list", require=("Fixture Red",))

def radio_grid():
    tap(("Kachelansicht", "Grid view"))
    capture("radio_grid", require=("Fixture Blue", "Fixture Red"))
    tap(("Listenansicht", "List view"))

def active_radio_grid(name, label):
    open_tab("WebRadio")
    tap(("Kachelansicht", "Grid view"))
    try:
        # A selected station must still be shown in the player and grid.
        capture(name, require=(label,), region=lambda x1,y1,x2,y2: x1 >= 640 and y1 >= 150)
        wait_node((label,), lambda x1,y1,x2,y2: x2 <= 640)
        wait_node(("● LÄUFT", "LÄUFT", "PAUSIERT"), lambda x1,y1,x2,y2: x1 >= 640 and y1 >= 150)
    finally:
        tap(("Listenansicht", "List view"))

def station(name, label):
    open_tab("WebRadio")
    tap((label,), lambda x1,y1,x2,y2: x1 >= 590 and y1 >= 110)
    wait_node((label,), lambda x1,y1,x2,y2: x2 <= 660, seconds=45)
    time.sleep(3)
    capture(name, require=(label,), region=lambda x1,y1,x2,y2: x2 <= 660,
            note="Local MP3 and fixture logo; no physical FM or music account")
    # Require real foreground artwork rather than counting a black player as
    # a successful visual fixture. PNG fixture uses two known flat colors.
    expected = ((151, 31, 53), (247, 183, 107)) if label.endswith("Red") else ((22, 71, 149), (99, 217, 232))
    with Image.open(out / (name + ".png")) as im:
        cover = im.convert("RGB").crop((25, 45, 615, 440))
        pixels = list(cover.getdata())
        for color in expected:
            count = sum(max(abs(a-b) for a,b in zip(pixel,color)) <= 12 for pixel in pixels)
            assert count >= 1500, f"{name}: fixture artwork color {color} not visible in player ({count} pixels)"

def popup_snapshot_count():
    if a.version != "kmp":
        return 0
    return adb("logcat", "-d", "-s", "Dudu7PopupGlass:D").decode(errors="replace").count("Backdrop drawn; blurDp=")

def require_popup_snapshot(name, before):
    if a.version != "kmp" or name.startswith(("glass_zero_", "glass_off_")):
        return
    deadline = time.monotonic() + 10
    while time.monotonic() < deadline:
        if popup_snapshot_count() > before:
            time.sleep(0.7)
            return
        time.sleep(0.5)
    raise AssertionError(f"{name}: actual host-window blur snapshot not confirmed; fallback is not a pass")

def dialog(name="radio_add_dialog"):
    open_tab("WebRadio")
    before = popup_snapshot_count()
    tap(("Sender per URL hinzufügen", "Add station by URL"))
    try:
        require_popup_snapshot(name, before)
        capture(name, require=("Radiosender hinzufügen", "Sender hinzufügen"))
    finally:
        shell("input","keyevent","KEYCODE_BACK")
        time.sleep(1.5)

def radio_popup(name, action=None):
    open_tab("WebRadio")
    before = popup_snapshot_count()
    tap(("Senderaktionen",), lambda x1,y1,x2,y2: x1 >= 640 and y1 >= 180)
    try:
        # A popup must be the actual foreground accessibility window.
        wait_node(("Bearbeiten",))
        require_popup_snapshot(name, before)
        if action is None:
            capture(name, require=("Bearbeiten",), popup=True)
            _, root = xml()
            assert list(nodes(root, ("Löschen",))), "Radio actions menu missing delete item"
        else:
            before = popup_snapshot_count()
            tap((action,))
            heading = "Radiosender bearbeiten" if action == "Bearbeiten" else "Radiosender löschen?"
            wait_node((heading,))
            require_popup_snapshot(name, before)
            capture(name, require=(heading,))
    finally:
        # Never save or delete test stations; also recover after failed captures.
        shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(1.5)

# These labels and their pane positions are from the captured #24 UI trees.
LIBRARY_FILTERS = (("Playlists",), ("Songs", "Titel", "Tracks"), ("Alben", "Albums"),
                   ("Künstler", "Artists"), ("Podcasts",))
LIKED_LABELS = ("Liked", "Songs, die ich mag", "Gelikte Songs", "Favorite songs", "Liked songs")
TRACK_LABELS = tuple(f"Visual Fixture Track {i}" for i in range(1, 4))
def right_content(x1,y1,x2,y2):
    return x1 >= 640 and y1 >= 115
def filter_region(x1,y1,x2,y2):
    return x1 >= 640 and 115 <= y1 < 300
def chip_labels(labels):
    return tuple(labels) + tuple(label + ", chip" for label in labels)
def visible_filters(root):
    return [(group, node) for group in LIBRARY_FILTERS
            if (node := next(nodes(root, chip_labels(group), filter_region), None)) is not None]
def tap_node(n):
    x1,y1,x2,y2 = bounds(n)
    shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    time.sleep(1.5)
def scroll_right(up=False):
    assert_display()
    assert app_focused(), "Cannot scroll outside app"
    start_y, end_y = (350, 630) if up else (630, 350)
    shell("input", "swipe", "1000", str(start_y), "1000", str(end_y), "480")
    time.sleep(1.2)
def find_scrolling(labels, region=right_content, attempts=6):
    for attempt in range(attempts):
        try:
            return wait_node(labels, region, seconds=4)
        except AssertionError:
            if attempt + 1 == attempts: raise
            scroll_right()
def library_root():
    open_tab("Bibliothek", ("Library",))
    for attempt in range(5):
        _, root = xml()
        filters = visible_filters(root)
        if len(filters) >= 3:
            return root
        # Legacy album/artist/song subfilters show only the selected removable chip.
        if a.version == "legacy" and len(filters) == 1:
            tap_node(filters[0][1])
            continue
        back = next(nodes(root, ("Back", "Zurück", "Navigate up"), filter_region), None)
        if back is not None:
            tap_node(back)
        elif attempt < 2:
            scroll_right(up=True)
        else:
            shell("input", "keyevent", "KEYCODE_BACK")
            time.sleep(1.5)
            assert app_focused(), "Back left tested app"
            open_tab("Bibliothek", ("Library",))
    raise AssertionError("Library filter row not reached")
def library_item(labels, filters):
    root = library_root()
    # Do not mistake an album-card artist subtitle for the actual artist card.
    # Always select the requested collection before resolving a target.
    filter_node = next(nodes(root, chip_labels(filters), filter_region), None)
    assert filter_node is not None, f"Missing library filter: {filters}"
    parents = {child: parent for parent in root.iter() for child in parent}
    current = filter_node
    selected = False
    for _ in range(4):
        if current.get("selected") == "true" or current.get("checked") == "true":
            selected = True
            break
        current = parents.get(current)
        if current is None: break
    trace = re.sub(r"[^a-zA-Z0-9_-]+", "_", filters[0])
    trace_index = len(list(out.glob("navigation-" + trace + "-*-before.xml")))
    prefix = f"navigation-{trace}-{trace_index}"
    (out / (prefix + "-before.xml")).write_bytes(ET.tostring(root, encoding="utf-8"))
    if not selected:
        tap_node(filter_node)
    data, root = xml()
    (out / (prefix + "-filtered.xml")).write_bytes(data)
    # Reject the secondary album "Liked" filter and the tab/header region.
    def item_region(x1,y1,x2,y2):
        return right_content(x1,y1,x2,y2) and y1 >= (300 if labels == LIKED_LABELS else 235)
    target = find_scrolling(labels, item_region)
    data, _ = xml()
    (out / (prefix + "-target.xml")).write_bytes(data)
    tap_node(target)
    data, _ = xml()
    (out / (prefix + "-detail.xml")).write_bytes(data)

def library_liked(name):
    library_item(LIKED_LABELS, ("Playlists",))
    wait_node(LIKED_LABELS, right_content)
    _, root = xml()
    assert len(visible_filters(root)) < 3, "Library filter row still visible; liked detail not confirmed"
    capture(name, require=LIKED_LABELS, region=right_content)

def liked_menu(name):
    library_liked(name + "_detail")
    before = popup_snapshot_count()
    tap(("Mehr Optionen", "More options", "More actions", "Mehr Aktionen"), lambda x1,y1,x2,y2: x1 >= 640 and 115 <= y1 < 230)
    try:
        labels = ("Als Nächstes abspielen", "Play next",
                  "Zur Warteschlange hinzufügen", "Add to queue",
                  "An Schnellwahl anheften", "Pin to speed dial")
        wait_node(labels)
        require_popup_snapshot(name, before)
        capture(name, require=labels, popup=True)
        if name.startswith(("glass_zero_", "glass_off_")):
            assert popup_snapshot_count() == before, "Blur drawn with glass or blur disabled"
    finally:
        shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(1.5)

def sleep_timer(name):
    open_tab("Einstellungen", ("Settings",))
    before = popup_snapshot_count()
    tap(("Sleep-Timer",))
    try:
        wait_node(("Sleep timer", "Sleeptimer", "Schlaf-Timer"))
        require_popup_snapshot(name, before)
        capture(name, require=("Sleep timer", "Sleeptimer", "Schlaf-Timer"), popup=True)
        if name.startswith(("glass_zero_", "glass_off_")):
            assert popup_snapshot_count() == before, "Blur drawn with glass or blur disabled"
    finally:
        shell("input", "keyevent", "KEYCODE_BACK")
        time.sleep(1.5)

def seed_music_library():
    # Only the freshly installed debug APK, after empty-player evidence.
    shell("am", "force-stop", package)
    host_db = out / "visual-fixture.db"
    db_path = "databases/song.db"
    host_db.write_bytes(adb("exec-out", "run-as", package, "cat", db_path))
    wal_exists = shell("run-as", package, "ls", db_path + "-wal", check=False)
    if wal_exists == db_path + "-wal":
        Path(str(host_db) + "-wal").write_bytes(
            adb("exec-out", "run-as", package, "cat", db_path + "-wal"))
    audio = (out / "fixture" / "fixture.mp3").read_bytes()
    if a.version == "kmp":
        for song_id in FIXTURE_IDS:
            seed_file(f"files/downloads/{song_id}.mp3", audio)
    version = populate(host_db, package, len(audio))
    if version == 69:
        # The first empty-player launch has already run one-time DB like recovery.
        # Reset only the marker in this isolated app, leaving all other preferences intact.
        key = "databaseLikesRecoveryVersion"
        preference_path = "files/datastore/settings.preferences_pb"
        existing = adb("exec-out", "run-as", package, "cat", preference_path)
        seed_file(preference_path, replace_datastore_entry(existing, key, 0))
    seed_file(db_path, host_db.read_bytes())
    shell("run-as", package, "rm", "-f", db_path + "-wal", db_path + "-shm")
    print(f"Seeded synthetic music library schema {version}", flush=True)

def music_detail(name, filters, title, *, track_required=True):
    library_item((title,), filters)
    wait_node((title,), right_content)
    _, root = xml()
    assert len(visible_filters(root)) < 3, "Library filter row still visible; detail not confirmed"
    capture(name, require=(title,), region=right_content)
    if track_required:
        # Legacy album artwork and KMP artist headers occupy a full viewport.
        # Keep the header screenshot, then capture actual track rows separately.
        find_scrolling(TRACK_LABELS)
        capture(name + "_tracks", require=TRACK_LABELS, region=right_content)
    shell("input", "keyevent", "KEYCODE_BACK")
    time.sleep(1.5)

def playing_position():
    # Match the app-owned session, not a radio/system session or a UI mock.
    dump = shell("dumpsys", "media_session")
    for block in re.split(r"(?m)(?=^\s*package=)", dump):
        if not re.search(r"(?m)^\s*package=" + re.escape(package) + r"\s*$", block):
            continue
        match = re.search(r"state=PlaybackState\s*\{state=3,\s*position=(\d+)", block)
        if match:
            return int(match.group(1))
    return None

def wait_playing_progress(name):
    deadline = time.monotonic() + 40
    initial = None
    samples = []
    while time.monotonic() < deadline:
        session_position = playing_position()
        pos = None
        # Some MediaSession implementations publish position only on state changes.
        # Require PLAYING plus an actual changing elapsed-time label on the left pane.
        if session_position is not None:
            try:
                _, root = xml()
                times = []
                for node in root.iter("node"):
                    x1, y1, x2, y2 = bounds(node)
                    match = re.fullmatch(r"(\d{1,2}):(\d{2})", node.get("text", ""))
                    if match and x2 <= 660 and y1 >= 450 and x1 < 320:
                        minutes, seconds = map(int, match.groups())
                        if seconds < 60:
                            times.append((y1, x1, (minutes * 60 + seconds) * 1000))
                if times:
                    pos = max(times, key=lambda t: (t[0], -t[1]))[2]
            except (RuntimeError, ET.ParseError, subprocess.TimeoutExpired):
                pass
        samples.append(pos)
        if pos is not None:
            if initial is None:
                initial = pos
            elif pos >= initial + 500:
                (out / (name + "-playback.json")).write_text(json.dumps(samples))
                return
        time.sleep(2)
    (out / (name + "-playback.json")).write_text(json.dumps(samples))
    raise AssertionError("App media session never confirmed advancing playback")

def music_playback():
    library_liked("music_liked_detail")
    right = lambda x1,y1,x2,y2: x1 >= 590 and y1 >= 150
    left = lambda x1,y1,x2,y2: x2 <= 660
    first = find_scrolling(TRACK_LABELS, right)
    _, root = xml()
    visible = sorted(nodes(root, TRACK_LABELS, right), key=lambda node: bounds(node)[1])
    first = visible[0] if visible else first
    initial = next(t for t in (first.get("text"), first.get("content-desc")) if t in TRACK_LABELS)
    remaining = tuple(t for t in TRACK_LABELS if t != initial)
    tap_node(first)
    wait_node((initial,), left, seconds=45)
    wait_playing_progress("music_player")
    open_tab("Warteschlange", ("Queue",))
    for title in remaining:
        wait_node((title,), right)
    capture("music_queue", require=remaining, region=right)
    capture("music_player", require=(initial,), region=left)
    tap(("Nächster Titel", "Next"), left)
    wait_node(remaining, left)
    wait_playing_progress("music_skip")
    capture("music_skip", require=remaining, region=left)
    # Fixed cover centre in the locked 1280x720 vehicle profile.
    shell("input", "tap", "320", "210")
    lyrics_labels = ("Visual fixture line one", "Visual fixture line two")
    try:
        wait_node(lyrics_labels, left, seconds=8 if a.version == "legacy" else 30)
    except AssertionError:
        if a.version != "legacy":
            raise
        # The legacy Thumbnail has its own double-tap pointer handler;
        # the surrounding clickable cover pane is the legacy lyrics target.
        # Record the centre-tap miss rather than silently treating it as success.
        (out / "legacy-cover-centre-tap.txt").write_text("Lyrics text not exposed after centre tap; trying surrounding clickable pane.\n")
        shell("input", "tap", "45", "210")
        wait_node(lyrics_labels, left, seconds=30)
    capture("music_lyrics", require=("Visual fixture line one", "Visual fixture line two"), region=left)
    if a.version == "kmp":
        tap(("Zurück zum Cover",), left)
    else:
        shell("input", "tap", "45", "210")
    time.sleep(2)
    _, root = xml()
    assert not list(nodes(root, ("Visual fixture line one", "Visual fixture line two"), left)), "Lyrics did not close"
    capture("music_cover_return", require=remaining, region=left)

def glass_subviews(state):
    scenario(f"glass_{state}_radio_add", lambda: dialog(f"glass_{state}_radio_add"))
    for suffix, action in (("menu", None), ("edit", "Bearbeiten"), ("delete", "Löschen")):
        name = f"glass_{state}_radio_{suffix}"
        scenario(name, lambda n=name, a=action: radio_popup(n, a))
    scenario(f"glass_{state}_liked", lambda: library_liked(f"glass_{state}_liked"))
    scenario(f"glass_{state}_history", lambda: basic_tab("Hörverlauf", ("History",), f"glass_{state}_history",
             ("Local", "Listening history", "Hörverlauf", "History", "No play history yet")))
    if a.version == "kmp":
        scenario(f"glass_{state}_liked_menu", lambda: liked_menu(f"glass_{state}_liked_menu"))
        scenario(f"glass_{state}_sleep_timer", lambda: sleep_timer(f"glass_{state}_sleep_timer"))
        scenario(f"glass_{state}_settings", lambda: basic_tab("Einstellungen", ("Settings",),
                 f"glass_{state}_settings", ("Dudu7-Oberfläche",)))

def empty_queue():
    open_tab("Warteschlange", ("Queue",))
    capture("empty_queue", require=("Noch keine Wiedergabe",), region=lambda x1,y1,x2,y2: x2 <= 640)
    root = ET.parse(out / "empty_queue.xml").getroot()
    for label in ("Songs, die ich mag", "Musik suchen", "Mediathek öffnen"):
        assert list(nodes(root, (label,), lambda x1,y1,x2,y2: x2 <= 640)), f"Missing empty-player shortcut: {label}"
    assert not list(nodes(root, ("Keine Wiedergabe", "Wiedergabe", "Vorheriger Titel", "Nächster Titel"), lambda x1,y1,x2,y2: x2 <= 640)), "Idle player shows transport controls"
    heading = next(nodes(root, ("Noch keine Wiedergabe",)))
    assert bounds(heading)[1] >= 340, "Empty player is not in the bottom controls slot"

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
    seed_music_library()
    start()
    scenario("music_playlist", lambda: music_detail("music_playlist", ("Playlists",), "Visual Fixture Playlist"))
    scenario("music_album", lambda: music_detail("music_album", ("Alben", "Albums"), "Visual Fixture Album"))
    scenario("music_artist", lambda: music_detail("music_artist", ("Künstler", "Artists"), "Visual Fixture Artist"))
    scenario("music_playback_flow", music_playback)
    scenario("radio_list", radio_list)
    scenario("radio_grid", radio_grid)
    scenario("radio_red", lambda: station("radio_red", "Fixture Red"))
    scenario("radio_red_active_grid", lambda: active_radio_grid("radio_red_active_grid", "Fixture Red"))
    scenario("radio_blue", lambda: station("radio_blue", "Fixture Blue"))
    scenario("radio_blue_active_grid", lambda: active_radio_grid("radio_blue_active_grid", "Fixture Blue"))
    scenario("radio_add_dialog", dialog)
    scenario("library", lambda: basic_tab("Bibliothek", ("Library",), "library",
             ("Playlists", "Alben", "Albums", "Songs", "Titel", "Künstler", "Artists",
              "Playlists, chip", "Albums, chip", "Artists, chip", "Tracks, chip")))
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
    glass_subviews("zero")
    seed(glass=55, blur=12, frost=True)
    start()
    scenario("glass_mid", lambda: station("glass_mid", "Fixture Red"))
    glass_subviews("mid")
    # Keep tint at zero but change only blur: this isolates actual blur from opacity.
    seed(glass=0, blur=24, frost=True)
    start()
    scenario("glass_blur_only", lambda: station("glass_blur_only", "Fixture Red"))
    scenario("glass_blur_only_radio_menu", lambda: radio_popup("glass_blur_only_radio_menu"))
    scenario("glass_blur_only_radio_edit", lambda: radio_popup("glass_blur_only_radio_edit", "Bearbeiten"))
    seed(glass=100, blur=24, frost=True)
    start()
    scenario("glass_full", lambda: station("glass_full", "Fixture Red"))
    glass_subviews("full")
    seed(frost=False)
    start()
    scenario("glass_off", lambda: station("glass_off", "Fixture Red"))
    glass_subviews("off")
    open_tab("WebRadio")
    configure(portrait=True)
    time.sleep(3)
    wait_for_focus()
    scenario("portrait", lambda: capture("portrait", require=("WebRadio", "Warteschlange", "Queue"), portrait=True))
except EmulatorTransportLost as e:
    results["fatal"] = {"status":"failed","kind":"emulator_transport","error":str(e)}
    (out / "emulator-transport-lost.txt").write_text(str(e))
    traceback.print_exc()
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
