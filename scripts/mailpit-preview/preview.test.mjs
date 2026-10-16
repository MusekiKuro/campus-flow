import assert from 'node:assert/strict';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';

import { createPreviewMirror, previewIdentity } from './preview.mjs';

const sampleRecord = (overrides = {}) => ({
  idempotencyKey: 'event:42:student:EMAIL',
  messageId: 'fake-mail-1',
  acceptedAt: '2026-10-16T08:30:00.000Z',
  email: {
    to: 'student@example.invalid',
    subject: 'CampusFlow — тапсырма жаңартылды',
    text: 'Сәлем, студент!\nThe task is ready.',
    html: '<p>Сәлем, студент! <strong>The task is ready.</strong></p>',
    locale: 'kk',
  },
  ...overrides,
});

async function withLedger(run) {
  const directory = await mkdtemp(join(tmpdir(), 'campusflow-mailpit-preview-'));
  try {
    await run(join(directory, 'sent.json'));
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
}

const inboxResponse = messages => ({
  ok: true,
  status: 200,
  json: async () => ({ messages }),
});

const mailpitResponse = status => ({ ok: status >= 200 && status < 300, status });

function mirrorOptions(ledgerPath, fetchImpl, extra = {}) {
  return {
    fixtureUrl: 'http://127.0.0.1:8787',
    mailpitSendUrl: 'http://mailpit:8025/api/v1/send',
    from: 'campusflow@example.invalid',
    ledgerPath,
    requestTimeoutMs: 1_000,
    retryAttempts: 3,
    retryBaseDelayMs: 0,
    retryMaxDelayMs: 0,
    fetchImpl,
    ...extra,
  };
}

test('copies the exact Unicode subject, recipient, text and HTML using Mailpit send fields', async () => {
  await withLedger(async ledgerPath => {
    const record = sampleRecord();
    const calls = [];
    const fetchImpl = async (url, options = {}) => {
      calls.push({ url: String(url), options });
      return calls.length === 1 ? inboxResponse([record]) : mailpitResponse(200);
    };

    const result = await createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl)).pollOnce();

    assert.deepEqual(result, { found: 1, sent: 1, skipped: 0, failed: 0 });
    assert.equal(calls.length, 2);
    assert.equal(calls[0].url, 'http://127.0.0.1:8787/__fixture/inbox');
    assert.equal(calls[1].url, 'http://mailpit:8025/api/v1/send');
    assert.equal(calls[1].options.method, 'POST');
    assert.equal(calls[1].options.headers['content-type'], 'application/json');
    assert.equal(calls[1].options.signal instanceof AbortSignal, true);
    assert.deepEqual(JSON.parse(calls[1].options.body), {
      From: { Email: 'campusflow@example.invalid' },
      To: [{ Email: record.email.to }],
      Subject: record.email.subject,
      Text: record.email.text,
      HTML: record.email.html,
    });
  });
});

test('repeated polling and a new adapter instance skip an already recorded preview', async () => {
  await withLedger(async ledgerPath => {
    const record = sampleRecord();
    let sendCount = 0;
    const fetchImpl = async (url, options = {}) => {
      if (String(url).endsWith('/__fixture/inbox')) return inboxResponse([record]);
      sendCount += 1;
      assert.equal(options.method, 'POST');
      return mailpitResponse(200);
    };

    const firstProcess = createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl));
    assert.deepEqual(await firstProcess.pollOnce(), { found: 1, sent: 1, skipped: 0, failed: 0 });
    assert.deepEqual(await firstProcess.pollOnce(), { found: 1, sent: 0, skipped: 1, failed: 0 });

    const afterRestart = createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl));
    assert.deepEqual(await afterRestart.pollOnce(), { found: 1, sent: 0, skipped: 1, failed: 0 });
    assert.equal(sendCount, 1);

    const ledger = JSON.parse(await readFile(ledgerPath, 'utf8'));
    assert.equal(ledger.version, 1);
    assert.deepEqual(ledger.sentIdentities, [previewIdentity(record)]);
  });
});

