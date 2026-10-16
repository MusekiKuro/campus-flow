import { randomBytes } from 'node:crypto';
import { spawn } from 'node:child_process';
import { appendFile, chmod, lstat, mkdtemp, readFile, realpath, rm, writeFile } from 'node:fs/promises';
import path from 'node:path';

const workspace = process.cwd();
const adminEmail = 'admin@localhost';
const adminPassword = 'admin';
const loopbackHosts = new Set(['127.0.0.1', 'localhost', '[::1]']);

function isInside(parent, candidate) {
  const relative = path.relative(parent, candidate);
  return relative === '' || (!relative.startsWith(`..${path.sep}`) && relative !== '..' && !path.isAbsolute(relative));
}

function requiredEnv(name) {
  const value = process.env[name]?.trim();
  if (!value) throw new Error(`ci_missing_${name.toLowerCase()}`);
  if (/[\r\n]/.test(value)) throw new Error(`ci_invalid_${name.toLowerCase()}`);
  return value;
}

function safeName(value, pattern, errorCode) {
  if (!pattern.test(value)) throw new Error(errorCode);
  return value;
}

async function listeningPorts() {
  const files = ['/proc/net/tcp', '/proc/net/tcp6'];
  const contents = await Promise.all(
    files.map(file =>
      readFile(file, 'utf8').catch(error => {
        if (error.code === 'ENOENT') return '';
        throw error;
      }),
    ),
  );
  const result = new Set();
  for (const content of contents) {
    for (const line of content.trim().split('\n').slice(1)) {
      const fields = line.trim().split(/\s+/);
      const localPort = fields[1]?.split(':').at(-1);
      if (fields[3] === '0A' && localPort) result.add(Number.parseInt(localPort, 16));
    }
  }
  return result;
}

function choosePort(start, occupied) {
  const range = 10_000;
  for (let offset = 0; offset < range; offset += 1) {
    const port = start + offset;
    if (!occupied.has(port)) {
      occupied.add(port);
      return port;
    }
  }
  throw new Error('ci_loopback_port_range_exhausted');
}

async function writePrivateFile(filePath, value) {
  await writeFile(filePath, value, { mode: 0o600, flag: 'wx' });
  await chmod(filePath, 0o600);
  const info = await lstat(filePath);
  if (!info.isFile() || info.isSymbolicLink() || info.nlink !== 1 || (info.mode & 0o777) !== 0o600) {
    throw new Error('ci_private_file_permissions_invalid');
  }
}

async function prepare() {
  const runnerTemp = await realpath(requiredEnv('RUNNER_TEMP'));
  const githubEnv = requiredEnv('GITHUB_ENV');
  const runId = safeName(requiredEnv('GITHUB_RUN_ID'), /^[0-9]{1,20}$/, 'ci_invalid_workflow_run_id');
  const attempt = safeName(requiredEnv('GITHUB_RUN_ATTEMPT'), /^[0-9]{1,4}$/, 'ci_invalid_workflow_run_attempt');
  const privateDir = await mkdtemp(path.join(runnerTemp, 'campusflow-ci-'));
  await chmod(privateDir, 0o700);

  try {
    const workspaceReal = await realpath(workspace);
    const privateReal = await realpath(privateDir);
    if (privateReal === workspaceReal || privateReal.startsWith(`${workspaceReal}${path.sep}`)) {
      throw new Error('ci_private_directory_must_be_outside_workspace');
    }

    const composeProject = `campusflow-ci-${runId}-${attempt}`;
    const e2eRunId = `cfci${runId.slice(-8)}${attempt.slice(-3)}`;
    const fixturePrefix = `ci${runId.slice(-4).padStart(2, '0')}`;
    safeName(composeProject, /^[a-z0-9][a-z0-9_-]{0,62}$/, 'ci_invalid_compose_project');
    safeName(e2eRunId, /^[a-zA-Z0-9][a-zA-Z0-9._-]{4,17}$/, 'ci_invalid_e2e_run_id');
    safeName(fixturePrefix, /^[a-zA-Z0-9][a-zA-Z0-9._-]{3,7}$/, 'ci_invalid_e2e_fixture_prefix');

    const occupiedPorts = await listeningPorts();
    const runSuffix = Number(runId.slice(-8)) + Number(attempt.slice(-3));
    const appPort = choosePort(40_000 + (runSuffix % 10_000), occupiedPorts);
    const mailpitPort = choosePort(50_000 + (runSuffix % 10_000), occupiedPorts);
    const composeEnv = path.join(privateDir, 'compose.env');
    const credentialFile = path.join(privateDir, 'e2e-admin.json');
    const databasePassword = randomBytes(32).toString('hex');
    const envText = [
      'POSTGRES_DB=campusflow',
      'POSTGRES_USER=campusflow',
      `POSTGRES_PASSWORD=${databasePassword}`,
      `CAMPUSFLOW_HTTP_PORT=${appPort}`,
      `CAMPUSFLOW_MAILPIT_PORT=${mailpitPort}`,
      'MAIL_PREVIEW_FROM=campusflow-ci@example.invalid',
      '',
    ].join('\n');
    await writePrivateFile(composeEnv, envText);
    await writePrivateFile(credentialFile, `${JSON.stringify({ email: adminEmail, password: adminPassword })}\n`);

    const origin = `http://127.0.0.1:${appPort}`;
    const environment = {
      CF_CI_PRIVATE_DIR: privateDir,
      CF_CI_COMPOSE_ENV: composeEnv,
      CF_CI_PROJECT: composeProject,
      CF_CI_BASE_URL: origin,
      E2E_BASE_URL: origin,
      E2E_ADMIN_CREDENTIAL_FILE: credentialFile,
      E2E_RUN_ID: e2eRunId,
      E2E_FIXTURE_PREFIX: fixturePrefix,
    };
    for (const [name, value] of Object.entries(environment)) {
      if (/[\r\n]/.test(value)) throw new Error('ci_invalid_github_environment_value');
      await appendFile(githubEnv, `${name}=${value}\n`, { mode: 0o600 });
    }

    await writePrivateFile(
      path.join(privateDir, 'run-identity.json'),
      `${JSON.stringify({ project: composeProject, origin, runId: e2eRunId, fixturePrefix, appPort, mailpitPort })}\n`,
    );
    process.stdout.write('Prepared private E2E credentials and an isolated Compose identity.\n');
  } catch (error) {
    await rm(privateDir, { recursive: true, force: true });
    throw error;
  }
}

