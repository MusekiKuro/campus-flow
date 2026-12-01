import { randomBytes } from 'node:crypto';
import { realpath, stat, readFile } from 'node:fs/promises';
import path from 'node:path';
import { expect, type APIRequestContext, type Page } from '@playwright/test';

export type AdminCredentials = { email: string; password: string };
export type AccountFixture = AdminCredentials & { id: number; firstName: string; lastName: string };
export type AuthSession = { token: string; account: { id: number; role: 'ADMIN' | 'MENTOR' | 'STUDENT'; enabled: boolean } };
export type FullDefenseFixture = {
  admin: AdminCredentials;
  leader: AccountFixture;
  member: AccountFixture;
  outsider: AccountFixture;
  mentor: AccountFixture;
  project: { id: number; title: string; version: number; status: string; deadline: string };
  tag: string;
};

type ApiMethod = 'GET' | 'POST' | 'PUT' | 'DELETE';

const requiredEnv = (name: string): string => {
  const value = process.env[name]?.trim();
  if (!value) throw new Error(`e2e_missing_${name.toLowerCase()}`);
  return value;
};

export const e2eRunId = (): string => requiredEnv('E2E_RUN_ID');
export const e2eFixturePrefix = (): string => requiredEnv('E2E_FIXTURE_PREFIX');

export async function readAdminCredentials(): Promise<AdminCredentials> {
  const credentialPath = await realpath(requiredEnv('E2E_ADMIN_CREDENTIAL_FILE'));
  const repoPath = await realpath(process.cwd());
  if (credentialPath === repoPath || credentialPath.startsWith(`${repoPath}${path.sep}`)) {
    throw new Error('e2e_admin_credential_file_must_be_outside_workspace');
  }
  const info = await stat(credentialPath);
  if (!info.isFile() || (info.mode & 0o777) !== 0o600) throw new Error('e2e_admin_credential_file_must_be_mode_0600');
  let value: unknown;
  try {
    value = JSON.parse(await readFile(credentialPath, 'utf8')) as unknown;
  } catch {
    throw new Error('e2e_invalid_admin_credential_file');
  }
  const credentials = value as Partial<AdminCredentials> | null;
  if (
    typeof credentials?.email !== 'string' ||
    !credentials.email.includes('@') ||
    typeof credentials?.password !== 'string' ||
    !credentials.password
  ) {
    throw new Error('e2e_invalid_admin_credential_file');
  }
  return { email: credentials.email, password: credentials.password };
}

export async function api<T = Record<string, unknown>>(
  request: APIRequestContext,
  token: string | undefined,
  method: ApiMethod,
  endpoint: string,
  expectedStatus: number,
  body?: unknown,
): Promise<T> {
  const response = await request.fetch(endpoint, {
    method,
    headers: token ? { authorization: `Bearer ${token}` } : undefined,
    ...(body === undefined ? {} : { data: body }),
  });
  if (response.status() !== expectedStatus) {
    throw new Error(`e2e_api_status_${method.toLowerCase()}_${expectedStatus}_${response.status()}`);
  }
  if (expectedStatus === 204) return undefined as T;
  return (await response.json()) as T;
}

export async function apiLogin(request: APIRequestContext, credentials: AdminCredentials): Promise<AuthSession> {
  const result = await api<{ token: string }>(request, undefined, 'POST', '/api/auth/login', 200, {
    email: credentials.email,
    password: credentials.password,
  });
  if (!result.token) throw new Error('e2e_api_login_missing_token');
  const account = await api<AuthSession['account']>(request, result.token, 'GET', '/api/account', 200);
  return { token: result.token, account };
}

function uniqueTag(): string {
  return `${e2eFixturePrefix()}-${e2eRunId()}-${randomBytes(5).toString('hex')}`;
}

function newPassword(): string {
  return `${randomBytes(24).toString('base64url')}9!`;
}

