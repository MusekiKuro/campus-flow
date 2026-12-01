#!/usr/bin/env python3
"""Create and verify encrypted off-VM CampusFlow backup sets."""

import argparse
import hashlib
import json
import os
import re
import secrets
import shlex
import shutil
import subprocess
import sys
import tarfile
import time
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

IS_WINDOWS = os.name == 'nt'
if IS_WINDOWS:
    import msvcrt
else:
    import fcntl


FILES = ('database.gpg', 'attachments.gpg')
BACKUP_NAME = re.compile(r'^cfbackup-[0-9]{8}T[0-9]{6}Z-[0-9a-f]{8}$')
SAFE_IDENTIFIER = re.compile(r'^[a-zA-Z0-9_.-]+$')
BLOB_NAME = re.compile(r'^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$')
POSTGRES_IMAGE = 'postgres:18.6@sha256:74935e72241653ca55e0414067e6d8763aceb8a810eb51b452253ec3dcfc4336'


# Well-known SIDs that would let other local users read a private file.
BROAD_SIDS = {'S-1-1-0': 'Everyone', 'S-1-5-32-545': 'Users', 'S-1-5-11': 'Authenticated Users',
              'S-1-5-4': 'Interactive', 'S-1-5-2': 'Network'}


def windows_acl_violations(sids):
    """Names of broad groups present in a list of SIDs taken from a file's access list."""
    return [BROAD_SIDS[sid] for sid in sids if sid in BROAD_SIDS]


def windows_assert_private(path):
    quoted = str(path).replace("'", "''")
    script = ("(Get-Acl -LiteralPath '" + quoted + "').Access | ForEach-Object { "
              "$_.IdentityReference.Translate([System.Security.Principal.SecurityIdentifier]).Value }")
    result = subprocess.run(['powershell', '-NoProfile', '-NonInteractive', '-Command', script],
                            capture_output=True, text=True, timeout=60)
    if result.returncode:
        raise ValueError('could not read access list of a private file')
    if windows_acl_violations(result.stdout.split()):
        raise ValueError('required private file must be inaccessible to other users')


def digest(path):
    sha = hashlib.sha256()
    with path.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            sha.update(chunk)
    return sha.hexdigest()