function composeArgs(args) {
  const privateDir = path.resolve(requiredEnv('CF_CI_PRIVATE_DIR'));
  const composeEnv = path.resolve(requiredEnv('CF_CI_COMPOSE_ENV'));
  const project = safeName(requiredEnv('CF_CI_PROJECT'), /^campusflow-ci-[0-9]{1,20}-[0-9]{1,4}$/, 'ci_invalid_compose_project');
  if (path.dirname(composeEnv) !== privateDir || isInside(workspace, privateDir)) {
    throw new Error('ci_private_compose_config_path_invalid');
  }
  return ['compose', '--project-name', project, '--env-file', composeEnv, '-f', 'compose.yaml', ...args];
}

function run(command, args, { timeoutMs, captureBytes = 0, environment = process.env } = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(command, args, { cwd: workspace, env: environment, stdio: captureBytes ? ['ignore', 'pipe', 'pipe'] : 'inherit' });
    let stdout = '';
    let stderr = '';
    let captured = 0;
    const save = (destination, chunk) => {
      if (!captureBytes || captured >= captureBytes) return;
      const allowed = Math.min(chunk.length, captureBytes - captured);
      if (destination === 'stdout') stdout += chunk.subarray(0, allowed).toString('utf8');
      else stderr += chunk.subarray(0, allowed).toString('utf8');
      captured += allowed;
    };
    if (captureBytes) {
      child.stdout.on('data', chunk => save('stdout', chunk));
      child.stderr.on('data', chunk => save('stderr', chunk));
    }

    const timer = setTimeout(() => {
      child.kill('SIGTERM');
      setTimeout(() => child.kill('SIGKILL'), 5000).unref();
    }, timeoutMs);
    child.once('error', error => {
      clearTimeout(timer);
      reject(error);
    });
    child.once('close', (code, signal) => {
      clearTimeout(timer);
      resolve({ code: code ?? 1, signal, stdout, stderr });
    });
  });
}

async function composeUp() {
  const result = await run('docker', composeArgs(['up', '--build', '--detach', '--wait', '--wait-timeout', '600']), {
    timeoutMs: 35 * 60 * 1000,
  });
  if (result.code !== 0) throw new Error(`ci_compose_up_failed_${result.code}`);
}

async function readPrivateAdmin() {
  const credentialFile = path.resolve(requiredEnv('E2E_ADMIN_CREDENTIAL_FILE'));
  const privateDir = path.resolve(requiredEnv('CF_CI_PRIVATE_DIR'));
  if (path.dirname(credentialFile) !== privateDir) throw new Error('ci_admin_credentials_not_in_private_directory');
  const info = await lstat(credentialFile);
  if (!info.isFile() || info.isSymbolicLink() || info.nlink !== 1 || (info.mode & 0o777) !== 0o600) {
    throw new Error('ci_admin_credentials_permissions_invalid');
  }
  const credentials = JSON.parse(await readFile(credentialFile, 'utf8'));
  if (credentials.email !== adminEmail || credentials.password !== adminPassword) {
    throw new Error('ci_admin_credentials_unexpected');
  }
  return credentials;
}

