"""Patch only the disposable legacy CI checkout, never the tracked production source."""
import sys
from pathlib import Path

root = Path(sys.argv[1])
p = root / "app/src/main/kotlin/com/metrolist/music/playback/MusicService.kt"
s = p.read_text()
anchor = '            val mediaId = dataSpec.key ?: error("No media id")\n'
assert s.count(anchor) == 1, "Legacy resolver changed; fixture needs review"
hook = '''
            // VISUAL-TEST ONLY: exact synthetic IDs, no production or network YTM resolver changes.
            if (mediaId in setOf("visual00001", "visual00002", "visual00003")) {
                return@Factory dataSpec.withUri("http://127.0.0.1:18765/fixture.mp3".toUri())
                    .buildUpon().setKey(null).setFlags(dataSpec.flags or DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN).build()
            }
'''
p.write_text(s.replace(anchor, anchor + hook))
