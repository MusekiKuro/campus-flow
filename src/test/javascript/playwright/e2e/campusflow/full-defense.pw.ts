import { expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test';
import { createHash } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  api,
  apiLogin,
  createFullDefenseFixture,
  dateAfter,
  type AdminCredentials,
  type AccountFixture,
  type AuthSession,
  type FullDefenseFixture,
  signInUi,
} from '../../support/campusflow';

type ProjectState = { id: number; status: string; version: number };
type TaskState = { id: number; status: string; version: number };
type MilestoneState = { id: number; status: string; version: number; checkedAt?: string; checkRemarks?: string };
type ActorPage = { context: Awaited<ReturnType<Browser['newContext']>>; page: Page };

async function openActor(browser: Browser, credentials: AdminCredentials | AccountFixture): Promise<ActorPage> {
  const context = await browser.newContext({ baseURL: process.env.E2E_BASE_URL });
  try {
    const page = await context.newPage();
    await signInUi(page, credentials);
    return { context, page };
  } catch (error) {
    await context.close().catch(() => undefined);
    throw error;
  }
}

async function waitForProjectStatus(request: Parameters<typeof api>[0], token: string, projectId: number, status: string): Promise<void> {
  await expect
    .poll(async () => (await api<ProjectState>(request, token, 'GET', `/api/projects/${projectId}`, 200)).status, {
      message: `project ${projectId} should reach ${status}`,
      timeout: 15_000,
    })
    .toBe(status);
}

async function waitForTaskStatus(request: Parameters<typeof api>[0], token: string, taskId: number, status: string): Promise<void> {
  await expect
    .poll(async () => (await api<TaskState>(request, token, 'GET', `/api/tasks/${taskId}`, 200)).status, {
      message: `task ${taskId} should reach ${status}`,
      timeout: 15_000,
    })
    .toBe(status);
}

async function completeOptionalMilestone(
  leaderPage: Page,
  mentorPage: Page,
  fixture: FullDefenseFixture,
  request: Parameters<typeof api>[0],
  leaderToken: string,
  mentorToken: string,
): Promise<void> {
  const milestoneTitle = `Defense checkpoint ${fixture.tag}`;
  const projectId = fixture.project.id;
  await leaderPage.goto(`/projects/${projectId}/milestones`);
  await expect(leaderPage.getByRole('heading', { name: 'Project milestones', exact: true })).toBeVisible();
  await leaderPage.getByRole('button', { name: 'Add milestone', exact: true }).click();
  await leaderPage.locator('#cf-milestone-title').fill(milestoneTitle);
  await leaderPage.locator('#cf-milestone-description').fill(`Optional mentor-reviewed checkpoint for ${fixture.tag}.`);
  await leaderPage.locator('#cf-milestone-deadline').fill(dateAfter(25));
  const createResponse = leaderPage.waitForResponse(
    response => new URL(response.url()).pathname === '/api/milestones' && response.request().method() === 'POST',
  );
  await leaderPage.locator('.cf-milestone-edit-form').getByRole('button', { name: 'Save milestone', exact: true }).click();
  const created = (await createResponse).json() as Promise<MilestoneState>;
  const milestone = await created;
  expect(milestone.status).toBe('NOT_STARTED');

  await leaderPage.getByRole('button', { name: 'Start milestone', exact: true }).click();
  await leaderPage.locator('#cf-milestone-action-reason').fill('Begin the optional checkpoint.');
  const startResponse = leaderPage.waitForResponse(
    response =>
      new URL(response.url()).pathname === `/api/milestones/${milestone.id}/actions/start` && response.request().method() === 'POST',
  );
  await leaderPage.locator('.cf-milestone-action-form').getByRole('button', { name: 'Start milestone', exact: true }).click();
  expect((await startResponse).status()).toBe(200);
  await expect
    .poll(async () => (await api<MilestoneState>(request, leaderToken, 'GET', `/api/milestones/${milestone.id}`, 200)).status)
    .toBe('IN_PROGRESS');

  await leaderPage.getByRole('button', { name: 'Mark completed', exact: true }).click();
  await leaderPage.locator('#cf-milestone-action-reason').fill('The checkpoint result has been recorded.');
  const completeResponse = leaderPage.waitForResponse(
    response =>
      new URL(response.url()).pathname === `/api/milestones/${milestone.id}/actions/complete` && response.request().method() === 'POST',
  );
  await leaderPage.locator('.cf-milestone-action-form').getByRole('button', { name: 'Mark completed', exact: true }).click();
  expect((await completeResponse).status()).toBe(200);
  await expect
    .poll(async () => (await api<MilestoneState>(request, leaderToken, 'GET', `/api/milestones/${milestone.id}`, 200)).status)
    .toBe('COMPLETED');

  await mentorPage.goto(`/projects/${projectId}/milestones`);
  await expect(mentorPage.getByRole('heading', { name: milestoneTitle, exact: true })).toBeVisible();
  await mentorPage.getByRole('button', { name: 'Record mentor check', exact: true }).click();
  await mentorPage.locator('#cf-milestone-check-remarks').fill('Reviewed the submitted checkpoint against its evidence.');
  const checkResponse = mentorPage.waitForResponse(
    response => new URL(response.url()).pathname === `/api/milestones/${milestone.id}/check` && response.request().method() === 'POST',
  );
  await mentorPage.locator('.cf-milestone-action-form').getByRole('button', { name: 'Record mentor check', exact: true }).click();
  expect((await checkResponse).status()).toBe(200);
  await expect
    .poll(async () => (await api<MilestoneState>(request, mentorToken, 'GET', `/api/milestones/${milestone.id}`, 200)).checkedAt)
    .toBeTruthy();
}

