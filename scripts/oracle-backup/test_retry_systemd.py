"""Exercise backup retry and timer behavior with temporary user units and synthetic data."""

import datetime
import json
import os
import shutil
import subprocess
import tempfile
import time
import unittest
import uuid
from pathlib import Path
from types import SimpleNamespace

import backup
from test_backup import FakeBackend


HERE = Path(__file__).resolve().parent
SYSTEMCTL = shutil.which('systemctl')


@unittest.skipUnless(SYSTEMCTL and os.environ.get('XDG_RUNTIME_DIR'), 'requires a running user systemd manager')
class SystemdBackupRetryTests(unittest.TestCase):
    def setUp(self):
        probe = subprocess.run([SYSTEMCTL, '--user', 'show', '-p', 'State'], capture_output=True, timeout=10)
        if probe.returncode:
            self.skipTest('user systemd manager is unavailable')

        self.temp = tempfile.TemporaryDirectory(prefix='cf-backup-retry-test-')
        self.root = Path(self.temp.name)
        self.backups = self.root / 'backups'
        self.log = self.root / 'events.log'
        self.alerts = self.root / 'alerts.log'
        self.name = 'cfbackup-test-' + uuid.uuid4().hex
        self.service = self.name + '.service'
        self.timer = self.name + '.timer'
        self.alert = self.name + '-alert.service'
        self.runtime_units = Path(os.environ['XDG_RUNTIME_DIR']) / 'systemd' / 'user'
        self.runtime_units_created = not self.runtime_units.exists()
        self.unit_paths = [self.runtime_units / name for name in (self.service, self.timer, self.alert)]
        self.stamp = Path.home() / '.local/share/systemd/timers' / ('stamp-' + self.timer)
        self.addCleanup(self.cleanup_units)
        self.runtime_units.mkdir(parents=True, exist_ok=True)

        self.config = SimpleNamespace(backup_dir=self.backups, retention_count=30)
        self.previous = backup.run_backup(self.config, FakeBackend())
        self.previous_contents = {path.name: path.read_bytes() for path in self.previous.iterdir()}
        self.worker = self.root / 'worker.py'
        self.worker.write_text(
            'import sys\n'
            'from pathlib import Path\n'
            'from types import SimpleNamespace\n'
            f'sys.path.insert(0, {json.dumps(str(HERE))})\n'
            'import backup\n'
            'from test_backup import FakeBackend\n'
            'mode, root, allowed_failures = sys.argv[1], Path(sys.argv[2]), int(sys.argv[3])\n'
            'if mode == "alert":\n'
            '    with (root / "alerts.log").open("a") as output: output.write("alert\\n")\n'
            '    sys.exit(0)\n'
            'log = root / "events.log"\n'
            'attempt = len(log.read_text().splitlines()) + 1 if log.exists() else 1\n'
            'config = SimpleNamespace(backup_dir=root / "backups", retention_count=30)\n'
            'try:\n'
            '    backup.run_backup(config, FakeBackend(fail_capture="attachments" if attempt <= allowed_failures else None))\n'
            'except RuntimeError:\n'
            '    with log.open("a") as output: output.write("failure\\n")\n'
            '    sys.exit(1)\n'
            'with log.open("a") as output: output.write("success\\n")\n'
        )

    def cleanup_units(self):
        for unit in (self.timer, self.service, self.alert):
            subprocess.run([SYSTEMCTL, '--user', 'stop', unit],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20)
            subprocess.run([SYSTEMCTL, '--user', 'reset-failed', unit],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10)
        for path in self.unit_paths:
            path.unlink(missing_ok=True)
        self.stamp.unlink(missing_ok=True)
        subprocess.run([SYSTEMCTL, '--user', 'daemon-reload'],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20)
        self.temp.cleanup()
        if self.runtime_units_created:
            try:
                self.runtime_units.rmdir()
            except OSError:
                pass

    def write_units(self, failures=0, timer_kind=None, retry_interval='400ms'):
        service_source = (HERE / 'systemd/campusflow-backup.service').read_text()
        self.assertEqual(service_source.count('OnFailure=campusflow-backup-alert.service'), 1)
        self.assertEqual(service_source.count('campusflow-backup-alert.service'), 2)
        self.assertEqual(service_source.count('RestartSec=5min'), 1)
        self.assertIn('Restart=on-failure', service_source)
        self.assertIn('StartLimitIntervalSec=0', service_source)
        service = service_source.replace('campusflow-backup-alert.service', self.alert)
        service = service.replace('RestartSec=5min', 'RestartSec=' + retry_interval)
        service = service.replace('TimeoutStartSec=2h', 'TimeoutStartSec=10s')
        service = self.replace_line(service, 'ExecStart=',
                                    f'ExecStart=/usr/bin/python3 {self.worker} attempt {self.root} {failures}')
        self.assertNotIn('campusflow-backup-alert.service', service)
        self.unit_paths[0].write_text(service)

        alert_source = (HERE / 'systemd/campusflow-backup-alert.service').read_text()
        alert = self.replace_line(alert_source, 'ExecStart=',
                                  f'ExecStart=/usr/bin/python3 {self.worker} alert {self.root} 0')
        self.unit_paths[2].write_text(alert)

        if timer_kind:
            timer_source = (HERE / 'systemd/campusflow-backup.timer').read_text()
            self.assertIn('OnStartupSec=5min', timer_source)
            self.assertIn('Persistent=true', timer_source)
            timer = self.replace_line(timer_source, 'Unit=', 'Unit=' + self.service)
            if timer_kind == 'startup':
                timer = self.replace_line(timer, 'OnCalendar=', 'OnCalendar=2099-01-01 00:00:00 UTC')
            elif timer_kind == 'calendar':
                timer = self.replace_line(timer, 'OnCalendar=', 'OnCalendar=hourly')
                timer = self.replace_line(timer, 'OnStartupSec=', '')
            else:
                raise ValueError('unknown timer kind')
            timer = timer.replace('[Timer]\n', '[Timer]\nAccuracySec=100ms\n', 1)
            self.unit_paths[1].write_text(timer)

        self.systemctl('daemon-reload')

    def replace_line(self, source, prefix, replacement):
        lines = source.splitlines()
        self.assertEqual(sum(line.startswith(prefix) for line in lines), 1, prefix)
        return '\n'.join(replacement if line.startswith(prefix) else line for line in lines) + '\n'

    def systemctl(self, *args):
        return subprocess.run([SYSTEMCTL, '--user', *args], check=True, capture_output=True, text=True, timeout=20)

    def events(self, path):
        return path.read_text().splitlines() if path.exists() else []

    def wait_until(self, predicate, description, timeout=15):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if predicate():
                return
            time.sleep(0.05)
        self.fail(f'timed out waiting for {description}; events={self.events(self.log)}, alerts={self.events(self.alerts)}')

    def assert_previous_preserved(self):
        self.assertEqual({path.name: path.read_bytes() for path in self.previous.iterdir()}, self.previous_contents)
        self.assertFalse(list(self.backups.glob('.partial-*')))

    def test_repeats_failures_and_notifications_until_success_without_losing_previous_backup(self):
        # The alert unit retains systemd's default 5-starts-per-10s limit.
        # Space synthetic failures far enough apart that this is representative
        # of the production five-minute interval rather than triggering that limit.
        self.write_units(failures=6, retry_interval='2500ms')
        self.systemctl('start', '--no-block', self.service)
        self.wait_until(lambda: self.events(self.log) == ['failure'] * 6 + ['success'], 'six failures and successful retry', timeout=30)
        self.wait_until(lambda: len(self.events(self.alerts)) == 6, 'one notification attempt for each failure')
        time.sleep(3.2)
        self.assertEqual(self.events(self.log), ['failure'] * 6 + ['success'])
        self.assertEqual(len(self.events(self.alerts)), 6)
        self.assert_previous_preserved()
        self.assertEqual(len(list(self.backups.glob('cfbackup-*'))), 2)

    def test_successful_first_run_is_not_repeated_or_reported_as_failure(self):
        self.write_units()
        self.systemctl('start', '--no-block', self.service)
        self.wait_until(lambda: self.events(self.log) == ['success'], 'successful initial run')
        time.sleep(1.2)
        self.assertEqual(self.events(self.log), ['success'])
        self.assertEqual(self.events(self.alerts), [])
        self.assert_previous_preserved()

    def test_startup_timer_runs_after_its_five_minute_deadline_has_passed(self):
        value = self.systemctl('show', '-p', 'UserspaceTimestampMonotonic', '--value').stdout.strip()
        if not value or time.monotonic() - int(value) / 1_000_000 < 310:
            self.skipTest('user manager has not been running for at least five minutes')
        self.write_units(timer_kind='startup')
        self.systemctl('start', '--no-block', self.timer)
        self.wait_until(lambda: self.events(self.log) == ['success'], 'startup timer run')
        self.assert_previous_preserved()

    def test_persistent_calendar_timer_catches_up_on_a_missed_run(self):
        now = datetime.datetime.now()
        if now.minute == 59 and now.second >= 45:
            self.skipTest('too close to the hourly boundary to distinguish a missed run')
        self.write_units(timer_kind='calendar')
        self.stamp.parent.mkdir(parents=True, exist_ok=True)
        self.stamp.touch(exist_ok=False)
        old_time = time.time() - 2 * 3600
        os.utime(self.stamp, (old_time, old_time))
        self.systemctl('start', '--no-block', self.timer)
        self.wait_until(lambda: self.events(self.log) == ['success'], 'persistent calendar catch-up')
        self.assert_previous_preserved()

    @unittest.skipUnless(os.environ.get('CAMPUSFLOW_VERIFY_INSTALLED_BACKUP') == '1', 'opt-in installed-unit check')
    def test_installed_units_and_loaded_manager_settings_match_the_tested_templates(self):
        installed = Path.home() / '.config/systemd/user'
        for name in ('campusflow-backup.service', 'campusflow-backup.timer', 'campusflow-backup-alert.service'):
            self.assertEqual((installed / name).read_bytes(), (HERE / 'systemd' / name).read_bytes(), name)
        service = self.systemctl('show', 'campusflow-backup.service', '-p', 'Restart', '-p', 'RestartUSec',
                                 '-p', 'StartLimitIntervalUSec', '-p', 'OnFailure', '-p', 'ExecStopPost',
                                 '-p', 'DropInPaths').stdout
        for expected in ('Restart=on-failure', 'RestartUSec=5min', 'StartLimitIntervalUSec=0',
                         'OnFailure=campusflow-backup-alert.service'):
            self.assertIn(expected, service)
        service_lines = service.splitlines()
        self.assertIn('DropInPaths=', service_lines)
        stop_post = next(line for line in service_lines if line.startswith('ExecStopPost='))
        self.assertIn('SERVICE_RESULT', stop_post)
        self.assertIn('campusflow-backup-alert.service', stop_post)
        timer = self.systemctl('show', 'campusflow-backup.timer', '-p', 'Persistent', '-p', 'TimersMonotonic',
                               '-p', 'TimersCalendar', '-p', 'Unit', '-p', 'DropInPaths').stdout
        for expected in ('Persistent=yes', 'OnStartupUSec=5min', '02:30:00 Asia/Almaty',
                         'Unit=campusflow-backup.service'):
            self.assertIn(expected, timer)
        self.assertIn('DropInPaths=', timer.splitlines())


if __name__ == '__main__':
    unittest.main()
