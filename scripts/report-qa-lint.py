#!/usr/bin/env python3
"""Publish only allowlisted fields from Android Lint diagnostics."""
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET


MODULES = ('TMessagesProj', 'TMessagesProj_AppStandalone')
SEVERITIES = {'Fatal', 'Error', 'Warning', 'Informational', 'Ignore'}


def collect(report, root, tracked):
    issues = ET.parse(report).getroot()
    if issues.tag != 'issues':
        raise ValueError('Unexpected Lint report root')
    findings = []
    for issue in issues.findall('issue'):
        issue_id = issue.get('id', '')
        severity = issue.get('severity', '')
        if not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]{0,79}', issue_id) or severity not in SEVERITIES:
            raise ValueError('Unexpected Lint issue fields')
        finding = {'id': issue_id, 'severity': severity, 'locations': []}
        for location in issue.findall('location'):
            path = location.get('file')
            if not path:
                continue
            path = Path(os.path.abspath(root / path))
            if not path.is_relative_to(root):
                continue
            relative = path.relative_to(root).as_posix()
            if relative not in tracked:
                continue
            item = {'file': relative}
            for key in ('line', 'column'):
                value = location.get(key, '')
                if re.fullmatch(r'[0-9]{1,9}', value):
                    item[key] = int(value)
            finding['locations'].append(item)
        findings.append(finding)
    return findings


def main(raw, public, gradle_exit):
    root = Path.cwd()
    tracked = set(os.fsdecode(subprocess.check_output(['git', 'ls-files', '-z'])).split('\0'))
    report = {'gradleExitCode': gradle_exit, 'modules': {}}
    execution_failed = gradle_exit != 0
    count = 0
    for module in MODULES:
        try:
            findings = collect(raw / (module + '.xml'), root, tracked)
        except (ET.ParseError, OSError, ValueError):
            execution_failed = True
            report['modules'][module] = {'status': 'report_missing_or_invalid'}
            continue
        if any(item['id'] == 'LintError' for item in findings):
            execution_failed = True
        report['modules'][module] = {'findings': findings}
        count += len(findings)
    report['status'] = 'execution_failed' if execution_failed else ('findings' if count else 'clean')
    public.mkdir(parents=True, exist_ok=True)
    (public / 'report.json').write_text(json.dumps(report, indent=2) + '\n')
    summary = f"Android Lint diagnostics: {report['status']} ({count} reported issues, Gradle exit {gradle_exit})."
    if summary_path := os.environ.get('GITHUB_STEP_SUMMARY'):
        with open(summary_path, 'a') as output:
            output.write('\n' + summary + '\n')
    print(('::warning::' if execution_failed else '') + summary)
    return int(execution_failed)


if __name__ == '__main__':
    sys.exit(main(Path(sys.argv[1]), Path(sys.argv[2]), int(sys.argv[3])))
