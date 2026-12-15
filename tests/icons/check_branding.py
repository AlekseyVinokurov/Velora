#!/usr/bin/env python3
"""Check D01 resource removal, protected artwork, aliases and localized labels."""
import hashlib
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / 'TMessagesProj/src/main'
RES = MAIN / 'res'
A = '{http://schemas.android.com/apk/res/android}'
VARIANTS = ('cosmos', 'matrix', 'neon', 'sunset', 'emerald', 'midnight', 'gold', 'crimson', 'lavender')
RETIRED = ('BlueIcon', 'CosmosIcon', 'MatrixIcon', 'NeonIcon', 'SunsetIcon', 'EmeraldIcon',
           'MidnightIcon', 'GoldIcon', 'CrimsonIcon')


def removed(kind, name):
    if name in {'soundgram_logo', 'ic_soundgram_badge', 'neko_notification',
                'nagram_notification', 'nagramx_notification'}:
        return True
    if any(name.startswith('icon_' + variant + '_') for variant in VARIANTS):
        return True
    return name in {'ic_launcher', 'ic_launcher_round', 'ic_launcher_foreground',
                    'ic_launcher_monochrome'} or kind == 'mipmap' and name == 'ic_launcher_background'


def protected_group(path):
    name = path.stem
    if removed(path.parent.name.split('-')[0], name):
        return None
    if name.startswith('velora_'):
        return 'velora'
    if re.match(r'icon_[2-6]_', name) or name in {
            'ic_launcher_dr', 'ic_launcher_dr_round', 'icon_plane', 'telegram_logo', 'telegram_logo_2',
            'deproko_logo_telegram_18', 'deproko_logo_telegram_passcode_56', 'notification', 'player'}:
        return 'telegram'
    if name.startswith(('nagram', 'ic_launcher_nagram', 'avatar_nimarkogram', 'icon_anime')) or name in {
            'tg_splash_320', 'icon_foreground', 'ic_launcher_sa', 'logo_avatar', 'logo_middle',
            'camera_icon_nimarkogram', 'ic_launcher_background'}:
        return 'ambiguous_or_shared'
    return None


def protected_digests():
    groups = {}
    for path in sorted(RES.glob('*/*'), key=str):
        group = protected_group(path)
        if not path.is_file() or group is None:
            continue
        digest = groups.setdefault(group, hashlib.sha256())
        digest.update(str(path.relative_to(ROOT)).encode() + b'\0' + path.read_bytes() + b'\0')
    return {group: digest.hexdigest() for group, digest in groups.items()}


def main():
    # Artwork digests were recorded from the accepted e3ab484e4 tree.
    expected = json.loads((Path(__file__).with_name('protected_artwork.json')).read_text())
    assert protected_digests() == expected, 'Protected Telegram, Velora or ambiguous artwork changed'
    files = [p for p in RES.glob('*/*') if p.is_file()]
    for path in files:
        assert not removed(path.parent.name.split('-')[0], path.stem), f'Branded asset remains: {path}'
    # Check both static Java references and all XML variants, including unused resources.
    sources = list(MAIN.rglob('*.java')) + list(MAIN.rglob('*.xml'))
    sources += list((ROOT / 'TMessagesProj/config').rglob('*.xml'))
    for path in sources:
        text = path.read_text()
        references = re.findall(r'@([a-z]+)/([a-zA-Z0-9_]+)', text)
        references += re.findall(r'\bR\.(drawable|mipmap)\.(\w+)', text)
        for kind, name in references:
            assert not removed(kind, name), f'Dangling branded reference {kind}/{name}: {path}'
    application = ET.parse(MAIN / 'AndroidManifest.xml').find('application')
    aliases = {e.get(A + 'name').rsplit('.', 1)[-1]: e for e in application.findall('activity-alias')}
    for key in RETIRED:
        alias = aliases[key]
        assert alias.get(A + 'icon') == '@mipmap/velora_launcher'
        assert alias.get(A + 'roundIcon') == '@mipmap/velora_launcher_round'
        assert alias.get(A + 'theme') == '@style/Theme.TMessages.Start.VeloraIcon'
        assert alias.get(A + 'exported') == 'true', 'Old shortcuts must retain a launchable component'
    telegram = aliases['TelegramIcon']
    assert telegram.get(A + 'icon') == '@mipmap/icon_6_launcher'
    assert telegram.get(A + 'roundIcon') == '@mipmap/icon_6_launcher_round'
    for path in RES.glob('values*/styles.xml'):
        for style in ET.parse(path).getroot().findall('style'):
            if style.get('name', '').rsplit('.', 1)[-1] in (*RETIRED, 'DefaultIcon', 'LavenderIcon', 'SolarIcon'):
                item = style.find("item[@name='android:windowSplashScreenAnimatedIcon']")
                if item is not None:
                    assert item.text == '@mipmap/velora_launcher', f'Splash still branded: {path}'
    for folder, expected_label in [('values', 'Velora settings'), ('values-ru', 'Настройки Velora'),
                                   ('values-ru-rRU', 'Настройки Velora')]:
        strings = ET.parse(RES / folder / 'strings_neko.xml')
        assert strings.find("string[@name='NekoSettings']").text == expected_label
    settings = (MAIN / 'java/soundgram/wsproxy/NekoWsProxyActivity.java').read_text()
    assert 'icon.setImageResource(R.drawable.velora_notification)' in settings
    assert 'icon.setColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText))' in settings
    controller = (MAIN / 'java/org/telegram/ui/LauncherIconController.java').read_text()
    title_keys = set(re.findall(r'R.string.(\w+)', controller))
    for folder in ('values', 'values-ru'):
        available = {e.get('name') for p in (RES / folder).glob('strings*.xml') for e in ET.parse(p).getroot()}
        assert title_keys <= available, f'Missing launcher localization in {folder}: {title_keys - available}'
    print(f'D01 branding, {len(sources)} source/XML reference checks, protected artwork, aliases and RU/EN: OK')


if __name__ == '__main__':
    main()
