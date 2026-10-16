import { createServer } from 'node:http';
import { createPreviewMirror } from './preview.mjs';

function integerSetting(name, fallback) {
  const raw = process.env[name];
  if (raw === undefined || raw === '') return fallback;
  const value = Number(raw);
  if (!Number.isSafeInteger(value) || value <= 0) throw new TypeError(`${name} must be a positive integer`);
  return value;
}

const healthPort = integerSetting('MAIL_PREVIEW_HEALTH_PORT', 8788);
const pollIntervalMs = integerSetting('MAIL_PREVIEW_POLL_INTERVAL_MS', 2_000);
const mirror = createPreviewMirror({
  fixtureUrl: process.env.MAIL_FIXTURE_URL ?? 'http://127.0.0.1:8787',
  mailpitSendUrl: process.env.MAILPIT_SEND_URL ?? 'http://mailpit:8025/api/v1/send',
  from: process.env.MAIL_PREVIEW_FROM ?? 'campusflow@example.invalid',
  ledgerPath: process.env.MAIL_PREVIEW_LEDGER_PATH ?? '/var/lib/mailpit-preview/sent.json',
  requestTimeoutMs: integerSetting('MAIL_PREVIEW_REQUEST_TIMEOUT_MS', 2_000),
  retryAttempts: integerSetting('MAIL_PREVIEW_RETRY_ATTEMPTS', 3),
  retryBaseDelayMs: integerSetting('MAIL_PREVIEW_RETRY_BASE_DELAY_MS', 250),
  retryMaxDelayMs: integerSetting('MAIL_PREVIEW_RETRY_MAX_DELAY_MS', 1_000),
});

const healthServer = createServer((request, response) => {
  if (request.method === 'GET' && request.url === '/health') {
    response.writeHead(200, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
    response.end('{"status":"UP"}');
    return;
  }
  response.writeHead(404, { 'content-type': 'application/json; charset=utf-8' });
  response.end('{"status":"NOT_FOUND"}');
});

let stopping = false;
let pollTimer;

async function pollLoop() {
  try {
    const result = await mirror.pollOnce();
    process.stdout.write(`[mailpit-preview] found=${result.found} sent=${result.sent} skipped=${result.skipped} failed=${result.failed}\n`);
  } catch {
    process.stderr.write('[mailpit-preview] poll failed; will retry later (message details omitted)\n');
  }
  if (!stopping) pollTimer = setTimeout(pollLoop, pollIntervalMs);
}

healthServer.listen(healthPort, '127.0.0.1', () => {
  process.stdout.write(`Mailpit preview adapter health endpoint listening on 127.0.0.1:${healthPort}\n`);
  void pollLoop();
});

healthServer.on('error', () => {
  process.stderr.write('[mailpit-preview] health listener failed\n');
  process.exitCode = 1;
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => {
    stopping = true;
    clearTimeout(pollTimer);
    healthServer.close();
  });
}
