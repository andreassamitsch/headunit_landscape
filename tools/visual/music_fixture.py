"""Synthetic music metadata for the isolated visual-test APKs, never production data."""
import sqlite3
import json
from contextlib import closing

FIXTURE_IDS = ("visual00001", "visual00002", "visual00003")
ALBUM_ID = "visual-album"
ARTIST_ID = "visual-artist"
PLAYLIST_ID = "LPvisual-fixture"
STAMP = 1760000000000

def insert(db, table, values):
    columns = {row[1] for row in db.execute(f'PRAGMA table_info("{table}")')}
    if not values.keys() <= columns:
        raise AssertionError(f"{table}: incompatible fixture fields {values.keys() - columns}")
    keys = list(values)
    names = ", ".join('"' + key + '"' for key in keys)
    db.execute(f'INSERT OR REPLACE INTO "{table}" ({names}) VALUES ({",".join("?" for _ in keys)})',
               [values[key] for key in keys])

def populate(path, package, audio_size):
    assert audio_size > 0
    with closing(sqlite3.connect(path)) as db, db:
        db.execute("PRAGMA foreign_keys=ON")
        version = db.execute("PRAGMA user_version").fetchone()[0]
        if version not in (38, 69):
            raise AssertionError(f"Unreviewed database version {version}")
        # Use the same app-private cover format as the visual radio fixtures.
        red = f"file:///data/user/0/{package}/files/radio_logos/visual-red_fixture.png"
        blue = f"file:///data/user/0/{package}/files/radio_logos/visual-blue_fixture.png"
        artist = dict(id=ARTIST_ID, name="Visual Fixture Artist", thumbnailUrl=blue,
                      lastUpdateTime=STAMP, bookmarkedAt=STAMP, isLocal=1)
        if version == 38:
            # EmbeddedArtistScreen needs an actual cached ArtistPage DTO,
            # not only ArtistEntity. Match legacy ArtistPageCache.kt.
            artist["cachedPageJson"] = json.dumps({
                "artist": {"id": ARTIST_ID, "title": artist["name"], "thumbnail": blue},
                "sections": [{"title": "Songs", "items": [
                    {"type": "song", "id": song_id, "title": f"Visual Fixture Track {index+1}",
                     "thumbnail": red if index % 2 == 0 else blue, "duration": 240,
                     "artists": [{"id": ARTIST_ID, "name": artist["name"]}],
                     "album": {"id": ALBUM_ID, "name": "Visual Fixture Album"}}
                    for index, song_id in enumerate(FIXTURE_IDS)]}],
                "isSubscribed": True,
            })
        insert(db, "artist", artist)
        album = dict(id=ALBUM_ID, title="Visual Fixture Album", year=2026, thumbnailUrl=red,
                     songCount=3, duration=720, lastUpdateTime=STAMP, bookmarkedAt=STAMP,
                     likedDate=STAMP, inLibrary=STAMP, isLocal=1)
        if version == 69:
            album["tracksComplete"] = 1
            album["otherVersions"] = "[]"
        insert(db, "album", album)
        insert(db, "album_artist_map", dict(albumId=ALBUM_ID, artistId=ARTIST_ID, order=0))
        insert(db, "playlist", dict(id=PLAYLIST_ID, name="Visual Fixture Playlist",
                                    createdAt=STAMP, lastUpdateTime=STAMP, bookmarkedAt=STAMP,
                                    isEditable=1, isLocal=1))
        for index, song_id in enumerate(FIXTURE_IDS):
            insert(db, "song", dict(id=song_id, title=f"Visual Fixture Track {index+1}",
                                    duration=240, thumbnailUrl=red if index % 2 == 0 else blue,
                                    albumId=ALBUM_ID, albumName="Visual Fixture Album",
                                    liked=1, likedDate=STAMP+index, totalPlayTime=0,
                                    inLibrary=STAMP+index, isLocal=1))
            if version == 69:
                insert(db, "cached_audio", dict(songId=song_id,
                       title=f"Visual Fixture Track {index+1}", artist="Visual Fixture Artist",
                       album="Visual Fixture Album", thumbnailUrl=red if index % 2 == 0 else blue,
                       filePath=f"/data/user/0/{package}/files/downloads/{song_id}.mp3",
                       mimeType="audio/mpeg", fileSize=audio_size, cachedAt=STAMP,
                       lastAccessedAt=STAMP, cacheLocation="DOWNLOAD_INTERNAL", kind="DOWNLOAD"))
                db.execute("UPDATE song SET isDownloaded=1, dateDownload=? WHERE id=?", (STAMP, song_id))
            insert(db, "song_artist_map", dict(songId=song_id, artistId=ARTIST_ID, position=0))
            insert(db, "song_album_map", {"songId": song_id, "albumId": ALBUM_ID, "index": index})
            insert(db, "playlist_song_map", dict(id=8100+index, playlistId=PLAYLIST_ID,
                                                 songId=song_id, position=index))
            insert(db, "lyrics", dict(id=song_id,
                                     lyrics="[00:00.00] Visual fixture line one\n[00:04.00] Visual fixture line two",
                                     provider="Unknown"))
        if version == 69:
            assert db.execute("SELECT COUNT(*) FROM cached_audio WHERE songId LIKE 'visual0000%'").fetchone()[0] == 3
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert not db.execute("PRAGMA foreign_key_check").fetchall()
        assert db.execute("SELECT COUNT(*) FROM playlist_song_map WHERE playlistId=?", (PLAYLIST_ID,)).fetchone()[0] == 3
    # sqlite3 connection context managers commit but do not close connections.
    # The writer must be closed before reopening a copied Android WAL database.
    with closing(sqlite3.connect(path, isolation_level=None)) as db:
        checkpoint = db.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()
        assert checkpoint[0] == 0, f"Fixture checkpoint busy: {checkpoint}"
        mode = db.execute("PRAGMA journal_mode=DELETE").fetchone()[0]
        assert mode == "delete", f"Fixture journal mode not reset: {mode}"
    return version
