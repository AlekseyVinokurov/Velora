package soundgram.music;

import android.net.Uri;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Observes the existing HTTP source without changing headers, routing, retries or byte ranges. */
public final class MusicPlaybackDataSource implements DataSource {
    private final DataSource upstream;
    private final MusicDiagnostics.Playback playback;
    public MusicPlaybackDataSource(DataSource upstream, MusicDiagnostics.Playback playback) {
        this.upstream = upstream; this.playback = playback;
    }
    public static MusicDiagnostics.Provider provider(String reference) {
        try { return MusicNetworkState.provider(java.net.URI.create(reference).getHost()); }
        catch (RuntimeException error) { return MusicDiagnostics.Provider.OTHER; }
    }
    public static DataSource.Factory factory(DataSource.Factory upstream, MusicDiagnostics.Playback playback) {
        return playback == null ? upstream : () -> new MusicPlaybackDataSource(upstream.createDataSource(), playback);
    }
    @Override public void addTransferListener(TransferListener listener) { upstream.addTransferListener(listener); }
    @Override public long open(DataSpec spec) throws IOException {
        playback.connecting();
        try { long length = upstream.open(spec); playback.connected(); return length; }
        catch (IOException error) { playback.failure(error); throw error; }
    }
    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        try { int count = upstream.read(buffer, offset, length); playback.bytes(count); return count; }
        catch (IOException error) { playback.failure(error); throw error; }
    }
    @Override public Uri getUri() { return upstream.getUri(); }
    @Override public Map<String,List<String>> getResponseHeaders() { return upstream.getResponseHeaders(); }
    @Override public void close() throws IOException { upstream.close(); }
}
