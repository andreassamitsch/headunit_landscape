#!/usr/bin/env python3
"""Apply the isolated Android Dudu7 preview overlay to the pinned KMP tree."""
import pathlib
import subprocess
import sys

legacy = sys.argv[1]
root = pathlib.Path(".")
build = root / "androidApp/build.gradle.kts"
text = build.read_text()
def replace_once(old, new):
    global text
    if text.count(old) != 1:
        raise SystemExit(f"Unexpected upstream build configuration: {old!r}")
    text = text.replace(old, new, 1)

replace_once('val appVersion = providers.gradleProperty("appVersion").get()',
'''val appVersion = providers.gradleProperty("appVersion").get()
val dudu7Preview = providers.gradleProperty("dudu7Preview").map { it == "true" }.orElse(false).get()''')
replace_once('applicationId = "com.metrolist.music"',
' applicationId = if (dudu7Preview) "com.metrolist.music.dudu7.kmp.preview" else "com.metrolist.music"'.lstrip())
replace_once('buildConfigField("Boolean", "UPDATER_ENABLED", "true")',
'''buildConfigField("Boolean", "UPDATER_ENABLED", (!dudu7Preview).toString())
        buildConfigField("Boolean", "IS_DUDU7_PREVIEW", dudu7Preview.toString())''')
replace_once('manifestPlaceholders["appLabel"] = "Metrolist KMP Debug"',
'manifestPlaceholders["appLabel"] = if (dudu7Preview) "Metrolist dudu7 KMP Preview" else "Metrolist KMP Debug"')
replace_once('    sourceSets {',
'''    sourceSets {
        if (dudu7Preview) {
            getByName("main") {
                java.directories += "src/dudu7/java"
                kotlin.directories += "src/dudu7/kotlin"
            }
            getByName("test").kotlin.directories += "src/dudu7Test/kotlin"
        }''')
build.write_text(text)
ports = {
    "app/src/dudu7/java/com/android/fmradio/RdsTextDecoder.java":
        "androidApp/src/dudu7/java/com/android/fmradio/RdsTextDecoder.java",
    "app/src/dudu7/kotlin/com/metrolist/music/radio/fyt/FmAlternativeFrequencySelector.kt":
        "androidApp/src/dudu7/kotlin/com/metrolist/music/radio/fyt/FmAlternativeFrequencySelector.kt",
    "app/src/test/kotlin/com/android/fmradio/RdsTextDecoderTest.kt":
        "androidApp/src/dudu7Test/kotlin/com/android/fmradio/RdsTextDecoderTest.kt",
    "app/src/test/kotlin/com/metrolist/music/radio/fyt/FmAlternativeFrequencySelectorTest.kt":
        "androidApp/src/dudu7Test/kotlin/com/metrolist/music/radio/fyt/FmAlternativeFrequencySelectorTest.kt",
}
for old, new in ports.items():
    p = root / new
    if p.exists():
        raise SystemExit(f"Would overwrite {new}")
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_bytes(subprocess.check_output(["git", "show", f"{legacy}:{old}"]))

# Keep the prototype explicitly separate from the installed Dudu7 package and
# original updater. Do not copy the old database, signing key or credentials.
assert "com.metrolist.music.dudu7.kmp.preview" in text
assert '(!dudu7Preview).toString()' in text
