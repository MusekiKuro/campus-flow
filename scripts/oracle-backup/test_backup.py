import hashlib
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import backup

WINDOWS = os.name == 'nt'
if WINDOWS:
    import msvcrt
else:
    import fcntl


class FakeBackend:
    def __init__(self, fail_capture=None, fail_verify=False):
        self.fail_capture = fail_capture
        self.fail_verify = fail_verify
        self.checked = 0

    def capture(self, kind, destination, config):
        if kind == self.fail_capture:
            raise RuntimeError('simulated interrupted transfer')
        destination.write_bytes(('encrypted-' + kind).encode())
        destination.chmod(0o600)

    def verify(self, database, attachments, config):
        self.checked += 1
        if self.fail_verify:
            raise RuntimeError('simulated restore failure')
        return {'database_restored': True, 'missing_attachments': 0}


class BackupTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / 'backups'
        self.config = SimpleNamespace(backup_dir=self.root, retention_count=2)

    def test_success_publishes_only_verified_pair_with_checksums(self):
        backend = FakeBackend()
        result = backup.run_backup(self.config, backend)
        self.assertEqual(backend.checked, 1)
        self.assertEqual(result.parent, self.root)
        self.assertFalse(any(self.root.glob('.partial-*')))
        manifest = json.loads((result / 'manifest.json').read_text())
        self.assertTrue(manifest['verification']['database_restored'])
        for name, digest in manifest['sha256'].items():
            self.assertEqual(hashlib.sha256((result / name).read_bytes()).hexdigest(), digest)
            if not WINDOWS:
                self.assertEqual((result / name).stat().st_mode & 0o777, 0o600)
        if not WINDOWS:
            self.assertEqual(result.stat().st_mode & 0o777, 0o700)

    def test_failed_capture_preserves_previous_backup_and_never_publishes_partial(self):
        previous = backup.run_backup(self.config, FakeBackend())
        with self.assertRaisesRegex(RuntimeError, 'interrupted transfer'):
            backup.run_backup(self.config, FakeBackend(fail_capture='attachments'))
        self.assertTrue(previous.is_dir())
        self.assertEqual(len(list(self.root.glob('cfbackup-*'))), 1)
        self.assertFalse(any(self.root.glob('.partial-*')))

    def test_failed_restore_does_not_publish_or_prune_previous_backups(self):
        previous = backup.run_backup(self.config, FakeBackend())
        with self.assertRaisesRegex(RuntimeError, 'restore failure'):
            backup.run_backup(self.config, FakeBackend(fail_verify=True))
        self.assertTrue(previous.is_dir())
        self.assertEqual(len(list(self.root.glob('cfbackup-*'))), 1)
        self.assertFalse(any(self.root.glob('.partial-*')))

    def test_corrupt_ciphertext_is_rejected_before_restore(self):
        target = backup.run_backup(self.config, FakeBackend())
        (target / 'database.gpg').write_bytes(b'broken')
        backend = FakeBackend()
        with self.assertRaisesRegex(ValueError, 'checksum'):
            backup.check_backup(target, self.config, backend)
        self.assertEqual(backend.checked, 0)

    def test_retention_only_deletes_owned_complete_snapshots(self):
        first = backup.run_backup(self.config, FakeBackend())
        unrelated = self.root / 'personal-documents'
        unrelated.mkdir()
        (unrelated / 'keep').write_text('keep')
        suspicious = self.root / 'cfbackup-20000101T000000Z-12345678'
        suspicious.mkdir()
        (suspicious / 'keep').write_text('do not delete')
        second = backup.run_backup(self.config, FakeBackend())
        third = backup.run_backup(self.config, FakeBackend())
        self.assertFalse(first.exists())
        self.assertTrue(second.exists())
        self.assertTrue(third.exists())
        self.assertTrue((unrelated / 'keep').exists())
        self.assertTrue((suspicious / 'keep').exists())

    def test_failed_retention_cleanup_does_not_turn_a_success_into_data_loss(self):
        previous = backup.run_backup(self.config, FakeBackend())
        with patch.object(backup, 'prune_backups', side_effect=OSError('cannot prune')):
            with self.assertRaisesRegex(OSError, 'cannot prune'):
                backup.run_backup(self.config, FakeBackend())
        self.assertTrue(previous.exists())
        self.assertEqual(len(list(self.root.glob('cfbackup-*'))), 2)

    def test_retention_never_deletes_new_backup_if_clock_moves_backwards(self):
        first = backup.run_backup(self.config, FakeBackend())
        second = backup.run_backup(self.config, FakeBackend())
        for index, directory in enumerate((first, second), start=1):
            path = directory / 'manifest.json'
            manifest = json.loads(path.read_text())
            manifest['created_at'] = f'2099-01-0{index}T00:00:00+00:00'
            path.write_text(json.dumps(manifest))
        newest = backup.run_backup(self.config, FakeBackend())
        self.assertTrue(newest.exists())
        self.assertTrue(second.exists())
        self.assertFalse(first.exists())

    def test_concurrent_backup_cannot_publish_or_prune(self):
        previous = backup.run_backup(self.config, FakeBackend())
        with (self.root / '.lock').open('a') as lock:
            if WINDOWS:
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            with self.assertRaisesRegex(RuntimeError, 'already running'):
                backup.run_backup(self.config, FakeBackend())
        self.assertTrue(previous.exists())
        self.assertEqual(len(list(self.root.glob('cfbackup-*'))), 1)

    @unittest.skipIf(WINDOWS, 'uses a POSIX shell stub for sudo')
    def test_remote_volume_validation_runs_with_same_privilege_as_tar(self):
        bindir = Path(self.temp.name) / 'bin'
        bindir.mkdir()
        sudo = bindir / 'sudo'
        sudo.write_text('#!/bin/sh\ncase "$2" in docker) printf "/inaccessible-volume\\n";; test) exit 0;; tar) printf "archive";; *) exit 1;; esac\n')
        sudo.chmod(0o700)
        cfg = SimpleNamespace(database_container='db', attachments_volume='vol', ssh_key='key', known_hosts='hosts',
                              remote_user='ubuntu', remote_host='127.0.0.1')
        remote = backup.PipelineBackend.source_command('attachments', cfg)[-1]
        result = subprocess.run(['sh', '-c', remote], capture_output=True, text=True,
                                env={**os.environ, 'PATH': str(bindir) + ':' + os.environ['PATH']})
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout, 'archive')

    def test_ssh_uses_only_the_dedicated_pinned_host_keys(self):
        cfg = SimpleNamespace(database_container='db', attachments_volume='vol', ssh_key='key', known_hosts='hosts',
                              remote_user='ubuntu', remote_host='127.0.0.1')
        command = backup.PipelineBackend.source_command('database', cfg)
        null = 'NUL' if WINDOWS else '/dev/null'
        self.assertIn('GlobalKnownHostsFile=' + null, command)
        self.assertIn('StrictHostKeyChecking=yes', command)
        self.assertIn('UserKnownHostsFile=hosts', command)
        self.assertEqual(command[command.index('-F') + 1], null)

    def test_directory_sync_failure_preserves_previous_and_does_not_prune(self):
        previous = backup.run_backup(self.config, FakeBackend())
        with patch.object(backup, 'sync_directory', side_effect=OSError('sync failed')):
            with self.assertRaisesRegex(OSError, 'sync failed'):
                backup.run_backup(self.config, FakeBackend())
        self.assertTrue(previous.exists())
        self.assertEqual(len(list(self.root.glob('cfbackup-*'))), 1)


if __name__ == '__main__':
    unittest.main()
