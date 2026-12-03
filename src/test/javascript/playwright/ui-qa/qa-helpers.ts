import fs from 'node:fs';
import path from 'node:path';
import { expect, type Page } from '@playwright/test';
import type { Locale } from '../../../../main/webapp/app/shared/api/campusflow';

export const DESKTOP_VIEWPORT = { width: 1440, height: 900 };
export const MOBILE_VIEWPORT = { width: 320, height: 800 };

export type ErrorRecorder = {
  consoleErrors: string[];
  pageErrors: string[];
  assertClean: () => void;
};

export const attachErrorRecorder = (page: Page): ErrorRecorder => {
  const consoleErrors: string[] = [];
  const pageErrors: string[] = [];

  page.on('console', msg => {
    if (msg.type() === 'error') {
      consoleErrors.push(msg.text());
    }
  });
  page.on('pageerror', error => {
    pageErrors.push(error.message || String(error));
  });

  return {
    consoleErrors,
    pageErrors,
    assertClean() {
      expect(consoleErrors, `Unexpected console.error messages: ${consoleErrors.join(' | ')}`).toEqual([]);
      expect(pageErrors, `Unexpected pageerror exceptions: ${pageErrors.join(' | ')}`).toEqual([]);
    },
  };
};

export const assertNoHorizontalOverflow = async (page: Page, contextLabel: string) => {
  const metrics = await page.evaluate(() => {
    const vw = document.documentElement.clientWidth;
    const offenders: string[] = [];
    for (const el of document.querySelectorAll<HTMLElement>('*')) {
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.right > vw + 1) {
        const cls = typeof el.className === 'string' ? el.className.trim().split(/\s+/).slice(0, 2).join('.') : '';
        offenders.push(`${el.tagName.toLowerCase()}${cls ? `.${cls}` : ''}(r=${Math.round(rect.right)},w=${Math.round(rect.width)})`);
        if (offenders.length >= 6) break;
      }
    }
    return {
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: vw,
      bodyScrollWidth: document.body.scrollWidth,
      offenders,
    };
  });
  expect(
    metrics.scrollWidth,
    `Horizontal overflow at ${contextLabel}: scrollWidth=${metrics.scrollWidth} > clientWidth=${metrics.clientWidth} (body=${metrics.bodyScrollWidth}; offenders=${metrics.offenders.join(', ')})`,
  ).toBeLessThanOrEqual(metrics.clientWidth);
};

export const assertNoUntranslatedKeys = async (page: Page, contextLabel: string) => {
  const text = await page.locator('body').innerText();
  expect(text, `Raw translation-not-found text at ${contextLabel}`).not.toMatch(/translation-not-found/i);
  expect(text, `Raw campusflow.* i18n key at ${contextLabel}`).not.toMatch(/(?<![@\w])campusflow\.[a-zA-Z0-9_.-]+\b/);
  expect(text, `Unresolved template placeholder at ${contextLabel}`).not.toMatch(
    /\{(count|value|from|to|date|score|min|days|page|total)\}/,
  );
};

export const switchLocale = async (page: Page, target: Locale) => {
  const select = page.locator('.cf-language select');
  await expect(select).toBeVisible();
  await select.selectOption(target);
  await expect(select).toHaveValue(target);
  await expect(select).toBeEnabled();
};

export const checkDesktopAndMobile = async (page: Page, contextLabel: string, extraMobileCheck?: () => Promise<void>): Promise<void> => {
  await page.setViewportSize(DESKTOP_VIEWPORT);
  await assertNoHorizontalOverflow(page, `${contextLabel} [1440x900]`);
  await assertNoUntranslatedKeys(page, `${contextLabel} [1440x900]`);

  await page.setViewportSize(MOBILE_VIEWPORT);
  await assertNoHorizontalOverflow(page, `${contextLabel} [320x800]`);
  await assertNoUntranslatedKeys(page, `${contextLabel} [320x800]`);
  if (extraMobileCheck) await extraMobileCheck();

  await page.setViewportSize(DESKTOP_VIEWPORT);
};

export const maybeCaptureScreenshot = async (page: Page, filename: string) => {
  const dir = process.env.UI_QA_SCREENSHOT_DIR?.trim();
  if (!dir) return;
  fs.mkdirSync(dir, { recursive: true });
  await page.setViewportSize(DESKTOP_VIEWPORT);
  await page.screenshot({ path: path.join(dir, filename), fullPage: false });
};
