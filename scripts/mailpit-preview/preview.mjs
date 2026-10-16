import { createHash, randomUUID } from 'node:crypto';
import { mkdir, readFile, rename, unlink, writeFile } from 'node:fs/promises';
import { dirname } from 'node:path';

const LEDGER_VERSION = 1;

function positiveInteger(name, value) {
  if (!Number.isSafeInteger(value) || value <= 0) {
    throw new TypeError(`${name} must be a positive integer`);
  }
  return value;
}

function nonNegativeInteger(name, value) {
  if (!Number.isSafeInteger(value) || value < 0) {
    throw new TypeError(`${name} must be a non-negative integer`);
  }
  return value;
}

function validateInboxRecord(record) {
  if (!record || typeof record !== 'object' || Array.isArray(record)) {
    throw new TypeError('fixture inbox contains an invalid message record');
  }
  for (const field of ['idempotencyKey', 'messageId', 'acceptedAt']) {
    if (typeof record[field] !== 'string' || record[field].length === 0) {
      throw new TypeError('fixture inbox contains an invalid message identity');
    }
  }
  if (!record.email || typeof record.email !== 'object' || Array.isArray(record.email)) {
    throw new TypeError('fixture inbox contains an invalid email envelope');
  }
  for (const field of ['to', 'subject', 'text', 'html']) {
    if (typeof record.email[field] !== 'string' || record.email[field].length === 0) {
      throw new TypeError('fixture inbox contains an incomplete email envelope');
    }
  }
}

export function previewIdentity(record) {
  validateInboxRecord(record);
  const tuple = JSON.stringify([record.idempotencyKey, record.acceptedAt, record.messageId]);
  return createHash('sha256').update(tuple, 'utf8').digest('hex');
}

function toMailpitPayload(record, from) {
  validateInboxRecord(record);
  return {
    From: { Email: from },
    To: [{ Email: record.email.to }],
    Subject: record.email.subject,
    Text: record.email.text,
    HTML: record.email.html,
  };
}

async function writeLedgerAtomically(ledgerPath, identities) {
  await mkdir(dirname(ledgerPath), { recursive: true, mode: 0o750 });
  const temporaryPath = `${ledgerPath}.${randomUUID()}.tmp`;
  const contents = `${JSON.stringify({ version: LEDGER_VERSION, sentIdentities: [...identities].sort() })}\n`;

  try {
    await writeFile(temporaryPath, contents, { encoding: 'utf8', flag: 'wx', mode: 0o600 });
    await rename(temporaryPath, ledgerPath);
  } catch (error) {
    await unlink(temporaryPath).catch(() => {});
    throw error;
  }
}

async function readLedger(ledgerPath) {
  let contents;
  try {
    contents = await readFile(ledgerPath, 'utf8');
  } catch (error) {
    if (error?.code !== 'ENOENT') throw error;
    const empty = new Set();
    await writeLedgerAtomically(ledgerPath, empty);
    return empty;
  }

  let ledger;
  try {
    ledger = JSON.parse(contents);
  } catch {
    throw new Error('preview ledger is unreadable');
  }
  if (
    !ledger ||
    ledger.version !== LEDGER_VERSION ||
    !Array.isArray(ledger.sentIdentities) ||
    ledger.sentIdentities.some(identity => typeof identity !== 'string' || !/^[a-f0-9]{64}$/.test(identity))
  ) {
    throw new Error('preview ledger has an unsupported format');
  }
  return new Set(ledger.sentIdentities);
}

function isTransientStatus(status) {
  return status === 408 || status === 429 || status >= 500;
}

function backoffMs(attempt, baseMs, maxMs) {
  return Math.min(baseMs * 2 ** (attempt - 1), maxMs);
}

function quietlyCancelBody(response) {
  return response.body?.cancel().catch(() => {});
}

export function createPreviewMirror({
  fixtureUrl = 'http://127.0.0.1:8787',
  mailpitSendUrl = 'http://mailpit:8025/api/v1/send',
  from = 'campusflow@example.invalid',
  ledgerPath = '/var/lib/mailpit-preview/sent.json',
  requestTimeoutMs = 2_000,
  retryAttempts = 3,
  retryBaseDelayMs = 250,
  retryMaxDelayMs = 1_000,
  fetchImpl = fetch,
  sleep = milliseconds => new Promise(resolve => setTimeout(resolve, milliseconds)),
} = {}) {
  const inboxUrl = new URL('/__fixture/inbox', fixtureUrl);
  const sendUrl = new URL(mailpitSendUrl);
  positiveInteger('requestTimeoutMs', requestTimeoutMs);
  positiveInteger('retryAttempts', retryAttempts);
  nonNegativeInteger('retryBaseDelayMs', retryBaseDelayMs);
  nonNegativeInteger('retryMaxDelayMs', retryMaxDelayMs);
  if (typeof from !== 'string' || from.trim() === '') throw new TypeError('from must be a non-empty email address');
  if (typeof ledgerPath !== 'string' || ledgerPath.trim() === '') throw new TypeError('ledgerPath must be a non-empty path');
  if (typeof fetchImpl !== 'function') throw new TypeError('fetchImpl must be a function');
  if (typeof sleep !== 'function') throw new TypeError('sleep must be a function');

  let sentIdentities;
  let ledgerLoad;

  async function loadLedgerOnce() {
    if (!ledgerLoad) ledgerLoad = readLedger(ledgerPath);
    sentIdentities = await ledgerLoad;
    return sentIdentities;
  }

  async function fetchInbox() {
    const response = await fetchImpl(inboxUrl, {
      headers: { accept: 'application/json' },
      signal: AbortSignal.timeout(requestTimeoutMs),
    });
    if (response.status !== 200) {
      await quietlyCancelBody(response);
      throw new Error('fixture inbox request failed');
    }

    let payload;
    try {
      payload = await response.json();
    } catch {
      throw new Error('fixture inbox response was invalid');
    }
    if (!payload || !Array.isArray(payload.messages)) {
      throw new Error('fixture inbox response was invalid');
    }
    return payload.messages;
  }

  async function sendWithRetry(record) {
    const body = JSON.stringify(toMailpitPayload(record, from));
    for (let attempt = 1; attempt <= retryAttempts; attempt += 1) {
      let retry;
      try {
        const response = await fetchImpl(sendUrl, {
          method: 'POST',
          headers: { accept: 'application/json', 'content-type': 'application/json' },
          body,
          signal: AbortSignal.timeout(requestTimeoutMs),
        });
        const status = response.status;
        await quietlyCancelBody(response);
        if (status === 200) return true;
        retry = isTransientStatus(status);
      } catch {
        retry = true;
      }

      if (!retry || attempt === retryAttempts) return false;
      await sleep(backoffMs(attempt, retryBaseDelayMs, retryMaxDelayMs));
    }
    return false;
  }

  async function pollOnce() {
    const identities = sentIdentities ?? (await loadLedgerOnce());
    const messages = await fetchInbox();
    let sent = 0;
    let skipped = 0;
    let failed = 0;

    for (const record of messages) {
      const identity = previewIdentity(record);
      if (identities.has(identity)) {
        skipped += 1;
        continue;
      }
      if (!(await sendWithRetry(record))) {
        failed += 1;
        continue;
      }

      const nextIdentities = new Set(identities);
      nextIdentities.add(identity);
      await writeLedgerAtomically(ledgerPath, nextIdentities);
      identities.add(identity);
      sent += 1;
    }

    return { found: messages.length, sent, skipped, failed };
  }

  return { pollOnce };
}
