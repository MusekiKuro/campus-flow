const supportedLocales = new Set(['kk', 'ru', 'en']);
const supportedModes = new Set(['normal', 'accepted-but-lost', 'retryable', 'permanent']);
const idempotencyKeyPattern = /^[A-Za-z0-9:._-]{1,255}$/;

function normalizeEmail(email) {
  if (!email || typeof email !== 'object' || Array.isArray(email)) {
    throw new TypeError('email must be an object');
  }

  const normalized = {
    to: email.to,
    subject: email.subject,
    text: email.text,
    html: email.html,
    locale: email.locale,
  };

  for (const field of ['to', 'subject', 'text', 'html']) {
    if (typeof normalized[field] !== 'string' || normalized[field].trim() === '') {
      throw new TypeError(`${field} must be a non-empty string`);
    }
  }
  if (!supportedLocales.has(normalized.locale)) {
    throw new TypeError('locale must be kk, ru, or en');
  }

  return normalized;
}

function copyRecord(record) {
  return {
    idempotencyKey: record.idempotencyKey,
    messageId: record.messageId,
    acceptedAt: record.acceptedAt,
    email: { ...record.email },
  };
}

export function createFakeGateway({ idempotencyWindowMs = 30 * 60 * 1000, now = () => Date.now() } = {}) {
  if (!Number.isSafeInteger(idempotencyWindowMs) || idempotencyWindowMs <= 0) {
    throw new TypeError('idempotencyWindowMs must be a positive safe integer');
  }
  if (typeof now !== 'function') {
    throw new TypeError('now must be a function returning epoch milliseconds');
  }

  const acceptedByKey = new Map();
  const inbox = [];
  let nextMode = 'normal';
  let messageSequence = 0;

  function currentTime() {
    const timestamp = now();
    if (!Number.isFinite(timestamp)) {
      throw new TypeError('now must return a finite epoch-millisecond number');
    }
    return timestamp;
  }

  function deliver(email, idempotencyKey) {
    const normalizedEmail = normalizeEmail(email);
    if (typeof idempotencyKey !== 'string' || !idempotencyKeyPattern.test(idempotencyKey)) {
      throw new TypeError('idempotencyKey must contain 1-255 ASCII letters, digits, colon, dot, underscore, or hyphen');
    }

    const timestamp = currentTime();
    const payload = JSON.stringify(normalizedEmail);
    const previous = acceptedByKey.get(idempotencyKey);
    if (previous && timestamp - previous.acceptedAtMs < idempotencyWindowMs) {
      if (previous.payload !== payload) {
        return {
          outcome: 'CONFLICT',
          httpStatus: 409,
          code: 'IDEMPOTENCY_KEY_REUSED',
          message: 'This idempotency key is already associated with a different email payload.',
        };
      }

      return {
        ...previous.receipt,
        httpStatus: 200,
        deduplicated: true,
      };
    }

    const mode = nextMode;
    nextMode = 'normal';
    if (mode === 'retryable') {
      return {
        outcome: 'RETRYABLE',
        httpStatus: 503,
        code: 'FAKE_RETRYABLE_FAILURE',
        message: 'The fake gateway did not accept this email; a same-key retry may be attempted.',
      };
    }
    if (mode === 'permanent') {
      return {
        outcome: 'PERMANENT_FAILURE',
        httpStatus: 422,
        code: 'FAKE_PERMANENT_FAILURE',
        message: 'The fake gateway did not accept this email; caller policy decides what happens next.',
      };
    }

    const record = {
      idempotencyKey,
      messageId: `fake-mail-${++messageSequence}`,
      acceptedAt: new Date(timestamp).toISOString(),
      acceptedAtMs: timestamp,
      email: normalizedEmail,
    };
    inbox.push(record);

    const receipt = {
      outcome: 'CONFIRMED',
      httpStatus: 202,
      idempotencyKey,
      messageId: record.messageId,
      acceptedAt: record.acceptedAt,
      deduplicated: false,
    };
    acceptedByKey.set(idempotencyKey, { acceptedAtMs: timestamp, payload, receipt });
    if (mode === 'accepted-but-lost') {
      return { ...receipt, outcome: 'UNKNOWN', httpStatus: null };
    }
    return { ...receipt };
  }

  function setNextMode(mode) {
    if (!supportedModes.has(mode)) {
      throw new TypeError(`mode must be one of: ${[...supportedModes].join(', ')}`);
    }
    nextMode = mode;
  }

  return {
    deliver,
    setNextMode,
    getInbox: () => inbox.map(copyRecord),
    idempotencyWindowMs: () => idempotencyWindowMs,
  };
}
