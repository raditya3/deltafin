"""Pretend Jellyfin (port 18096) and Seerr (port 5055) for tests on a device.

Only reachable from this computer. The device gets to them with `adb reverse`, see device.sh.
Any username and password works for Jellyfin. Seerr uses Quick Connect, or the password "test1234".

Change the behaviour while it runs, and combine as needed:
    curl "localhost:18096/e2e?rate=60"            videos are sent with 60 KB per second
    curl "localhost:18096/e2e?delay=2"            every answer takes 2 seconds longer
    curl "localhost:18096/e2e?watched=8"          the first 8 of the 12 episodes are watched
    curl "localhost:18096/e2e?seen=1"             the first of the 3 movies is watched
    curl "localhost:18096/e2e?offline=1"          every connection is dropped, 0 ends it
    curl "localhost:18096/e2e?quickconnect=0"     Seerr asks for a password
    curl "localhost:18096/e2e?convert=0"          videos can't be made smaller
    curl "localhost:18096/e2e?broken=1"           every piece of a smaller video is an error
    curl "localhost:18096/e2e?subtitles=60"       subtitles of a smaller video take 60 seconds
    curl "localhost:18096/e2e?expired=1"          the session of Seerr has expired
    curl "localhost:18096/e2e?quota=1"            Seerr refuses new requests
    curl "localhost:18096/e2e?stop=1"             ends both servers

Like the real server, it remembers positions, watched titles and favorites, but only until it ends.
Unlike the real server, which only does it from 5 minutes on, also those of short videos.
"""

import hashlib
import json
import os
import random
import re
import threading
import time
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

import pieces

CACHE = Path(__file__).parent / ".cache"
SERVER_ID = "abcdef" * 5 + "ab"
TEXT = "application/json"
settings = dict(rate=768, delay=0, watched=0, seen=0, offline=0, convert=1, broken=0, subtitles=0, quickconnect=1,
                expired=0, quota=0)


def uuid(digit):
    return "-".join(digit * n for n in (8, 4, 4, 4, 12))


USER, MOVIE, SECOND_MOVIE, LONG_MOVIE, SHOW, SEASON = (uuid(d) for d in "312456")

# A real video is needed to play something, see make_video in device.sh. Otherwise the videos are
# random bytes, which is enough for downloads.
REAL = CACHE / "video.mp4"
VIDEO = REAL.read_bytes() if REAL.exists() else random.Random(1).randbytes(40 * 1024 * 1024)


# What the app has sent: PlaybackPositionTicks, Played and IsFavorite by the id of the title
SENT = {}


def user_data(item_id):
    return dict(PlaybackPositionTicks=0, PlayCount=0, IsFavorite=False, Played=False, Key="k", ItemId=item_id)


def stream(index, kind, **extra):
    flags = ("IsInterlaced", "IsDefault", "IsForced", "IsOriginal", "IsHearingImpaired", "IsExternal",
             "IsTextSubtitleStream", "SupportsExternalStream")
    return dict.fromkeys(flags, False) | dict(Index=index, Type=kind, Codec="h264") | extra


def image(path, query):
    """A PNG with stripes, scaled like the real server does it. Without a size it's the large original."""
    width, height = (3840, 2160) if "/backdrop" in path else (800, 310) if "/logo" in path else (2000, 3000)
    fill = [side / int(query[key]) for side, key in ((width, "fillWidth"), (height, "fillHeight")) if key in query]
    fit = [side / int(query[key]) for side, key in ((width, "maxWidth"), (height, "maxHeight")) if key in query]
    scale = max(1, min(fill) if fill else max(fit, default=1))
    width, height = round(width / scale), round(height / scale)

    def chunk(kind, data):
        return len(data).to_bytes(4, "big") + kind + data + zlib.crc32(kind + data).to_bytes(4, "big")

    row = b"\0" + bytes(60 + 120 * (x * 20 // width % 2) for x in range(width))
    header = width.to_bytes(4, "big") + height.to_bytes(4, "big") + bytes((8, 0, 0, 0, 0))
    print("-- image", path.rsplit("/images/")[1], f"{width}x{height}", flush=True)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(row * height, 1))
            + chunk(b"IEND", b""))


