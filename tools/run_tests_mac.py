#!/usr/bin/env python3
# Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
# reserved. Use of this source code is governed by a BSD-style license that
# can be found in the LICENSE.txt file.

import argparse
import fcntl
import os
from pathlib import Path
import plistlib
import subprocess
import sys
import tempfile
import zipfile


def run_tests(config, arguments):
  root = Path(__file__).resolve().parent.parent
  output = root / 'jcef_build' / 'native' / config
  source = output / 'jcef_app.app' / 'Contents'
  for relative in [
      'Info.plist', 'Frameworks', 'Java/libjcef.dylib', 'Java/jcef.jar',
      'Java/jcef-tests.jar'
  ]:
    if not (source / relative).exists():
      raise RuntimeError('Missing build output: %s. Build %s first.' %
                         (source / relative, config))
  if not list((source / 'Java').glob('junit*.jar')):
    raise RuntimeError('Missing JUnit console JAR in %s. Rebuild JCEF first.' %
                       (source / 'Java'))
  with zipfile.ZipFile(source / 'Java' / 'jcef-tests.jar') as archive:
    if 'tests/junittests/JUnitRunner.class' not in archive.namelist():
      raise RuntimeError('JUnitRunner is missing from jcef-tests.jar. '
                         'Rebuild JCEF before running tests.')

  # Serialize access to the reusable bundle, including the running process.
  with (output / 'jcef_tests.lock').open('a') as lock:
    try:
      fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
      raise RuntimeError('Another macOS test run is using %s.' % output)
    launcher = prepare_bundle(root, output, source)
    with tempfile.TemporaryDirectory(prefix='jcef-test-cache-') as cache:
      environment = dict(os.environ)
      environment['JCEF_TEST_ROOT_CACHE_PATH'] = cache
      return subprocess.call(
          [str(launcher), '-ApplePersistenceIgnoreState', 'YES'] + arguments,
          env=environment)


def write_if_changed(path, data):
  if not path.exists() or path.read_bytes() != data:
    path.write_bytes(data)


def prepare_bundle(root, output, source):
  contents = output / 'jcef_tests.app' / 'Contents'
  (contents / 'MacOS').mkdir(parents=True, exist_ok=True)
  (contents / 'Java').mkdir(exist_ok=True)
  with (source / 'Info.plist').open('rb') as stream:
    info = plistlib.load(stream)
  # Keep the identifier: Chromium's Mach rendezvous service must use the same
  # identifier prefix as the built helper applications. Preserve JVM options.
  info['JVMMainClassName'] = 'tests.junittests.JUnitRunner'
  info['JVMArguments'] = ['--select-package', 'tests.junittests']
  write_if_changed(contents / 'Info.plist', plistlib.dumps(info))

  # Use the same launcher input as build.xml. Copying the signed executable
  # from the built app would invalidate its signature when Info.plist changes.
  launcher = contents / 'MacOS' / info['CFBundleExecutable']
  with zipfile.ZipFile(root /
                       'third_party/appbundler/appbundler-1.0.jar') as jar:
    write_if_changed(launcher,
                     jar.read('com/oracle/appbundler/JavaAppLauncher'))
  launcher.chmod(0o755)
  artifacts = {'Frameworks': source / 'Frameworks'}
  if (source / 'Resources').is_dir():
    artifacts['Resources'] = source / 'Resources'
  artifacts.update(
      {'Java/' + item.name: item for item in (source / 'Java').iterdir()})
  for old in (contents / 'Java').iterdir():
    if 'Java/' + old.name not in artifacts:
      old.unlink()
  for relative, target in artifacts.items():
    link = contents / relative
    if link.is_symlink() and link.readlink() == target:
      continue
    if link.is_symlink():
      link.unlink()
    link.symlink_to(target, target_is_directory=target.is_dir())
  return launcher


def main():
  parser = argparse.ArgumentParser(description='Run JCEF JUnit tests on macOS.')
  parser.add_argument('config', choices=['Debug', 'Release'])
  parser.add_argument('arguments',
                      nargs=argparse.REMAINDER,
                      help='Additional JUnit console arguments')
  options = parser.parse_args()
  if sys.platform != 'darwin':
    parser.error('This runner requires macOS and an active desktop session.')
  try:
    result = run_tests(options.config, options.arguments)
    return result if result >= 0 else 128 - result
  except (OSError, RuntimeError, ValueError, zipfile.BadZipFile) as error:
    print('ERROR: %s' % error, file=sys.stderr)
    return 1


if __name__ == '__main__':
  sys.exit(main())
