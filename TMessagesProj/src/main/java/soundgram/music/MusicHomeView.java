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

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.Theme;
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
        int requestId;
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
        adapter.setHasStableIds(true);
        list.setAdapter(adapter);
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    public void setBottomInset(int pixels) {
        list.setPadding(0, 0, 0, pixels);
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
        visible.clear();
        for (MusicHomeRepository.Section section : MusicHomeRepository.Section.values()) {
            SectionState state = states.get(section);
            if (state.loading || state.failed || !state.items.isEmpty()
                    || section == MusicHomeRepository.Section.RECENT
                    || section == MusicHomeRepository.Section.RECOMMENDATIONS) visible.add(section);
        }
        adapter.notifyDataSetChanged();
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

    private final class FeedAdapter extends RecyclerListView.SelectionAdapter {
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
        @Override public int getItemCount() { return 1 + visible.size(); }
        @Override public long getItemId(int position) { return position == 0 ? 0 : visible.get(position - 1).ordinal() + 1; }
        @Override public int getItemViewType(int position) { return position == 0 ? 0 : 1; }

        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            if (type == 0) return new RecyclerListView.Holder(header);
            return new ShelfHolder();
        }

        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (position > 0) ((ShelfHolder) holder).bind(visible.get(position - 1));
        }
    }

    private final class ShelfHolder extends RecyclerView.ViewHolder {
        final TextView heading, status;
        final RecyclerListView rail;
        final CardAdapter cards = new CardAdapter();

        ShelfHolder() {
            super(new LinearLayout(getContext()));
            LinearLayout column = (LinearLayout) itemView;
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(12), 0, AndroidUtilities.dp(8));
            column.setLayoutParams(new RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            heading = label(SoundGramDesignTokens.TYPE_SECTION, false);
            heading.setTypeface(AndroidUtilities.bold());
            heading.setMinHeight(AndroidUtilities.dp(32));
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
            heading.setText(text(title(section)));
            cards.items = state.items;
            cards.notifyDataSetChanged();
            rail.setVisibility(state.items.isEmpty() ? View.GONE : View.VISIBLE);
            status.setVisibility(state.loading || state.failed || state.items.isEmpty() ? View.VISIBLE : View.GONE);
            int message = state.loading ? R.string.sg_home_loading
                    : state.failed ? R.string.sg_home_retry
                    : section == MusicHomeRepository.Section.RECENT ? R.string.sg_home_empty_recent
                    : R.string.sg_home_empty_recommendations;
            status.setText(text(message));
            status.setOnClickListener(state.failed ? v -> load(section) : null);
        }
    }

    private final class CardAdapter extends RecyclerListView.SelectionAdapter {
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
        List<MusicHomeRepository.Item> items = new ArrayList<>();
        @Override public int getItemCount() { return items.size(); }
        @Override public CardHolder onCreateViewHolder(ViewGroup parent, int type) { return new CardHolder(); }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) { ((CardHolder) holder).bind(items.get(position), new ArrayList<>(items)); }
    }

    private final class CardHolder extends RecyclerView.ViewHolder {
        final BackupImageView cover;
        final ColorDrawable placeholder = new ColorDrawable(0);
        final TextView title, subtitle;

        CardHolder() {
            super(new LinearLayout(getContext()));
            LinearLayout column = (LinearLayout) itemView;
            column.setOrientation(LinearLayout.VERTICAL);
            column.setLayoutParams(new RecyclerView.LayoutParams(AndroidUtilities.dp(144), AndroidUtilities.dp(SoundGramDesignTokens.homeCardHeight())));
            column.setPadding(0, AndroidUtilities.dp(6), AndroidUtilities.dp(12), 0);
            cover = new BackupImageView(getContext());
            SoundGramDesignTokens.refreshWithTheme(cover, () -> {
                placeholder.setColor(SoundGramDesignTokens.getSurface3Color());
                cover.invalidate();
            });
            cover.setRoundRadius(AndroidUtilities.dp(SoundGramDesignTokens.RADIUS_ARTWORK));
            column.addView(cover, LayoutHelper.createLinear(120, 120));
            title = label(SoundGramDesignTokens.TYPE_BODY, false);
            title.setSingleLine(true);
            title.setMinHeight(AndroidUtilities.dp(24));
            column.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            subtitle = label(SoundGramDesignTokens.TYPE_CAPTION, true);
            subtitle.setSingleLine(true);
            subtitle.setMinHeight(AndroidUtilities.dp(20));
            column.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        void bind(MusicHomeRepository.Item item, List<MusicHomeRepository.Item> section) {
            title.setText(item.title);
            subtitle.setText(item.artist);
            cover.setImage(item.cover, "150_150", placeholder);
            itemView.setContentDescription(item.title + (TextUtils.isEmpty(item.artist) ? "" : ", " + item.artist));
            itemView.setOnClickListener(v -> {
                if (isCurrentAccount()) listener.onItem(item, section);
            });
        }
    }
}
