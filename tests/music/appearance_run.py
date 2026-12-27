#!/usr/bin/env python3
"""Compile and execute production music appearance logic without Android tools or dependencies."""
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
STUBS = {
'android/content/Context.java': '''package android.content; public class Context {public Resources getResources(){return new Resources();}public static class Resources{public Configuration getConfiguration(){return new Configuration();}}public static class Configuration{public static float fontScale=1;}public static final int MODE_PRIVATE=0;public final SharedPreferences prefs=new SharedPreferences();public SharedPreferences getSharedPreferences(String n,int m){return prefs;}}''',
'android/content/SharedPreferences.java': '''package android.content;
import java.util.*;import java.io.*;
public class SharedPreferences {
 private final Properties values=new Properties();
 private final File file=new File(System.getProperty("velora.appearance.prefs"));
 public SharedPreferences(){if(file.exists())try(var in=new FileInputStream(file)){values.load(in);}catch(IOException e){throw new IllegalStateException(e);}}
 public String getString(String k,String d){return values.getProperty(k,d);}
 public int getInt(String k,int d){return Integer.parseInt(values.getProperty(k,""+d));}
 public boolean getBoolean(String k,boolean d){return Boolean.parseBoolean(values.getProperty(k,""+d));}
 public Editor edit(){return new Editor();}
 public class Editor {
  public Editor putString(String k,String v){values.setProperty(k,v);return this;}
  public Editor putInt(String k,int v){values.setProperty(k,""+v);return this;}
  public Editor putBoolean(String k,boolean v){values.setProperty(k,""+v);return this;}
  public Editor remove(String k){values.remove(k);return this;}
  public void apply(){try(var out=new FileOutputStream(file)){values.store(out,"host preferences");}catch(IOException e){throw new IllegalStateException(e);}}
 }
}''',
'android/graphics/Bitmap.java': 'package android.graphics;public class Bitmap {public int color;public Bitmap(int c){color=c;}public boolean isRecycled(){return false;}}',
'android/graphics/Color.java': 'package android.graphics;public class Color {public static int WHITE=-1,BLACK=0xff000000;public static int red(int c){return c>>16&255;}public static int green(int c){return c>>8&255;}public static int blue(int c){return c&255;}public static int rgb(int r,int g,int b){return 0xff000000|r<<16|g<<8|b;}}',
'android/graphics/Paint.java': 'package android.graphics;public class Paint {}',
'android/graphics/Canvas.java': 'package android.graphics;public class Canvas {}',
'android/graphics/Path.java': 'package android.graphics;public class Path {}',
'android/graphics/RectF.java': 'package android.graphics;public class RectF {}',
'android/graphics/drawable/Drawable.java': 'package android.graphics.drawable;public class Drawable {}',
'android/graphics/drawable/GradientDrawable.java': '''package android.graphics.drawable;public class GradientDrawable extends Drawable {public int color;public enum Orientation{TOP_BOTTOM,LEFT_RIGHT}public GradientDrawable(){}public GradientDrawable(Orientation o,int[] c){}public void setColor(int c){color=c;}public void setCornerRadius(float r){}public void setCornerRadii(float[] r){}public void setStroke(int w,int c){}}''',
'android/view/View.java': '''package android.view;import java.util.*;import android.content.Context;public class View {public static int IMPORTANT_FOR_ACCESSIBILITY_NO=2;public final Context context;public boolean attached;public int backgroundUpdates;public android.graphics.drawable.Drawable background;private final Map<Integer,Object> tags=new HashMap<>();private final List<OnAttachStateChangeListener> listeners=new ArrayList<>();public View(Context c){context=c;}public Context getContext(){return context;}public Object getTag(int k){return tags.get(k);}public void setTag(int k,Object o){tags.put(k,o);}public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){listeners.add(l);}public void attach(){attached=true;for(var l:listeners)l.onViewAttachedToWindow(this);}public void detach(){attached=false;for(var l:listeners)l.onViewDetachedFromWindow(this);}public boolean isAttachedToWindow(){return attached;}public void setBackground(android.graphics.drawable.Drawable d){background=d;backgroundUpdates++;}public void setImportantForAccessibility(int v){}public void setOnClickListener(Click c){}public interface Click{void onClick(View v);}public void setSelected(boolean s){}public void setMinHeight(int h){}public void setPadding(int a,int b,int c,int d){}public interface OnAttachStateChangeListener{void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}}''',
'android/widget/TextView.java': '''package android.widget;import android.content.Context;public class TextView extends android.view.View {public int color;public TextView(Context c){super(c);}public void setText(String s){}public void setTextSize(int n){}public void setTextColor(int c){color=c;}public void setTypeface(Object o){}public void setGravity(int g){}}''',
'android/widget/ImageView.java': 'package android.widget;import android.content.Context;public class ImageView extends android.view.View {public ImageView(Context c){super(c);}}',
'android/widget/LinearLayout.java': '''package android.widget;import android.content.Context;public class LinearLayout extends android.view.View {public static int VERTICAL=1;public LinearLayout(Context c){super(c);}public void setOrientation(int i){}public void setGravity(int g){}public void addView(android.view.View v){}public void addView(android.view.View v,Object p){}}''',
'android/widget/RadioButton.java': 'package android.widget;import android.content.Context;public class RadioButton extends TextView{public RadioButton(Context c){super(c);}public void setChecked(boolean c){}public void setButtonTintList(Object o){}}',
'android/widget/Switch.java': 'package android.widget;import android.content.Context;public class Switch extends TextView {public Switch(Context c){super(c);}public void setChecked(boolean c){}public boolean isChecked(){return false;}public void setThumbTintList(Object o){}public void setTrackTintList(Object o){}}',
'android/content/res/ColorStateList.java': 'package android.content.res;public class ColorStateList {public static ColorStateList valueOf(int i){return new ColorStateList();}}',
'android/view/Gravity.java': 'package android.view;public class Gravity {public static int CENTER_VERTICAL=1;}',
'androidx/core/graphics/ColorUtils.java': 'package androidx.core.graphics;public class ColorUtils{public static double calculateLuminance(int c){return .5;}public static int blendARGB(int a,int b,float f){return soundgram.ui.MusicPalette.blend(a,b,f);}}',
'org/telegram/messenger/ApplicationLoader.java': 'package org.telegram.messenger;public class ApplicationLoader{public static android.content.Context applicationContext=new android.content.Context();}',
'org/telegram/messenger/Utilities.java': 'package org.telegram.messenger;public class Utilities {public static final Utilities themeQueue=new Utilities();public void postRunnable(Runnable r){r.run();}}',
'org/telegram/messenger/AndroidUtilities.java': 'package org.telegram.messenger;public class AndroidUtilities {public static void runOnUIThread(Runnable r){r.run();}public static int samples;public static int dp(float n){return (int)n;}public static Object bold(){return null;}public static Object getTypeface(String s){return null;}public static float computePerceivedBrightness(int c){return .5f;}public static int calcBitmapColor(android.graphics.Bitmap b){samples++;return b.color;}}',
'org/telegram/messenger/LocaleController.java': 'package org.telegram.messenger;public class LocaleController{public static String getString(int i){return "fixture";}}',
'org/telegram/messenger/NotificationCenter.java': '''package org.telegram.messenger;import java.util.*;public class NotificationCenter{public static final int musicAppearanceChanged=1,didSetNewTheme=2;private static final NotificationCenter instance=new NotificationCenter();public static NotificationCenter getGlobalInstance(){return instance;}public final Map<Integer,Set<NotificationCenterDelegate>> observers=new HashMap<>();public interface NotificationCenterDelegate{void didReceivedNotification(int id,int account,Object... args);}public void addObserver(NotificationCenterDelegate d,int id){observers.computeIfAbsent(id,k->new HashSet<>()).add(d);}public void removeObserver(NotificationCenterDelegate d,int id){observers.getOrDefault(id,new HashSet<>()).remove(d);}public void postNotificationName(int id){for(var d:new ArrayList<>(observers.getOrDefault(id,Set.of())))d.didReceivedNotification(id,0);}}''',
'org/telegram/ui/ActionBar/ThemeDescription.java': '''package org.telegram.ui.ActionBar;public class ThemeDescription {public static int FLAG_TEXTCOLOR=1,FLAG_IMAGECOLOR=2;private android.view.View view;public ThemeDescription(android.view.View v,int f,Class[] c,android.graphics.Paint p,android.graphics.drawable.Drawable[] d,Object delegate,int key){view=v;}public void setColor(int c,boolean defaults,boolean save){if(save)throw new AssertionError("Global theme write");if(view instanceof android.widget.TextView)((android.widget.TextView)view).setTextColor(c);}}''',
'org/telegram/ui/ActionBar/BaseFragment.java': 'package org.telegram.ui.ActionBar;public class BaseFragment{public Object getResourceProvider(){return null;}public void showDialog(Object o){}}',
'org/telegram/ui/ActionBar/BottomSheet.java': 'package org.telegram.ui.ActionBar;public class BottomSheet{public void dismiss(){}public static class Builder{public Builder(android.content.Context c){}public Builder setTitle(String s){return this;}public Builder setCustomView(android.view.View v){return this;}public BottomSheet create(){return new BottomSheet();}}}',
'org/telegram/ui/Components/ColorPicker.java': 'package org.telegram.ui.Components;public class ColorPicker extends android.view.View{public interface Delegate{void setColor(int c,int n,boolean now);}public ColorPicker(android.content.Context c,boolean m,Delegate d){super(c);}public void setResourcesProvider(Object p){}public void setType(int a,boolean b,int c,int d,boolean e,int f,boolean g){}public void setColor(int c,int n){}}',
'org/telegram/ui/Components/LayoutHelper.java': 'package org.telegram.ui.Components;public class LayoutHelper{public static final int MATCH_PARENT=-1,WRAP_CONTENT=-2;public static Object createLinear(int a,int b){return null;}public static Object createLinear(int a,int b,float w){return null;}}',
}
production = [SRC / 'soundgram/ui' / (name + '.java') for name in (
    'MusicPalette', 'MusicAppearance', 'SoundGramDesignTokens', 'MusicThemeBinding', 'MusicAppearanceView', 'AuroraWaveView')]
