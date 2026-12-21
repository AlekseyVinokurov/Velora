#!/usr/bin/env python3
"""Lightweight CI setup checks: no Gradle, Android tools, real keys or network."""
import ast
import base64
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile
from unittest.mock import patch

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('github_setup', ROOT / 'scripts/configure-github-secrets.py')
setup = importlib.util.module_from_spec(spec)
spec.loader.exec_module(setup)
release_spec = importlib.util.spec_from_file_location('release_verifier', ROOT / 'scripts/release.py')
release = importlib.util.module_from_spec(release_spec)
release_spec.loader.exec_module(release)


class SetupTests(unittest.TestCase):
    def test_arm64_mode_verifies_actual_native_entries(self):
        pin = 'a' * 64
        badging = f"package: name='{release.PACKAGE}' versionCode='100008' versionName='0.1.8'\nsdkVersion:'24'"
        signature = (
            f'Signer #1 certificate SHA-256 digest: {pin}\n'
            'Verified using v2 scheme: true\n'
            'Signer #1 key algorithm: RSA\n'
            'Signer #1 key size (bits): 4096\n'
        )
        cases = [
            (['arm64-v8a'], True),
            (['arm64-v8a', 'armeabi-v7a'], False),
            (['armeabi-v7a'], False),
            ([], False),
        ]
        with tempfile.TemporaryDirectory() as directory:
            archive_path = Path(directory) / 'fixture.zip'
            for abis, accepted in cases:
                with self.subTest(abis=abis):
                    with zipfile.ZipFile(archive_path, 'w') as archive:
                        archive.writestr('assets/fixture', b'fixture')
                        for abi in abis:
                            for library in release.REQUIRED_ARM64_LIBRARIES:
                                elf = b'\x7fELF\x02\x01\x01' + bytes(9) + b'\x03\x00\xb7\x00'
                                archive.writestr(f'lib/{abi}/{library}', elf)
                    def tool_output(command):
                        return signature if command[0].name == 'apksigner' else badging

                    with patch.object(release, 'command_output', side_effect=tool_output):
                        expected = {'APP_VERSION_CODE': '100008', 'APP_VERSION_NAME': '0.1.8'}
                        if accepted:
                            release.verify_apk(archive_path, pin, expected, arm64_only=True)
                        else:
                            with self.assertRaisesRegex(ValueError, 'arm64-v8a only'):
                                release.verify_apk(archive_path, pin, expected, arm64_only=True)
                        release.verify_apk(archive_path, pin, expected)

    def test_arm64_mode_rejects_missing_or_mislabeled_native_library(self):
        pin = 'a' * 64
        expected = {'APP_VERSION_CODE': '100008', 'APP_VERSION_NAME': '0.1.8'}
        output = (
            f"package: name='{release.PACKAGE}' versionCode='100008' versionName='0.1.8'\nsdkVersion:'24'\n"
            f'Signer #1 certificate SHA-256 digest: {pin}\nVerified using v2 scheme: true\n'
            'Signer #1 key algorithm: RSA\nSigner #1 key size (bits): 4096\n'
        )
        elf = b'\x7fELF\x02\x01\x01' + bytes(9) + b'\x03\x00\xb7\x00'
        with tempfile.TemporaryDirectory() as directory, patch.object(release, 'command_output', return_value=output):
            path = Path(directory) / 'fixture.zip'
            for entry, error in [(None, 'Missing required'), (elf[:-2] + b'\x28\x00', 'Invalid ARM64 ELF')]:
                with zipfile.ZipFile(path, 'w') as archive:
                    for library in release.REQUIRED_ARM64_LIBRARIES[1:]:
                        archive.writestr(f'lib/arm64-v8a/{library}', elf)
                    if entry is not None:
                        archive.writestr('lib/arm64-v8a/' + release.REQUIRED_ARM64_LIBRARIES[0], entry)
                with self.assertRaisesRegex(ValueError, error):
                    release.verify_apk(path, pin, expected, arm64_only=True)

    def test_repository_api_has_no_trailing_slash(self):
        with patch.object(setup, 'gh', return_value=b'{}') as gh:
            setup.api('')
        gh.assert_called_once_with('api', 'repos/AlekseyVinokurov/Velora', payload=None)

    def test_gh_sends_values_only_over_stdin_and_hides_failure_output(self):
        credential = b'disposable-test-credential'
        with patch.object(setup.subprocess, 'run', return_value=subprocess.CompletedProcess([], 1, credential, credential)) as run:
            with self.assertRaises(setup.SetupError) as error:
                setup.gh('secret', 'set', 'VELORA_KEY_PASSWORD', payload=credential)
        self.assertNotIn(credential.decode(), str(error.exception))
        self.assertEqual(run.call_args.kwargs['input'], credential)
        self.assertNotIn(credential.decode(), str(run.call_args.args))

    @patch.dict('os.environ', {'GITHUB_ACTIONS': 'false'})
    def test_noninteractive_setup_cannot_read_key_or_prompt(self):
        with patch.object(setup.sys.stdin, 'isatty', return_value=False), patch.object(setup.getpass, 'getpass') as prompt:
            with self.assertRaises(setup.SetupError):
                setup.main()
            prompt.assert_not_called()

    @patch.dict('os.environ', {'GITHUB_ACTIONS': 'false'})
    def test_owner_upload_is_main_only_and_never_prints_values(self):
        # These are inert bytes. All gh/keytool processes are mocked; no key is generated.
        inert_bytes = b'inert-keystore-fixture'
        certificate = b'inert-public-certificate-fixture'
        pin = hashlib.sha256(certificate).hexdigest()
        values = ['fixture-alias', 'fixture-store-password', 'fixture-key-password', '1234567', 'a' * 32]
        calls = []
        uploads = {}

        def fake_gh(*args, payload=None):
            calls.append((args, payload))
            if args[:2] == ('secret', 'list'):
                return b''
            if args[:2] == ('secret', 'set'):
                uploads[args[2]] = payload
                self.assertIn('--env', args)
                self.assertIn('velora-release', args)
                self.assertNotIn(payload.decode(), ' '.join(args))
                return b''
            if args[-2:] == ('--input', '-'):
                self.assertEqual(json.loads(payload), {'name': 'main', 'type': 'branch'})
                return b'{}'
            return b'{"branch_policies": []}'

        def fake_api(path, payload=None):
            if path == '':
                return {'default_branch': 'main', 'permissions': {'admin': True}}
            self.assertEqual(path, 'environments/velora-release')
            self.assertEqual(payload['deployment_branch_policy'], {'protected_branches': False, 'custom_branch_policies': True})
            return {}

        def fake_keytool(args, **kwargs):
            self.assertNotIn('-genkeypair', args)
            self.assertNotIn('-importkeystore', args)
            for secret in values:
                if 'password' in secret:
                    self.assertNotIn(secret, args)
            return subprocess.CompletedProcess(args, 0, certificate if '-exportcert' in args else b'inert-csr', b'')

        with tempfile.TemporaryDirectory(prefix='velora-ci-config-test-') as temporary:
            directory = Path(temporary)
            (directory / 'release').mkdir()
            (directory / 'release/certificate.sha256').write_text(pin + '\n')
            inert_file = directory / 'inert-fixture.dat'
            inert_file.write_bytes(inert_bytes)
            output = io.StringIO()
            output.isatty = lambda: True
            with patch.object(setup, 'ROOT', directory), patch.object(setup, 'KEY', inert_file), \
                    patch.object(setup, 'PIN', pin), patch.object(setup, 'api', side_effect=fake_api), \
                    patch.object(setup, 'gh', side_effect=fake_gh), \
                    patch.object(setup.shutil, 'which', return_value='/mock/tool'), \
                    patch.object(setup.sys.stdin, 'isatty', return_value=True), \
                    patch.object(setup.sys, 'stdout', output), \
                    patch.object(setup.getpass, 'getpass', side_effect=values), \
                    patch.object(setup.subprocess, 'run', side_effect=fake_keytool):
                setup.main()
            self.assertEqual(inert_file.read_bytes(), inert_bytes)
            self.assertEqual(set(uploads), set(setup.SECRET_NAMES))
            self.assertEqual(uploads['VELORA_KEYSTORE_BASE64'], base64.b64encode(inert_bytes))
            for value in [*values, base64.b64encode(inert_bytes).decode()]:
                self.assertNotIn(value, output.getvalue())


if __name__ == '__main__':
    ast.parse((ROOT / 'scripts/configure-github-secrets.py').read_text())
    unittest.main()
