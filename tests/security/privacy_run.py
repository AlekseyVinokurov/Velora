#!/usr/bin/env python3
"""SEC01 host checks. No Android build, SDK initialization or external network traffic."""
from pathlib import Path
import ast
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / 'TMessagesProj/src/main'
JAVA = MAIN / 'java'
STUBS = {
    'android/content/Context.java': '''package android.content;
        public class Context {
            public static final int MODE_PRIVATE = 0;
            private final java.util.Map<String, SharedPreferences> preferences = new java.util.HashMap<>();
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return preferences.computeIfAbsent(name, ignored -> new SharedPreferences());
            }
        }''',
    'android/content/SharedPreferences.java': '''package android.content;
        public class SharedPreferences {
            public final java.util.Map<String, Object> values = new java.util.HashMap<>();
            public boolean commitSucceeds = true;
            public Editor edit() { return new Editor(); }
            public class Editor {
                public Editor clear() { return this; }
                public boolean commit() { if (commitSucceeds) values.clear(); return commitSucceeds; }
            }
        }''',
    'org/telegram/messenger/ApplicationLoader.java': '''package org.telegram.messenger;
        public class ApplicationLoader {
            public static java.io.File files;
            public static java.io.File getFilesDirFixed() { return files; }
        }''',
    'org/telegram/messenger/voip/Instance.java': '''package org.telegram.messenger.voip;
        public class Instance { public static class FinalState { public String debugLog; } }''',
    'org/telegram/messenger/FileLog.java': '''package org.telegram.messenger;
        public class FileLog {
            public static int errors;
            public static void e(String message) { errors++; }
            public static void e(String message, Throwable error) { errors++; }
        }''',
}


def check_push_registration():
    source = (JAVA / 'org/telegram/messenger/PushListenerController.java').read_text()
    start = source.index('    public static void sendRegistrationToServer(')
    end = source.index('    public static void processRemoteMessage(', start)
    # Compile the production entry point against recorders. No telemetry RPC types are provided.
    fixture = """public class PushRegistrationFixture {
        @interface PushType {}
        static class Queue { void postRunnable(Runnable task) { task.run(); } }
        static class Utilities { static Queue stageQueue = new Queue(); }
        static class AndroidUtilities { static void runOnUIThread(Runnable task) { task.run(); } }
        static class SharedConfig { static String pushStringStatus = "local", pushString; static int pushType; }
        static class ConnectionsManager {
            static int calls; static String token;
            static void setRegId(String value, int type, String status) { calls++; token = value; }
        }
        static class UserConfig {
            static final int MAX_ACCOUNT_COUNT = 3;
            static UserConfig[] accounts = {new UserConfig(10), new UserConfig(0), new UserConfig(20)};
            final long uid; boolean registeredForPush = true; int saves;
            UserConfig(long value) { uid = value; }
            static UserConfig getInstance(int index) { return accounts[index]; }
            long getClientUserId() { return uid; }
            void saveConfig(boolean ignored) { saves++; }
        }
        static class MessagesController {
            static MessagesController[] accounts = {new MessagesController(), new MessagesController(), new MessagesController()};
            String token; int type, calls;
            static MessagesController getInstance(int index) { return accounts[index]; }
            void registerForPush(int value, String text) { calls++; type = value; token = text; }
        }
    """ + source[start:end] + """
        static void check(boolean value) { if (!value) throw new AssertionError("Push registration changed"); }
        public static void main(String[] args) {
            sendRegistrationToServer(2, "fixture-token");
            check(ConnectionsManager.calls == 1 && "fixture-token".equals(ConnectionsManager.token));
            check("fixture-token".equals(SharedConfig.pushString) && SharedConfig.pushType == 2);
            for (int account = 0; account < 3; account++) {
                check(!UserConfig.accounts[account].registeredForPush && UserConfig.accounts[account].saves == 1);
                check(MessagesController.accounts[account].calls == (account == 1 ? 0 : 1));
            }
            check(MessagesController.accounts[0].type == 2 && "fixture-token".equals(MessagesController.accounts[2].token));
            sendRegistrationToServer(2, null);
            check(ConnectionsManager.calls == 2 && ConnectionsManager.token == null);
            check(MessagesController.accounts[0].calls == 1 && MessagesController.accounts[2].calls == 1);
            check("fixture-token".equals(SharedConfig.pushString));
            sendRegistrationToServer(3, "replacement");
            check(MessagesController.accounts[0].calls == 2 && MessagesController.accounts[2].type == 3);
            check("replacement".equals(MessagesController.accounts[2].token));
            System.out.println("PASS: 14 push registration checks (production method, host doubles)");
        }
    }
    """
    with tempfile.TemporaryDirectory(prefix='push-privacy-', dir=ROOT / '.local-build') as directory:
        temporary = Path(directory)
        path = temporary / 'PushRegistrationFixture.java'
        path.write_text(fixture)
        subprocess.run(['javac', '--release', '17', '-d', str(temporary), str(path)], check=True)
        subprocess.run(['java', '-cp', str(temporary), 'PushRegistrationFixture'], check=True)