keys = sorted(set(re.findall(r'Theme\.(key_\w+)', '\n'.join(p.read_text() for p in production))))
theme_source = (SRC / 'org/telegram/ui/ActionBar/Theme.java').read_text()
assert all(re.search(r'\b' + key + r'\s*=', theme_source) for key in keys), 'Unknown Telegram theme key'
STUBS['org/telegram/ui/ActionBar/Theme.java'] = '''package org.telegram.ui.ActionBar;public class Theme {
 public static boolean dark=true;public static int background=0xfff7f8fc,surface=0xffffffff;
''' + ''.join(f'public static final int {key}={i};' for i, key in enumerate(keys)) + '''
 public static boolean isCurrentThemeDark(){return dark;}
 public static int getColor(int k){return k==key_windowBackgroundWhite?background:k==key_dialogBackground?surface:0xff626677;}
 public static android.graphics.drawable.Drawable createSelectorDrawable(int c,int n){return new android.graphics.drawable.Drawable();}}
'''
res = ROOT / 'TMessagesProj/src/main/res'
strings = {}
for folder in ('values', 'values-ru', 'values-ru-rRU'):
    strings[folder] = {e.get('name'): e.text for e in ET.parse(res / folder / 'strings_soundgram.xml').getroot()
                       if e.get('name', '').startswith('sg_appearance_')}
