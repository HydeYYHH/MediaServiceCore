package com.liskovsoft.youtubeapi.videoinfo.V2;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

/** App-facing Java consumption of native posts, playlist membership and channel sessions. */
public class PublicConsumerContractTest {
    @Test public void nativePostAndCtaCanBeRenderedUsingNewGettersAndBothFullConstructorShapes() {
        String author = "UCaaaaaaaaaaaaaaaaaaaaaa";
        String body = "{\"contents\":{\"twoColumnSearchResultsRenderer\":{\"primaryContents\":{\"sectionListRenderer\":{\"contents\":["
            + "{\"itemSectionRenderer\":{\"contents\":[{\"shelfRenderer\":{\"title\":{\"simpleText\":\"Posts\"},\"content\":{\"horizontalListRenderer\":{\"items\":["
            + "{\"postRenderer\":{\"postId\":\"Ugkx_java_post\",\"contentText\":{\"simpleText\":\"Native body\"},\"authorText\":{\"simpleText\":\"Author\"},"
            + "\"authorEndpoint\":{\"browseEndpoint\":{\"browseId\":\"" + author + "\"}},\"authorThumbnail\":{\"thumbnails\":[{\"url\":\"https://yt3.example/avatar\",\"width\":88,\"height\":88}]} }},"
            + "{\"buttonCardViewModel\":{\"title\":\"Native posts tab\",\"rendererContext\":{\"commandContext\":{\"onTap\":{\"innertubeCommand\":{"
            + "\"commandMetadata\":{\"webCommandMetadata\":{\"apiUrl\":\"/youtubei/v1/browse\"}},\"browseEndpoint\":{\"browseId\":\"" + author + "\",\"params\":\"issued-tab\"}}}}}}}"
            + "]}}}}]}}]}}}}}";
        AtomicInteger requests = new AtomicInteger();
        HttpClient http = request -> { requests.incrementAndGet(); return new HttpReply(200, body, Collections.emptyMap()); };
        CatalogPage page = new CatalogSession(new AccountSession(), http, 0).search("fixture").getValue();
        assertNotNull(page);
        PreparedMediaItem prepared = page.getItems().get(0);
        MediaItem card = prepared.getItem();
        PostItem post = card.getPost();
        assertEquals("post", card.getKind());
        assertNotNull(post);
        assertEquals("Native body", post.getText());
        assertEquals("https://www.youtube.com/post/Ugkx_java_post", post.getPermalink());
        assertEquals(author, prepared.getAuthor().getChannelId());
        assertNotNull(prepared.getAuthor().getAvatar());
        assertNull(card.getThumbnail());
        assertEquals("Native posts tab", page.getActions().get(0).getTitle());
        assertEquals(page.getActions(), page.getGroups().get(0).getActions());
        CatalogGroup group = page.getGroups().get(0);
        CatalogGroup previousGroupShape = new CatalogGroup(group.getTitle(), group.getItems());
        assertTrue(previousGroupShape.getActions().isEmpty());
        CatalogGroup completeGroupShape = new CatalogGroup(group.getTitle(), group.getItems(), group.getActions());
        assertEquals(group.getActions(), completeGroupShape.getActions());

        MediaItem full = new MediaItem(card.getKind(), card.getId(), card.getTitle(), card.getAuthor(), card.getThumbnail(),
            card.getDuration(), card.getChannelId(), card.getPlaylistId(), card.getParams(), card.getEndpoint(), card.getActions(),
            card.getStartSeconds(), card.getProgressPercent(), card.getLive(), card.getPlayerParams(), card.getAuthorThumbnail(),
            card.getViewCount(), card.getPublished(), card.getVideoCountText(), card.getMenuEndpoint(), card.getHasNewContent(),
            card.getAuthorArtwork(), post);
        assertSame(post, full.getPost());
        MediaItem old = new MediaItem(card.getKind(), card.getId(), card.getTitle(), card.getAuthor(), card.getThumbnail(),
            card.getDuration(), card.getChannelId(), card.getPlaylistId(), card.getParams(), card.getEndpoint(), card.getActions(),
            card.getStartSeconds(), card.getProgressPercent(), card.getLive(), card.getPlayerParams(), card.getAuthorThumbnail(),
            card.getViewCount(), card.getPublished(), card.getVideoCountText(), card.getMenuEndpoint(), card.getHasNewContent(),
            card.getAuthorArtwork());
        assertNull(old.getPost());
        assertEquals(card.getId(), old.getId());
        assertEquals(1, requests.get());
    }