async function waitForApprovalNotice(request: Parameters<typeof api>[0], token: string, projectId: number): Promise<void> {
  await expect
    .poll(
      async () => {
        const response = await request.get('/api/notifications?page=0&size=100', {
          headers: { authorization: `Bearer ${token}` },
        });
        if (response.status() !== 200) return false;
        const data = (await response.json()) as { content?: { title: string; targetId: number }[] };
        return Boolean(data.content?.some(item => item.title === 'Project approved' && item.targetId === projectId));
      },
      { message: 'initial approval notification should reach the leader', timeout: 20_000 },
    )
    .toBe(true);
}

const notificationText = {
  en: { heading: 'Notifications', title: 'Project approved', unread: 'Unread', markRead: 'Mark as read', read: 'Read' },
  ru: { heading: 'Уведомления', title: 'Проект одобрен', unread: 'Не прочитано', markRead: 'Отметить прочитанным', read: 'Прочитано' },
  kk: { heading: 'Хабарландырулар', title: 'Жоба мақұлданды', unread: 'Оқылмаған', markRead: 'Оқылды деп белгілеу', read: 'Оқылды' },
} as const;

async function verifyApprovalNoticeLocales(page: Page, projectId: number): Promise<void> {
  for (const locale of ['kk', 'ru', 'en'] as const) {
    const localeSave = page.waitForResponse(
      response => new URL(response.url()).pathname === '/api/account' && response.request().method() === 'PUT',
    );
    await page.locator('.cf-language select').selectOption(locale);
    expect((await localeSave).status()).toBe(200);
    await expect(page.locator('html')).toHaveAttribute('lang', locale);
    await page.goto('/notifications');
    await expect(page.getByRole('heading', { name: notificationText[locale].heading, exact: true })).toBeVisible();
    const notice = page
      .locator('.cf-notifications > li')
      .filter({ has: page.getByRole('heading', { name: notificationText[locale].title, exact: true }) })
      .filter({ has: page.locator(`a[href="/projects/${projectId}/overview"]`) });
    await expect(notice).toBeVisible();
    await expect(notice.locator('.cf-notification-status')).toHaveText(notificationText[locale].unread);
  }
}