assert strings['values'].keys() == strings['values-ru'].keys() == strings['values-ru-rRU'].keys()
assert strings['values-ru'] == strings['values-ru-rRU']
assert all(strings['values'][k] != strings['values-ru'][k] for k in strings['values'])
STUBS['org/telegram/messenger/R.java'] = 'package org.telegram.messenger;public class R {public static class id{public static int velora_music_theme_binding=1;}public static class string{' + ''.join(f'public static final int {key}={i};' for i,key in enumerate(strings['values'])) + '}}'
# Native resources, local IDs, and existing component API contracts.
all_string_keys = {e.get('name') for path in (res / 'values').glob('strings*.xml') for e in ET.parse(path).getroot()}
for path in production:
    assert set(re.findall(r'R.string.(\w+)', path.read_text())) <= all_string_keys
assert ET.parse(res / 'values/ids.xml').find("item[@name='velora_music_theme_binding']") is not None
STUBS['android/content/res/Configuration.java'] = 'package android.content.res;public class Configuration {public static float fontScale=1;public static int screenWidthDp=400;}'
STUBS['android/content/Context.java'] = STUBS['android/content/Context.java'].replace('public static class Configuration{public static float fontScale=1;}', 'public static class Configuration extends android.content.res.Configuration {}')
STUBS['org/telegram/ui/ActionBar/Theme.java'] = STUBS['org/telegram/ui/ActionBar/Theme.java'].replace('public class Theme {', 'public class Theme {public static android.graphics.drawable.Drawable createSimpleSelectorRoundRectDrawable(int radius,int background,int pressed){return new android.graphics.drawable.Drawable();}')
STUBS['android/graphics/Paint.java'] = 'package android.graphics;public class Paint {public static final int ANTI_ALIAS_FLAG=1;public enum Style{STROKE}public enum Cap{ROUND}public int color,alpha;public Paint(int flags){}public void setStyle(Style s){}public void setStrokeCap(Cap c){}public void setStrokeWidth(float w){}public void setColor(int c){color=c;}public void setAlpha(int a){alpha=a;}}'
STUBS['android/graphics/Path.java'] = 'package android.graphics;public class Path {public void reset(){}public void moveTo(float x,float y){}public void cubicTo(float a,float b,float c,float d,float e,float f){}}'
STUBS['android/graphics/Canvas.java'] = 'package android.graphics;public class Canvas {public int draws,lastColor;public void drawPath(Path path,Paint paint){draws++;lastColor=paint.color;}}'
STUBS['android/view/View.java'] = STUBS['android/view/View.java'].replace('public Context getContext()', 'public int invalidations;public void invalidate(){invalidations++;}protected void onDraw(android.graphics.Canvas c){}public int getWidth(){return 320;}public int getHeight(){return 72;}public Context getContext()')
picker_source = (SRC / 'org/telegram/ui/Components/ColorPicker.java').read_text()
assert 'public ColorPicker(Context context, boolean hasMenu, ColorPickerDelegate colorPickerDelegate)' in picker_source
assert 'public void setColor(int color, int num)' in picker_source
assert 'public void setType(int resetType, boolean hasChanges, int maxColorsCount, int newColorsCount, boolean myMessages, int angle, boolean animated)' in picker_source
assert all('MediaController' not in path.read_text() and 'recreate(' not in path.read_text() for path in production)
with tempfile.TemporaryDirectory(prefix='velora-appearance-') as directory:
    work = Path(directory)
    for name, body in STUBS.items():
        target = work / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(body)
    subprocess.run(['javac', '--release', '17', '-d', str(work), *map(str, work.rglob('*.java')),
                    *map(str, production), str(ROOT / 'tests/music/MusicAppearanceTest.java')], check=True)
    subprocess.run(['java', f'-Dvelora.appearance.prefs={work / "appearance.properties"}', '-cp', str(work), 'soundgram.ui.MusicAppearanceTest'], check=True)
    subprocess.run(['java', f'-Dvelora.appearance.prefs={work / "appearance.properties"}', '-cp', str(work), 'soundgram.ui.MusicAppearanceTest', 'restore'], check=True)
print('Appearance production host compilation, palette/persistence/lifecycle and RU/EN: PASS')
