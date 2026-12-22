# Copyright (c) 2026 The Chromium Embedded Framework Authors. All rights
# reserved. Use of this source code is governed by a BSD-style license that
# can be found in the LICENSE.txt file.
"""Run with python3 -m unittest discover -s tools -p git_util_test.py."""

import os
import shutil
import subprocess
import tempfile
import unittest

import git_util


class IsCheckoutTest(unittest.TestCase):

  def setUp(self):
    self.dir = tempfile.mkdtemp()
    self.addCleanup(shutil.rmtree, self.dir)

  def test_plain_directory(self):
    self.assertFalse(git_util.is_checkout(self.dir))

  @unittest.skipIf(shutil.which('git') is None, 'git not found')
  def test_repository_and_linked_worktree(self):
    repo = os.path.join(self.dir, 'repo')
    worktree = os.path.join(self.dir, 'worktree')
    git = ['git', '-c', 'user.name=test', '-c', 'user.email=test@example.com']
    subprocess.check_call(git + ['init', '-q', repo])
    subprocess.check_call(
        git + ['-C', repo, 'commit', '-q', '--allow-empty', '-m', 'init'])
    subprocess.check_call(
        git + ['-C', repo, 'worktree', 'add', '-q', '--detach', worktree])

    self.assertTrue(git_util.is_checkout(repo))
    # A linked worktree has a .git file instead of a directory.
    self.assertTrue(os.path.isfile(os.path.join(worktree, '.git')))
    self.assertTrue(git_util.is_checkout(worktree))


if __name__ == '__main__':
  unittest.main()
