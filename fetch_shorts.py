#!/usr/bin/env python3
"""
Fetch Varanasi NEWS Shorts (local news, not general travel/devotional clips) from the last 7 days and save them to shorts.json.

Needs the environment variable YOUTUBE_API_KEY.
No third-party packages: uses only the Python standard library.

Quota use per run (approx.): 100 units per search page + 1 unit per 50 videos checked.
Two searches x MAX_PAGES = 2 is about 404 units a run, so 6 runs a day is about 2,400 of the 10,000 free units.
"""

import json
import os
import re
import sys
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

API_KEY = os.environ.get("YOUTUBE_API_KEY")
OUTPUT_FILE = os.environ.get("SHORTS_OUTPUT", "shorts.json")

QUERY = "Varanasi|Banaras|Kashi|Benaras|वाराणसी|बनारस|काशी"
NEWS_QUERY = "Varanasi news|वाराणसी न्यूज़|वाराणसी समाचार|बनारस न्यूज़|Varanasi khabar"

# Only news: a Short is kept if YouTube files it under News & Politics (category 25), or its
# title/channel reads like news. It must also name Varanasi in the title or description.
NEWS_CATEGORY = "25"
PLACE_WORDS = ["varanasi", "banaras", "benaras", "kashi", "वाराणसी", "बनारस", "काशी", " bhu", "बीएचयू"]
NEWS_WORDS = [
    "news", "न्यूज", "न्यूज़", "समाचार", "खबर", "ख़बर", "breaking", "ब्रेकिंग", "live", "लाइव",
    "police", "पुलिस", "हादसा", "accident", "मौत", "गिरफ्तार", "arrest", "dm ", "डीएम", "नगर निगम",
    "चुनाव", "election", "विधायक", "mla", "सांसद", "मंत्री", "cm yogi", "मुख्यमंत्री", "पीएम मोदी",
    "प्रशासन", "जाम", "traffic", "बाढ़", "flood", "update", "अपडेट", "report", "रिपोर्ट",
]
NEWS_CHANNEL_WORDS = ["news", "न्यूज", "न्यूज़", "समाचार", "tv", "टीवी", "times", "today", "khabar", "खबर"]
DAYS_BACK = 7
MAX_PAGES = 2               # 50 results per page
MAX_SHORT_SECONDS = 180     # Shorts can be up to 3 minutes
REQUIRE_VERTICAL = True     # drop landscape clips that are merely short

# Optional geo filter. Most creators don't tag a location, so this is off by default.
USE_LOCATION = False
VARANASI_LATLNG = "25.3176,82.9739"
RADIUS = "30km"

BASE = "https://www.googleapis.com/youtube/v3"


def api_get(endpoint, params):
    params = {**params, "key": API_KEY}
    url = f"{BASE}/{endpoint}?{urllib.parse.urlencode(params)}"
    with urllib.request.urlopen(url, timeout=30) as resp:
        return json.load(resp)


def iso_duration_to_seconds(d):
    m = re.fullmatch(r"P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?", d or "")
    if not m:
        return None
    days, h, mins, s = (int(x) if x else 0 for x in m.groups())
    return days * 86400 + h * 3600 + mins * 60 + s


def search_ids():
    ids = []
    # 1) anything about Varanasi filed under News & Politics, 2) Shorts that say "Varanasi news".
    ids += _search(QUERY, category=NEWS_CATEGORY)
    ids += _search(NEWS_QUERY)
    return list(dict.fromkeys(ids))


def has_any(text, words):
    t = (text or "").lower()
    return any(w in t for w in words)


def is_varanasi_news(item):
    sn = item["snippet"]
    title, desc, channel = sn.get("title", ""), sn.get("description", ""), sn.get("channelTitle", "")
    if not has_any(title + " " + desc, PLACE_WORDS):
        return False
    return (
        sn.get("categoryId") == NEWS_CATEGORY
        or has_any(title, NEWS_WORDS)
        or has_any(channel, NEWS_CHANNEL_WORDS)
    )


def _search(query, category=None):
    published_after = (datetime.now(timezone.utc) - timedelta(days=DAYS_BACK)).strftime(
        "%Y-%m-%dT%H:%M:%SZ"
    )
    params = {
        "part": "snippet",
        "type": "video",
        "q": query,
        "videoDuration": "short",   # under 4 minutes
        "publishedAfter": published_after,
        "order": "date",
        "regionCode": "IN",
        "safeSearch": "moderate",
        "videoEmbeddable": "true",  # only videos you are allowed to embed
        "maxResults": 50,
    }
    if category:
        params["videoCategoryId"] = category
    if USE_LOCATION:
        params["location"] = VARANASI_LATLNG
        params["locationRadius"] = RADIUS

    ids, page_token = [], None
    for _ in range(MAX_PAGES):
        if page_token:
            params["pageToken"] = page_token
        data = api_get("search", params)
        ids += [it["id"]["videoId"] for it in data.get("items", []) if it["id"].get("videoId")]
        page_token = data.get("nextPageToken")
        if not page_token:
            break
    return ids


def video_details(ids):
    out = []
    for i in range(0, len(ids), 50):
        data = api_get(
            "videos",
            {
                "part": "snippet,contentDetails,player,statistics",
                "id": ",".join(ids[i : i + 50]),
                "maxHeight": 640,  # makes the API return embedWidth/embedHeight, i.e. the aspect ratio
            },
        )
        out += data.get("items", [])
    return out


def is_vertical(item):
    p = item.get("player", {})
    w, h = p.get("embedWidth"), p.get("embedHeight")
    try:
        return int(h) > int(w)
    except (TypeError, ValueError):
        return True  # if unknown, keep it


def main():
    if not API_KEY:
        sys.exit("Set the YOUTUBE_API_KEY environment variable.")

    ids = search_ids()
    shorts = []
    for v in video_details(ids):
        secs = iso_duration_to_seconds(v["contentDetails"].get("duration"))
        if secs is None or secs > MAX_SHORT_SECONDS:
            continue
        if REQUIRE_VERTICAL and not is_vertical(v):
            continue
        if not is_varanasi_news(v):
            continue
        sn = v["snippet"]
        thumbs = sn.get("thumbnails", {})
        thumb = (thumbs.get("high") or thumbs.get("medium") or thumbs.get("default") or {}).get("url")
        shorts.append(
            {
                "id": v["id"],
                "title": sn.get("title"),
                "channel": sn.get("channelTitle"),
                "channelId": sn.get("channelId"),
                "publishedAt": sn.get("publishedAt"),
                "durationSec": secs,
                "views": int(v.get("statistics", {}).get("viewCount", 0)),
                "thumbnail": thumb,
                "embedUrl": f"https://www.youtube.com/embed/{v['id']}",
                "watchUrl": f"https://www.youtube.com/shorts/{v['id']}",
            }
        )

    shorts.sort(key=lambda s: s["publishedAt"], reverse=True)
    result = {
        "updatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "windowDays": DAYS_BACK,
        "count": len(shorts),
        "shorts": shorts,
    }
    with open(OUTPUT_FILE, "w", encoding="utf-8") as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
    print(f"Saved {len(shorts)} shorts (from {len(ids)} search hits) to {OUTPUT_FILE}")


if __name__ == "__main__":
    main()
