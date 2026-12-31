package com.sahalikhon.shirabe.features

import com.sahalikhon.shirabe.data.Song

/** All songs: device + downloaded + online (history/liked), downloaded copy wins. */
fun mergeAllSongs(device: List<Song>, downloaded: List<Song>, online: List<Song>, liked: List<Song>): List<Song> {
    val seenIds = HashSet<String>()
    val seenFiles = HashSet<String>()
    val out = ArrayList<Song>()
    for (song in downloaded + device + liked + online) {
        val fileKey = song.downloadPath?.takeIf { it.isNotBlank() }
        if (song.id in seenIds) continue
        if (fileKey != null && fileKey in seenFiles) continue
        seenIds += song.id
        if (fileKey != null) seenFiles += fileKey
        out += song
    }
    return out
}

/** O(log n) active lyric line; -1 before the first line. */
fun activeLyricIndex(startsMs: LongArray, positionMs: Long): Int {
    var lo = 0
    var hi = startsMs.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (startsMs[mid] <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
    }
    return ans
}