    @Test public void invalidCallerConstructedPostHasNoPublicDestination() {
        PostItem invalid = new PostItem(null, "bad id", null, null, null, null, Collections.emptyList(), null, null,
            null, null, null, null, null, null, false, null, null);
        assertNull(invalid.getPermalink());
    }

    @Test public void javaConstructorEntriesExposeSaveChoicesWithoutGuessingAnUnknownFlag() {
        PlaylistMembershipSession defaults = new PlaylistMembershipSession(new AccountSession());
        assertEquals(RequestFailure.AUTH, defaults.open("jNQXAC9IVRw").getError().getKind());
        AccountSession account = new AccountSession(new RequestContext("owner", null, "en", "US", 2L, null, new WebSession("SAPISID=fixture", 0), null, null));
        AtomicInteger calls = new AtomicInteger();
        HttpClient response = request -> { calls.incrementAndGet(); return new HttpReply(200, "{\"contents\":[{\"addToPlaylistRenderer\":{\"playlists\":[{\"playlistAddToOptionRenderer\":{\"playlistId\":\"PLlesson\",\"title\":{\"simpleText\":\"Lessons\"},\"containsSelectedVideos\":\"SOME\",\"canEdit\":true}}]}}]}", Collections.emptyMap()); };
        PlaylistMembershipSession injected = new PlaylistMembershipSession(account, response);
        ReadResult<PlaylistMembershipDirectory> result = injected.open("jNQXAC9IVRw");
        assertTrue(result.getOk());
        assertNull(result.getError());
        PlaylistMembershipEntry entry = result.getValue().getEntries().get(0);
        assertEquals("PLlesson", entry.getPlaylistId());
        assertEquals("Lessons", entry.getTitle());
        assertEquals(PlaylistPresence.UNKNOWN, entry.getPresence());
        assertTrue(entry.getEditable());
        PlaylistMembershipDirectory directory = result.getValue();
        PlaylistMembershipEntry forged = new PlaylistMembershipEntry(directory, "PLoutside", "Not discovered", PlaylistPresence.ABSENT, true);
        assertEquals("foreign_playlist_membership_entry", directory.setContains(forged, true).getError().getCode());
        assertEquals(1, calls.get());
    }

    @Test public void javaCannotManufactureAnIssuedRootDirectoryByCopyingTheRealIssuer() {
        AccountSession account = new AccountSession(new RequestContext("owner", null, "en", "US", 2L, null,
            new WebSession("SAPISID=fixture", 0), null, null));
        AtomicInteger calls = new AtomicInteger();
        HttpClient response = request -> {
            calls.incrementAndGet();
            return new HttpReply(200, "{\"contents\":[{\"addToPlaylistRenderer\":{\"playlists\":[]}}]}", Collections.emptyMap());
        };
        PlaylistMembershipSession issuer = new PlaylistMembershipSession(account, response);
        assertTrue(issuer.open("jNQXAC9IVRw").getOk());
        assertEquals(1, calls.get());
        List<MembershipChoice> choices = Collections.singletonList(new MembershipChoice(
            new PlaylistChoice("PLnot-issued", "Not discovered", false, false), true));
        PlaylistMembershipDirectory withoutIssuer = new PlaylistMembershipDirectory(account, 2L, response,
            "jNQXAC9IVRw", choices);
        PlaylistMembershipDirectory copiedIssuer = new PlaylistMembershipDirectory(account, 2L, response,
            "jNQXAC9IVRw", choices, issuer);
        for (PlaylistMembershipDirectory forged : List.of(withoutIssuer, copiedIssuer)) {
            ReadResult<PlaylistMembershipUpdate> result = forged.setContains(forged.getEntries().get(0), true);
            assertEquals(RequestFailure.INVALID, result.getError().getKind());
            assertEquals("unissued_playlist_membership_directory", result.getError().getCode());
        }
        assertEquals(1, calls.get()); // Both forged roots were rejected before any read or edit.
    }