async function markApprovalNoticeRead(page: Page, projectId: number): Promise<void> {
  await page.goto('/notifications');
  await expect(page.getByRole('heading', { name: notificationText.en.heading, exact: true })).toBeVisible();
  const notice = page
    .locator('.cf-notifications > li')
    .filter({ has: page.getByRole('heading', { name: notificationText.en.title, exact: true }) })
    .filter({ has: page.locator(`a[href="/projects/${projectId}/overview"]`) });
  await expect(notice).toBeVisible();
  const readResponse = page.waitForResponse(
    response => /^\/api\/notifications\/\d+\/read$/.test(new URL(response.url()).pathname) && response.request().method() === 'POST',
  );
  await notice.getByRole('button', { name: notificationText.en.markRead, exact: true }).click();
  expect((await readResponse).status()).toBe(200);
  await expect(notice.locator('.cf-notification-status')).toHaveText(notificationText.en.read);
}

async function uploadPrivateReport(
  page: Page,
  fixture: FullDefenseFixture,
): Promise<{ attachmentId: number; fileName: string; sha256: string }> {
  const fixtureImage = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../fixtures/integration-test.png');
  const fixtureBytes = await readFile(fixtureImage);
  const fileName = `private-report-${fixture.tag}.png`;
  await page.goto(`/projects/${fixture.project.id}/files`);
  await expect(page.getByRole('heading', { name: 'Attachments', exact: true })).toBeVisible();
  await page.locator('#cf-attachment-input').setInputFiles({
    name: fileName,
    mimeType: 'image/png',
    buffer: fixtureBytes,
  });
  const uploadResponse = page.waitForResponse(
    response => new URL(response.url()).pathname === '/api/attachments' && response.request().method() === 'POST',
  );
  await page.getByRole('button', { name: 'Upload file', exact: true }).click();
  const response = await uploadResponse;
  expect(response.status()).toBe(201);
  const created = (await response.json()) as { id: number; fileName: string };
  expect(created.fileName).toBe(fileName);
  await expect(page.getByRole('heading', { name: fileName, exact: true })).toBeVisible();
  return {
    attachmentId: created.id,
    fileName,
    sha256: createHash('sha256').update(fixtureBytes).digest('hex'),
  };
}