def item(item_id, name, kind, **extra):
    return dict(Id=item_id, Name=name, Type=kind, PlayAccess="Full", ImageTags={"Primary": "x", "Logo": "z"},
                BackdropImageTags=["y"], UserData=user_data(item_id)) | extra


def playable(item_id, name, kind, seconds=20, size=None, embedded=False, **extra):
    source_id = item_id.replace("-", "")
    subtitle = stream(1, "Subtitle", Codec="srt", IsExternal=not embedded, IsTextSubtitleStream=True,
                      SupportsExternalStream=True, Title="English", Language="eng",
                      DeliveryUrl=f"/Videos/{item_id}/{source_id}/Subtitles/1/0/Stream.srt")
    flags = dict.fromkeys(("IsRemote", "ReadAtNativeFramerate", "IgnoreDts", "IgnoreIndex", "GenPtsInput",
                           "SupportsTranscoding", "IsInfiniteStream", "RequiresOpening", "RequiresClosing",
                           "RequiresLooping"), False)
    source = flags | dict(Id=source_id, Name=name, Protocol="File", Type="Default", Size=size or len(VIDEO),
                          RunTimeTicks=seconds * 10**7, ETag="e2e",                          Container="mp4", SupportsDirectStream=True, SupportsDirectPlay=True,
                          SupportsProbing=True, TranscodingSubProtocol="http", HasSegments=True,
                          MediaStreams=[stream(0, "Video", Height=1080, Width=1920), subtitle])
    return item(item_id, name, kind, MediaType="Video", CanDownload=True, RunTimeTicks=seconds * 10**7,
                MediaSources=[source], **extra)


SECOND_SEASON = uuid("9")


def episode(season, number, name):
    """The first two episodes have simple ids. The others are in another order than the episodes."""
    first = {1: uuid("7"), 2: uuid("8")} if season == 1 else {}
    item_id = first.get(number, f"{90 - number:08d}-000{season}-4000-8000-000000000000")
    return playable(item_id, name, "Episode", IndexNumber=number, ParentIndexNumber=season, SeriesId=SHOW,
                    SeriesName="Test Show", SeasonId=SEASON if season == 1 else SECOND_SEASON,
                    SeasonName=f"Season {season}")


def about(year, rating, *genres):
    return dict(ProductionYear=year, CommunityRating=rating, Genres=genres,
                Overview="Two friends find an old map, and follow it to the end of the road.")


MOVIES = [playable(MOVIE, "Test Movie", "Movie", **about(2010, 7.1, "Animation", "Adventure")),
          playable(SECOND_MOVIE, "Second Movie", "Movie", **about(2016, 6.4, "Comedy")),
          # Only its smaller version is real, the original has the same few seconds as the others
          playable(LONG_MOVIE, "Long Movie", "Movie", seconds=1802, size=3_600_000_000, embedded=True,
                   **about(1998, 8.0, "Drama"))]
EPISODES = [episode(1, 1, "Pilot"), episode(1, 2, "Second Episode")]
EPISODES += [episode(1, number, f"Episode {number}") for number in range(3, 9)]
EPISODES += [episode(2, number, f"Episode {number}") for number in range(1, 5)]
SEASONS = [item(season_id, f"Season {number}", "Season", IndexNumber=number, SeriesId=SHOW, SeriesName="Test Show")
           for number, season_id in ((1, SEASON), (2, SECOND_SEASON))]
# Plays in all movies, and is person 500 of Seerr
ACTOR = uuid("a")
PERSON = item(ACTOR, "Jason Example", "Person", ProviderIds=dict(Tmdb="500"), Overview="An actor of short films.")
PEOPLE = [dict(Id=ACTOR, Name="Jason Example", Type="Actor", Role="The driver", PrimaryImageTag="x")]
SERIES = item(SHOW, "Test Show", "Series", Status="Ended", **about(2012, 7.8, "Drama", "Mystery"))
LIBRARIES = [item(uuid("b"), "Movies", "CollectionFolder", CollectionType="movies"),
             item(uuid("c"), "Shows", "CollectionFolder", CollectionType="tvshows")]
