#!/usr/bin/env python3
"""Persistent stdlib SQLite connection for the small host-only Android SQLite API double."""
import base64
import sqlite3
import sys


def decode(value):
    return None if value == '-' else base64.b64decode(value).decode('utf-8')


def encode(value):
    return '-' if value is None else base64.b64encode(str(value).encode('utf-8')).decode('ascii')


with sqlite3.connect(sys.argv[1], isolation_level=None) as db:
    for line in sys.stdin:
        command = line.rstrip('\n').split('\t')
        if command == ['CLOSE']:
            break
        try:
            cursor = db.execute(decode(command[0]), [decode(p) for p in command[1:]])
            rows = cursor.fetchall()
            print(f'OK\t{cursor.rowcount}\t{len(rows)}')
            for row in rows:
                print('\t'.join(encode(cell) for cell in row))
        except Exception as error:
            print('ERR\t' + encode(str(error)))
        sys.stdout.flush()