test('real full defense journey: review, rework, task completion, private file, notification and final evaluation', async ({
  browser,
  request,
}) => {
  test.setTimeout(120_000);
  const fixture = await createFullDefenseFixture(request);
  const leaderSession: AuthSession = await apiLogin(request, fixture.leader);
  const memberSession: AuthSession = await apiLogin(request, fixture.member);
  const outsiderSession: AuthSession = await apiLogin(request, fixture.outsider);
  const mentorSession: AuthSession = await apiLogin(request, fixture.mentor);
  const contexts: BrowserContext[] = [];
  try {
    const leader = await openActor(browser, fixture.leader);
    contexts.push(leader.context);
    const member = await openActor(browser, fixture.member);
    contexts.push(member.context);
    const outsider = await openActor(browser, fixture.outsider);
    contexts.push(outsider.context);
    const mentor = await openActor(browser, fixture.mentor);
    contexts.push(mentor.context);
    const projectId = fixture.project.id;
    await leader.page.goto(`/projects/${projectId}/overview`);
    await expect(leader.page.getByRole('heading', { name: fixture.project.title, exact: true })).toBeVisible();
    await leader.page.getByRole('button', { name: 'Submit for initial review', exact: true }).click();
    await waitForProjectStatus(request, leaderSession.token, projectId, 'SUBMITTED');

    await mentor.page.goto('/mentor/reviews');
    await expect(mentor.page.getByRole('heading', { name: 'Initial review', exact: true })).toBeVisible();
    await mentor.page.getByRole('link', { name: fixture.project.title, exact: true }).click();
    await mentor.page.getByRole('button', { name: 'Approve project', exact: true }).click();
    await waitForProjectStatus(request, mentorSession.token, projectId, 'APPROVED');
    await waitForApprovalNotice(request, leaderSession.token, projectId);
    await verifyApprovalNoticeLocales(leader.page, projectId);
    await markApprovalNoticeRead(leader.page, projectId);

    await leader.page.goto(`/projects/${projectId}/overview`);
    await leader.page.getByRole('button', { name: 'Start project', exact: true }).click();
    await waitForProjectStatus(request, leaderSession.token, projectId, 'IN_PROGRESS');
    await completeOptionalMilestone(leader.page, mentor.page, fixture, request, leaderSession.token, mentorSession.token);

    const taskTitle = `Defense task ${fixture.tag}`;
    await leader.page.goto(`/projects/${projectId}/tasks`);
    await leader.page.getByRole('button', { name: 'Create task', exact: true }).click();
    await leader.page.locator('#cf-task-title').fill(taskTitle);
    await leader.page.locator('#cf-task-description').fill(`UI-created task for ${fixture.tag}`);
    await leader.page.locator('#cf-task-assignee').selectOption(String(fixture.member.id));
    await leader.page.locator('#cf-task-deadline').fill(dateAfter(30));
    const taskCreateResponse = leader.page.waitForResponse(
      response => new URL(response.url()).pathname === '/api/tasks' && response.request().method() === 'POST',
    );
    await leader.page.locator('.cf-task-editor').getByRole('button', { name: 'Create task', exact: true }).click();
    const taskResponse = await taskCreateResponse;
    expect(taskResponse.status()).toBe(201);
    const task = (await taskResponse.json()) as TaskState;
    expect(task.status).toBe('TODO');

    await member.page.goto(`/projects/${projectId}/tasks?task=${task.id}`);
    await expect(member.page.getByRole('heading', { name: taskTitle, exact: true })).toBeVisible();
    await member.page.getByRole('button', { name: 'Start work', exact: true }).click();
    await waitForTaskStatus(request, memberSession.token, task.id, 'IN_PROGRESS');
    await member.page.getByRole('button', { name: 'Send to leader for review', exact: true }).click();
    await waitForTaskStatus(request, memberSession.token, task.id, 'REVIEW');

    await leader.page.goto(`/projects/${projectId}/tasks?task=${task.id}`);
    await expect(leader.page.getByRole('heading', { name: taskTitle, exact: true })).toBeVisible();
    await leader.page.locator('.cf-task-actions').getByRole('button', { name: 'Return for rework', exact: true }).click();
    await leader.page.locator('#cf-task-reason').fill('Please clarify the result and attach a short validation note.');
    const returnedTaskResponse = leader.page.waitForResponse(
      response => new URL(response.url()).pathname === `/api/tasks/${task.id}/actions/return` && response.request().method() === 'POST',
    );
    await leader.page.locator('.cf-task-reason-form').getByRole('button', { name: 'Return for rework', exact: true }).click();
    expect((await returnedTaskResponse).status()).toBe(200);
    await waitForTaskStatus(request, leaderSession.token, task.id, 'IN_PROGRESS');

    await member.page.goto(`/projects/${projectId}/tasks?task=${task.id}`);
    await member.page.getByRole('button', { name: 'Edit task', exact: true }).click();
    await member.page.locator('#cf-task-description').fill(`Reworked after the leader's review for ${fixture.tag}.`);
    const taskUpdateResponse = member.page.waitForResponse(
      response => new URL(response.url()).pathname === `/api/tasks/${task.id}` && response.request().method() === 'PUT',
    );
    await member.page.locator('.cf-task-editor').getByRole('button', { name: 'Save task', exact: true }).click();
    expect((await taskUpdateResponse).status()).toBe(200);
    await member.page.getByRole('button', { name: 'Send to leader for review', exact: true }).click();
    await waitForTaskStatus(request, memberSession.token, task.id, 'REVIEW');
    await leader.page.goto(`/projects/${projectId}/tasks?task=${task.id}`);
    await leader.page.locator('.cf-task-actions').getByRole('button', { name: 'Approve task', exact: true }).click();
    await waitForTaskStatus(request, leaderSession.token, task.id, 'DONE');

    const uploaded = await uploadPrivateReport(leader.page, fixture);
    await member.page.goto(`/projects/${projectId}/files`);
    const downloaded = member.page.waitForEvent('download');
    await member.page.getByRole('button', { name: `Download ${uploaded.fileName}`, exact: true }).click();
    const download = await downloaded;
    expect(download.suggestedFilename()).toBe(uploaded.fileName);
    const downloadedPath = await download.path();
    if (!downloadedPath) throw new Error('e2e_download_missing_temp_file');
    const downloadedSha256 = createHash('sha256')
      .update(await readFile(downloadedPath))
      .digest('hex');
    expect(downloadedSha256).toBe(uploaded.sha256);
    await outsider.page.goto(`/projects/${projectId}/files`);
    await expect(outsider.page.getByRole('alert')).toContainText('You do not have access to this page.');
    const outsiderDownload = await request.get(`/api/attachments/${uploaded.attachmentId}/content`, {
      headers: { authorization: `Bearer ${outsiderSession.token}` },
    });
    expect([403, 404]).toContain(outsiderDownload.status());

    await leader.page.goto(`/projects/${projectId}/overview`);
    await leader.page.getByRole('button', { name: 'Submit final work', exact: true }).click();
    await waitForProjectStatus(request, leaderSession.token, projectId, 'REVIEW');
    await mentor.page.goto(`/projects/${projectId}/evaluation`);
    await expect(mentor.page.getByRole('heading', { name: 'Final evaluation', exact: true })).toBeVisible();
    await mentor.page.getByRole('button', { name: 'Return for changes', exact: true }).click();
    await mentor.page.locator('#cf-evaluation-reason').fill('Add one concise explanation of the completed task review.');
    const finalReturnResponse = mentor.page.waitForResponse(
      response =>
        new URL(response.url()).pathname === `/api/projects/${projectId}/final-review/return` && response.request().method() === 'POST',
    );
    await mentor.page.getByRole('button', { name: 'Confirm return', exact: true }).click();
    expect((await finalReturnResponse).status()).toBe(200);
    await waitForProjectStatus(request, mentorSession.token, projectId, 'IN_PROGRESS');

    await leader.page.goto(`/projects/${projectId}/overview`);
    await leader.page.getByRole('button', { name: 'Submit final work', exact: true }).click();
    await waitForProjectStatus(request, leaderSession.token, projectId, 'REVIEW');
    await mentor.page.goto(`/projects/${projectId}/evaluation`);
    await mentor.page.getByRole('button', { name: 'Accept and evaluate', exact: true }).click();
    const scores = {
      ideaScore: '13',
      implementationScore: '27',
      taskScore: '18',
      technicalScore: '17',
      presentationScore: '14',
    };
    for (const [field, value] of Object.entries(scores)) await mentor.page.locator(`#cf-evaluation-${field}`).fill(value);
    await mentor.page.locator('#cf-evaluation-feedback').fill(`Final review for ${fixture.tag}.`);
    await expect(mentor.page.getByLabel('Preliminary total')).toHaveText('89 / 100');
    const evaluationResponse = mentor.page.waitForResponse(
      response =>
        new URL(response.url()).pathname === `/api/projects/${projectId}/final-review/accept` && response.request().method() === 'POST',
    );
    await mentor.page.getByRole('button', { name: 'Accept and complete', exact: true }).click();
    expect((await evaluationResponse).status()).toBe(200);
    await waitForProjectStatus(request, mentorSession.token, projectId, 'COMPLETED');
    const evaluation = await api<{ totalScore: number; projectId: number }>(
      request,
      mentorSession.token,
      'GET',
      `/api/projects/${projectId}/evaluation`,
      200,
    );
    expect(evaluation).toMatchObject({ totalScore: 89, projectId });
    await expect(mentor.page.getByText('89 / 100', { exact: true })).toBeVisible();
  } finally {
    await Promise.all(contexts.map(context => context.close()));
  }
});
