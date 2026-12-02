# Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
# reserved. Use of this source code is governed by a BSD-style license that
# can be found in the LICENSE.txt file.
"""Run with python3 -m unittest discover -s tools -p platform_test.py.

CMake checks run script mode only: no compiler, CEF downloads or native builds.
"""

import os
from pathlib import Path
import runpy
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

import distrib_util
import git_util
import readme_util

ROOT = Path(__file__).resolve().parent.parent


class CMakePlatformTest(unittest.TestCase):

  def check_target(self, system, processor, bits, expected=None, **variables):
    variables.update(CMAKE_SYSTEM_NAME=system,
                     CMAKE_SYSTEM_PROCESSOR=processor,
                     CMAKE_HOST_SYSTEM_PROCESSOR='x86_64',
                     CMAKE_SIZEOF_VOID_P=str(bits))
    commands = ['set(%s "%s")' % item for item in variables.items()]
    commands.append('include("%s")' %
                    (ROOT / 'cmake/JcefPlatform.cmake').as_posix())
    commands.append('jcef_configure_platform()')
    if expected:
      commands.append(
          'if(NOT "${PROJECT_ARCH}/${CEF_PLATFORM}" STREQUAL "%s")' % expected)
      commands.append(
          'message(FATAL_ERROR "Wrong selection: ${PROJECT_ARCH}/${CEF_PLATFORM}")'
      )
      commands.append('endif()')
    with tempfile.TemporaryDirectory() as directory:
      script = Path(directory) / 'check.cmake'
      script.write_text('\n'.join(commands))
      result = subprocess.run(['cmake', '-P', str(script)],
                              stdout=subprocess.PIPE,
                              stderr=subprocess.PIPE,
                              universal_newlines=True)
    if expected:
      self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
    else:
      self.assertNotEqual(result.returncode, 0)

  def test_native_targets(self):
    cases = [
        ('Darwin', 'arm64', 8, 'arm64/macosarm64'),
        ('Darwin', 'x86_64', 8, 'x86_64/macosx64'),
        ('Linux', 'x86_64', 8, 'x86_64/linux64'),
        ('Linux', 'aarch64', 8, 'arm64/linuxarm64'),
        ('Linux', 'arm64', 8, 'arm64/linuxarm64'),
        ('Linux', 'armv7l', 4, 'arm/linuxarm'),
        ('Windows', 'AMD64', 8, 'x86_64/windows64'),
        ('Windows', 'ARM64', 8, 'arm64/windowsarm64'),
        ('Windows', 'AMD64', 4, 'x86/windows32'),
    ]
    for case in cases:
      with self.subTest(case=case):
        self.check_target(*case)

  def test_target_overrides_host(self):
    self.check_target('Windows',
                      'AMD64',
                      8,
                      'arm64/windowsarm64',
                      CMAKE_CXX_COMPILER_ARCHITECTURE_ID='ARM64')
    self.check_target('Windows',
                      'ARM64',
                      8,
                      'x86_64/windows64',
                      CMAKE_CXX_COMPILER_ARCHITECTURE_ID='x64')
    self.check_target('Windows',
                      'AMD64',
                      8,
                      'arm64/windowsarm64',
                      CMAKE_GENERATOR_PLATFORM='ARM64')
    self.check_target('Linux',
                      'x86_64',
                      8,
                      'arm64/linuxarm64',
                      PROJECT_ARCH='arm64')
    self.check_target('Linux', 'aarch64', 4, 'arm/linuxarm')
    self.check_target('Darwin',
                      'arm64',
                      8,
                      'x86_64/macosx64',
                      CMAKE_OSX_ARCHITECTURES='x86_64')

  def test_unsupported_targets(self):
    self.check_target('Linux', 'i686', 4)
    self.check_target('Linux', 'x86_64', 4)
    self.check_target('Linux', 'riscv64', 8)
    self.check_target('Windows', 'armv7l', 4)
    self.check_target('Linux', 'aarch64', 8, PROJECT_ARCH='arm')
    self.check_target('Darwin',
                      'arm64',
                      8,
                      CMAKE_OSX_ARCHITECTURES='arm64;x86_64')


