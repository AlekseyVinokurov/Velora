#!/usr/bin/env python3
"""D09 production Wave startup with delayed local providers; no Android build or network."""
import ast
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
fixture = ROOT / 'tests/music/wave_run.py'
nodes = []
blocks = 0
for node in ast.parse(fixture.read_text()).body:
    if isinstance(node, ast.With):
        blocks += 1
        if blocks == 2:
            break
        continue
    if isinstance(node, ast.Expr) and isinstance(node.value, ast.Call) and isinstance(node.value.func, ast.Name) and node.value.func.id == 'print':
        continue
    nodes.append(node)
namespace = {'__file__': str(fixture)}
exec(compile(ast.Module(body=nodes, type_ignores=[]), str(fixture), 'exec'), namespace)
stubs = namespace['STUBS']
stubs['soundgram/music/wave/SeedSelector.java'] = stubs['soundgram/music/wave/SeedSelector.java'].replace('getDeezerGenreQuery(String g){return "";', 'getDeezerGenreQuery(String g){return "fixture";')
stubs['soundgram/music/MusicWebSearcher.java'] = stubs['soundgram/music/MusicWebSearcher.java'].replace('public class MusicWebSearcher {', '''public class MusicWebSearcher {
 public static java.util.concurrent.atomic.AtomicInteger slowCalls=new java.util.concurrent.atomic.AtomicInteger();
 public static volatile java.util.concurrent.CountDownLatch entered,release;
''').replace('getGenreTracksSync(String q){return new ArrayList<>();}', '''getGenreTracksSync(String q){slowCalls.incrementAndGet();
 try {if(entered!=null){entered.countDown();release.await();}else Thread.sleep(500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
 return new ArrayList<>();}''')
stubs['soundgram/music/wave/InnerTubeClient.java'] = stubs['soundgram/music/wave/InnerTubeClient.java'].replace('fetchRadioBatch(String s,String t,AtomicBoolean c){return new NextResult();}', '''fetchRadioBatch(String s,String t,AtomicBoolean c){
 try {if(s==null && t!=null){Thread.sleep(10000);return new NextResult();}if("slow".equals(s))Thread.sleep(150);if("mobile".equals(s))Thread.sleep(2100);}catch(InterruptedException e){Thread.currentThread().interrupt();}
 NextResult result=new NextResult();result.continuationToken="token-"+s;
 result.tracks.add(new RawTrack(s,"Fixture track "+s,"Fixture artist",180,"https://fixture.invalid/audio/"+s,""));return result;}''')
with tempfile.TemporaryDirectory(prefix='velora-d09-') as directory:
    work = Path(directory)
    for name, body in stubs.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
    production = [SRC / 'soundgram/music' / name for name in ('SmartRadioEngine.java', 'wave/WaveRecommendationMode.java', 'wave/MusicPlaybackTracker.java', 'wave/WavePreferences.java', 'wave/TrackSanitizer.java')]
    baseline = work / 'baseline/soundgram/music/wave/WaveQueueManager.java'
    baseline.parent.mkdir(parents=True)
    baseline.write_text(subprocess.check_output(['git', 'show', '4961f33eb:TMessagesProj/src/main/java/soundgram/music/wave/WaveQueueManager.java'], cwd=ROOT, text=True))
    sources = [str(path) for path in work.rglob('*.java') if path != baseline]
    for stage, manager in [('baseline', baseline), ('fixed', SRC / 'soundgram/music/wave/WaveQueueManager.java')]:
        classes = work / stage / 'classes'
        subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(classes), *sources, *map(str, production), str(manager), str(ROOT / 'tests/music/WaveStartupPerformanceTest.java')], check=True)
        subprocess.run(['java', '-cp', str(classes), 'soundgram.music.WaveStartupPerformanceTest', stage], check=True, timeout=20)
