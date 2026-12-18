package com.liskovsoft.youtubeapi.videoinfo.V2;

import org.junit.Test;
import static org.junit.Assert.*;

public class MusicJavaApiTest {
    @Test public void javaConsumerSharesTheExistingAccountAndTransport() {
        AccountSession account = new AccountSession();
        HttpClient http = request -> new HttpReply(200,
            "{\"contents\":{\"singleColumnBrowseResultsRenderer\":{\"tabs\":[{\"tabRenderer\":{\"content\":{\"sectionListRenderer\":{\"contents\":[]}}}}]}}}",
            java.util.Collections.emptyMap());
        MusicSession music = new MusicSession(account, http);
        assertTrue(music.feed().getOk());
        assertTrue(music.search("song").getOk());
        assertEquals(RequestFailure.AUTH, music.library(MusicLibrarySection.SONGS).getError().getKind());
        assertEquals("https://music.youtube.com", new WebSession("SAPISID=shared", 0)
            .headers("https://music.youtube.com").get("Origin"));
    }
}
