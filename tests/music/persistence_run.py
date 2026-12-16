#!/usr/bin/env python3
"""D04 JVM persistence checks. No Android build, hardware audio effects or provider requests."""
import ast
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
# Load Wave's existing API doubles and extracted UI handlers, stopping before any runner executes.
wave_path = ROOT / 'tests/music/wave_run.py'
nodes = []
for node in ast.parse(wave_path.read_text()).body:
    if isinstance(node, ast.With):
        break
    nodes.append(node)
namespace = {'__file__': str(wave_path)}
exec(compile(ast.Module(body=nodes, type_ignores=[]), str(wave_path), 'exec'), namespace)
STUBS = namespace['STUBS']
STUBS.pop('soundgram/music/HistoryMediaHarness.java')
STUBS.pop('soundgram/music/wave/WaveHistoryDao.java')
STUBS['org/telegram/messenger/MessageObject.java'] = STUBS['org/telegram/messenger/MessageObject.java'].replace(' public boolean isMusic()', ' public boolean isVoice(){return false;}public boolean isRoundVideo(){return false;}public boolean isMusic()')
STUBS['android/content/Context.java'] = '''package android.content;public class Context {
 public static final int MODE_PRIVATE=0;private final java.util.Map<String,SharedPreferences> files=new java.util.HashMap<>();
 public SharedPreferences getSharedPreferences(String name,int mode){return files.computeIfAbsent(name,SharedPreferences::new);}
}'''
STUBS['org/telegram/messenger/ApplicationLoader.java'] = 'package org.telegram.messenger;public class ApplicationLoader {public static android.content.Context applicationContext=new android.content.Context();}'
STUBS['org/telegram/messenger/LocaleController.java'] = 'package org.telegram.messenger;public class LocaleController {public static String getString(int id){return "fixture";}}'
import re
fx = (SRC / 'soundgram/music/SoundGramAudioFX.java').read_text()
STUBS['org/telegram/messenger/R.java'] = 'package org.telegram.messenger;public class R {public static class string {' + ''.join('public static int '+key+';' for key in sorted(set(re.findall(r'R.string.(\w+)', fx)))) + '}}'
STUBS['org/telegram/messenger/MediaController.java'] = STUBS['org/telegram/messenger/MediaController.java'][:-1] + '''
 public int getAudioSessionId(){return 0;}public int params;public void applyMusicPlaybackParams(float speed,float pitch){params++;}
}'''
STUBS['android/os/Build.java'] = 'package android.os;public class Build {public static class VERSION {public static final int SDK_INT=36;}}'
common = 'public void release(){}public void setEnabled(boolean enabled){}'
STUBS['android/media/audiofx/Equalizer.java'] = '''package android.media.audiofx;public class Equalizer {
 public static int instances;public Equalizer(int priority,int session){instances++;}
 public short getNumberOfBands(){return 5;}public short getBandLevel(short b){return 0;}
 public void setBandLevel(short b,short l){}public int getCenterFreq(short b){return 1000;}
''' + common + '}'
for kind in ['BassBoost', 'Virtualizer']:
    STUBS['android/media/audiofx/'+kind+'.java'] = 'package android.media.audiofx;public class '+kind+' {public '+kind+'(int priority,int session){}public boolean getStrengthSupported(){return true;}public void setStrength(short value){}'+common+'}'
STUBS['android/media/audiofx/PresetReverb.java'] = '''package android.media.audiofx;public class PresetReverb {
 public static final short PRESET_NONE=0,PRESET_SMALLROOM=1,PRESET_MEDIUMROOM=2,PRESET_LARGEROOM=3,PRESET_MEDIUMHALL=4,PRESET_LARGEHALL=5,PRESET_PLATE=6;
 public PresetReverb(int priority,int session){}public void setPreset(short preset){}public int getId(){return 1;}
''' + common + '}'
STUBS['android/media/audiofx/LoudnessEnhancer.java'] = 'package android.media.audiofx;public class LoudnessEnhancer {public LoudnessEnhancer(int session){}public void setTargetGain(int value){}'+common+'}'

jar = ROOT / '.local-build/test-libs/json-20240303.jar'
jar.parent.mkdir(parents=True, exist_ok=True)
if not jar.exists():
    jar.write_bytes(urllib.request.urlopen('https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar', timeout=30).read())
assert hashlib.sha256(jar.read_bytes()).hexdigest() == '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'
with tempfile.TemporaryDirectory(prefix='velora-persistence-') as directory:
    work = Path(directory)
    for name, source in STUBS.items():
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
    classes = work / 'classes'
    subprocess.run(['javac', '--release', '17', '-cp', str(jar), '-d', str(classes),
                    *map(str, work.rglob('*.java')), str(SRC / 'soundgram/music/SmartRadioEngine.java'), str(SRC / 'soundgram/music/wave/WaveRecommendationMode.java'), str(SRC / 'soundgram/music/WavePlayback.java'),
                    str(SRC / 'soundgram/music/SoundGramAudioFX.java'),
                    str(ROOT / 'tests/music/WaveSessionTest.java'), str(ROOT / 'tests/music/WavePersistenceTest.java')], check=True)
    command = ['java', '-Dvelora.preferences.dir='+str(work / 'preferences'), '-cp', str(classes)+os.pathsep+str(jar),
               'soundgram.music.WavePersistenceTest']
    for mode in ['write', 'restore', 'restart-failed-preparation', 'verify-latest', 'verify-reset']:
        subprocess.run(command+[mode], check=True, timeout=20)
print('Wave/EQ production persistence, separate JVM restore and lifecycle: PASS')

for directory in ('values', 'values-ru', 'values-ru-rRU'):
    strings = ET.parse(SRC.parent / 'res' / directory / 'strings_soundgram.xml').getroot()
    entries = strings.findall("string[@name='sg_wave_save_failed']")
    assert len(entries) == 1 and entries[0].text.strip(), directory
print('Wave save failure EN/RU/ru-RU resources: PASS')
