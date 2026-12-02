package com.liskovsoft.youtubeapi.videoinfo.V2

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class MusicResponseCorpusTest {
    @Test fun mapsMusicResponseCorpus() {
        val directory = System.getenv("MSC_MUSIC_REFERENCE_DIR")?.let(::File)
        assumeTrue("Set MSC_MUSIC_REFERENCE_DIR to the response corpus directory", directory?.isDirectory == true)
        val families = listOf("music_search", "music_playlist", "music_artist", "music_new", "music_genres", "music_charts", "music_userdata")
        val failures = ArrayList<String>()
        var checked = 0
        families.forEach { family -> File(directory, family).listFiles().orEmpty().filter { it.extension == "json" }.forEach fileLoop@{ file ->
            if (file.name.contains("suggestion")) return@fileLoop
            val root = jsonObject(file.readText())!!
            val continuation = root.obj("continuationContents") != null || root.fields.keys.any { it.startsWith("onResponseReceived") } && root.obj("contents") == null
            val result = readMusicPage(root, continuation)
            if (!result.ok) failures += "$family/${file.name}: ${result.error!!.code}"
            else if (result.value!!.items.isEmpty() && !file.name.contains("unavailable") && !file.name.contains("empty"))
                failures += "$family/${file.name}: no items"
            checked++
        } }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
        assertTrue(checked > 30)
    }
    @Test fun mapsCurrentPublicResponses() {
        val directory = System.getenv("MSC_MUSIC_CAPTURE_DIR")?.let(::File)
        assumeTrue(directory?.isDirectory == true)
        for (name in listOf("home", "search", "songs")) {
            val page = readMusicPage(jsonObject(File(directory, "$name.json").readText())!!)
            assertTrue("$name: ${page.error}", page.ok)
            assertTrue("$name returned no items", page.value!!.items.isNotEmpty())
        }
    }
}
