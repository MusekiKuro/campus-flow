import { realpath, stat, readFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const projectRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../../../..');
const loopbackHosts = new Set(['127.0.0.1', 'localhost', '[::1]', '::1']);

function required(value, name) {
  if (!value?.trim()) throw new Error(`e2e_preflight_missing_${name}`);
  return value.trim();
}

function parseBaseUrl(value) {
  let base;
  try {
    base = new URL(value);
  } catch {
    throw new Error('e2e_preflight_invalid_base_url');
  }
  if (base.protocol !== 'http:' || !loopbackHosts.has(base.hostname) || !base.port || base.pathname !== '/' || base.search || base.hash) {
    throw new Error('e2e_preflight_requires_explicit_loopback_http_origin');
  }
  return base;
}

function checkRunIdentity(runId, fixturePrefix) {
  if (!/^[a-zA-Z0-9][a-zA-Z0-9._-]{4,17}$/.test(runId)) throw new Error('e2e_preflight_invalid_run_id');
  if (!/^[a-zA-Z0-9][a-zA-Z0-9._-]{3,7}$/.test(fixturePrefix)) throw new Error('e2e_preflight_invalid_fixture_prefix');
}

async function readPrivateAdminFile(fileValue) {
  const credentialPath = await realpath(required(fileValue, 'admin_credential_file'));
  const repoPath = await realpath(projectRoot);
  if (credentialPath === repoPath || credentialPath.startsWith(`${repoPath}${path.sep}`)) {
    throw new Error('e2e_preflight_admin_credential_file_must_be_outside_workspace');
  }
  const info = await stat(credentialPath);
  if (!info.isFile() || (info.mode & 0o777) !== 0o600) throw new Error('e2e_preflight_admin_credential_file_must_be_mode_0600');
  let value;
  try {
    value = JSON.parse(await readFile(credentialPath, 'utf8'));
  } catch {
    throw new Error('e2e_preflight_invalid_admin_credential_file');
  }
  if (typeof value?.email !== 'string' || !value.email.includes('@') || typeof value?.password !== 'string' || !value.password) {
    throw new Error('e2e_preflight_invalid_admin_credential_file');
  }
  return value;
}

async function readJsonResponse(response, errorCode) {
  try {
    return await response.json();
  } catch {
    throw new Error(errorCode);
  }
}

export default async function e2ePreflight() {
  const base = parseBaseUrl(required(process.env.E2E_BASE_URL, 'base_url'));
  const runId = required(process.env.E2E_RUN_ID, 'run_id');
  const fixturePrefix = required(process.env.E2E_FIXTURE_PREFIX, 'fixture_prefix');
  checkRunIdentity(runId, fixturePrefix);

  const admin = await readPrivateAdminFile(process.env.E2E_ADMIN_CREDENTIAL_FILE);
  const readinessUrl = new URL('/api/account', base);
  let readiness;
  try {
    readiness = await fetch(readinessUrl, { signal: AbortSignal.timeout(5000) });
  } catch {
    throw new Error('e2e_preflight_owned_loopback_server_unavailable');
  }
  if (readiness.status !== 401) throw new Error('e2e_preflight_expected_unauthenticated_account_response');

  let loginResponse;
  try {
    loginResponse = await fetch(new URL('/api/auth/login', base), {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(admin),
      signal: AbortSignal.timeout(10000),
    });
  } catch {
    throw new Error('e2e_preflight_admin_login_unavailable');
  }
  if (loginResponse.status !== 200) throw new Error('e2e_preflight_admin_credentials_rejected');
  const login = await readJsonResponse(loginResponse, 'e2e_preflight_invalid_admin_login_response');
  if (typeof login?.token !== 'string' || !login.token) throw new Error('e2e_preflight_invalid_admin_login_response');

  let accountResponse;
  try {
    accountResponse = await fetch(new URL('/api/account', base), {
      headers: { authorization: `Bearer ${login.token}` },
      signal: AbortSignal.timeout(5000),
    });
  } catch {
    throw new Error('e2e_preflight_admin_account_unavailable');
  }
  if (accountResponse.status !== 200) throw new Error('e2e_preflight_admin_account_unavailable');
  const account = await readJsonResponse(accountResponse, 'e2e_preflight_invalid_admin_account_response');
  if (account?.role !== 'ADMIN' || account?.enabled !== true) throw new Error('e2e_preflight_seed_account_must_be_enabled_admin');
}