    @Test public void javaScreenUsesSemanticTabsAndReusesItsOpenedLandingPage() {
        String id = "UC_x5XG1OV2P6uZZ5FSM9Ttw";
        AtomicInteger calls = new AtomicInteger();
        HttpClient http = request -> {
            calls.incrementAndGet();
            assertTrue(request.getBody().contains(id));
            return new HttpReply(200, "{\"metadata\":{\"channelMetadataRenderer\":{\"externalId\":\"" + id + "\",\"title\":\"Lessons\"}},"
                + "\"contents\":{\"twoColumnBrowseResultsRenderer\":{\"tabs\":[{\"tabRenderer\":{\"title\":\"Courses\",\"tabIdentifier\":\"videos\",\"selected\":true}}]}}}", Collections.emptyMap());
        };
        ChannelSession injected = new ChannelSession(new AccountSession(), http);
        ReadResult<ChannelHandle> opened = injected.open(id);
        assertTrue(opened.getOk());
        ChannelHandle handle = opened.getValue();
        assertEquals("Lessons", handle.getChannel().getTitle());
        assertEquals(Collections.singletonList(ChannelTabKind.VIDEOS), handle.getAvailableTabs());
        ChannelTabPage videos = handle.openTab(ChannelTabKind.VIDEOS).getValue();
        assertEquals(ChannelTabKind.VIDEOS, videos.getKind());
        assertSame(handle.getChannel().getPage(), videos.getPage());
        assertNull(videos.getNext());
        assertEquals(1, calls.get());

        // Kotlin internal constructors remain JVM-public; copying an owner cannot manufacture a grant.
        assertEquals("foreign_channel_cursor", handle.next(new ChannelTabCursor(handle, ChannelTabKind.VIDEOS, "copied-token")).getError().getCode());
        assertEquals("foreign_channel_posts_cursor", handle.nextPosts(new ChannelPostsCursor(handle, "copied-token")).getError().getCode());
        assertEquals(1, calls.get());

        ChannelSession withDefaultTransport = new ChannelSession(new AccountSession());
        ReadResult<ChannelHandle> malformed = withDefaultTransport.open("https://youtube.com/@lessons");
        assertFalse(malformed.getOk());
        assertEquals(RequestFailure.INVALID, malformed.getError().getKind());
        assertEquals("invalid_channel_identity", malformed.getError().getCode());
    }

    @Test public void legacyAndSemanticBrowseTabConstructorsHaveExplicitNavigationMeaning() {
        BrowseTab oldModel = new BrowseTab("Videos", "UCopaque", "server-videos", false);
        assertEquals(ChannelTabKind.UNKNOWN, oldModel.getKind());
        assertEquals("Videos", oldModel.getTitle());
        assertEquals("UCopaque", oldModel.getBrowseId());
        assertEquals("server-videos", oldModel.getParams());
        assertFalse(oldModel.getSelected());
        BrowseTab recognized = new BrowseTab("Courses", "UCopaque", "server-videos", true, ChannelTabKind.VIDEOS);
        assertEquals(ChannelTabKind.VIDEOS, recognized.getKind());
        assertTrue(recognized.getSelected());
        assertEquals("Courses", recognized.getTitle());
    }
}