test('a restarted fake gateway may reuse fake-mail-1 without suppressing a new acceptance', async () => {
  await withLedger(async ledgerPath => {
    const beforeRestart = sampleRecord();
    const afterRestart = sampleRecord({
      idempotencyKey: 'event:43:student:EMAIL',
      acceptedAt: '2026-10-16T08:31:00.000Z',
    });
    let messages = [beforeRestart];
    let sendCount = 0;
    const fetchImpl = async url => {
      if (String(url).endsWith('/__fixture/inbox')) return inboxResponse(messages);
      sendCount += 1;
      return mailpitResponse(200);
    };
    const mirror = createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl));

    assert.deepEqual(await mirror.pollOnce(), { found: 1, sent: 1, skipped: 0, failed: 0 });
    messages = [afterRestart];
    assert.deepEqual(await mirror.pollOnce(), { found: 1, sent: 1, skipped: 0, failed: 0 });
    assert.equal(beforeRestart.messageId, afterRestart.messageId);
    assert.notEqual(previewIdentity(beforeRestart), previewIdentity(afterRestart));
    assert.equal(sendCount, 2);
  });
});

test('transient failures retry a bounded number of times and are not recorded until success', async () => {
  await withLedger(async ledgerPath => {
    const record = sampleRecord();
    let sendCount = 0;
    const fetchImpl = async url => {
      if (String(url).endsWith('/__fixture/inbox')) return inboxResponse([record]);
      sendCount += 1;
      return mailpitResponse(sendCount <= 2 ? 503 : 200);
    };
    const mirror = createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl, { retryAttempts: 2 }));

    assert.deepEqual(await mirror.pollOnce(), { found: 1, sent: 0, skipped: 0, failed: 1 });
    assert.deepEqual(JSON.parse(await readFile(ledgerPath, 'utf8')).sentIdentities, []);
    assert.deepEqual(await mirror.pollOnce(), { found: 1, sent: 1, skipped: 0, failed: 0 });
    assert.equal(sendCount, 3);
    assert.deepEqual(JSON.parse(await readFile(ledgerPath, 'utf8')).sentIdentities, [previewIdentity(record)]);
  });
});

test('permanent Mailpit client errors are not retried or written to the ledger', async () => {
  await withLedger(async ledgerPath => {
    const record = sampleRecord();
    let sendCount = 0;
    const fetchImpl = async url => {
      if (String(url).endsWith('/__fixture/inbox')) return inboxResponse([record]);
      sendCount += 1;
      return mailpitResponse(400);
    };
    const mirror = createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl, { retryAttempts: 4 }));

    assert.deepEqual(await mirror.pollOnce(), { found: 1, sent: 0, skipped: 0, failed: 1 });
    assert.equal(sendCount, 1);
    assert.deepEqual(JSON.parse(await readFile(ledgerPath, 'utf8')).sentIdentities, []);
  });
});

test('Mailpit request timeouts are bounded and leave the preview unrecorded', async () => {
  await withLedger(async ledgerPath => {
    const record = sampleRecord();
    let sendCount = 0;
    const fetchImpl = (url, options = {}) => {
      if (String(url).endsWith('/__fixture/inbox')) return Promise.resolve(inboxResponse([record]));
      sendCount += 1;
      return new Promise((resolve, reject) => {
        options.signal.addEventListener('abort', () => reject(options.signal.reason), { once: true });
      });
    };
    const mirror = createPreviewMirror(mirrorOptions(ledgerPath, fetchImpl, { requestTimeoutMs: 10, retryAttempts: 2 }));

    const keepEventLoopAlive = setTimeout(() => {}, 1_000);
    try {
      assert.deepEqual(await mirror.pollOnce(), { found: 1, sent: 0, skipped: 0, failed: 1 });
      assert.equal(sendCount, 2);
      assert.deepEqual(JSON.parse(await readFile(ledgerPath, 'utf8')).sentIdentities, []);
    } finally {
      clearTimeout(keepEventLoopAlive);
    }
  });
});
