import io
import os
import secrets
import subprocess
import tarfile
import tempfile
import time
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import backup


@unittest.skipUnless(os.environ.get('CAMPUSFLOW_BACKUP_INTEGRATION') == '1', 'requires isolated Docker and GnuPG')
class RealRestoreTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.gpg_home = self.root / 'gpg'
        self.gpg_home.mkdir(mode=0o700)
        key = self.root / 'test-key'
        key.write_text('temporary-synthetic-test-key\n')
        key.chmod(0o600)
        self.config = SimpleNamespace(gpg_home=self.gpg_home, encryption_key=str(key))
        self.backend = backup.PipelineBackend()
        self.container = 'campusflow-backup-test-source-' + secrets.token_hex(8)
        proc = subprocess.run(['docker', 'run', '-d', '--name', self.container, '--network', 'none', '--tmpfs',
                               '/var/lib/postgresql:rw,nosuid,size=1g', '-e', 'POSTGRES_PASSWORD=synthetic-test',
                               backup.POSTGRES_IMAGE], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=120)
        if proc.returncode:
            self.fail('could not start synthetic PostgreSQL')
        self.addCleanup(lambda: subprocess.run(['docker', 'rm', '-f', self.container],
                                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=60))
        for _ in range(90):
            if subprocess.run(['docker', 'exec', self.container, 'pg_isready', '-U', 'postgres', '-d', 'postgres'],
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10).returncode == 0:
                break
            time.sleep(1)
        else:
            self.fail('synthetic PostgreSQL did not become ready')

    def encrypt(self, name, data):
        output = self.root / name
        proc = subprocess.run(self.backend.gpg(self.config, '--symmetric', '--cipher-algo', 'AES256', '--compress-algo',
                                               'none', '--output', str(output)), input=data, stdout=subprocess.DEVNULL,
                              stderr=subprocess.DEVNULL, timeout=60)
        self.assertEqual(proc.returncode, 0)
        return output

    def test_real_restore_accepts_matching_attachment_and_rejects_missing_blob(self):
        key = '5d26a63f-c66f-4985-8c20-bf014293ae93'
        sql = 'CREATE TABLE cf_file_attachment(storage_key text); INSERT INTO cf_file_attachment VALUES (\'' + key + '\');'
        result = subprocess.run(['docker', 'exec', self.container, 'psql', '-U', 'postgres', '-d', 'postgres', '-c', sql],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30)
        self.assertEqual(result.returncode, 0)
        dump = subprocess.run(['docker', 'exec', self.container, 'pg_dump', '-U', 'postgres', '-Fc', 'postgres'],
                              capture_output=True, timeout=60, check=True).stdout
        database = self.encrypt('database.gpg', dump)

        stream = io.BytesIO()
        with tarfile.open(fileobj=stream, mode='w') as archive:
            info = tarfile.TarInfo('./' + key)
            info.size = 9
            archive.addfile(info, io.BytesIO(b'test-blob'))
        good = self.encrypt('good.gpg', stream.getvalue())
        original_run = subprocess.run
        observed_swap_limits = []

        def verify_no_swap(arguments, *args, **kwargs):
            result = original_run(arguments, *args, **kwargs)
            if arguments[:2] == ['docker', 'run'] and '--name' in arguments and result.returncode == 0:
                name = arguments[arguments.index('--name') + 1]
                swap = original_run(['docker', 'exec', name, 'cat', '/sys/fs/cgroup/memory.swap.max'],
                                    capture_output=True, text=True, timeout=10, check=True)
                observed_swap_limits.append(swap.stdout.strip())
            return result

        with patch('backup.subprocess.run', side_effect=verify_no_swap):
            self.assertEqual(self.backend.verify(database, good, self.config),
                             {'database_restored': True, 'referenced_attachments': 1, 'missing_attachments': 0})
        self.assertEqual(observed_swap_limits, ['0'], 'restored private database must not be swapped to disk')

        empty = io.BytesIO()
        with tarfile.open(fileobj=empty, mode='w'):
            pass
        bad = self.encrypt('missing.gpg', empty.getvalue())
        with self.assertRaisesRegex(ValueError, 'missing referenced attachments'):
            self.backend.verify(database, bad, self.config)

    def test_archive_rejects_symlink(self):
        stream = io.BytesIO()
        with tarfile.open(fileobj=stream, mode='w') as archive:
            info = tarfile.TarInfo('./link')
            info.type = tarfile.SYMTYPE
            info.linkname = '/etc/passwd'
            archive.addfile(info)
        bad = self.encrypt('unsafe.gpg', stream.getvalue())
        with self.assertRaisesRegex(ValueError, 'unsafe attachment archive entry'):
            self.backend.archive_names(bad, self.config)

    def test_restore_container_is_removed_when_docker_run_response_is_lost(self):
        stream = io.BytesIO()
        with tarfile.open(fileobj=stream, mode='w'):
            pass
        archive = self.encrypt('empty.gpg', stream.getvalue())
        original_run = subprocess.run
        created = []

        def lose_response(arguments, *args, **kwargs):
            result = original_run(arguments, *args, **kwargs)
            if arguments[:2] == ['docker', 'run'] and '--name' in arguments and result.returncode == 0:
                created.append(arguments[arguments.index('--name') + 1])
                return subprocess.CompletedProcess(arguments, 1)
            return result

        try:
            with patch('backup.subprocess.run', side_effect=lose_response):
                with self.assertRaisesRegex(RuntimeError, 'could not start isolated restore database'):
                    self.backend.verify(self.root / 'unused.gpg', archive, self.config)
            self.assertEqual(len(created), 1)
            inspect = original_run(['docker', 'inspect', created[0]], stdout=subprocess.DEVNULL,
                                   stderr=subprocess.DEVNULL, timeout=10)
            self.assertNotEqual(inspect.returncode, 0, 'owned temporary container must be removed')
        finally:
            for name in created:
                original_run(['docker', 'rm', '-f', name], stdout=subprocess.DEVNULL,
                             stderr=subprocess.DEVNULL, timeout=60)


if __name__ == '__main__':
    unittest.main()
