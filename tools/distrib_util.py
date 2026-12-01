# Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
# reserved. Use of this source code is governed by a BSD-style license that
# can be found in the LICENSE.txt file.
"""Shared platform metadata and launcher staging for binary distributions."""

from __future__ import print_function
import os
from optparse import OptionParser
import shutil

# template directory, display name, Java runtime bits, JOGL native platform.
PLATFORMS = {
    'linux64': ('linux64', 'Linux x86-64', '64', 'linux-amd64'),
    'linuxarm64': ('linux64', 'Linux ARM64', '64', 'linux-aarch64'),
    'linuxarm': ('linux64', 'Linux ARM', '32', 'linux-armv6hf'),
    'macosx64': ('macosx64', 'MacOS', '64', 'macosx-universal'),
    'win32': ('win32', 'Windows x86', '32', 'windows-i586'),
    'win64': ('win64', 'Windows x86-64', '64', 'windows-amd64'),
    'winarm64': ('win64', 'Windows ARM64', '64', 'windows-aarch64'),
}


def get_platform_config(platform):
  if platform not in PLATFORMS:
    raise ValueError('Unsupported target "%s"' % platform)
  return PLATFORMS[platform]


def stage_platform_files(platform, output_dir):
  template, _, _, _ = get_platform_config(platform)
  source_dir = os.path.join(os.path.dirname(__file__), 'distrib', template)
  with open(os.path.join(source_dir, os.pardir, 'EXCLUDE_FILES.txt')) as f:
    excluded = set(line.strip() for line in f if line.strip())
  if not os.path.isdir(output_dir):
    os.makedirs(output_dir)
  for name in os.listdir(source_dir):
    if name in excluded:
      continue
    source = os.path.join(source_dir, name)
    target = os.path.join(output_dir, name)
    shutil.copy2(source, target)
    if name in ('run.sh', 'run.bat'):
      with open(target, 'rb') as f:
        data = f.read()
      data = data.replace(b'$JCEF_PLATFORM$', platform.encode('ascii'))
      with open(target, 'wb') as f:
        f.write(data)


def main():
  parser = OptionParser(description=__doc__)
  parser.add_option('--platform', type='choice', choices=sorted(PLATFORMS))
  parser.add_option('--field', type='choice', choices=['jogamp'])
  parser.add_option('--output-dir')
  args, extra = parser.parse_args()
  if extra or not args.platform or bool(args.field) == bool(args.output_dir):
    parser.error(
        'Specify --platform and exactly one of --field or --output-dir')
  if args.field:
    print(get_platform_config(args.platform)[3])
  else:
    stage_platform_files(args.platform, args.output_dir)


if __name__ == '__main__':
  main()
