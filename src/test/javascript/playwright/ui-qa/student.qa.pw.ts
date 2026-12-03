import { expect, test } from '@playwright/test';
import { installMockApi } from './mock-api';
import { attachErrorRecorder, checkDesktopAndMobile, maybeCaptureScreenshot, switchLocale } from './qa-helpers';

test.describe('UI-QA STUDENT flows (LEADER vs MEMBER: FEAT-07, FEAT-08, FEAT-10)', () => {
  test('STUDENT LEADER: calendar, milestones apply-template, consultations booking, TeamContributionPanel, showcase consent, defense sheet', async ({
    page,
  }) => {
    const errors = attachErrorRecorder(page);
    const api = await installMockApi(page, 'STUDENT_LEADER', 'ru');

    // 1. /calendar: deadlines + .ics download
    await page.goto('/calendar');
    await expect(page.locator('.cf-calendar-grid')).toBeVisible();
    await expect(page.locator('.cf-calendar')).toContainText('Интеллектуальный помощник расписания');
    await page.locator('.cf-calendar-download').click();
    expect(api.downloads.some(u => u.startsWith('/api/calendar/events.ics'))).toBe(true);
    await maybeCaptureScreenshot(page, 'uiqa-06-student-calendar.png');
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /calendar [ru]');

    await switchLocale(page, 'kk');
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /calendar [kk]');
    await switchLocale(page, 'en');
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /calendar [en]');
    await switchLocale(page, 'ru');

    // 2. /projects/101/milestones: LEADER apply-template preview + confirm flow
    await page.goto('/projects/101/milestones');
    const tplToggle = page.locator('.cf-milestone-template > button');
    await expect(tplToggle).toBeVisible();
    await tplToggle.click();
    const tplPanel = page.locator('.cf-milestone-template-panel');
    await expect(tplPanel).toBeVisible();
    await expect(tplPanel).toContainText('Подготовка датасета');
    await expect(tplPanel).toContainText('Предзащита прототипа');
    await tplPanel.locator('button.cf-milestone-primary').click();
    await expect(tplPanel).toBeHidden();
    await expect(page.locator('.cf-page')).toContainText('Подготовка датасета');
    await expect(page.locator('.cf-page')).toContainText('Предзащита прототипа');
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /projects/101/milestones [ru]');

    // 3. /projects/101/overview: TeamContributionPanel visible + upcoming slot + book open slot
    await page.goto('/projects/101/overview');
    await expect(page.locator('.cf-contribution-panel')).toBeVisible();
    const consultations = page.locator('.cf-consultations');
    await expect(consultations).toBeVisible();
    await expect(consultations.locator('.cf-consultations-next')).toContainText('Каб. 304 / Google Meet');
    await expect(consultations.locator('.cf-consultations-open')).toContainText('Аудитория 210');

    // Book the open slot
    await consultations.locator('.cf-consultations-open button').first().click();
    const bookForm = consultations.locator('.cf-consultations-book');
    await expect(bookForm).toBeVisible();
    await bookForm.locator('input').fill('Подготовим демо предзащиты');
    await bookForm.locator('button').click();
    await expect(consultations.locator('.cf-consultations-open')).not.toContainText('Аудитория 210');
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /projects/101/overview [ru]');

    // 4. /projects/102/overview: ShowcasePanel consent flow for completed project
    await page.goto('/projects/102/overview');
    const showcasePanel = page.locator('.cf-showcase-panel');
    await expect(showcasePanel).toBeVisible();
    await expect(showcasePanel.locator('[data-testid="showcase-state"]')).toBeVisible();
    await showcasePanel.locator('button[type="submit"]').click();
    await expect(showcasePanel.locator('button[type="submit"]')).toHaveCount(0);
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /projects/102/overview [ru]');

    // 5. /projects/102/defense-sheet
    await page.goto('/projects/102/defense-sheet');
    await expect(page.locator('.cf-defense-sheet')).toBeVisible();
    await checkDesktopAndMobile(page, 'STUDENT_LEADER /projects/102/defense-sheet [ru]');

    api.assertNoUnhandledRequests();
    errors.assertClean();
  });

  test('STUDENT MEMBER: TeamContributionPanel hidden, no template apply, no slot booking, no showcase consent', async ({ page }) => {
    const errors = attachErrorRecorder(page);
    const api = await installMockApi(page, 'STUDENT_MEMBER', 'ru');

    await page.goto('/calendar');
    await expect(page.locator('.cf-calendar-grid')).toBeVisible();
    await checkDesktopAndMobile(page, 'STUDENT_MEMBER /calendar [ru]');

    await page.goto('/projects/101/overview');
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Интеллектуальный помощник расписания');
    await expect(page.locator('.cf-contribution-panel')).toHaveCount(0);
    await expect(page.locator('.cf-consultations')).toBeVisible();
    await expect(page.locator('.cf-consultations-open button')).toHaveCount(0);
    await checkDesktopAndMobile(page, 'STUDENT_MEMBER /projects/101/overview [ru]');

    await page.goto('/projects/101/milestones');
    await expect(page.locator('.cf-milestone-template')).toHaveCount(0);
    await checkDesktopAndMobile(page, 'STUDENT_MEMBER /projects/101/milestones [ru]');

    await page.goto('/projects/102/overview');
    await expect(page.locator('.cf-showcase-panel')).toHaveCount(0);
    await checkDesktopAndMobile(page, 'STUDENT_MEMBER /projects/102/overview [ru]');

    await page.goto('/projects/102/defense-sheet');
    await expect(page.locator('.cf-defense-sheet')).toBeVisible();
    await checkDesktopAndMobile(page, 'STUDENT_MEMBER /projects/102/defense-sheet [ru]');

    api.assertNoUnhandledRequests();
    errors.assertClean();
  });
});
