package soundgram.music;

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import soundgram.music.wave.*;

/** Real home queries and SQLite listening facts, with controlled catalog responses. */
public final class MusicHomeTest {
    private static int checks;
    static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    static void fact(long user, String artist, String title, boolean listened) {
        MusicPlaybackTracker tracker = new MusicPlaybackTracker();
        long now = System.currentTimeMillis();
        tracker.select(new MusicPlaybackTracker.Track(0, user, title,
                TrackSanitizer.generateHash(artist, title), artist, title, "web", 0),
                WaveHistoryDao.getInstance()::recordPlayback, now - 40000);
        for (long p = 0; p <= (listened ? 35000 : 1000); p += 1000) {
            tracker.sample(p, 180000, p + 1000, now - 40000 + p, true, 1);
        }
        tracker.finish("stopped", now);
    }
    public static void main(String[] args) throws Exception {
        File storage = new File(args[0]);
        File playlists = new File(storage, "playlists");
        playlists.mkdirs();
        MusicHomeRepository own = new MusicHomeRepository(101, storage, playlists);
        MusicHomeRepository other = new MusicHomeRepository(202, storage, playlists);
        AtomicBoolean cancelled = new AtomicBoolean();
        try {
            check(own.load(MusicHomeRepository.Section.RECENT, cancelled).isEmpty(), "empty history");
            check(own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).isEmpty(), "no invented recommendations");
            check(InnerTubeClient.calls == 0, "no network radio without listening signals");
            fact(101, "Fav", "one", true);
            fact(101, "Fav", "two", true);
            fact(101, "Fav", "three", true);
            fact(101, "Fav", "one", true);
            fact(202, "Private", "other", true);
            List<MusicHomeRepository.Item> recent = own.load(MusicHomeRepository.Section.RECENT, cancelled);
            check(recent.size() == 3, "recent deduplication");
            check(recent.stream().allMatch(t -> t.artist.equals("Fav")), "account isolation");
            check(other.load(MusicHomeRepository.Section.RECENT, cancelled).get(0).artist.equals("Private"), "other account");
            check(own.load(MusicHomeRepository.Section.ARTISTS, cancelled).size() == 1, "unique artists");
            check(recent.get(0).duration == 180, "recorded duration preserved");
            check(recent.stream().allMatch(t -> t.cover.startsWith("athumb://")), "recent artwork uses metadata resolution");
            InnerTubeClient.search = List.of(new InnerTubeClient.RawTrack("seed", "one", "Fav", 180),
                    new InnerTubeClient.RawTrack("seed2", "two", "Fav", 180),
                    new InnerTubeClient.RawTrack("seed3", "three", "Fav", 180));
            InnerTubeClient.radio = List.of(new InnerTubeClient.RawTrack("a", "discovery", "Other", 180),
                    new InnerTubeClient.RawTrack("b", "new", "Fav", 180),
                    new InnerTubeClient.RawTrack("b2", "new", "Fav", 180));
            List<MusicHomeRepository.Item> picks = own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
            check(picks.size() == 2, "radio results deduplicated");
            check(picks.get(0).artist.equals("Fav"), "existing preferences order real candidates");
            check(picks.get(0).videoId.equals("b"), "provider identity preserved");
            InnerTubeClient.search = List.of(new InnerTubeClient.RawTrack("wrong", "unrelated", "Fav", 180));
            check(new MusicHomeRepository(101, storage, playlists).load(MusicHomeRepository.Section.RECOMMENDATIONS,
                    cancelled).isEmpty(), "unrelated search hit cannot seed picks");
            check(own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).size() == 2,
                    "provider outage retains the last usable shelf");
            cancelled.set(true);
            int calls = InnerTubeClient.calls;
            check(own.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).isEmpty(), "cancelled request");
            check(InnerTubeClient.calls == calls, "cancelled request avoids network");
            cancelled.set(false);
            List<InnerTubeClient.RawTrack> many = new ArrayList<>();
            for (int i = 0; i < 40; i++) many.add(new InnerTubeClient.RawTrack("id" + i, "title" + i, "Other", 180));
            WavePreferences prefs = WavePreferences.fromHistory(WaveHistoryDao.getInstance().readHistory(101, 500), System.currentTimeMillis());
            check(MusicHomeRepository.rankRecommendations(many, prefs, "seed").size() == 12, "bounded radio shelf");
            String track = "{\"id\":1,\"title\":\"Actual\",\"duration\":180,\"artist\":{\"name\":\"Artist\"},\"album\":{\"cover_medium\":\"https://images.example/1\"}}";
            List<MusicHomeRepository.Item> chart = MusicHomeRepository.parseCatalog("{\"data\":[" + track + "," + track + ",{}]}", false, LocalDate.now());
            check(chart.size() == 1, "chart validates and deduplicates provider rows");
            check(chart.get(0).title.equals("Actual") && chart.get(0).duration == 180, "chart metadata preserved");
            String release = "{\"id\":5,\"title\":\"Release\",\"release_date\":\"2026-12-01\",\"artist\":{\"name\":\"Artist\"}}";
            LocalDate date = LocalDate.of(2026, 12, 4);
            check(MusicHomeRepository.parseCatalog("{\"data\":[" + release + "]}", true, date).size() == 1, "dated release accepted");
            for (String invalid : List.of("2020-01-01", "2027-01-01", "", "2026-02-30")) {
                check(MusicHomeRepository.parseCatalog("{\"data\":[" + release.replace("2026-12-01", invalid) + "]}", true, date).isEmpty(), "missing, old, future or invalid date rejected");
            }
            check(MusicHomeRepository.parseCatalog("{\"data\":[]}", false, date).isEmpty(), "empty catalog");
            boolean failed = false;
            try { MusicHomeRepository.parseCatalog("{\"error\":{}}", false, date); }
            catch (IllegalStateException expected) { failed = true; }
            check(failed, "provider error is explicit");
            Files.writeString(new File(storage, "saved_albums.txt").toPath(), "Saved|||SEARCH_ALBUM:Saved::::Artist|||https://images.example/album\ninvalid\n");
            check(own.load(MusicHomeRepository.Section.ALBUMS, cancelled).size() == 1, "account album file and malformed line");
            Files.writeString(new File(playlists, "one.txt").toPath(), "My playlist");
            check(own.load(MusicHomeRepository.Section.PLAYLISTS, cancelled).get(0).reference.endsWith("one.txt"), "playlist opens original account file");
            check(new MusicHomeRepository(0, storage, playlists).load(MusicHomeRepository.Section.POPULAR, cancelled).isEmpty(), "logged out account does not load data");
            discoveryHome(storage, playlists, cancelled);
            uiLifecycle(own);
            homeQueue();
            cardActions(own);
            auroraHome(own);
            artwork();
            homeNavigation();
            cachedHome(storage, playlists);
        } finally { WaveHistoryDao.getInstance().close(); }
        System.out.println("Music home checks passed: " + checks);
    }
    static void cachedHome(File storage, File playlists) throws Exception {
        MusicHomeRepository.clearCache(new File(storage, "music_home_cache_v1"));
        String url = "https://api.deezer.com/chart/0/tracks?limit=12";
        MusicWebSearcher.failChart = false;
        MusicWebSearcher.responses.put(url, chart(2));
        MusicHomeRepository own = new MusicHomeRepository(101, storage, playlists);
        check(own.cached(MusicHomeRepository.Section.POPULAR).isEmpty(), "empty snapshot cache");
        own.load(MusicHomeRepository.Section.POPULAR, new AtomicBoolean());
        check(new MusicHomeRepository(101, storage, playlists).cached(MusicHomeRepository.Section.POPULAR).size() == 2, "home cache restored across instances");
        check(new MusicHomeRepository(202, storage, playlists).cached(MusicHomeRepository.Section.POPULAR).isEmpty(), "home cache account isolation");
        MusicWebSearcher.responses.put(url, chart(3));
        own.load(MusicHomeRepository.Section.POPULAR, new AtomicBoolean());
        check(own.cached(MusicHomeRepository.Section.POPULAR).size() == 3, "refresh replaces snapshot");
        MusicWebSearcher.responses.put(url, chart(4));
        own.load(MusicHomeRepository.Section.POPULAR, new AtomicBoolean(true));
        check(own.cached(MusicHomeRepository.Section.POPULAR).size() == 3, "cancelled refresh preserves snapshot");
        check(own.cached(MusicHomeRepository.Section.RECENT).isEmpty(), "history remains live");
        MusicWebSearcher.gateUrl = url;
        MusicWebSearcher.gate = new java.util.concurrent.CountDownLatch(1);
        MusicWebSearcher.entered = new java.util.concurrent.CountDownLatch(1);
        org.telegram.messenger.UserConfig.user = 101;
        MusicHomeView view = new MusicHomeView(new android.content.Context(), new android.view.View(new android.content.Context()), 0, 101, own, (item, section) -> {});
        try {
            view.refresh(true);
            check(MusicWebSearcher.entered.await(3, java.util.concurrent.TimeUnit.SECONDS), "background refresh entered");
            org.telegram.messenger.AndroidUtilities.drain();
            Map<?, ?> states = (Map<?, ?>) field(view, "states");
            Object popular = states.get(MusicHomeRepository.Section.POPULAR);
            check(((List<?>) field(popular, "items")).size() == 3 && (boolean) field(popular, "loading"), "cached home appears before network refresh");
        } finally {
            MusicWebSearcher.gate.countDown(); view.dispose();
            MusicWebSearcher.gate = MusicWebSearcher.entered = null; MusicWebSearcher.gateUrl = null;
        }

        MusicHomeRepository.clearCache(new File(storage, "music_home_cache_v1"));
        check(own.cached(MusicHomeRepository.Section.POPULAR).isEmpty(), "manual home cleanup invalidates live repository");
    }

    static String chart(int count) {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) rows.add("{\"id\":" + (i + 1) + ",\"title\":\"Track" + i
                + "\",\"duration\":180,\"artist\":{\"name\":\"Artist" + (i % 6) + "\"}}");
        return "{\"data\":[" + String.join(",", rows) + "]}";
    }
    static void discoveryHome(File storage, File playlists, AtomicBoolean cancelled) throws Exception {
        String chartUrl = "https://api.deezer.com/chart/0/tracks?limit=48";
        MusicWebSearcher.responses.put(chartUrl, chart(30));
        MusicHomeRepository cold = new MusicHomeRepository(303, storage, playlists);
        List<MusicHomeRepository.Item> first = cold.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
        List<MusicHomeRepository.Item> second = cold.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
        check(first.size() == 12 && second.size() == 12, "cold start returns bounded catalog recommendations");
        check(first.stream().allMatch(t -> t.reference.startsWith("deezer:")), "cold catalog identities survive ranking");
        Set<String> previous = new HashSet<>();
        for (MusicHomeRepository.Item item : first) previous.add(item.title);
        check(second.stream().noneMatch(t -> previous.contains(t.title)), "refresh replaces exposed tracks when alternatives suffice");
        for (int i = 1; i < first.size(); i++) check(!first.get(i).artist.equals(first.get(i - 1).artist),
                "cold shelf distributes artists");
        check(WaveHistoryDao.getInstance().readHistory(303, 500).isEmpty(), "catalog discovery never fabricates listening history");
        List<MusicHomeRepository.Item> isolated = new MusicHomeRepository(404, storage, playlists).load(
                MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
        check(isolated.get(0).title.equals(first.get(0).title), "refresh exposures stay within the account repository");
        MusicWebSearcher.responses.put(chartUrl, chart(1));
        MusicHomeRepository limited = new MusicHomeRepository(505, storage, playlists);
        check(limited.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).size() == 1,
                "singleton cold catalog is usable");
        check(limited.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).size() == 1,
                "singleton survives repeated refreshes");
        MusicWebSearcher.failChart = true;
        check(cold.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).size() == 12,
                "failed provider retains a usable account shelf");
        MusicWebSearcher.failChart = false;
        MusicWebSearcher.responses.remove(chartUrl);
        String search = "https://api.deezer.com/search/artist?q=Fav&limit=5";
        MusicWebSearcher.responses.put(search, "{\"data\":[{\"id\":7,\"name\":\"Unrelated\"},{\"id\":8,\"name\":\"Fav\"}]}");
        MusicWebSearcher.responses.put("https://api.deezer.com/artist/8/related?limit=6",
                "{\"data\":[{\"id\":9,\"name\":\"Similar\"},{\"id\":9,\"name\":\"Similar\"}]}");
        MusicWebSearcher.responses.put("https://api.deezer.com/artist/8/albums?limit=24",
                "{\"data\":[{\"id\":91,\"title\":\"Fresh album\",\"release_date\":\"" + LocalDate.now()
                        + "\"},{\"id\":92,\"title\":\"Old album\",\"release_date\":\"2000-01-01\"}]}");
        MusicHomeRepository personalized = new MusicHomeRepository(101, storage, playlists);
        List<MusicHomeRepository.Item> artists = personalized.load(MusicHomeRepository.Section.SIMILAR_ARTISTS, cancelled);
        check(artists.size() == 1 && artists.get(0).title.equals("Similar"), "provider related artists augment and deduplicate preferred artists");
        List<MusicHomeRepository.Item> releases = personalized.load(MusicHomeRepository.Section.RELEASES, cancelled);
        check(releases.size() == 1 && releases.get(0).artist.equals("Fav") && releases.get(0).title.equals("Fresh album"),
                "verified preferred artist endpoint supplies dated recent releases");
        MusicWebSearcher.responses.put(search, "{\"data\":[{\"id\":7,\"name\":\"Unrelated\"}]}");
        check(personalized.load(MusicHomeRepository.Section.RELEASES, cancelled).isEmpty(),
                "unrelated artist search cannot become a preferred release source");
        MusicWebSearcher.responses.clear();
        InnerTubeClient.search = List.of(new InnerTubeClient.RawTrack("seed1", "one", "Fav", 180),
                new InnerTubeClient.RawTrack("seed2", "two", "Fav", 180),
                new InnerTubeClient.RawTrack("seed3", "three", "Fav", 180));
        List<InnerTubeClient.RawTrack> radio = new ArrayList<>();
        for (int i = 0; i < 30; i++) radio.add(new InnerTubeClient.RawTrack("id" + i, "Discovery" + i, "Artist" + (i % 6), 180));
        InnerTubeClient.radio = radio;
        InnerTubeClient.queries.clear();
        List<MusicHomeRepository.Item> picks = personalized.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
        String seedQuery = InnerTubeClient.queries.get(0);
        InnerTubeClient.queries.clear();
        List<MusicHomeRepository.Item> refreshed = personalized.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled);
        check(!seedQuery.equals(InnerTubeClient.queries.get(0)), "personalized refresh rotates confirmed listening seeds");
        Set<String> exposed = new HashSet<>();
        for (MusicHomeRepository.Item item : picks) exposed.add(item.title);
        check(refreshed.stream().noneMatch(item -> exposed.contains(item.title)), "personalized refresh changes membership with sufficient radio candidates");
        check(refreshed.stream().allMatch(item -> item.videoId.startsWith("id")), "similar-track discovery preserves playback provider IDs");
        cancelled.set(true);
        check(cold.load(MusicHomeRepository.Section.RECOMMENDATIONS, cancelled).isEmpty(), "cancelled refresh cannot return cached shelf");
        cancelled.set(false);
    }
    static void homeNavigation() {
        org.telegram.messenger.UserConfig.user = 101;
        HomeNavigationHarness home = new HomeNavigationHarness();
        String[] destinations = {"", "AlbumProfileFragment", "ArtistProfileFragment", "PlaylistDetailFragment"};
        for (MusicHomeRepository.Kind kind : MusicHomeRepository.Kind.values()) {
            MusicHomeRepository.Item item = new MusicHomeRepository.Item(kind, "Title", "Artist", "", "/playlist.txt", "", 180);
            home.openHomeItem(item, List.of(item));
            if (kind == MusicHomeRepository.Kind.TRACK) {
                check(home.playbackCalls == 1 && home.selected != null, "track action enters M04 queue adapter");
            } else {
                check(home.destination.getClass().getSimpleName().equals(destinations[kind.ordinal()]), "entity opens existing destination");
                check(home.destination.account == home.currentAccount, "navigation uses selected account");
            }
        }
        home.musicHomeActive = false;
        home.openHomeItem(new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK, "Title", "Artist", "", "", "", 180), List.of());
        check(home.playbackCalls == 1, "inactive Home cannot start playback");
    }

    static void artwork() throws Exception {
        String reference = org.telegram.messenger.MessageObject.getArtworkUrl("AC/DC & Artist", "Title + Track", true);
        check(reference.startsWith("athumb://itunes.apple.com/search?term=AC%2FDC+%26+Artist"), "artwork metadata encoded");
        check(reference.endsWith("&s=1"), "small artwork uses existing image cache key");
        check(org.telegram.messenger.MessageObject.getArtworkUrl("", "", true) == null, "missing metadata keeps placeholder");
        org.telegram.messenger.MessageObject message = new org.telegram.messenger.MessageObject(0, "Artist", "Track", 180);
        String original = "SG_STREAM|||Track|||Artist||||||180|||42|||";
        message.messageOwner.message = original;
        message.updateMusicArtwork("https://images.example/resolved");
        check(message.messageOwner.message.equals(original + "https://images.example/resolved"), "resolved artwork retained for mini-player");
        message.updateMusicArtwork("https://images.example/replacement");
        check(message.messageOwner.message.endsWith("/resolved"), "existing provider cover preserved");
        message.messageOwner.message = original + reference;
        message.updateMusicArtwork("https://images.example/provider");
        check(message.messageOwner.message.endsWith("/provider"), "resolved cover replaces metadata lookup");
        for (String invalid : List.of("http://images.example/cover", "https://images.example/|||invalid", "")) {
            message.messageOwner.message = original;
            message.updateMusicArtwork(invalid);
            check(message.messageOwner.message.equals(original), "invalid artwork cannot corrupt stream metadata");
        }
        message.messageOwner.message = "Telegram message";
        message.updateMusicArtwork("https://images.example/cover");
        check(message.messageOwner.message.equals("Telegram message"), "Telegram text preserved");
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static void cardActions(MusicHomeRepository repository) throws Exception {
        org.telegram.messenger.UserConfig.user = 101;
        android.content.Context context = new android.content.Context();
        List<MusicHomeRepository.Item> tapped = new ArrayList<>();
        MusicHomeView view = new MusicHomeView(context, new android.view.View(context), 0, 101, repository,
                (item, section) -> { check(section.contains(item), "action retains shelf context"); tapped.add(item); });
        try {
            org.telegram.ui.Components.RecyclerListView feed = (org.telegram.ui.Components.RecyclerListView) field(view, "list");
            androidx.recyclerview.widget.RecyclerView.Adapter adapter = feed.adapter;
            androidx.recyclerview.widget.RecyclerView.ViewHolder shelf = adapter.onCreateViewHolder(null, 1);
            feed.attach(shelf);
            check(shelf.itemView.isEnabled(), "attached shelf remains enabled");
            Map<?, ?> states = (Map<?, ?>) field(view, "states");
            for (MusicHomeRepository.Section section : MusicHomeRepository.Section.values()) {
                List<MusicHomeRepository.Item> items = new ArrayList<>();
                for (MusicHomeRepository.Kind kind : MusicHomeRepository.Kind.values()) {
                    items.add(new MusicHomeRepository.Item(kind, "Title", "Artist", "", "", "", 180));
                }
                Object state = states.get(section);
                java.lang.reflect.Field rows = state.getClass().getDeclaredField("items");
                rows.setAccessible(true); rows.set(state, items);
                adapter.onBindViewHolder(shelf, section.ordinal() + 1);
                org.telegram.ui.Components.RecyclerListView rail = (org.telegram.ui.Components.RecyclerListView) field(shelf, "rail");
                androidx.recyclerview.widget.RecyclerView.Adapter cards = rail.adapter;
                for (int i = 0; i < items.size(); i++) {
                    androidx.recyclerview.widget.RecyclerView.ViewHolder card = cards.onCreateViewHolder(null, cards.getItemViewType(i));
                    cards.onBindViewHolder(card, i);
                    rail.attach(card);
                    org.telegram.ui.Components.BackupImageView cover = (org.telegram.ui.Components.BackupImageView) field(card, "cover");
                    check(cover.placeholder != null, "missing artwork has a consistent placeholder");
                    check(card.itemView.isEnabled() && card.itemView.performClick(), "attached card responds to tap");
                    check(tapped.get(tapped.size() - 1) == items.get(i), "correct entity dispatched in every section");
                    int count = tapped.size();
                    org.telegram.messenger.UserConfig.user = 202;
                    card.itemView.performClick();
                    check(tapped.size() == count, "stale account cannot navigate or play");
                    org.telegram.messenger.UserConfig.user = 101;
                }
            }
        } finally { view.dispose(); }
    }

    @SuppressWarnings("unchecked")
    static void auroraHome(MusicHomeRepository repository) throws Exception {
        org.telegram.messenger.UserConfig.user = 101;
        android.content.Context context = new android.content.Context();
        List<MusicHomeRepository.Item> taps = new ArrayList<>();
        MusicHomeView view = new MusicHomeView(context, new android.view.View(context), 0, 101, repository,
                (item, queue) -> { check(queue.size() == 6 && queue.contains(item), "quick play retains its six-track queue"); taps.add(item); });
        try {
            Map<?, ?> states = (Map<?, ?>) field(view, "states");
            for (Object state : states.values()) {
                setField(state, "loading", false);
                setField(state, "items", new ArrayList<>());
            }
            java.lang.reflect.Method update = MusicHomeView.class.getDeclaredMethod("updateRows");
            update.setAccessible(true); update.invoke(view);
            check(((List<?>) field(view, "visible")).isEmpty(), "unavailable successful sections hidden without invented content");
            check(((List<?>) field(view, "quick")).isEmpty(), "no fabricated quick play placeholders");
            org.telegram.ui.Components.RecyclerListView feed = (org.telegram.ui.Components.RecyclerListView) field(view, "list");
            androidx.recyclerview.widget.LinearLayoutManager manager = (androidx.recyclerview.widget.LinearLayoutManager) feed.getLayoutManager();
            androidx.recyclerview.widget.RecyclerView.Adapter adapter = feed.adapter;
            List<MusicHomeRepository.Item> releases = List.of(new MusicHomeRepository.Item(MusicHomeRepository.Kind.ALBUM, "Album", "Artist", "", "SEARCH_ALBUM:Album::::Artist", "", 0));
            setField(states.get(MusicHomeRepository.Section.RELEASES), "items", releases);
            update.invoke(view);
            manager.first = 1; manager.anchor = new android.view.View(context);
            long anchor = adapter.getItemId(1);
            List<MusicHomeRepository.Item> tracks = new ArrayList<>();
            for (int i = 0; i < 8; i++) tracks.add(new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK, "Song " + i, "Artist", "", "deezer:" + i, "", 180));
            setField(states.get(MusicHomeRepository.Section.RECENT), "items", tracks);
            update.invoke(view);
            check(adapter.getItemId(manager.restored) == anchor && manager.restored == 3, "new quick grid and recent shelf preserve visible release anchor");
            List<MusicHomeRepository.Item> quick = (List<MusicHomeRepository.Item>) field(view, "quick");
            check(quick.size() == 6 && quick.get(0) == tracks.get(0) && quick.get(5) == tracks.get(5), "quick play is bounded and preserves available order");
            List<MusicHomeRepository.Item> merged = MusicHomeView.quickPlay(List.of(tracks.get(0)), List.of(tracks.get(0), releases.get(0), tracks.get(1)));
            check(merged.size() == 2 && merged.get(1) == tracks.get(1), "quick play deduplicates and excludes non-tracks");
            androidx.recyclerview.widget.RecyclerView.ViewHolder grid = adapter.onCreateViewHolder(null, 2);
            adapter.onBindViewHolder(grid, 1);
            android.widget.LinearLayout column = (android.widget.LinearLayout) grid.itemView;
            check(column.children.size() == 4 && column.children.get(0).heading, "six quick tracks form three rows below an accessibility heading");
            for (int row = 1; row < column.children.size(); row++) {
                android.view.ViewGroup cells = (android.view.ViewGroup) column.children.get(row);
                check(cells.children.size() == 2, "two-column quick play row");
                for (android.view.View cell : cells.children) {
                    check(cell.focusable && cell.minimumHeight >= 48 && cell.background != null, "quick cards provide focus, touch target and pressed surface");
                    check(cell.description != null && cell.performClick(), "quick card speaks its action and dispatches a tap");
                }
            }
            check(taps.equals(quick), "all six quick cards dispatch the selected real track in order");
            androidx.recyclerview.widget.RecyclerView.ViewHolder shelf = adapter.onCreateViewHolder(null, 1);
            adapter.onBindViewHolder(shelf, 2);
            var rail = (org.telegram.ui.Components.RecyclerListView) field(shelf, "rail");
            var horizontal = (androidx.recyclerview.widget.LinearLayoutManager) rail.getLayoutManager();
            horizontal.first = 3;
            horizontal.anchor = new android.view.View(context);
            adapter.onViewRecycled(shelf);
            adapter.onBindViewHolder(shelf, 3);
            check(horizontal.restored == 0, "release shelf never inherits recent track position");
            horizontal.first = 0;
            adapter.onBindViewHolder(shelf, 2);
            check(horizontal.restored == 3 && taps.equals(quick), "recycled shelf restores position without playback");
            soundgram.ui.SoundGramDesignTokens.gridColumns = 1;
            adapter.onBindViewHolder(grid, 1);
            check(column.children.size() == 7, "large-font layout retains all six actions in one column");
            soundgram.ui.SoundGramDesignTokens.gridColumns = 2;
            view.setBottomInset(196); view.setSideInsets(24, 32);
            check(feed.getPaddingBottom() == 196 && feed.getPaddingLeft() == 24 && feed.getPaddingRight() == 32, "window side insets preserve mini-player clearance");
            view.setBottomInset(208);
            check(feed.getPaddingLeft() == 24 && feed.getPaddingBottom() == 208, "updated mini-player inset retains side safety");
            HomeQueueHarness queue = new HomeQueueHarness();
            queue.playHomeSelection(quick.get(4), quick);
            check(queue.queue.size() == 6 && queue.selected == queue.queue.get(4), "quick play constructs M04 queue with selected position");
            setField(states.get(MusicHomeRepository.Section.POPULAR), "failed", true);
            update.invoke(view);
            check(((List<?>) field(view, "visible")).contains(MusicHomeRepository.Section.POPULAR), "failed section offers retry rather than fabricated content");
        } finally { view.dispose(); }
    }

    static void setField(Object owner, String name, Object value) throws Exception {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true); field.set(owner, value);
    }

    static void homeQueue() {
        HomeQueueHarness home = new HomeQueueHarness();
        MusicHomeRepository.Item first = new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK,
                "First", "Artist", "", "deezer:42", "", 200);
        MusicHomeRepository.Item selected = new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK,
                "Second", "Artist", "", "", "abcdef12345", 201);
        MusicHomeRepository.Item last = new MusicHomeRepository.Item(MusicHomeRepository.Kind.TRACK,
                "Last", "Artist", "", "", "", 202);
        MusicHomeRepository.Item album = new MusicHomeRepository.Item(MusicHomeRepository.Kind.ALBUM, "Album", "Artist", "", "", "", 0);
        List<MusicHomeRepository.Item> section = List.of(first, album, selected, last);
        home.playHomeSelection(selected, section);
        check(home.queue.size() == 3, "queue retains the complete section");
        check(home.queue.get(0).title.equals("First") && home.queue.get(2).title.equals("Last"), "section order preserved");
        check(home.selected == home.queue.get(1), "selected result stays selected");
        check(home.queue.get(0).reference.isEmpty(), "unresolved entry stays catalog-only");
        check(home.queue.get(0).catalogId.equals("deezer:42"), "catalog identity retained");
        check(home.queue.get(1).reference.endsWith("abcdef12345"), "recommendation video identity retained");
        org.telegram.messenger.MessageObject local = new org.telegram.messenger.MessageObject(0, "Artist", "First", 200);
        home.audioMessages.add(local);
        home.playHomeSelection(first, section);
        check(home.selected == local, "local recording reused with account and metadata match");
        home.currentAccount = 1;
        home.playHomeSelection(first, section);
        check(home.selected != local, "other account local recording not reused");
        int feedback = android.widget.Toast.calls;
        home.playHomeSelection(album, List.of(album));
        check(android.widget.Toast.calls == feedback + 1, "unsupported selection reports failure without constructing an empty playback queue");
    }
    static Object field(Object owner, String name) throws Exception {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
    static void settle() throws Exception {
        Thread.sleep(250);
        org.telegram.messenger.AndroidUtilities.drain();
    }
    static void uiLifecycle(MusicHomeRepository repository) throws Exception {
        org.telegram.messenger.UserConfig.user = 101;
        android.content.Context context = new android.content.Context();
        MusicHomeView view = new MusicHomeView(context, new android.view.View(context), 0, 101, repository, (item, section) -> {});
        try {
            MusicWebSearcher.failChart = true;
            view.refresh(true);
            for (int i = 0; i < 30; i++) {
                settle();
                Map<?,?> states = (Map<?,?>) field(view, "states");
                if (!(boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "loading")) break;
            }
            Map<?,?> states = (Map<?,?>) field(view, "states");
            check((boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "failed"), "section error isolated");
            check(!((List<?>) field(states.get(MusicHomeRepository.Section.RECENT), "items")).isEmpty(), "history survives independent catalog error");
            MusicWebSearcher.failChart = false;
            String chartUrl = "https://api.deezer.com/chart/0/tracks?limit=12";
            MusicWebSearcher.responses.put(chartUrl, chart(1).replace("Track0", "Old response"));
            MusicWebSearcher.gateUrl = chartUrl;
            MusicWebSearcher.gate = new java.util.concurrent.CountDownLatch(1);
            MusicWebSearcher.entered = new java.util.concurrent.CountDownLatch(1);
            view.refresh(true);
            check(MusicWebSearcher.entered.await(3, java.util.concurrent.TimeUnit.SECONDS), "old catalog request entered");
            java.util.concurrent.CountDownLatch oldResponse = MusicWebSearcher.gate;
            MusicWebSearcher.gate = null;
            MusicWebSearcher.responses.put(chartUrl, chart(1));
            view.refresh(true);
            for (int i = 0; i < 30; i++) {
                settle();
                if (!(boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "loading")) break;
            }
            oldResponse.countDown();
            settle();
            List<?> active = (List<?>) field(states.get(MusicHomeRepository.Section.POPULAR), "items");
            check(active.size() == 1 && ((MusicHomeRepository.Item) active.get(0)).title.equals("Track0"),
                    "late previous refresh cannot replace the active home generation");
            MusicWebSearcher.responses.remove(chartUrl);
            MusicWebSearcher.gateUrl = null;
            MusicWebSearcher.entered = null;
            check(((List<?>) field(states.get(MusicHomeRepository.Section.ALBUMS), "items")).size() == 1,
                    "saved album appears before removal");
            File albums = new File((File) field(repository, "storage"), "saved_albums.txt");
            Files.writeString(albums.toPath(), "");
            view.refresh(true);
            for (int i = 0; i < 30; i++) {
                settle();
                if (!(boolean) field(states.get(MusicHomeRepository.Section.ALBUMS), "loading")
                        && !(boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "loading")) break;
            }
            check(((List<?>) field(states.get(MusicHomeRepository.Section.ALBUMS), "items")).isEmpty(),
                    "empty local refresh removes deleted albums");
            check(((List<?>) field(states.get(MusicHomeRepository.Section.POPULAR), "items")).size() == 1,
                    "empty remote refresh preserves displayed catalog");
            MusicWebSearcher.gate = new java.util.concurrent.CountDownLatch(1);
            view.refresh(true);
            org.telegram.messenger.UserConfig.user = 202;
            MusicWebSearcher.gate.countDown();
            settle();
            check((boolean) field(states.get(MusicHomeRepository.Section.POPULAR), "loading"), "late account response suppressed");
            org.telegram.messenger.UserConfig.user = 101;
            view.refresh(true);
            view.dispose();
            settle();
            check((boolean) field(view, "disposed"), "destroyed view disposed");
            check(((java.util.concurrent.ExecutorService) field(view, "workers")).isShutdown(), "destroy releases workers");
        } finally {
            view.dispose();
            if (MusicWebSearcher.gate != null) MusicWebSearcher.gate.countDown();
            MusicWebSearcher.gate = null;
            MusicWebSearcher.gateUrl = null;
            MusicWebSearcher.entered = null;
        }
    }
}