class DistributionPlatformTest(unittest.TestCase):

  @unittest.skipIf(os.name == 'nt', 'POSIX packaging launcher')
  def test_missing_arm_natives_fail_before_staging(self):
    for platform, suffix in [('linuxarm64', 'linux-aarch64'),
                             ('linuxarm', 'linux-armv6hf')]:
      with self.subTest(
          platform=platform), tempfile.TemporaryDirectory() as directory:
        tools = Path(directory) / 'tools'
        tools.mkdir()
        for name in ['make_distrib.sh', 'distrib_util.py']:
          shutil.copy2(str(ROOT / 'tools' / name), str(tools / name))
        result = subprocess.run(
            ['bash', str(tools / 'make_distrib.sh'), platform],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            universal_newlines=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Missing target-native dependency:', result.stdout)
        self.assertIn('gluegen-rt-natives-' + suffix + '.jar', result.stdout)
        self.assertFalse((Path(directory) / 'binary_distrib').exists())

  def test_target_launchers_and_readmes(self):
    expected = {
        'linux64': 'linux-amd64',
        'linuxarm64': 'linux-aarch64',
        'linuxarm': 'linux-armv6hf',
        'win32': 'windows-i586',
        'win64': 'windows-amd64',
        'winarm64': 'windows-aarch64',
        'macosx64': 'macosx-universal',
    }

    def read_cef_version(path, values):
      values.update(CEF_MAJOR='158',
                    CEF_MINOR='0',
                    CEF_PATCH='6',
                    CEF_VER='158.0.6+gtest+chromium-158.0.0.0',
                    CEF_URL='https://example.com/cef',
                    CHROMIUM_VER='158.0.0.0',
                    CHROMIUM_URL='https://example.com/chromium')

    for platform, native in expected.items():
      with self.subTest(
          platform=platform), tempfile.TemporaryDirectory() as directory:
        self.assertEqual(distrib_util.get_platform_config(platform)[3], native)
        distrib_util.stage_platform_files(platform, directory)
        if platform != 'macosx64':
          name = 'run.bat' if platform.startswith('win') else 'run.sh'
          launcher = (Path(directory) / name).read_text()
          self.assertIn('/lib/' + platform, launcher)
          self.assertNotIn('$JCEF_PLATFORM$', launcher)
          if name == 'run.sh':
            self.assertTrue(os.access(str(Path(directory) / name), os.X_OK))
        args = [
            'make_readme.py', '--quiet', '--platform', platform, '--output-dir',
            directory
        ]
        with mock.patch.object(sys, 'argv', args), \
            mock.patch.object(readme_util, 'read_readme_file', read_cef_version), \
            mock.patch.object(git_util, 'is_checkout', return_value=True), \
            mock.patch.object(git_util, 'get_commit_number', return_value='1'), \
            mock.patch.object(git_util, 'get_hash', return_value='abcdef0'), \
            mock.patch.object(git_util, 'get_url', return_value='https://example.com/jcef'):
          runpy.run_path(str(ROOT / 'tools/make_readme.py'),
                         run_name='__main__')
        readme = (Path(directory) / 'README.txt').read_text()
        bits = distrib_util.get_platform_config(platform)[2]
        self.assertIn('Install a ' + bits + '-bit Java runtime', readme)
        self.assertIn('gluegen-rt-natives-' + native + '.jar', readme)
        self.assertIn('jogl-all-natives-' + native + '.jar', readme)
        self.assertNotIn('$JOGAMP_PLATFORM$', readme)
        self.assertNotIn('$RUNTIME_BITS$', readme)
        self.assertNotIn('$PLATFORM$', readme)

  def test_obsolete_target_rejected(self):
    with self.assertRaises(ValueError):
      distrib_util.get_platform_config('linux32')


if __name__ == '__main__':
  unittest.main()