export function dateAfter(days: number): string {
  return new Date(Date.now() + days * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

async function registerStudent(request: APIRequestContext, adminToken: string, tag: string, kind: string): Promise<AccountFixture> {
  const email = `${tag}-${kind.toLowerCase()}@example.test`;
  const password = newPassword();
  // Registration is invitation-only: an administrator issues a one-time link and the student registers through it.
  const invitation = await api<{ inviteUrl: string }>(request, adminToken, 'POST', '/api/admin/invitations', 201, {
    email,
    role: 'STUDENT',
    preferredLocale: 'en',
  });
  const inviteToken = new URL(invitation.inviteUrl).searchParams.get('invite');
  if (!inviteToken) throw new Error('e2e_invitation_link_missing_token');
  const account = await api<AccountFixture>(request, undefined, 'POST', '/api/auth/register', 201, {
    firstName: kind,
    lastName: `E2E ${tag}`,
    password,
    preferredLocale: 'en',
    inviteToken,
  });
  return { ...account, email, password };
}

export async function createFullDefenseFixture(request: APIRequestContext): Promise<FullDefenseFixture> {
  const tag = uniqueTag();
  const admin = await readAdminCredentials();
  const adminSession = await apiLogin(request, admin);
  if (adminSession.account.role !== 'ADMIN' || !adminSession.account.enabled) throw new Error('e2e_seed_account_must_be_enabled_admin');

  const leader = await registerStudent(request, adminSession.token, tag, 'Leader');
  const member = await registerStudent(request, adminSession.token, tag, 'Member');
  const outsider = await registerStudent(request, adminSession.token, tag, 'Outsider');
  const mentorPassword = newPassword();
  const mentor = await api<AccountFixture>(request, adminSession.token, 'POST', '/api/admin/users', 201, {
    firstName: 'Mentor',
    lastName: `E2E ${tag}`,
    email: `${tag}-mentor@example.test`,
    password: mentorPassword,
    role: 'MENTOR',
    preferredLocale: 'en',
  });
  Object.assign(mentor, { password: mentorPassword });

  const leaderSession = await apiLogin(request, leader);
  const team = await api<{ id: number }>(request, leaderSession.token, 'POST', '/api/teams', 201, {
    name: `E2E ${tag}`,
    description: `Isolated browser fixture ${tag}`,
  });
  const memberSession = await apiLogin(request, member);
  await api(request, memberSession.token, 'POST', `/api/teams/${team.id}/join-requests`, 201);
  const requests = await api<Array<{ id: number; status: string; version: number; student?: { id: number } }>>(
    request,
    leaderSession.token,
    'GET',
    `/api/membership-requests?status=PENDING&teamId=${team.id}`,
    200,
  );
  const join = requests.find(item => item.student?.id === member.id && item.status === 'PENDING');
  if (!join) throw new Error('e2e_member_join_request_missing');
  await api(request, leaderSession.token, 'POST', `/api/membership-requests/${join.id}/decision`, 200, {
    decision: 'ACCEPT',
    expectedVersion: join.version,
  });

  const category = await api<{ id: number }>(request, adminSession.token, 'POST', '/api/categories', 201, {
    nameKk: `E2E ${tag}`,
    nameRu: `E2E ${tag}`,
    nameEn: `E2E ${tag}`,
    descriptionKk: 'Browser-test category',
    descriptionRu: 'Browser-test category',
    descriptionEn: 'Browser-test category',
  });
  const deadline = dateAfter(45);
  const project = await api<{ id: number; version: number; status: string; title: string; deadline: string }>(
    request,
    leaderSession.token,
    'POST',
    '/api/projects',
    201,
    {
      title: `E2E defense ${tag}`,
      description: `Project created through the real API for ${tag}.`,
      teamId: team.id,
      categoryId: category.id,
      startDate: dateAfter(0),
      deadline,
    },
  );
  await api(request, leaderSession.token, 'POST', `/api/projects/${project.id}/members`, 201, {
    userId: member.id,
    expectedVersion: project.version,
  });
  const currentProject = await api<typeof project>(request, leaderSession.token, 'GET', `/api/projects/${project.id}`, 200);
  const assignedProject = await api<typeof currentProject>(request, adminSession.token, 'PUT', `/api/projects/${project.id}/mentor`, 200, {
    mentorId: mentor.id,
    expectedVersion: currentProject.version,
  });

  return { admin, leader, member, outsider, mentor: { ...mentor, password: mentorPassword }, project: assignedProject, tag };
}

export async function createStudentAccount(request: APIRequestContext, kind: string): Promise<AccountFixture> {
  const adminSession = await apiLogin(request, await readAdminCredentials());
  return registerStudent(request, adminSession.token, uniqueTag(), kind);
}

export async function signInUi(page: Page, credentials: AdminCredentials): Promise<void> {
  await page.goto('/login');
  await page.locator('.cf-language select').selectOption('en');
  await page.locator('#cf-email').fill(credentials.email);
  await page.locator('#cf-password').fill(credentials.password);
  await page.locator('form button[type="submit"]').click();
  await expect(page.locator('header .cf-top-actions a[href="/account/profile"]')).toBeVisible();
}

export async function signOutUi(page: Page): Promise<void> {
  await page.locator('.cf-top-actions > button.cf-link-button').click();
  await expect(page).toHaveURL(/\/login$/);
}
