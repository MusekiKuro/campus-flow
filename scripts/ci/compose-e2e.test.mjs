import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { mkdtemp, readFile, readdir, rm, stat } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import { promisify } from 'node:util';

const run = promisify(execFile);
const helper = fileURLToPath(new URL('./compose-e2e.mjs', import.meta.url));
const workspace = path.resolve(path.dirname(helper), '../..');

test('prepare creates private disposable E2E inputs and loopback-only Compose identity', async () => {
  const runnerTemp = await mkdtemp(path.join(tmpdir(), 'campusflow-ci-helper-test-'));
  const githubEnv = path.join(runnerTemp, 'github-env');
  try {
    await run(process.execPath, [helper, 'prepare'], {
      cwd: workspace,
      encoding: 'utf8',
      env: {
        ...process.env,
        RUNNER_TEMP: runnerTemp,
        GITHUB_ENV: githubEnv,
        GITHUB_RUN_ID: '765432109876543210',
        GITHUB_RUN_ATTEMPT: '12',
      },
    });
    const envText = await readFile(githubEnv, 'utf8');
    const variables = Object.fromEntries(
      envText
        .trim()
        .split('\n')
        .map(line => {
          const separator = line.indexOf('=');
          return [line.slice(0, separator), line.slice(separator + 1)];
        }),
    );
    const privateDir = variables.CF_CI_PRIVATE_DIR;
    const privateFiles = await readdir(privateDir);
    const composeText = await readFile(variables.CF_CI_COMPOSE_ENV, 'utf8');
    const credentialsText = await readFile(variables.E2E_ADMIN_CREDENTIAL_FILE, 'utf8');
    const credentials = JSON.parse(credentialsText);
    const privateInfo = await stat(privateDir);
    const credentialInfo = await stat(variables.E2E_ADMIN_CREDENTIAL_FILE);
    const composeInfo = await stat(variables.CF_CI_COMPOSE_ENV);
    const composePassword = composeText.match(/^POSTGRES_PASSWORD=([a-f0-9]{64})$/m)?.[1];
    const appPort = Number(composeText.match(/^CAMPUSFLOW_HTTP_PORT=(\d+)$/m)?.[1]);
    const mailpitPort = Number(composeText.match(/^CAMPUSFLOW_MAILPIT_PORT=(\d+)$/m)?.[1]);

    assert.equal(privateInfo.mode & 0o777, 0o700);
    assert.equal(credentialInfo.mode & 0o777, 0o600);
    assert.equal(composeInfo.mode & 0o777, 0o600);
    assert.equal(path.relative(workspace, variables.E2E_ADMIN_CREDENTIAL_FILE).startsWith('..'), true);
    assert.equal(credentials.email === 'admin@localhost' && credentials.password === 'admin', true);
    assert.equal(Boolean(composePassword), true);
    assert.equal(composePassword && !credentialsText.includes(composePassword), true);
    assert.equal(Number.isInteger(appPort) && appPort > 0 && appPort < 65536, true);
    assert.equal(Number.isInteger(mailpitPort) && mailpitPort > 0 && mailpitPort < 65536 && mailpitPort !== appPort, true);
    assert.match(variables.CF_CI_PROJECT, /^campusflow-ci-[0-9]+-[0-9]+$/);
    assert.match(variables.E2E_BASE_URL, /^http:\/\/127\.0\.0\.1:\d+$/);
    assert.match(variables.E2E_RUN_ID, /^[A-Za-z0-9][A-Za-z0-9._-]{4,17}$/);
    assert.match(variables.E2E_FIXTURE_PREFIX, /^[A-Za-z0-9][A-Za-z0-9._-]{3,7}$/);
    assert.equal(/(?:POSTGRES_PASSWORD=|"password":\s*")admin/.test(envText), false);
    assert.deepEqual(privateFiles.sort(), ['compose.env', 'e2e-admin.json', 'run-identity.json']);
  } finally {
    await rm(runnerTemp, { recursive: true, force: true });
  }
});

test('prepare pads a one-digit workflow run ID into a valid fixture prefix', async () => {
  const runnerTemp = await mkdtemp(path.join(tmpdir(), 'campusflow-ci-boundary-test-'));
  const githubEnv = path.join(runnerTemp, 'github-env');
  try {
    await run(process.execPath, [helper, 'prepare'], {
      cwd: workspace,
      encoding: 'utf8',
      env: {
        ...process.env,
        RUNNER_TEMP: runnerTemp,
        GITHUB_ENV: githubEnv,
        GITHUB_RUN_ID: '1',
        GITHUB_RUN_ATTEMPT: '1',
      },
    });
    const envText = await readFile(githubEnv, 'utf8');
    const variables = Object.fromEntries(
      envText
        .trim()
        .split('\n')
        .map(line => {
          const separator = line.indexOf('=');
          return [line.slice(0, separator), line.slice(separator + 1)];
        }),
    );

    assert.match(variables.E2E_FIXTURE_PREFIX, /^[A-Za-z0-9][A-Za-z0-9._-]{3,7}$/);
    assert.equal(variables.E2E_FIXTURE_PREFIX, 'ci01');
    assert.match(variables.CF_CI_PROJECT, /^campusflow-ci-1-1$/);
  } finally {
    await rm(runnerTemp, { recursive: true, force: true });
  }
});
