package soundgram.music;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import soundgram.ui.SoundGramDesignTokens;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/** One recycled vertical feed with independently loaded, bounded horizontal shelves. */
public final class MusicHomeView extends FrameLayout {
    public interface Listener {
        void onItem(MusicHomeRepository.Item item, List<MusicHomeRepository.Item> section);
    }

    private static final class SectionState {
        List<MusicHomeRepository.Item> items = new ArrayList<>();
        boolean loading = true, failed;
        int requestId, firstCard, cardOffset;
    }

    private final RecyclerListView list;
    private final FeedAdapter adapter = new FeedAdapter();
    private final EnumMap<MusicHomeRepository.Section, SectionState> states =
            new EnumMap<>(MusicHomeRepository.Section.class);
    private final List<MusicHomeRepository.Section> visible = new ArrayList<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private final List<Future<?>> requests = new ArrayList<>();
    private final MusicHomeRepository repository;
    private final Listener listener;
    private final View header;
    private final int account;
    private final long userId;
    private AtomicBoolean cancelled = new AtomicBoolean();
    private boolean disposed;
    private List<MusicHomeRepository.Item> quick = new ArrayList<>();
    private long refreshedAt, localRefreshedAt;
    private int generation;

    public MusicHomeView(Context context, View header, int account, long userId,
                         MusicHomeRepository repository, Listener listener) {
        super(context);
        this.header = header;
        this.account = account;
        this.userId = userId;
        this.repository = repository;
        this.listener = listener;
        for (MusicHomeRepository.Section section : MusicHomeRepository.Section.values()) {
            states.put(section, new SectionState());
            visible.add(section);
        }
        SoundGramDesignTokens.background(this, SoundGramDesignTokens::makeBackgroundDrawable);
        list = new RecyclerListView(context);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setClipToPadding(false);
        list.setItemAnimator(null);
        list.setSaveEnabled(true);
        adapter.setHasStableIds(true);
        list.setAdapter(adapter);
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    public void setBottomInset(int pixels) {
        list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), Math.max(0, pixels));
    }

    public void setSideInsets(int left, int right) {
        list.setPadding(Math.max(0, left), list.getPaddingTop(), Math.max(0, right), list.getPaddingBottom());
    }

    public void refresh(boolean force) {
        if (!isCurrentAccount()) return;
        if (!force && System.currentTimeMillis() - refreshedAt < 60000) {
            refreshLocal();
            return;
        }
        refreshedAt = System.currentTimeMillis();
        localRefreshedAt = refreshedAt;
        cancelled.set(true);
        for (Future<?> request : requests) request.cancel(true);
        requests.clear();
        cancelled = new AtomicBoolean();
        generation++;
        for (MusicHomeRepository.Section section : MusicHomeRepository.Section.values()) load(section);
    }

    public void refreshLocal() {
        if (!isCurrentAccount() || System.currentTimeMillis() - localRefreshedAt < 5000) return;
        localRefreshedAt = System.currentTimeMillis();
        load(MusicHomeRepository.Section.RECENT);
        load(MusicHomeRepository.Section.ARTISTS);
        load(MusicHomeRepository.Section.ALBUMS);
        load(MusicHomeRepository.Section.PLAYLISTS);
    }

    public void dispose() {
        disposed = true;
        generation++;
        cancelled.set(true);
        for (Future<?> request : requests) request.cancel(true);
        workers.shutdownNow();
    }

    private boolean isCurrentAccount() {
        return !disposed && userId > 0 && UserConfig.getInstance(account).getClientUserId() == userId;
    }

    private void load(MusicHomeRepository.Section section) {
        if (!isCurrentAccount() || workers.isShutdown()) return;
        SectionState state = states.get(section);
        state.loading = true;
        state.failed = false;
        updateRows();
        final int expectedGeneration = generation;
        final int requestId = ++state.requestId;
        final AtomicBoolean cancellation = cancelled;
        requests.removeIf(Future::isDone);
        requests.add(workers.submit(() -> {
            List<MusicHomeRepository.Item> cached = repository.cached(section);
            if (!cached.isEmpty()) AndroidUtilities.runOnUIThread(() -> {
                if (!isCurrentAccount() || expectedGeneration != generation || cancellation.get() || requestId != state.requestId) return;
                if (state.items.isEmpty()) { state.items = cached; updateRows(); }
            });
            List<MusicHomeRepository.Item> items;
            boolean failed = false;
            try {
                items = repository.load(section, cancellation);
            } catch (Exception e) {
                FileLog.e("Music home section failed: " + section, e);
                items = new ArrayList<>();
                failed = true;
            }
            final List<MusicHomeRepository.Item> result = items;
            final boolean error = failed;
            AndroidUtilities.runOnUIThread(() -> {
                if (!isCurrentAccount() || expectedGeneration != generation || cancellation.get() || requestId != state.requestId) return;
                if (!MusicHomeRepository.isRemote(section) || !error && !result.isEmpty() || state.items.isEmpty()) state.items = result;
                state.loading = false;
                state.failed = error;
                updateRows();
            });
        }));
    }

    private void updateRows() {
        // Stable IDs and the visible anchor keep independent section updates from moving the feed.
        LinearLayoutManager manager = (LinearLayoutManager) list.getLayoutManager();
        int position = manager.findFirstVisibleItemPosition();
        View anchor = position < 0 ? null : manager.findViewByPosition(position);
        long anchorId = position < 0 || position >= adapter.getItemCount() ? -1 : adapter.getItemId(position);
        int offset = anchor == null ? 0 : anchor.getTop() - list.getPaddingTop();
        quick = quickPlay(states.get(MusicHomeRepository.Section.RECENT).items,
                states.get(MusicHomeRepository.Section.RECOMMENDATIONS).items);
        visible.clear();
        for (MusicHomeRepository.Section section : MusicHomeRepository.Section.values()) {
            SectionState state = states.get(section);
            if (state.loading || state.failed || !state.items.isEmpty()) visible.add(section);
        }
        adapter.notifyDataSetChanged();
        if (anchorId >= 0) {
            for (int i = 0; i < adapter.getItemCount(); i++) {
                if (adapter.getItemId(i) == anchorId) { manager.scrollToPositionWithOffset(i, offset); break; }
            }
        }
    }

    static List<MusicHomeRepository.Item> quickPlay(List<MusicHomeRepository.Item> recent,
                                                   List<MusicHomeRepository.Item> recommendations) {
        List<MusicHomeRepository.Item> result = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (List<MusicHomeRepository.Item> source : java.util.Arrays.asList(recent, recommendations)) {
            for (MusicHomeRepository.Item item : source) {
                if (item.kind != MusicHomeRepository.Kind.TRACK) continue;
                String key = soundgram.music.wave.TrackSanitizer.generateHash(item.artist, item.title);
                if (seen.add(key)) result.add(item);
                if (result.size() == 6) return result;
            }
        }
        return result;
    }

    private static String text(int resource) {
        return LocaleController.getString(resource);
    }

    private static int title(MusicHomeRepository.Section section) {
        switch (section) {
            case RECENT: return R.string.sg_home_recent;
            case RECOMMENDATIONS: return R.string.sg_home_recommendations;
            case RELEASES: return R.string.sg_home_releases;
            case POPULAR: return R.string.sg_home_popular;
            case ALBUMS: return R.string.sg_home_albums;
            case ARTISTS: return R.string.sg_home_artists;
            case SIMILAR_ARTISTS: return R.string.sg_home_similar_artists;
            case PLAYLISTS: return R.string.sg_home_playlists;
            default: throw new IllegalArgumentException("Unknown home section");
        }
    }

    private TextView label(int size, boolean muted) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        SoundGramDesignTokens.text(view, () -> muted ? SoundGramDesignTokens.COLOR_TEXT_MUTED : SoundGramDesignTokens.COLOR_TEXT);
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private int shelfStart() { return quick.isEmpty() ? 1 : 2; }

    private final class FeedAdapter extends RecyclerListView.SelectionAdapter {
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
        @Override public int getItemCount() { return shelfStart() + visible.size(); }
        @Override public long getItemId(int position) {
            if (position == 0) return 0;
            return position < shelfStart() ? 100 : visible.get(position - shelfStart()).ordinal() + 1;
        }
        @Override public int getItemViewType(int position) { return position == 0 ? 0 : position < shelfStart() ? 2 : 1; }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            if (type == 0) return new RecyclerListView.Holder(header);
            return type == 2 ? new QuickHolder() : new ShelfHolder();
        }
        @Override public void onViewRecycled(RecyclerView.ViewHolder holder) {
            if (holder instanceof ShelfHolder) ((ShelfHolder) holder).savePosition();
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (position >= shelfStart()) ((ShelfHolder) holder).bind(visible.get(position - shelfStart()));
            else if (position > 0) ((QuickHolder) holder).bind();
        }
    }

    private final class QuickHolder extends RecyclerView.ViewHolder {
        final LinearLayout column;
        QuickHolder() {
            super(new LinearLayout(getContext()));
            column = (LinearLayout) itemView;
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(16), AndroidUtilities.dp(20), AndroidUtilities.dp(8));
            column.setLayoutParams(new RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        void bind() {
            column.removeAllViews();
            TextView heading = label(SoundGramDesignTokens.TYPE_SECTION, false);
            heading.setText(text(R.string.sg_home_quick));
            heading.setTypeface(AndroidUtilities.bold());
            ViewCompat.setAccessibilityHeading(heading, true);
            column.addView(heading, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            int columns = SoundGramDesignTokens.homeGridColumns(getContext());
            List<MusicHomeRepository.Item> queue = new ArrayList<>(quick);
            for (int start = 0; start < queue.size(); start += columns) {
                LinearLayout row = new LinearLayout(getContext());
                for (int i = start; i < Math.min(start + columns, queue.size()); i++) {
                    CardHolder card = new CardHolder(1);
                    card.bind(queue.get(i), queue);
                    row.addView(card.itemView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
                }
                column.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
        }
    }

    private final class ShelfHolder extends RecyclerView.ViewHolder {
        final TextView heading, status;
        final RecyclerListView rail;
        final CardAdapter cards = new CardAdapter();
        SectionState bound;

        void savePosition() {
            if (bound == null) return;
            LinearLayoutManager manager = (LinearLayoutManager) rail.getLayoutManager();
            int position = manager.findFirstVisibleItemPosition();
            View first = position < 0 ? null : manager.findViewByPosition(position);
            if (first != null) {
                bound.firstCard = position;
                bound.cardOffset = first.getLeft() - rail.getPaddingLeft();
            }
            bound = null;
        }

        ShelfHolder() {
            super(new LinearLayout(getContext()));
            LinearLayout column = (LinearLayout) itemView;
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(12), 0, AndroidUtilities.dp(8));
            column.setLayoutParams(new RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            heading = label(SoundGramDesignTokens.TYPE_SECTION, false);
            heading.setTypeface(AndroidUtilities.bold());
            heading.setMinHeight(AndroidUtilities.dp(32));
            ViewCompat.setAccessibilityHeading(heading, true);
            column.addView(heading, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            status = label(SoundGramDesignTokens.TYPE_BODY, true);
            status.setPadding(0, AndroidUtilities.dp(8), AndroidUtilities.dp(20), AndroidUtilities.dp(12));
            column.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            rail = new RecyclerListView(getContext());
            rail.setLayoutManager(new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
            rail.setAdapter(cards);
            rail.setItemAnimator(null);
            rail.setClipToPadding(false);
            rail.setPadding(0, 0, AndroidUtilities.dp(12), 0);
            column.addView(rail, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, SoundGramDesignTokens.homeCardHeight()));
        }

        void bind(MusicHomeRepository.Section section) {
            SectionState state = states.get(section);
            savePosition();
            bound = state;
            heading.setText(text(title(section)));
            cards.items = state.items;
            cards.compact = section == MusicHomeRepository.Section.RECENT;
            boolean artists = section == MusicHomeRepository.Section.ARTISTS || section == MusicHomeRepository.Section.SIMILAR_ARTISTS;
            rail.setLayoutParams(LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, cards.compact
                    ? SoundGramDesignTokens.homeTrackHeight() : SoundGramDesignTokens.homeArtworkCardHeight(
                    artists ? SoundGramDesignTokens.HOME_ARTIST_ARTWORK : SoundGramDesignTokens.HOME_ARTWORK)));
            cards.notifyDataSetChanged();
            if (!state.items.isEmpty()) ((LinearLayoutManager) rail.getLayoutManager()).scrollToPositionWithOffset(
                    Math.min(state.items.size() - 1, state.firstCard), state.cardOffset);
            rail.setVisibility(state.items.isEmpty() ? View.GONE : View.VISIBLE);
            status.setVisibility(state.loading || state.failed || state.items.isEmpty() ? View.VISIBLE : View.GONE);
            int message = state.loading ? R.string.sg_home_loading
                    : state.failed ? R.string.sg_home_retry
                    : section == MusicHomeRepository.Section.RECENT ? R.string.sg_home_empty_recent
                    : R.string.sg_home_empty_recommendations;
            status.setText(text(message));
            status.setMinHeight(AndroidUtilities.dp(48));
            SoundGramDesignTokens.background(status, () -> state.failed ? SoundGramDesignTokens.makeHomeCardDrawable() : null);
            status.setFocusable(state.failed);
            status.setOnClickListener(state.failed ? v -> load(section) : null);
        }
    }

    private final class CardAdapter extends RecyclerListView.SelectionAdapter {
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
        boolean compact;
        List<MusicHomeRepository.Item> items = new ArrayList<>();
        @Override public int getItemViewType(int position) { return compact ? 1 : items.get(position).kind == MusicHomeRepository.Kind.ARTIST ? 2 : 0; }
        @Override public int getItemCount() { return items.size(); }
        @Override public CardHolder onCreateViewHolder(ViewGroup parent, int type) { return new CardHolder(type); }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) { ((CardHolder) holder).bind(items.get(position), items); }
    }

    private final class CardHolder extends RecyclerView.ViewHolder {
        final BackupImageView cover;
        final ColorDrawable placeholder = new ColorDrawable(0);
        final TextView title, subtitle;

        CardHolder(int style) {
            super(new LinearLayout(getContext()));
            LinearLayout column = (LinearLayout) itemView;
            boolean compact = style == 1;
            int artwork = compact ? SoundGramDesignTokens.HOME_TRACK_ARTWORK
                    : style == 2 ? SoundGramDesignTokens.HOME_ARTIST_ARTWORK : SoundGramDesignTokens.HOME_ARTWORK;
            column.setOrientation(compact ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_VERTICAL);
            column.setLayoutParams(new RecyclerView.LayoutParams(AndroidUtilities.dp(compact ? 256 : artwork + 24),
                    AndroidUtilities.dp(compact ? SoundGramDesignTokens.homeTrackHeight() : SoundGramDesignTokens.homeArtworkCardHeight(artwork))));
            column.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
            column.setMinimumHeight(AndroidUtilities.dp(SoundGramDesignTokens.homeTrackHeight()));
            column.setFocusable(true);
            SoundGramDesignTokens.background(column, SoundGramDesignTokens::makeHomeCardDrawable);
            cover = new BackupImageView(getContext());
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            SoundGramDesignTokens.refreshWithTheme(cover, () -> {
                placeholder.setColor(SoundGramDesignTokens.getSurface3Color());
                cover.invalidate();
            });
            cover.setRoundRadius(AndroidUtilities.dp(style == 2 ? artwork / 2 : SoundGramDesignTokens.RADIUS_ARTWORK));
            column.addView(cover, LayoutHelper.createLinear(artwork, artwork));
            LinearLayout copy = new LinearLayout(getContext());
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(AndroidUtilities.dp(compact ? 8 : 0), AndroidUtilities.dp(compact ? 0 : 8), 0, 0);
            title = label(SoundGramDesignTokens.TYPE_BODY, false);
            title.setTypeface(AndroidUtilities.bold());
            title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            copy.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            subtitle = label(SoundGramDesignTokens.TYPE_CAPTION, true);
            subtitle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            copy.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            column.addView(copy, compact ? LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f)
                    : LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        void bind(MusicHomeRepository.Item item, List<MusicHomeRepository.Item> section) {
            title.setText(item.title);
            subtitle.setText(item.artist);
            subtitle.setVisibility(TextUtils.isEmpty(item.artist) ? View.GONE : View.VISIBLE);
            cover.setImage(item.cover, "150_150", placeholder);
            int action = item.kind == MusicHomeRepository.Kind.TRACK ? R.string.sg_home_action_track
                    : item.kind == MusicHomeRepository.Kind.ARTIST ? R.string.sg_home_action_artist
                    : item.kind == MusicHomeRepository.Kind.ALBUM ? R.string.sg_home_action_album : R.string.sg_home_action_playlist;
            itemView.setContentDescription(text(action) + ", " + item.title + (TextUtils.isEmpty(item.artist) ? "" : ", " + item.artist));
            itemView.setOnClickListener(v -> {
                if (isCurrentAccount()) listener.onItem(item, section);
            });
        }
    }
}
