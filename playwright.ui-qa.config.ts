import fs from 'node:fs';
import path from 'node:path';
import { chromium, defineConfig, devices } from '@playwright/test';

const port = Number(process.env.UI_QA_PORT || 4179);
const baseURL = `http://127.0.0.1:${port}`;

const resolveChannel = (): 'chrome' | 'msedge' | undefined => {
  const explicit = process.env.UI_QA_BROWSER_CHANNEL?.trim();
  if (explicit === 'chrome' || explicit === 'msedge') return explicit;
  if (fs.existsSync(chromium.executablePath())) return undefined;
  if (process.platform === 'win32') {
    if (fs.existsSync('C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe')) return 'chrome';
    if (fs.existsSync('C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe')) return 'msedge';
  }
  return undefined;
};

const channel = resolveChannel();

export default defineConfig({
  testDir: './src/test/javascript/playwright/ui-qa',
  testMatch: '**/*.qa.pw.ts',
  outputDir: path.join('target', 'ui-qa', 'artifacts'),
  retries: 0,
  timeout: 45_000,
  globalTimeout: 240_000,
  fullyParallel: false,
  workers: 1,
  reporter: [['list']],
  webServer: {
    command: `node ./node_modules/vite/bin/vite.js preview --host 127.0.0.1 --port ${port} --strictPort`,
    url: `${baseURL}/`,
    reuseExistingServer: !process.env.CI,
    timeout: 30_000,
  },
  use: {
    baseURL,
    viewport: { width: 1440, height: 900 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'], ...(channel ? { channel } : {}) } }],
});
