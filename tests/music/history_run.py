#!/usr/bin/env python3
"""Real playback tracker + DAO, using host JVM and Python stdlib SQLite. No downloads/SDK."""
from pathlib import Path
import sqlite3
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
STUBS = {
'android/content/Context.java': 'package android.content;public class Context {}',
'org/telegram/messenger/ApplicationLoader.java': 'package org.telegram.messenger;public class ApplicationLoader {public static android.content.Context applicationContext=new android.content.Context();}',
'org/telegram/messenger/FileLog.java': 'package org.telegram.messenger;public class FileLog {public static void e(String s){throw new AssertionError(s);}}',
'android/content/ContentValues.java': '''package android.content;
public class ContentValues extends java.util.LinkedHashMap<String,Object> {
 public void put(String k,String v){super.put(k,v);}public void put(String k,Long v){super.put(k,v);}
}''',
'android/database/Cursor.java': '''package android.database;
public class Cursor implements AutoCloseable {
 private final java.util.List<String[]> rows;private int index=-1;
 public Cursor(java.util.List<String[]> rows){this.rows=rows;}
 public boolean moveToFirst(){index=0;return !rows.isEmpty();}public boolean moveToNext(){return ++index<rows.size();}
 public String getString(int i){return rows.get(index)[i];}public long getLong(int i){return Long.parseLong(getString(i));}
 public void close(){}
}''',
'android/database/sqlite/SQLiteOpenHelper.java': '''package android.database.sqlite;
import android.content.Context;
public abstract class SQLiteOpenHelper implements AutoCloseable {
 private SQLiteDatabase db;private final int version;
 public SQLiteOpenHelper(Context c,String name,Object factory,int v){version=v;}
 public synchronized SQLiteDatabase getWritableDatabase(){
  if(db==null){db=new SQLiteDatabase();int old=db.version();db.beginTransaction();try {
   if(old==0)onCreate(db);else if(old<version)onUpgrade(db,old,version);
   db.execSQL("PRAGMA user_version="+version);db.setTransactionSuccessful();
  }finally{db.endTransaction();}}return db;
 }
 public SQLiteDatabase getReadableDatabase(){return getWritableDatabase();}
 public abstract void onCreate(SQLiteDatabase db);public abstract void onUpgrade(SQLiteDatabase db,int old,int next);
 public void close(){if(db!=null){db.close();db=null;}}
}''',
'android/database/sqlite/SQLiteDatabase.java': '''package android.database.sqlite;
import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;
import android.content.ContentValues;import android.database.Cursor;
public class SQLiteDatabase {
 private final Process process;private final BufferedReader reader;private final PrintWriter writer;private boolean successful;
 public SQLiteDatabase(){try{
  process=new ProcessBuilder("python3",System.getProperty("wave.bridge"),System.getProperty("wave.db")).redirectError(ProcessBuilder.Redirect.INHERIT).start();
  reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8));
  writer=new PrintWriter(new OutputStreamWriter(process.getOutputStream(),StandardCharsets.UTF_8),true);
 }catch(IOException e){throw new RuntimeException(e);}}
 private static String encode(Object s){return s==null?"-":Base64.getEncoder().encodeToString(s.toString().getBytes(StandardCharsets.UTF_8));}
 private static String decode(String s){return s.equals("-")?null:new String(Base64.getDecoder().decode(s),StandardCharsets.UTF_8);}
 private static class Result {int affected;List<String[]> rows=new ArrayList<>();}
 private synchronized Result execute(String sql,Object... params){try{
  StringBuilder line=new StringBuilder(encode(sql));for(Object p:params)line.append('\\t').append(encode(p));writer.println(line);
  String reply=reader.readLine();if(reply==null)throw new IOException("SQLite bridge closed");String[] header=reply.split("\\t");
  if(header[0].equals("ERR"))throw new IllegalStateException(decode(header[1]));
  Result result=new Result();result.affected=Integer.parseInt(header[1]);int count=Integer.parseInt(header[2]);
  for(int i=0;i<count;i++){String[] row=reader.readLine().split("\\t",-1);for(int j=0;j<row.length;j++)row[j]=decode(row[j]);result.rows.add(row);}
  return result;
 }catch(IOException e){throw new RuntimeException(e);}}
 public int version(){return Integer.parseInt(execute("PRAGMA user_version").rows.get(0)[0]);}
 public void execSQL(String sql){execute(sql);}public void beginTransaction(){successful=false;execute("BEGIN");}
 public void setTransactionSuccessful(){successful=true;}public void endTransaction(){execute(successful?"COMMIT":"ROLLBACK");}
 public Cursor query(String table,String[] cols,String where,String[] args,String group,String having,String order,String limit){
  String sql="SELECT "+String.join(",",cols)+" FROM "+table+(where==null?"":" WHERE "+where)+(order==null?"":" ORDER BY "+order)+(limit==null?"":" LIMIT "+limit);
  return new Cursor(execute(sql,args==null?new Object[0]:(Object[])args).rows);
 }
 public int update(String table,ContentValues values,String where,String[] args){
  List<String> assignments=new ArrayList<>();List<Object> params=new ArrayList<>();
  values.forEach((k,v)->{assignments.add(k+"=?");params.add(v);});Collections.addAll(params,args);
  return execute("UPDATE "+table+" SET "+String.join(",",assignments)+" WHERE "+where,params.toArray()).affected;
 }
 public long insertOrThrow(String table,String nullColumn,ContentValues values){
  List<String> slots=new ArrayList<>();for(String k:values.keySet())slots.add("?");
  execute("INSERT INTO "+table+" ("+String.join(",",values.keySet())+") VALUES ("+String.join(",",slots)+")",values.values().toArray());return 1;
 }
 public void close(){writer.println("CLOSE");try{if(!process.waitFor(3,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("SQLite bridge stuck");}catch(InterruptedException e){throw new AssertionError(e);}}
}''',
}