async function liveOpenApiCheck() {
  const origin = new URL(requiredEnv('E2E_BASE_URL'));
  if (origin.protocol !== 'http:' || !loopbackHosts.has(origin.hostname) || !origin.port || origin.pathname !== '/') {
    throw new Error('ci_openapi_requires_loopback_origin');
  }
  const credentials = await readPrivateAdmin();
  const loginResponse = await fetch(new URL('/api/auth/login', origin), {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(credentials),
    signal: AbortSignal.timeout(10_000),
  });
  if (!loginResponse.ok) throw new Error('ci_openapi_admin_login_failed');
  const login = await loginResponse.json();
  if (typeof login?.token !== 'string' || login.token.length < 16) throw new Error('ci_openapi_admin_token_missing');

  const child = await run('npm', ['run', 'api:live:check'], {
    timeoutMs: 60_000,
    environment: {
      ...process.env,
      CAMPUSFLOW_API_BASE_URL: origin.origin,
      CAMPUSFLOW_API_TOKEN: login.token,
    },
  });
  if (child.code !== 0) throw new Error(`ci_live_openapi_check_failed_${child.code}`);
}

function redact(text, values) {
  let result = text.replace(/Bearer\s+[A-Za-z0-9._~-]+/gi, 'Bearer [redacted]');
  for (const value of values) {
    if (value) result = result.split(value).join('[redacted]');
  }
  return result;
}

async function diagnostics() {
  const privateDir = path.resolve(requiredEnv('CF_CI_PRIVATE_DIR'));
  const envText = await readFile(path.resolve(requiredEnv('CF_CI_COMPOSE_ENV')), 'utf8');
  const databasePassword = envText
    .split('\n')
    .find(line => line.startsWith('POSTGRES_PASSWORD='))
    ?.slice('POSTGRES_PASSWORD='.length);
  const values = [databasePassword, adminPassword];
  const identity = JSON.parse(await readFile(path.join(privateDir, 'run-identity.json'), 'utf8'));
  const composeProject = safeName(requiredEnv('CF_CI_PROJECT'), /^campusflow-ci-[0-9]{1,20}-[0-9]{1,4}$/, 'ci_invalid_compose_project');
  if (identity.project !== composeProject) throw new Error('ci_compose_project_identity_mismatch');

  const status = await run('docker', composeArgs(['ps', '--all']), { timeoutMs: 30_000, captureBytes: 512 * 1024 });
  await writePrivateFile(path.join(privateDir, 'compose-status.txt'), `${redact(status.stdout + status.stderr, values)}\n`);
  const logs = await run(
    'docker',
    composeArgs(['logs', '--no-color', '--since', '15m', '--tail', '200', 'app', 'postgresql', 'gateway', 'mailpit', 'mailpit-preview']),
    { timeoutMs: 45_000, captureBytes: 3 * 1024 * 1024 },
  );
  await writePrivateFile(path.join(privateDir, 'compose-logs.txt'), `${redact(logs.stdout + logs.stderr, values)}\n`);
  await writePrivateFile(
    path.join(privateDir, 'diagnostics-result.json'),
    `${JSON.stringify({ statusExit: status.code, logsExit: logs.code, maxCapturedBytes: 3 * 1024 * 1024 })}\n`,
  );
  process.stdout.write('Bounded Compose status and recent service logs were captured privately under RUNNER_TEMP.\n');
}

async function composeDown() {
  const privateDir = path.resolve(requiredEnv('CF_CI_PRIVATE_DIR'));
  const composeEnv = path.resolve(requiredEnv('CF_CI_COMPOSE_ENV'));
  const credentialFile = path.resolve(requiredEnv('E2E_ADMIN_CREDENTIAL_FILE'));
  if (path.dirname(composeEnv) !== privateDir || path.dirname(credentialFile) !== privateDir || isInside(workspace, privateDir)) {
    throw new Error('ci_private_cleanup_path_invalid');
  }
  const identity = JSON.parse(await readFile(path.join(privateDir, 'run-identity.json'), 'utf8'));
  if (identity.project !== requiredEnv('CF_CI_PROJECT')) throw new Error('ci_compose_project_identity_mismatch');
  let failure;
  try {
    for (let attempt = 0; attempt < 2; attempt += 1) {
      const result = await run('docker', composeArgs(['down', '--volumes', '--remove-orphans', '--timeout', '30']), {
        timeoutMs: 120_000,
      });
      if (result.code === 0) {
        failure = undefined;
        break;
      }
      failure = new Error(`ci_compose_down_failed_${result.code}`);
      if (attempt === 0) await new Promise(resolve => setTimeout(resolve, 1000));
    }
  } catch (error) {
    failure = error;
  }
  await Promise.all([rm(composeEnv, { force: true }), rm(credentialFile, { force: true })]);
  if (failure) throw failure;
  process.stdout.write('Removed only the exact CI Compose project and its named volumes.\n');
}

async function main() {
  const command = process.argv[2];
  if (command === 'prepare') return prepare();
  if (command === 'up') return composeUp();
  if (command === 'live-openapi') return liveOpenApiCheck();
  if (command === 'diagnostics') return diagnostics();
  if (command === 'down') return composeDown();
  throw new Error('ci_expected_prepare_up_live-openapi_diagnostics_or_down');
}

main().catch(error => {
  process.stderr.write(`${error instanceof Error ? error.message : 'ci_unexpected_failure'}\n`);
  process.exitCode = 1;
});
