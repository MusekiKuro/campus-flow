import path from 'node:path';
import { defineConfig, devices } from '@playwright/test';

process.umask(0o077);

const required = (name: string): string => {
  const value = process.env[name]?.trim();
  if (!value) throw new Error(`e2e_config_missing_${name.toLowerCase()}`);
  return value;
};

const baseURL = new URL(required('E2E_BASE_URL'));
if (
  baseURL.protocol !== 'http:' ||
  !['127.0.0.1', 'localhost', '[::1]', '::1'].includes(baseURL.hostname) ||
  !baseURL.port ||
  baseURL.pathname !== '/' ||
  baseURL.search ||
  baseURL.hash
) {
  throw new Error('e2e_config_requires_explicit_loopback_http_origin');
}

const runId = required('E2E_RUN_ID');
if (!/^[a-zA-Z0-9][a-zA-Z0-9._-]{4,17}$/.test(runId)) throw new Error('e2e_config_invalid_run_id');
const runDirectory = path.join('target', 'mvp', 'm2-cf17-e-16', 'runs', runId);

export default defineConfig({
  testDir: './src/test/javascript/playwright/e2e',
  testMatch: '**/*.pw.ts',
  globalSetup: './src/test/javascript/playwright/support/e2e-preflight.mjs',
  outputDir: path.join(runDirectory, 'artifacts'),
  retries: 0,
  globalTimeout: 300_000,
  fullyParallel: false,
  workers: 1,
  reporter: [['list'], ['html', { open: 'never', outputFolder: path.join(runDirectory, 'report') }]],
  use: {
    baseURL: baseURL.toString(),
    viewport: { width: 1280, height: 800 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
});
