import { expect, test } from '@playwright/test';
import { installMockApi } from './mock-api';
import { attachErrorRecorder, checkDesktopAndMobile, maybeCaptureScreenshot, switchLocale } from './qa-helpers';

test.describe('UI-QA MENTOR flows (FEAT-06, FEAT-08, ANALYTICS-02)', () => {
  test('mentor analytics, schedule, calendar, project overview/evaluation AI brief, defense sheet screen+print', async ({ page }) => {
    const errors = attachErrorRecorder(page);
    const api = await installMockApi(page, 'MENTOR', 'ru');

    // 1. /mentor/analytics: period selector, comparison strip, risk radar, velocity SVG, rubric 15/30/20/20/15, CSV exports
    await page.goto('/mentor/analytics');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('.cf-analytics-kpis').first()).toBeVisible();

    // Period selector -> comparison strip
    await page.locator('.cf-period select').selectOption('YEAR');
    await expect(page.locator('.cf-period-compare')).toBeVisible();

    // Risk radar filter
    await expect(page.locator('.cf-analytics-table tbody tr').first()).toBeVisible();
    await page.locator('.cf-analytics-filters button').nth(1).click(); // AT_RISK
    await expect(page.locator('#cf-risk-radar-heading')).toBeVisible();

    // Velocity SVG chart & rubric criteria (5 criteria: 15, 30, 20, 20, 15)
    await expect(page.locator('.cf-analytics-svg')).toHaveCount(3);
    const rubricBars = page.locator('.cf-rubric-criteria-list [role="progressbar"]');
    await expect(rubricBars).toHaveCount(5);
    const rubricText = await page.locator('.cf-rubric-criteria-list').innerText();
    expect(rubricText).toContain('/15');
    expect(rubricText).toContain('/30');
    expect(rubricText).toContain('/20');

    // Both CSV export buttons (grades CSV + analytics CSV)
    const exportBtns = page.locator('.cf-analytics-export-btn');
    await expect(exportBtns).toHaveCount(2);
    await exportBtns.nth(0).click();
    await exportBtns.nth(1).click();
    expect(api.downloads.some(u => u.startsWith('/api/mentor/exports/grades.csv'))).toBe(true);
    expect(api.downloads.some(u => u.startsWith('/api/mentor/exports/analytics.csv'))).toBe(true);

    await maybeCaptureScreenshot(page, 'uiqa-04-mentor-analytics.png');
    await checkDesktopAndMobile(page, 'MENTOR /mentor/analytics [ru]');
    await switchLocale(page, 'kk');
    await checkDesktopAndMobile(page, 'MENTOR /mentor/analytics [kk]');
    await switchLocale(page, 'en');
    await checkDesktopAndMobile(page, 'MENTOR /mentor/analytics [en]');
    await switchLocale(page, 'ru');

    // 2. /mentor/schedule: existing slots + create slot
    await page.goto('/mentor/schedule');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('.cf-schedule')).toContainText('Каб. 304 / Google Meet');
    await page.locator('.cf-schedule-form input[type="datetime-local"]').fill('2026-12-20T15:00');
    await page.locator('.cf-schedule-form input[type="text"], .cf-schedule-form input:not([type])').first().fill('Ауд. 412 / Zoom');
    await page.locator('.cf-schedule-form button[type="submit"]').click();
    await expect(page.locator('.cf-schedule')).toContainText('Ауд. 412 / Zoom');
    await checkDesktopAndMobile(page, 'MENTOR /mentor/schedule [ru]');

    // 3. /calendar: deadlines + .ics download
    await page.goto('/calendar');
    await expect(page.locator('.cf-calendar-grid')).toBeVisible();
    await page.locator('.cf-calendar-download').click();
    expect(api.downloads.some(u => u.startsWith('/api/calendar/events.ics'))).toBe(true);
    await checkDesktopAndMobile(page, 'MENTOR /calendar [ru]');

    // 4. /projects/101/overview: collapsed MentorAiBriefCard & TeamContributionPanel (no auto-generation!)
    await page.goto('/projects/101/overview');
    await expect(page.locator('.cf-contribution-panel')).toBeVisible();
    const collapsedBrief = page.locator('details.cf-brief-collapsible');
    await expect(collapsedBrief).toBeVisible();
    await expect(collapsedBrief).not.toHaveAttribute('open', '');
    expect(api.mentorBriefRequests).toBe(0);
    await checkDesktopAndMobile(page, 'MENTOR /projects/101/overview [ru]');

    // 5. /projects/101/evaluation: full MentorAiBriefCard click-to-generate, sources, provider badge & TeamContributionPanel
    await page.goto('/projects/101/evaluation');
    await expect(page.locator('.cf-contribution-panel')).toBeVisible();
    const evalBrief = page.locator('section.cf-brief-card');
    await expect(evalBrief).toBeVisible();
    expect(api.mentorBriefRequests).toBe(0);
    await evalBrief.getByRole('button', { name: /Создать сводку/i }).click();
    expect(api.mentorBriefRequests).toBe(1);
    await expect(evalBrief.locator('[data-testid="mentor-brief-badge"]')).toContainText('openrouter');
    await expect(evalBrief.locator('[data-testid="mentor-brief-badge"]')).toContainText('openrouter/free');
    await expect(evalBrief).toContainText('Команда уверенно закрыла спецификацию требований');
    await expect(evalBrief.locator('a[href="/projects/101/tasks?task=202"]')).toBeVisible();
    await maybeCaptureScreenshot(page, 'uiqa-05-mentor-evaluation-brief.png');
    await checkDesktopAndMobile(page, 'MENTOR /projects/101/evaluation [ru]');

    // 6. /projects/102/defense-sheet: screen + @media print emulation
    await page.goto('/projects/102/defense-sheet');
    await expect(page.locator('.cf-defense-sheet')).toBeVisible();
    await expect(page.locator('.cf-defense-sheet')).toContainText('Smart Campus Navigation');
    await expect(page.locator('.cf-defense-sheet')).toContainText('89');
    await expect(page.locator('.cf-defense-toolbar')).toBeVisible();
    await checkDesktopAndMobile(page, 'MENTOR /projects/102/defense-sheet [ru]');

    await page.emulateMedia({ media: 'print' });
    await expect(page.locator('.cf-defense-toolbar')).toBeHidden();
    await expect(page.locator('.cf-defense-sheet')).toBeVisible();
    await page.emulateMedia({ media: 'screen' });

    api.assertNoUnhandledRequests();
    errors.assertClean();
  });
});