def sync_directory(path):
    if IS_WINDOWS:
        return  # directories cannot be opened for fsync on Windows; NTFS journals the rename
    descriptor = os.open(path, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(descriptor)
    finally:
        os.close(descriptor)


def private_directory(path):
    path.mkdir(mode=0o700, parents=True, exist_ok=True)
    if path.is_symlink() or not path.is_dir():
        raise ValueError('backup directory must be owned by the current user')
    if not IS_WINDOWS:
        if path.stat().st_uid != os.getuid():
            raise ValueError('backup directory must be owned by the current user')
        path.chmod(0o700)


def backup_manifest(directory):
    manifest = directory / 'manifest.json'
    if directory.is_symlink() or not directory.is_dir() or not BACKUP_NAME.fullmatch(directory.name):
        raise ValueError('invalid backup directory')
    if {p.name for p in directory.iterdir()} != {*FILES, 'manifest.json'}:
        raise ValueError('unexpected backup files')
    if any(p.is_symlink() or not p.is_file() for p in directory.iterdir()):
        raise ValueError('invalid backup files')
    data = json.loads(manifest.read_text(encoding='utf-8'))
    if data.get('format') != 'campusflow-oracle-backup-v1' or set(data.get('sha256', {})) != set(FILES):
        raise ValueError('invalid backup manifest')
    if data.get('verification', {}).get('database_restored') is not True:
        raise ValueError('backup has not been restore verified')
    return data


def prune_backups(root, count, protected):
    if count < 2:
        raise ValueError('retention must preserve at least two backup sets')
    valid = []
    for child in root.iterdir():
        try:
            data = backup_manifest(child)
            valid.append((data['created_at'], child.name, child))
        except (OSError, ValueError, KeyError, TypeError, json.JSONDecodeError):
            continue
    valid.sort(reverse=True)
    old = [row for row in valid if row[2] != protected]
    for _, _, child in old[count - 1:]:
        shutil.rmtree(child)


def check_backup(directory, config, backend):
    data = backup_manifest(directory)
    for name in FILES:
        if digest(directory / name) != data['sha256'][name]:
            raise ValueError('backup checksum mismatch')
    return backend.verify(directory / FILES[0], directory / FILES[1], config)


def run_backup(config, backend):
    if config.retention_count < 2:
        raise ValueError('retention must preserve at least two backup sets')
    root = Path(config.backup_dir)
    private_directory(root)
    lock_path = root / '.lock'
    with lock_path.open('a', encoding='utf-8') as lock:
        lock_path.chmod(0o600)
        try:
            if IS_WINDOWS:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except (BlockingIOError, OSError) as error:
            raise RuntimeError('another backup is already running') from error
        now = datetime.now(timezone.utc)
        suffix = secrets.token_hex(4)
        stage = root / ('.partial-' + suffix)
        final = root / ('cfbackup-' + now.strftime('%Y%m%dT%H%M%SZ') + '-' + suffix)
        stage.mkdir(mode=0o700)
        try:
            backend.capture('database', stage / FILES[0], config)
            backend.capture('attachments', stage / FILES[1], config)
            verification = backend.verify(stage / FILES[0], stage / FILES[1], config)
            if verification.get('database_restored') is not True or verification.get('missing_attachments') != 0:
                raise ValueError('backup restore verification failed')
            data = {
                'format': 'campusflow-oracle-backup-v1',
                'created_at': now.isoformat(timespec='microseconds'),
                'sha256': {name: digest(stage / name) for name in FILES},
                'verification': verification,
            }
            manifest = stage / 'manifest.json'
            with manifest.open('x', encoding='utf-8') as stream:
                json.dump(data, stream, indent=2)
                stream.write('\n')
                stream.flush()
                os.fsync(stream.fileno())
            manifest.chmod(0o600)
            sync_directory(stage)
            os.rename(stage, final)
            sync_directory(root)
        finally:
            if stage.exists():
                shutil.rmtree(stage)
        prune_backups(root, config.retention_count, final)
        return final


def protected_file(path):
    path = Path(path)
    if path.is_symlink() or not path.is_file():
        raise ValueError('required private file is missing')
    if IS_WINDOWS:
        windows_assert_private(path)
        return str(path)
    info = path.stat()
    if info.st_uid != os.getuid() or (info.st_mode & 0o077):
        raise ValueError('required private file must be owned by user and inaccessible to others')
    return str(path)


def load_config(path):
    config_file = Path(protected_file(path))
    raw = json.loads(config_file.read_text(encoding='utf-8'))
    required = ['backup_dir', 'ssh_key', 'known_hosts', 'encryption_key', 'gpg_home', 'remote_host',
                'remote_user', 'database_container', 'attachments_volume', 'retention_count']
    if any(key not in raw for key in required):
        raise ValueError('backup config is incomplete')
    for key in ['remote_host', 'remote_user', 'database_container', 'attachments_volume']:
        if not isinstance(raw[key], str) or not SAFE_IDENTIFIER.fullmatch(raw[key]):
            raise ValueError('invalid remote identifier')
    if not isinstance(raw['retention_count'], int) or isinstance(raw['retention_count'], bool) or raw['retention_count'] < 2:
        raise ValueError('invalid retention count')
    for key in ['ssh_key', 'known_hosts', 'encryption_key']:
        raw[key] = protected_file(raw[key])
    for key in ['backup_dir', 'gpg_home']:
        value = Path(raw[key]).expanduser()
        if not value.is_absolute():
            raise ValueError('backup paths must be absolute')
        raw[key] = value
    for key in ['gpg_path', 'ssh_path', 'restore_image']:
        if key in raw and not isinstance(raw[key], str):
            raise ValueError('invalid ' + key)
    private_directory(raw['gpg_home'])
    return SimpleNamespace(**raw)


class PipelineBackend:
    @staticmethod
    def gpg(config, *arguments):
        return [getattr(config, 'gpg_path', 'gpg'), '--homedir', str(config.gpg_home), '--no-options', '--batch', '--yes',
                '--pinentry-mode', 'loopback', '--passphrase-file', config.encryption_key, *arguments]

    @staticmethod
    def source_command(kind, config):
        container = shlex.quote(config.database_container)
        volume = shlex.quote(config.attachments_volume)
        if kind == 'database':
            remote = 'sudo -n docker exec ' + container + " sh -c 'exec pg_dump --format=custom --no-owner --no-acl -U \"$POSTGRES_USER\" \"$POSTGRES_DB\"'"
        elif kind == 'attachments':
            remote = ('set -eu; p=$(sudo -n docker volume inspect --format ' + shlex.quote('{{.Mountpoint}}') +
                      ' ' + volume + '); sudo -n test -d "$p"; sudo -n tar --one-file-system -C "$p" -cf - .')
        else:
            raise ValueError('unknown backup component')
        null = 'NUL' if IS_WINDOWS else '/dev/null'
        return [getattr(config, 'ssh_path', 'ssh'), '-F', null, '-i', config.ssh_key,
                '-o', 'UserKnownHostsFile=' + config.known_hosts,
                '-o', 'GlobalKnownHostsFile=' + null,
                '-o', 'StrictHostKeyChecking=yes', '-o', 'IdentitiesOnly=yes', '-o', 'BatchMode=yes',
                '-o', 'ConnectTimeout=15', '-o', 'ServerAliveInterval=15', '-o', 'ServerAliveCountMax=3',
                config.remote_user + '@' + config.remote_host, remote]

    def capture(self, kind, destination, config):
        source = subprocess.Popen(self.source_command(kind, config), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        encrypt = None
        try:
            encrypt = subprocess.Popen(self.gpg(config, '--symmetric', '--cipher-algo', 'AES256', '--compress-algo', 'none',
                                                '--output', str(destination)), stdin=source.stdout,
                                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            source.stdout.close()
            if encrypt.wait(timeout=1800) != 0 or source.wait(timeout=60) != 0:
                raise RuntimeError('backup source or encryption failed for ' + kind)
            destination.chmod(0o600)
            with destination.open('r+b' if IS_WINDOWS else 'rb') as stream:
                os.fsync(stream.fileno())
        finally:
            for process in (encrypt, source):
                if process is not None and process.poll() is None:
                    process.kill()
                    process.wait()

    def archive_names(self, path, config):
        decrypt = subprocess.Popen(self.gpg(config, '--decrypt', str(path)), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        names = set()
        try:
            with tarfile.open(fileobj=decrypt.stdout, mode='r|') as archive:
                for member in archive:
                    name = member.name.removeprefix('./')
                    if member.isdir() and name in ('', '.'):
                        continue
                    if not member.isfile() or '/' in name or name in ('', '.', '..'):
                        raise ValueError('unsafe attachment archive entry')
                    if BLOB_NAME.fullmatch(name):
                        names.add(name)
                    elif not (name.endswith('.upload') and BLOB_NAME.fullmatch(name[:-7])):
                        raise ValueError('unexpected attachment archive entry')
            while decrypt.stdout.read(1024 * 1024):
                pass
            if decrypt.wait(timeout=60) != 0:
                raise ValueError('attachment decryption failed')
            return names
        finally:
            decrypt.stdout.close()
            if decrypt.poll() is None:
                decrypt.kill()
                decrypt.wait()

    def verify(self, database, attachments, config):
        names = self.archive_names(attachments, config)
        name = 'campusflow-backup-restore-' + secrets.token_hex(8)
        started = False
        try:
            run = subprocess.run(['docker', 'run', '-d', '--name', name, '--label', 'com.campusflow.backup.restore=' + name,
                                  '--network', 'none', '--memory', '2g',
                                  '--memory-swap', '2g', '--tmpfs',
                                  '/var/lib/postgresql:rw,nosuid,size=1g', '-e', 'POSTGRES_PASSWORD=temporary-backup-verification',
                                  POSTGRES_IMAGE], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=120)
            if run.returncode:
                raise RuntimeError('could not start isolated restore database')
            started = True
            swap = subprocess.run(['docker', 'exec', name, 'cat', '/sys/fs/cgroup/memory.swap.max'],
                                  capture_output=True, text=True, timeout=10)
            if swap.returncode or swap.stdout.strip() != '0':
                raise RuntimeError('isolated restore database must not use swap')
            ready = False
            for _ in range(90):
                if subprocess.run(['docker', 'exec', name, 'pg_isready', '-U', 'postgres', '-d', 'postgres'],
                                  stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10).returncode == 0:
                    ready = True
                    break
                time.sleep(1)
            if not ready:
                raise RuntimeError('isolated restore database did not become ready')
            decrypt = subprocess.Popen(self.gpg(config, '--decrypt', str(database)), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
            restore = None
            try:
                restore = subprocess.Popen(['docker', 'exec', '-i', name, 'pg_restore', '--exit-on-error', '--no-owner',
                                            '--no-acl', '-U', 'postgres', '-d', 'postgres'], stdin=decrypt.stdout,
                                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                decrypt.stdout.close()
                if restore.wait(timeout=1800) != 0 or decrypt.wait(timeout=60) != 0:
                    raise RuntimeError('database restore or decryption failed')
            finally:
                for process in (restore, decrypt):
                    if process is not None and process.poll() is None:
                        process.kill()
                        process.wait()
            query = subprocess.run(['docker', 'exec', name, 'psql', '-U', 'postgres', '-d', 'postgres', '-At', '-c',
                                    'SELECT storage_key FROM cf_file_attachment'], capture_output=True, text=True, timeout=60)
            if query.returncode:
                raise RuntimeError('could not check restored attachment metadata')
            keys = set(query.stdout.splitlines())
            if any(not BLOB_NAME.fullmatch(key) for key in keys):
                raise ValueError('invalid restored attachment key')
            missing = keys - names
            if missing:
                raise ValueError('backup is missing referenced attachments')
            return {'database_restored': True, 'referenced_attachments': len(keys), 'missing_attachments': 0}
        finally:
            owner = subprocess.run(['docker', 'inspect', '--format', '{{ index .Config.Labels "com.campusflow.backup.restore" }}', name],
                                   capture_output=True, text=True, timeout=10)
            if owner.returncode == 0 and owner.stdout.strip() == name:
                removed = subprocess.run(['docker', 'rm', '-f', name], stdout=subprocess.DEVNULL,
                                         stderr=subprocess.DEVNULL, timeout=60)
                if removed.returncode:
                    raise RuntimeError('could not remove isolated restore container')
            elif started:
                raise RuntimeError('could not verify isolated restore container ownership')


COUNT_SQL = ("SELECT table_name || ',' || (xpath('/row/c/text()', query_to_xml(format("
             "'select count(*) as c from %I.%I', table_schema, table_name), false, true, '')))[1]::text "
             "FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' "
             "ORDER BY table_name;\n")
REQUIRED_TABLES = ('jhi_user', 'cf_invitation', 'databasechangelog', 'cf_file_attachment')


def parse_counts(text):
    counts = {}
    for line in text.splitlines():
        name, _, value = line.strip().partition(',')
        if name and value.isdigit():
            counts[name] = int(value)
    return counts


def compare_counts(restored, before, after):
    """Check restored row counts against source counts read just before and after the dump.

    Returns True when a comparison with the source was made.
    """
    missing = [table for table in REQUIRED_TABLES if table not in restored]
    if missing:
        raise ValueError('restored database lacks expected tables: ' + ', '.join(missing))
    if before is None or after is None:
        return False
    if set(restored) != set(before):
        raise ValueError('restored tables differ from the source')
    mismatched = [table for table in before if restored[table] not in (before[table], after.get(table))]
    if mismatched:
        raise ValueError('restored row counts differ from the source: ' + ', '.join(sorted(mismatched)))
    return True


class WindowsBackend(PipelineBackend):
    """Same streamed, encrypted capture; restore verification runs in a throw-away container on the VM.

    The computer has no Docker, so the decrypted dump is streamed over SSH into an isolated
    postgres container (no network, tmpfs data directory, unique name); no plaintext touches any disk
    on this computer, and the VM data directory for the check is a tmpfs.
    """

    def __init__(self):
        self.source_counts = None

    @staticmethod
    def ssh_command(config, remote):
        return PipelineBackend.source_command('database', config)[:-1] + [remote]

    def remote(self, config, remote, data=None, timeout=120, check=True):
        result = subprocess.run(self.ssh_command(config, remote), input=data, capture_output=True,
                                text=True, timeout=timeout)
        if check and result.returncode:
            raise RuntimeError('remote command failed (' + str(result.returncode) + '): ' + remote[:60])
        return result

    def source_counts_now(self, config):
        container = shlex.quote(config.database_container)
        sql_shell = "sh -c 'exec psql -U \"$POSTGRES_USER\" -d \"$POSTGRES_DB\" -At -f -'"
        result = self.remote(config, 'sudo -n docker exec -i ' + container + ' ' + sql_shell, data=COUNT_SQL)
        return parse_counts(result.stdout)

    def capture(self, kind, destination, config):
        if kind == 'database':
            before = self.source_counts_now(config)
            super().capture(kind, destination, config)
            self.source_counts = (before, self.source_counts_now(config))
        else:
            super().capture(kind, destination, config)

    def verify(self, database, attachments, config):
        names = self.archive_names(attachments, config)
        image = getattr(config, 'restore_image', POSTGRES_IMAGE)
        name = 'campusflow-backup-restore-' + secrets.token_hex(8)
        started = False
        try:
            start = ' '.join(['sudo -n docker run -d --name', name, '--label', 'com.campusflow.backup.restore=' + name,
                              '--network none --memory 2g --memory-swap 2g --tmpfs',
                              shlex.quote('/var/lib/postgresql:rw,nosuid,size=1g'),
                              '-e POSTGRES_PASSWORD=temporary-backup-verification', shlex.quote(image)])
            if self.remote(config, start, check=False).returncode:
                raise RuntimeError('could not start isolated restore database on the VM')
            started = True
            wait = ('i=0; until sudo -n docker exec ' + name + ' pg_isready -U postgres -d postgres >/dev/null 2>&1; '
                    'do i=$((i+1)); [ $i -lt 90 ] || exit 1; sleep 1; done')
            if self.remote(config, wait, timeout=150, check=False).returncode:
                raise RuntimeError('isolated restore database did not become ready')
            decrypt = subprocess.Popen(self.gpg(config, '--decrypt', str(database)), stdout=subprocess.PIPE,
                                       stderr=subprocess.DEVNULL)
            restore = None
            try:
                restore = subprocess.Popen(
                    self.ssh_command(config, 'sudo -n docker exec -i ' + name +
                                     ' pg_restore --exit-on-error --no-owner --no-acl -U postgres -d postgres'),
                    stdin=decrypt.stdout, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                decrypt.stdout.close()
                if restore.wait(timeout=1800) != 0 or decrypt.wait(timeout=60) != 0:
                    raise RuntimeError('database restore or decryption failed')
            finally:
                for process in (restore, decrypt):
                    if process is not None and process.poll() is None:
                        process.kill()
                        process.wait()
            psql = 'sudo -n docker exec -i ' + name + ' psql -U postgres -d postgres -At -f -'
            counts = parse_counts(self.remote(config, psql, data=COUNT_SQL).stdout)
            before, after = self.source_counts or (None, None)
            compared = compare_counts(counts, before, after)
            keys = set(self.remote(config, psql, data='SELECT storage_key FROM cf_file_attachment;\n').stdout.split())
            if any(not BLOB_NAME.fullmatch(key) for key in keys):
                raise ValueError('invalid restored attachment key')
            if keys - names:
                raise ValueError('backup is missing referenced attachments')
            return {'database_restored': True, 'referenced_attachments': len(keys), 'missing_attachments': 0,
                    'row_counts': counts, 'compared_with_source': compared,
                    'restore_location': 'isolated container on VM'}
        finally:
            if started:
                self.remote(config, 'sudo -n docker rm -f ' + name + ' >/dev/null', check=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config', type=Path, required=True)
    parser.add_argument('action', choices=['run', 'check'])
    parser.add_argument('backup', nargs='?', type=Path)
    args = parser.parse_args()
    try:
        config = load_config(args.config)
        backend = WindowsBackend() if IS_WINDOWS else PipelineBackend()
        if args.action == 'run':
            if args.backup:
                raise ValueError('unexpected backup path')
            result = run_backup(config, backend)
            print('Verified backup created: ' + result.name)
        else:
            if not args.backup:
                raise ValueError('backup path required')
            result = check_backup(args.backup, config, backend)
            print('Restore verified; referenced attachments: ' + str(result['referenced_attachments']))
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError, tarfile.TarError) as error:
        print('Backup failed: ' + str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