def main():
    work = ROOT / '.local-build'
    work.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='privacy-test-', dir=work) as directory:
        temporary = Path(directory)
        for name, source in STUBS.items():
            path = temporary / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(source)
        classes = temporary / 'classes'
        subprocess.run(['javac', '--release', '17', '-d', str(classes),
                        *map(str, temporary.rglob('*.java')),
                        str(JAVA / 'app/nimarkogram/messenger/InheritedPrivacyCleanup.java'),
                        str(JAVA / 'org/telegram/messenger/voip/VoIPDebugToSend.java'),
                        str(ROOT / 'tests/security/PrivacyCleanupTest.java')], check=True)
        subprocess.run(['java', '-cp', str(classes), 'PrivacyCleanupTest', str(temporary / 'data')], check=True)

    check_push_registration()

    # These checks cover automatic SDK entry points, not just an opt-out UI preference.
    forbidden = re.compile(r'FirebaseAnalytics|FirebaseCrashlytics|banners\.nimarkogram\.app|'
                           r'NimarkoBanner(?:Http|Renderer|Controller|Config)|NimarkoInlineAuth|new TLRPC\.TL_help_saveAppLog|'
                           r'new TL_phone\.saveCall(?:Debug|Log)|R\.string\.(?:NM_BAN_|NM_SettingsSummaryBanners|NM_SettingsDesc_Banner)')
    sources = list(JAVA.rglob('*.java')) + list(JAVA.rglob('*.kt'))
    for module in ROOT.glob('TMessagesProj_App*'):
        sources.extend((module / 'src/main').rglob('*.java'))
        sources.extend((module / 'src/main').rglob('*.kt'))
    for path in sources:
        assert not forbidden.search(path.read_text()), path
    for path in [ROOT / 'build.gradle', ROOT / 'TMessagesProj/build.gradle',
                 *ROOT.glob('TMessagesProj_App*/build.gradle')]:
        assert not re.search(r'firebase-(?:analytics|crashlytics)|com\.google\.firebase\.crashlytics', path.read_text()), path
    assert not (MAIN / 'res/raw/tg_keep.xml').exists()

    ns = '{http://schemas.android.com/apk/res/android}'
    manifest = ET.parse(MAIN / 'AndroidManifest.xml')
    metadata = {node.get(ns + 'name'): node.get(ns + 'value')
                for node in manifest.findall('application/meta-data')}
    expected = {'firebase_analytics_collection_deactivated': 'true',
                'google_analytics_adid_collection_enabled': 'false',
                'firebase_crashlytics_collection_enabled': 'false',
                'delivery_metrics_exported_to_big_query_enabled': 'false'}
    for key, value in expected.items():
        assert metadata.get(key) == value, key
    for path in ROOT.glob('TMessagesProj_App*/src/**/AndroidManifest.xml'):
        for node in ET.parse(path).iter('meta-data'):
            if node.get(ns + 'name') in expected:
                assert node.get(ns + 'value') == expected[node.get(ns + 'name')], path

    resources = list((MAIN / 'res').glob('values*/*.xml'))
    for path in resources:
        for node in ET.parse(path).getroot():
            name = node.get('name', '')
            assert not name.startswith(('NM_BAN_', 'NM_SettingsDesc_Banner')), path
            assert name != 'NM_SettingsSummaryBanners', path
    # Execute only the catalog filter, never the resource-writing translation script.
    translation_tree = ast.parse((ROOT / 'tools/apply_all_translations.py').read_text())
    filters = [node for node in translation_tree.body if isinstance(node, ast.Assign)
               and isinstance(node.value, ast.DictComp)
               and any(isinstance(target, ast.Name) and target.id == 'all_translations' for target in node.targets)]
    assert len(filters) == 1
    fixture = {'all_translations': {lang: {'NM_BAN_Title': 'removed', 'NM_SettingsDesc_BannerLocal': 'removed',
                                         'NM_SettingsSummaryBanners': 'removed', 'VeloraLicense': 'preserved'}
                                  for lang in ['en', 'ru']}}
    exec(compile(ast.Module(body=filters, type_ignores=[]), '<translation-filter>', 'exec'), fixture)
    assert fixture['all_translations'] == {lang: {'VeloraLicense': 'preserved'} for lang in ['en', 'ru']}
    loader = (JAVA / 'org/telegram/messenger/ApplicationLoader.java').read_text()
    assert 'Utilities.globalQueue.postRunnable(() ->\n                app.nimarkogram.messenger.InheritedPrivacyCleanup.run(applicationContext));' in loader
    assert 'app.initPushServices();' in loader
    push = (JAVA / 'org/telegram/messenger/PushListenerController.java').read_text()
    assert 'FirebaseMessaging.getInstance().getToken()' in push
    assert "implementation 'com.google.firebase:firebase-messaging:22.0.0'" in (ROOT / 'TMessagesProj/build.gradle').read_text()
    hockey = (ROOT / 'TMessagesProj_AppHockeyApp/src/main/java/org/telegram/messenger/ApplicationLoaderImpl.java').read_text()
    assert 'FileLog.e(e, false);' in hockey  # Avoid re-entering the reporting hook.
    assert 'NimarkoCrashHandler.install' in loader
    for relative in ['soundgram/music/MusicDiagnostics.java', 'soundgram/wsproxy/WsProxyDiagnostics.java',
                     'app/nimarkogram/messenger/NimarkoCrashHandler.java',
                     'org/telegram/messenger/voip/VoIPDebugToSend.java']:
        source = (JAVA / relative).read_text()
        assert not re.search(r'new URL\(|\.openConnection\(|\.newCall\(|Firebase|sendUnsentReports|ConnectionsManager|FileLoader', source), relative
    print(f'PASS: SEC01 SDK, push, local diagnostics, banner reference and localization contracts '
          f'({len(sources)} sources, {len(resources)} XML files)')


if __name__ == '__main__':
    main()