CHILDREN = {LIBRARIES[0]["Id"]: MOVIES, LIBRARIES[1]["Id"]: [SERIES], SHOW: SEASONS}
CHILDREN |= {season["Id"]: [e for e in EPISODES if e["SeasonId"] == season["Id"]] for season in SEASONS}
ITEMS = {i["Id"]: i for i in MOVIES + EPISODES + SEASONS + LIBRARIES + [SERIES, PERSON]}


def find(text):
    """The title whose id is in the text, with or without dashes."""
    match = re.search(r"[0-9a-f]{8}-?([0-9a-f]{4}-?){3}[0-9a-f]{12}", text.lower())
    digits = match and match.group(0).replace("-", "")
    return digits and ITEMS.get("-".join((digits[:8], digits[8:12], digits[12:16], digits[16:20], digits[20:])))


class Handler(BaseHTTPRequestHandler):
    name = ""

    def log_message(self, *args):
        pass

    def answer(self, content, code=200, kind=TEXT, headers=()):
        body = content if isinstance(content, bytes) else json.dumps(content).encode()
        self.send_response(code)
        for key, value in (("Content-Type", kind), ("Content-Length", str(len(body))), *headers):
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(body)

    def handle_any(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode(errors="replace")
        url = urlsplit(self.path)
        query = {key: values[0] for key, values in parse_qs(url.query).items()}
        if url.path == "/e2e":
            return self.control(query)
        shown = re.sub(r'("(?:password|Pw)":)"[^"]*"', r'\1"***"', body)[:200]
        print(time.strftime("%H:%M:%S"), self.name, self.command, self.path, self.headers.get("Range") or "", shown,
              flush=True)
        if settings["offline"]:
            self.close_connection = True
            return None
        time.sleep(settings["delay"])
        return self.respond(url.path, query, body)

    do_GET = do_POST = do_DELETE = handle_any

    def control(self, query):
        if "stop" in query:
            threading.Timer(0.3, os._exit, (0,)).start()
        settings.update({key: int(value) for key, value in query.items() if key in settings})
        self.answer(settings)


class Jellyfin(Handler):
    name = "jellyfin"

    def respond(self, path, query, body):
        path = path.lower()
        found = find(path)
        if path.endswith("/system/info/public"):
            return self.answer(dict(LocalAddress="http://127.0.0.1:18096", ServerName="Test server", Version="12.0.0",
                                    ProductName="Jellyfin Server", OperatingSystem="", Id=SERVER_ID,
                                    StartupWizardCompleted=True))
        if path.endswith("/quickconnect/enabled"):
            return self.answer(False)
        if path.endswith("/quickconnect/authorize"):
            return self.answer(True)
        if path.startswith("/branding"):
            return self.answer(dict(SplashscreenEnabled=False))
        if path.endswith("/users/public"):
            return self.answer([])
        if path.endswith("/authenticatebyname"):
            user = dict(Name="test", Id=USER, ServerId=SERVER_ID, HasPassword=True, HasConfiguredPassword=True,
                        HasConfiguredEasyPassword=False)
            return self.answer(dict(User=user, AccessToken="test-token", ServerId=SERVER_ID))
        if path.endswith("/playbackinfo") and found:
            sources = found["MediaSources"]
            if '"EnableTranscoding":true' in body and settings["convert"]:
                address = f"/videos/{found['Id']}/master.m3u8?PlaySessionId=new&ApiKey=test-token"
                # Like the real server, which draws them into the picture unless told not to
                if '"SubtitleStreamIndex":-1' not in body:
                    address += "&SubtitleStreamIndex=2&SubtitleMethod=Encode"
                sources = [source | dict(TranscodingUrl=address) for source in sources]
            return self.answer(dict(MediaSources=sources, PlaySessionId="session"))
        if path.endswith("/users/me"):
            return self.answer(dict(Name="test", Id=USER, ServerId=SERVER_ID, HasPassword=True,
                                    HasConfiguredPassword=True, HasConfiguredEasyPassword=False))
        if path.endswith((".m3u8", ".ts")):
            return self.convert(path, found["RunTimeTicks"] // 10**7)
        if "/images/" in path:
            return self.answer(image(path, query), kind="image/png",
                               headers=[("Cache-Control", "public, max-age=31536000, immutable")])
        if "/trickplay/" in path:
            return self.answer(b"", 404)
        if path.endswith(".srt"):
            time.sleep(settings["subtitles"])
            return self.answer(b"1\n00:00:01,000 --> 00:00:04,000\nHello\n", kind="text/plain")
        if path.endswith("/stream"):
            return self.video()
        if path.startswith("/sessions/playing"):
            self.save_position(json.loads(body or "{}"))
            return self.answer(b"", 204)
        if found and ("favoriteitems/" in path or "playeditems/" in path or path.endswith("/userdata")):
            return self.save(found, path, body)
        if path.endswith("/userviews"):
            return self.items(LIBRARIES)
        if path.endswith("/suggestions"):
            return self.items([self.with_state(i) for i in (SERIES, MOVIES[2])])
        if path.endswith("/latest"):
            return self.answer([self.with_state(i) for i in CHILDREN.get((find(query.get("parentId", "")) or {})
                                                                         .get("Id"), [])])
        if path.endswith("/nextup"):
            return self.items(self.next_up())
        if path.endswith("/resume"):
            # Also those that haven't been started, so that there is something to play from the beginning
            items = [self.with_state(i) for i in MOVIES + EPISODES[:2]]
            return self.items([i for i in items if not i["UserData"]["Played"]])
        if path.endswith("/episodes"):
            # Like the real server, which only sends these when they are asked for
            asked = urlsplit(self.path).query.lower()
            hidden = [key for key in ("MediaSources", "CanDownload") if f"fields={key}".lower() not in asked]
            return self.items([{key: value for key, value in self.with_state(e).items() if key not in hidden}
                               for e in EPISODES if e["SeasonId"] == query.get("seasonId", e["SeasonId"])])
        if path.endswith("/seasons"):
            return self.items([self.with_state(season) for season in SEASONS])
        if path.endswith("/items"):
            return self.list({key.lower(): ",".join(values) for key, values
                              in parse_qs(urlsplit(self.path).query).items()})
        return self.answer(self.with_state(found)) if found and "/mediasegments/" not in path else self.items([])

    def list(self, query):
        """The libraries, what is in one of them, or the titles that match all that is asked for."""
        asked = {"parentid", "personids", "ids", "filters", "searchterm", "includeitemtypes"} & query.keys()
        if not asked:
            return self.items(LIBRARIES)
        found = MOVIES + [SERIES] + EPISODES
        if "parentid" in query:
            found = CHILDREN.get((find(query["parentid"]) or {}).get("Id"), [])
        if "personids" in query:
            found = MOVIES
        if "ids" in query:
            ids = query["ids"].replace("-", "")
            found = [i for i in found if i["Id"].replace("-", "") in ids]
        if "includeitemtypes" in query:
            found = [i for i in found if i["Type"] in query["includeitemtypes"].split(",")]
        if "searchterm" in query:
            found = [i for i in found if query["searchterm"].lower() in i["Name"].lower()]
        found = [self.with_state(i) for i in found]
        for name, key in (("IsPlayed", "Played"), ("IsFavorite", "IsFavorite")):
            if name in query.get("filters", "").split(","):
                found = [i for i in found if i["UserData"][key]]
        if query.get("sortby") in ("SortName", "Name"):
            found.sort(key=lambda i: i["Name"], reverse=query.get("sortorder") == "Descending")
        start = int(query.get("startindex", 0))
        return self.items(found[start:start + int(query.get("limit", len(found)))], start, len(found))

    def save_position(self, sent):
        """Near the start it's forgotten, and near the end the title is watched."""
        found = find(sent.get("ItemId", ""))
        if not found or "PositionTicks" not in sent:
            return
        part = sent["PositionTicks"] / found["RunTimeTicks"]
        state = SENT.setdefault(found["Id"], {})
        state["PlaybackPositionTicks"] = sent["PositionTicks"] if 0.05 <= part <= 0.9 else 0
        if part > 0.9:
            state["Played"] = True

    def save(self, found, path, body):
        """A favorite, a watched title, or what the app has kept while it was offline."""
        # A season or a show stands for its episodes
        ids = [e["Id"] for e in EPISODES if found["Id"] in (e["SeasonId"], e["SeriesId"])] or [found["Id"]]
        if "favoriteitems/" in path:
            SENT.setdefault(found["Id"], {})["IsFavorite"] = self.command == "POST"
        elif "playeditems/" in path:
            for i in ids:
                SENT.setdefault(i, {}).update(Played=self.command == "POST", PlaybackPositionTicks=0)
        else:
            sent = json.loads(body)
            SENT.setdefault(found["Id"], {}).update({key: sent[key] for key in (
                "PlaybackPositionTicks", "Played", "IsFavorite") if sent.get(key) is not None})
        return self.answer(self.with_state(found)["UserData"])

    def next_up(self):
        """The first episode that isn't watched, once the show has been started."""
        states = [self.with_state(e) for e in EPISODES]
        left = [e for e in states if not e["UserData"]["Played"]]
        return [e for e in left[:1] if len(left) < len(states) and not e["UserData"]["PlaybackPositionTicks"]]

    def with_state(self, found):
        """What the app has sent wins over the settings "seen" and "watched"."""
        if found["Type"] == "Movie":
            played = found["Id"] in [m["Id"] for m in MOVIES[:settings["seen"]]]
            found = found | dict(People=PEOPLE)
        elif found["Type"] == "Episode":
            played = found["Id"] in [e["Id"] for e in EPISODES[:settings["watched"]]]
        else:
            # A season or a show is watched if all of its episodes are
            episodes = [self.with_state(e) for e in EPISODES if found["Id"] in (e["SeasonId"], e["SeriesId"])]
            left = sum(not e["UserData"]["Played"] for e in episodes)
            played = bool(episodes) and not left
            found = found | dict(UserData=found["UserData"] | dict(UnplayedItemCount=left))
        return found | dict(UserData=found["UserData"] | dict(Played=played) | SENT.get(found["Id"], {}))

    def items(self, items, start=0, total=None):
        self.answer(dict(Items=items, TotalRecordCount=len(items) if total is None else total, StartIndex=start))

    def convert(self, path, seconds):
        """A smaller version of a video. Like the real server, every address in it contains the login."""
        if "test-token" not in (self.headers.get("Authorization") or ""):
            return self.answer(b"", 401)
        query = urlsplit(self.path).query + "&ApiKey=test-token"
        if path.endswith("/master.m3u8"):
            return self.answer(f"#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nmain.m3u8?{query}\n".encode())
        if path.endswith("/main.m3u8"):
            first = f"hls1/main/0.ts?{query}&runtimeTicks=0&actualSegmentLengthTicks=60000000"
            return self.answer(f"#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.000000, nodesc\n{first}\n".encode())
        number = int(path.rsplit("/")[-1].removesuffix(".ts"))
        missing = seconds - number * pieces.SECONDS
        if settings["broken"] or missing <= 0:
            return self.answer(b"", 500)
        return self.video(pieces.piece(number, min(missing, pieces.SECONDS)), "video/mp2t")

    def video(self, content=VIDEO, kind="video/mp4"):
        requested = re.match(r"bytes=(\d+)-", self.headers.get("Range") or "")
        start = position = int(requested.group(1)) if requested else 0
        self.send_response(206 if requested else 200)
        self.send_header("Content-Type", kind)
        # The same date for every request, otherwise a download starts over
        self.send_header("Last-Modified", "Thu, 24 Dec 2026 10:00:00 GMT")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(len(content) - start))
        if requested:
            self.send_header("Content-Range", f"bytes {start}-{len(content) - 1}/{len(content)}")
        self.end_headers()
        try:
            while position < len(content) and not settings["offline"]:
                part = content[position:position + max(1, settings["rate"] * 1024 // 10)]
                self.wfile.write(part)
                position += len(part)
                time.sleep(0.1)
        except OSError:
            pass
        print("-- video sent", start, "to", position, "of", len(content), flush=True)
        self.close_connection = True


class Seerr(Handler):
    name = "seerr"
    protocol_version = "HTTP/1.1"
    session = "s%3Ae2e"
    titles = ("Sintel", "Big Buck Bunny", "Tears of Steel", "Elephants Dream", "Cosmos Laundromat", "Spring",
              "Caminandes", "Glass Half", "Coffee Run", "Agent 327")
    # Named like in Jellyfin, where they open
    owned = {2: "Test Movie", 4: "Second Movie"}
    # The ids are those of TMDB
    genres = {16: "Animation", 35: "Comedy", 18: "Drama", 878: "Science Fiction", 53: "Thriller"}
    requests = []

    def facts(self, number):
        """Different for every title, and always the same for one."""
        return dict(genre=list(self.genres)[number % 5], year=1970 + number * 17 % 56, rating=5 + number * 7 % 40 / 10,
                    minutes=70 + number * 13 % 90)

    def matches(self, number, query):
        """If a title has all that was chosen in the filters. Each has one genre, so one of the chosen is enough."""
        facts = self.facts(number)
        date = f"{facts['year']}-05-01"
        dates = [value for key, value in query.items() if key.endswith("DateGte") and date < value]
        dates += [value for key, value in query.items() if key.endswith("DateLte") and date > value]
        return (not dates and str(facts["genre"]) in query.get("genre", str(facts["genre"])).split(",")
                and facts["rating"] >= float(query.get("voteAverageGte", 0))
                and int(query.get("withRuntimeGte", 0)) <= facts["minutes"] <= int(query.get("withRuntimeLte", 999)))

    def filtered(self, make, query):
        """Three pages of titles, sorted like the app has asked for."""
        found = [n for n in range(1, 200) if self.matches(n, query)]
        sort = query.get("sortBy", "")
        if "date" in sort or "vote" in sort:
            found.sort(key=lambda n: self.facts(n)["year" if "date" in sort else "rating"], reverse=True)
        return self.part([make(n) for n in found[:36]], query)

    def part(self, results, query):
        first = (int(query.get("page", 1)) - 1) * 12
        return self.page(results[first:first + 12], query, pages=max(1, -(-len(results) // 12)))

    def info(self, kind, number):
        """Movies 2 and 4 and the first season of show 20 are available, movie 3 is on its way."""
        info = dict(tmdbId=number, seasons=[], requests=[
            r for r in self.requests if (r["type"], r["media"]["tmdbId"]) == (kind, number)])
        if (kind, number) == ("movie", 2):
            return info | dict(status=5, jellyfinMediaId=MOVIE.replace("-", ""))
        if (kind, number) == ("movie", 4):
            return info | dict(status=5, jellyfinMediaId=SECOND_MOVIE.replace("-", ""))
        if (kind, number) == ("movie", 3):
            return info | dict(status=3)
        if (kind, number) == ("tv", 20):
            return info | dict(status=4, jellyfinMediaId=SHOW.replace("-", ""), seasons=[dict(seasonNumber=1, status=5)])
        return info | dict(status=2) if info["requests"] else None

    def movie(self, number):
        return dict(id=number, mediaType="movie",
                    title=self.owned.get(number, f"{self.titles[(number - 1) % 10]} {number}"),
                    releaseDate=f"{self.facts(number)['year']}-05-01", backdropPath=f"/e2e{number}.jpg",
                    overview="A short film. " * 20, voteAverage=self.facts(number)["rating"],
                    mediaInfo=self.info("movie", number))

    def show(self, number):
        return dict(id=number, mediaType="tv", name="Test Show" if number == 20 else f"Show {number}",
                    firstAirDate=f"{self.facts(number)['year']}-05-01", backdropPath=f"/e2e{number}.jpg",
                    overview="A capsule falls from the sky. " * 9, voteAverage=self.facts(number)["rating"],
                    mediaInfo=self.info("tv", number))

    def person(self):
        return dict(id=500, mediaType="person", name="Jason Example", profilePath="/e2e500.jpg", knownFor=[])

    def page(self, results, query, pages=1):
        self.answer(dict(page=int(query.get("page", 1)), totalPages=pages, results=results))

    def log_in(self):
        cookie = f"connect.sid={self.session}; Path=/; HttpOnly"
        self.answer(dict(id=7, permissions=32), headers=(("Set-Cookie", cookie),))

    def respond(self, path, query, body):
        path = path.removeprefix("/api/v1/")
        if path == "status":
            return self.answer(dict(version="3.5.2"))
        if path == "settings/public":
            return self.answer(dict(initialized=True, mediaServerType=2, localLogin=True, mediaServerLogin=True,
                                    partialRequestsEnabled=True, enableSpecialEpisodes=False))
        if path == "auth/jellyfin/quickconnect/initiate":
            if settings["quickconnect"]:
                return self.answer(dict(code="123456", secret="secret"))
            return self.answer(dict(message="Quick Connect is disabled."), 500)
        if path == "auth/jellyfin/quickconnect/authenticate":
            return self.log_in()
        if path in ("auth/jellyfin", "auth/local"):
            return self.log_in() if '"test1234"' in body else self.answer(dict(message="Unauthorized"), 401)
        if settings["expired"] or f"connect.sid={self.session}" not in (self.headers.get("Cookie") or ""):
            return self.answer(dict(status=403, error="You do not have permission"), 403)
        return self.respond_to_user(path, query, body)

    def respond_to_user(self, path, query, body):
        if path == "auth/me":
            return self.answer(dict(id=7, permissions=32))
        if path == "auth/logout":
            return self.answer(dict(status="ok"))
        if path == "search":
            found = [self.person(), *map(self.movie, range(1, 37)), *map(self.show, range(20, 26))]
            text = query["query"].lower()
            return self.part([f for f in found if text in f.get("title", f.get("name")).lower()], query)
        if path.startswith("discover/genreslider/"):
            return self.answer([dict(id=number, name=name, backdrops=[f"/e2e{number}.jpg"])
                                for number, name in self.genres.items()])
        if path in ("discover/movies", "discover/tv") and query.keys() - {"page"}:
            return self.filtered(self.movie if path == "discover/movies" else self.show, query)
        if path == "discover/trending":
            return self.page([self.movie(1), self.show(20), self.movie(2), self.movie(3)], query)
        if path.startswith("discover/tv"):
            return self.page([self.show(n) for n in range(20, 26)], query)
        if path.startswith("discover/"):
            return self.page([self.movie(n) for n in range(1, 9)], query)
        if path.endswith("/recommendations"):
            first = int(path.split("/")[1]) * 10 + 1
            return self.page([self.movie(n) for n in range(first, first + 8)], query)
        if path.endswith("/combined_credits"):
            movies = [self.movie(n) | dict(character="The driver", voteCount=100 - n) for n in range(1, 13)]
            return self.answer(dict(id=500, crew=[], cast=[*movies, self.show(20) | dict(character="A guest")]))
        if path == "request" and self.command == "GET":
            return self.page(self.requests[::-1], query)
        if path == "request":
            return self.add_request(json.loads(body))
        if self.command == "DELETE":
            self.requests[:] = [r for r in self.requests if str(r["id"]) != path.split("/")[1]]
            return self.answer(b"", 204)
        kind, number = path.split("/")
        facts = self.facts(int(number))
        genres = [dict(id=facts["genre"], name=self.genres[facts["genre"]])]
        credits = dict(cast=[self.person() | dict(character="The driver")], crew=[])
        if kind == "movie":
            return self.answer(self.movie(int(number)) | dict(runtime=facts["minutes"], credits=credits, genres=genres))
        seasons = [dict(seasonNumber=n, name=f"Season {n}", episodeCount=6) for n in range(1, 5)]
        return self.answer(self.show(int(number)) | dict(genres=genres, seasons=seasons,
                                                         credits=credits))

    def add_request(self, request):
        if settings["quota"]:
            return self.answer(dict(message="Movie Quota exceeded."), 403)
        seasons = [dict(seasonNumber=n, status=1) for n in request.get("seasons", [])]
        self.requests.append(dict(id=time.time_ns() // 1_000_000 % 10**9, status=1, type=request["mediaType"],
                                  media=dict(tmdbId=request["mediaId"], status=2), requestedBy=dict(id=7),
                                  seasons=seasons))
        return self.answer(dict(id=1), 201)


if __name__ == "__main__":
    print("video", "real" if REAL.exists() else "random", len(VIDEO), "sha256", hashlib.sha256(VIDEO).hexdigest())
    seerr = ThreadingHTTPServer(("127.0.0.1", int(os.environ.get("SEERR_PORT", 5055))), Seerr)
    threading.Thread(target=seerr.serve_forever, daemon=True).start()
    jellyfin = ThreadingHTTPServer(("127.0.0.1", int(os.environ.get("JELLYFIN_PORT", 18096))), Jellyfin)
    print("ready", flush=True)
    jellyfin.serve_forever()
