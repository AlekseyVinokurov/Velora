package soundgram.music.lyrics;

import soundgram.music.MusicNetworkHelper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Existing routing and platform TLS verification. No redirects, identifiers, cookies or authentication. */
public final class LyricsHttp implements LyricsRepository.Transport {
    private static final String PROJECT="Velora/0.1.8 (https://github.com/AlekseyVinokurov/Velora";
    @Override public LyricsRepository.Response get(String address,LyricsRepository.Request request) throws Exception {
        URL url=new URL(address);
        if(!url.getProtocol().equals("https") || !(url.getHost().equals("lrc.red") || url.getHost().equals("lrclib.net"))
                || url.getPort()!=-1 || url.getUserInfo()!=null)throw new IOException("Invalid lyrics endpoint");
        HttpURLConnection connection=MusicNetworkHelper.openConnection(url);
        try {
            request.connection(connection);
            connection.setConnectTimeout(3000);connection.setReadTimeout(3000);
            connection.setUseCaches(false);connection.setAllowUserInteraction(false);connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent",PROJECT+(url.getHost().equals("lrc.red")?"; agat.terr@gmail.com)":")"));
            connection.setRequestProperty("Accept",url.getPath().endsWith(".ttml")?"application/ttml+xml":"application/json");
            connection.setRequestProperty("Cookie","");connection.setRequestProperty("Cookie2","");
            int status=connection.getResponseCode();request.check();String body="";
            if(status==200) {
                String type=connection.getContentType();
                if(type==null || !(type.contains("application/json") || type.contains("xml")))throw new IOException("Unexpected lyrics content type");
                if(connection.getContentLength()>LyricsParser.MAX_CHARS)throw new IOException("Lyrics response too large");
                try(InputStream stream=connection.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                    byte[] buffer=new byte[4096];int count;
                    while((count=stream.read(buffer))!=-1) {request.check();if(bytes.size()+count>LyricsParser.MAX_CHARS)throw new IOException("Lyrics response too large");bytes.write(buffer,0,count);}
                    body=bytes.toString("UTF-8");
                }
            }
            return new LyricsRepository.Response(status,body,connection.getHeaderField("Cache-Control"),connection.getHeaderField("Retry-After"));
        } finally {connection.disconnect();}
    }
}
