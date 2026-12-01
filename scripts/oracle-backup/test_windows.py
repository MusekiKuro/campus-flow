"""Tests for the Windows-specific parts of the backup tool (no SSH, GnuPG or Docker needed)."""

import os
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

import backup

CONFIG = SimpleNamespace(database_container='db', attachments_volume='vol', ssh_key='key', known_hosts='hosts',
                         remote_user='ubuntu', remote_host='127.0.0.1', gpg_home='gpg', encryption_key='k',
                         ssh_path='C:/ssh.exe', gpg_path='C:/gpg.exe')
RESTORED = 'jhi_user,3\ncf_invitation,0\ndatabasechangelog,13\ncf_file_attachment,0\nextra,5\n'


def counts(**override):
    base = backup.parse_counts(RESTORED)
    base.update(override)
    return base


class CountTests(unittest.TestCase):
    def test_parse_counts_ignores_noise(self):
        self.assertEqual(backup.parse_counts('a,1\nwarning text\nb,x\n\nc,22\n'), {'a': 1, 'c': 22})

    def test_matching_counts_pass(self):
        self.assertTrue(backup.compare_counts(counts(), counts(), counts()))

    def test_value_changed_during_dump_is_accepted_if_it_matches_either_side(self):
        self.assertTrue(backup.compare_counts(counts(jhi_user=4), counts(jhi_user=3), counts(jhi_user=4)))

    def test_different_count_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'jhi_user'):
            backup.compare_counts(counts(jhi_user=9), counts(), counts())

    def test_missing_expected_table_is_rejected(self):
        restored = counts()
        del restored['cf_invitation']
        with self.assertRaisesRegex(ValueError, 'cf_invitation'):
            backup.compare_counts(restored, None, None)

    def test_extra_or_missing_tables_versus_source_are_rejected(self):
        source = counts()
        del source['extra']
        with self.assertRaisesRegex(ValueError, 'tables differ'):
            backup.compare_counts(counts(), source, source)

    def test_check_without_source_only_requires_tables(self):
        self.assertFalse(backup.compare_counts(counts(), None, None))


class AccessListTests(unittest.TestCase):
    def test_broad_groups_are_flagged(self):
        sids = ['S-1-5-21-1-2-3-1001', 'S-1-5-18', 'S-1-5-32-545', 'S-1-1-0']
        self.assertEqual(backup.windows_acl_violations(sids), ['Users', 'Everyone'])

    def test_owner_system_and_admins_are_fine(self):
        self.assertEqual(backup.windows_acl_violations(['S-1-5-21-1-2-3-1001', 'S-1-5-18', 'S-1-5-32-544']), [])

    @unittest.skipUnless(os.name == 'nt', 'uses icacls/Get-Acl')
    def test_real_acl_check_rejects_inherited_users_access_and_accepts_restricted_file(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'secret'
            path.write_text('x')
            # Permissions inherited from the temp folder are normally readable by the owner only or include Users.
            import subprocess
            user = os.environ['USERNAME']
            subprocess.run(['icacls', str(path), '/inheritance:r', '/grant:r', user + ':F'], check=True,
                           capture_output=True)
            self.assertEqual(backup.protected_file(path), str(path))
            subprocess.run(['icacls', str(path), '/grant', '*S-1-5-32-545:R'], check=True, capture_output=True)
            with self.assertRaisesRegex(ValueError, 'inaccessible'):
                backup.protected_file(path)


class WindowsBackendTests(unittest.TestCase):
    def test_ssh_command_uses_configured_binary_nul_config_and_pinned_hosts(self):
        with patch.object(backup, 'IS_WINDOWS', True):
            command = backup.WindowsBackend.ssh_command(CONFIG, 'echo hi')
        self.assertEqual(command[0], 'C:/ssh.exe')
        self.assertEqual(command[command.index('-F') + 1], 'NUL')
        self.assertIn('StrictHostKeyChecking=yes', command)
        self.assertEqual(command[-1], 'echo hi')

    def test_gpg_uses_configured_binary_and_key_file(self):
        command = backup.PipelineBackend.gpg(CONFIG, '--decrypt', 'f')
        self.assertEqual(command[0], 'C:/gpg.exe')
        self.assertIn('--passphrase-file', command)

    def verify_with(self, remote_side_effect):
        backend = backup.WindowsBackend()
        backend.source_counts = (counts(), counts())
        calls = []

        def remote(config, command, data=None, timeout=120, check=True):
            calls.append(command)
            return remote_side_effect(command, data)

        backend.remote = remote
        backend.archive_names = lambda path, config: set()
        return backend, calls

    @staticmethod
    def ok(stdout=''):
        return SimpleNamespace(returncode=0, stdout=stdout)

    def test_successful_verification_uses_isolated_container_and_removes_it(self):
        def side(command, data):
            if data and 'storage_key' in data:
                return self.ok('')
            return self.ok(RESTORED if data else '')

        backend, calls = self.verify_with(side)
        pipe = MagicMock(stdout=MagicMock(), wait=MagicMock(return_value=0), poll=MagicMock(return_value=0))
        with patch.object(backup.subprocess, 'Popen', return_value=pipe):
            result = backend.verify(Path('d'), Path('a'), CONFIG)
        self.assertTrue(result['database_restored'])
        self.assertTrue(result['compared_with_source'])
        self.assertEqual(result['row_counts']['jhi_user'], 3)
        start = calls[0]
        self.assertIn('--network none', start)
        self.assertIn('--tmpfs', start)
        self.assertNotIn(' -p ', start)
        self.assertIn('docker rm -f campusflow-backup-restore-', calls[-1])

    def test_failed_restore_still_removes_container(self):
        backend, calls = self.verify_with(lambda command, data: self.ok(''))
        pipe = MagicMock(stdout=MagicMock(), wait=MagicMock(return_value=1), poll=MagicMock(return_value=1))
        with patch.object(backup.subprocess, 'Popen', return_value=pipe):
            with self.assertRaisesRegex(RuntimeError, 'restore or decryption failed'):
                backend.verify(Path('d'), Path('a'), CONFIG)
        self.assertIn('docker rm -f campusflow-backup-restore-', calls[-1])

    def test_failed_start_does_not_try_to_remove_anything(self):
        backend, calls = self.verify_with(lambda command, data: SimpleNamespace(returncode=1, stdout=''))
        with self.assertRaisesRegex(RuntimeError, 'could not start'):
            backend.verify(Path('d'), Path('a'), CONFIG)
        self.assertEqual(len(calls), 1)

    def test_attachment_referenced_but_missing_is_rejected(self):
        key = '12345678-1234-4234-8234-123456789abc'

        def side(command, data):
            if data and 'storage_key' in data:
                return self.ok(key + '\n')
            return self.ok(RESTORED if data else '')

        backend, _ = self.verify_with(side)
        pipe = MagicMock(stdout=MagicMock(), wait=MagicMock(return_value=0), poll=MagicMock(return_value=0))
        with patch.object(backup.subprocess, 'Popen', return_value=pipe):
            with self.assertRaisesRegex(ValueError, 'missing referenced attachments'):
                backend.verify(Path('d'), Path('a'), CONFIG)


if __name__ == '__main__':
    unittest.main()