STUBS['soundgram/music/wave/InnerTubeClient.java'] = """package soundgram.music.wave;public class InnerTubeClient {
 public static class RawTrack {public String artist,title;public RawTrack(String v,String t,String a,int d){artist=a;title=t;}}
}"""

# Check the actual integration locations, in addition to executing tracker/DAO below.
media = (SRC / 'org/telegram/messenger/MediaController.java').read_text()
queue = (SRC / 'soundgram/music/wave/WaveQueueManager.java').read_text()
assert 'markAsPlayed' not in queue
assert 'sessionPreparedKeys' in queue
assert 'historyDb.readHistory(historyAccountId, WavePreferences.HISTORY_LIMIT)' in queue
assert 'recentRecommendations(historyAccountId), waveMode != MODE_ALBUM && waveMode != MODE_ARTIST' in queue
assert 'SmartRadioEngine.reportTrackPlayed(messageObject);' not in media
assert 'playingMessageObject.audioProgressSec * 1000' not in media
assert 'Utilities.globalQueue.postRunnable(() -> soundgram.music.wave.WaveHistoryDao.getInstance().recordPlayback(snapshot))' in media
assert 'player.getPlaybackState() == ExoPlayer.STATE_READY' in media
assert '&& !CastSync.isActive()' in media
for reason in ('natural', 'skip', 'error', 'queue_changed', 'replaced', 'crossfade', 'stopped'):
    assert f'"{reason}"' in media
for signature in ('public boolean seekToProgress(', 'public boolean seekToProgressMs(',
                  'public boolean pauseMessage(MessageObject messageObject, boolean smoothFade)'):
    start = media.index(signature)
    assert media.index('suspendMusicHistory();', start) < media.index('        try {', start)

with tempfile.TemporaryDirectory(prefix='velora-history-') as temp:
    base = Path(temp)
    db_path = base / 'soundgram_wave_history.db'
    # An installed v1 database and data unrelated to our table must survive upgrade.
    with sqlite3.connect(db_path) as db:
        db.executescript("""CREATE TABLE wave_history(track_hash TEXT PRIMARY KEY, played_at INTEGER NOT NULL);
            INSERT INTO wave_history VALUES ('legacy-candidate', 123456);
            CREATE TABLE user_fixture(value TEXT); INSERT INTO user_fixture VALUES ('keep');
            PRAGMA user_version=1;""")
    for name, source in STUBS.items():
        target = base / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(source)
    sources = list(base.rglob('*.java')) + [SRC / 'soundgram/music/wave/MusicPlaybackTracker.java',
        SRC / 'soundgram/music/wave/WaveHistoryDao.java', SRC / 'soundgram/music/wave/WavePreferences.java', SRC / 'soundgram/music/wave/WaveRecommendationMode.java',
        SRC / 'soundgram/music/wave/TrackSanitizer.java', ROOT / 'tests/music/MusicPlaybackHistoryTest.java', ROOT / 'tests/music/WavePreferencesTest.java']
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(base / 'classes'), *map(str, sources)], check=True)
    command = ['java', f'-Dwave.bridge={ROOT / "tests/music/sqlite_bridge.py"}', f'-Dwave.db={db_path}',
               '-cp', str(base / 'classes'), 'soundgram.music.MusicPlaybackHistoryTest']
    subprocess.run(command, check=True, timeout=30)
    # A separate JVM really reopens persisted history, not a static/in-memory cache.
    subprocess.run(command + ['restore'], check=True, timeout=30)
    with sqlite3.connect(db_path) as db:
        assert db.execute('PRAGMA user_version').fetchone()[0] == 2
        assert db.execute('SELECT * FROM wave_history').fetchall() == [('legacy-candidate', 123456)]
        assert db.execute('SELECT * FROM user_fixture').fetchall() == [('keep',)]
        assert db.execute('SELECT COUNT(*) FROM music_playback WHERE account_id=303').fetchone()[0] == 0
    preference_command = command[:-1] + ['soundgram.music.WavePreferencesTest']
    subprocess.run(preference_command, check=True, timeout=30)
    subprocess.run(preference_command + ['restore'], check=True, timeout=30)
    # Fresh installs and migration share the same production schema creation method.
    fresh_path = base / 'fresh.db'
    fresh_command = [arg if not arg.startswith('-Dwave.db=') else f'-Dwave.db={fresh_path}' for arg in command]
    subprocess.run(fresh_command + ['fresh'], check=True, timeout=30)
print('History migration, real SQLite persistence/reopen, fresh install and MediaController wiring: PASS')
subprocess.run(['java', str(ROOT / 'tests/music/WaveSyntaxCheck.java'), *[str(SRC / name) for name in (
    'soundgram/music/SmartRadioEngine.java', 'soundgram/music/wave/WaveQueueManager.java',
    'soundgram/music/wave/MusicPlaybackTracker.java', 'soundgram/music/wave/WaveHistoryDao.java',
    'org/telegram/messenger/MediaController.java')]], check=True)
