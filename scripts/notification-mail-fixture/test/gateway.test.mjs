import assert from 'node:assert/strict';
import test from 'node:test';

let fixture;
try {
  fixture = await import('../src/gateway.mjs');
} catch (error) {
  if (error?.code !== 'ERR_MODULE_NOT_FOUND') throw error;
  fixture = {};
}

const createGateway = (options = {}) => {
  assert.equal(typeof fixture.createFakeGateway, 'function', 'fake gateway implementation should exist');
  return fixture.createFakeGateway(options);
};

const email = (locale = 'kk') => ({
  to: 'student@example.invalid',
  subject: `CampusFlow test (${locale})`,
  text: `Test message in ${locale}.`,
  html: `<p>Test message in ${locale}.</p>`,
  locale,
});

test('fixture preserves the email envelope and each supported locale', () => {
  const gateway = createGateway({ now: () => 1_792_000_000_000 });

  for (const locale of ['kk', 'ru', 'en']) {
    const request = email(locale);
    const result = gateway.deliver(request, `event:42:${locale}:EMAIL`);
    assert.equal(result.outcome, 'CONFIRMED');
    assert.equal(result.httpStatus, 202);
  }

  assert.deepEqual(
    gateway.getInbox().map(({ email: stored }) => stored),
    [email('kk'), email('ru'), email('en')],
  );
});

test('retries with the same key inside the window return the accepted receipt once', () => {
  const gateway = createGateway({ idempotencyWindowMs: 60_000, now: () => 1_792_000_000_000 });
  const first = gateway.deliver(email(), 'event:42:student:EMAIL');
  const retry = gateway.deliver(email(), 'event:42:student:EMAIL');

  assert.equal(first.outcome, 'CONFIRMED');
  assert.equal(retry.outcome, 'CONFIRMED');
  assert.equal(retry.httpStatus, 200);
  assert.equal(retry.deduplicated, true);
  assert.equal(retry.messageId, first.messageId);
  assert.equal(gateway.getInbox().length, 1);
});

test('an accepted email with a lost response is recovered by retrying the same key', () => {
  const gateway = createGateway({ idempotencyWindowMs: 60_000, now: () => 1_792_000_000_000 });
  gateway.setNextMode('accepted-but-lost');

  const first = gateway.deliver(email(), 'event:42:student:EMAIL');
  const retry = gateway.deliver(email(), 'event:42:student:EMAIL');

  assert.equal(first.outcome, 'UNKNOWN');
  assert.equal(retry.outcome, 'CONFIRMED');
  assert.equal(retry.deduplicated, true);
  assert.equal(gateway.getInbox().length, 1);
  assert.equal(retry.messageId, gateway.getInbox()[0].messageId);
});

test('the same key can be accepted again after the configured idempotency window expires', () => {
  let now = 1_792_000_000_000;
  const gateway = createGateway({ idempotencyWindowMs: 50, now: () => now });
  const first = gateway.deliver(email(), 'event:42:student:EMAIL');

  now += 49;
  assert.equal(gateway.deliver(email(), 'event:42:student:EMAIL').deduplicated, true);
  now += 1;
  const afterExpiry = gateway.deliver(email(), 'event:42:student:EMAIL');

  assert.equal(afterExpiry.outcome, 'CONFIRMED');
  assert.equal(afterExpiry.deduplicated, false);
  assert.notEqual(afterExpiry.messageId, first.messageId);
  assert.equal(gateway.getInbox().length, 2);
});

test('fixture reports the idempotency window configured for this instance', () => {
  const gateway = createGateway({ idempotencyWindowMs: 12_345, now: () => 1_792_000_000_000 });

  assert.equal(gateway.idempotencyWindowMs(), 12_345);
});

test('a retryable response does not accept mail and allows a same-key retry', () => {
  const gateway = createGateway({ now: () => 1_792_000_000_000 });
  gateway.setNextMode('retryable');

  const failed = gateway.deliver(email(), 'event:42:student:EMAIL');
  const retry = gateway.deliver(email(), 'event:42:student:EMAIL');

  assert.equal(failed.outcome, 'RETRYABLE');
  assert.equal(failed.httpStatus, 503);
  assert.equal(gateway.getInbox().length, 1);
  assert.equal(retry.outcome, 'CONFIRMED');
  assert.equal(retry.deduplicated, false);
});

test('a permanent response does not accept mail and allows the caller to decide about a later retry', () => {
  const gateway = createGateway({ now: () => 1_792_000_000_000 });
  gateway.setNextMode('permanent');

  const failed = gateway.deliver(email(), 'event:42:student:EMAIL');
  const laterAttempt = gateway.deliver(email(), 'event:42:student:EMAIL');

  assert.equal(failed.outcome, 'PERMANENT_FAILURE');
  assert.equal(failed.httpStatus, 422);
  assert.equal(gateway.getInbox().length, 1);
  assert.equal(laterAttempt.outcome, 'CONFIRMED');
  assert.equal(laterAttempt.deduplicated, false);
});

test('a key reused with a different payload inside the window is rejected without another inbox record', () => {
  const gateway = createGateway({ idempotencyWindowMs: 60_000, now: () => 1_792_000_000_000 });
  gateway.deliver(email(), 'event:42:student:EMAIL');

  const conflict = gateway.deliver({ ...email(), subject: 'Changed subject' }, 'event:42:student:EMAIL');

  assert.equal(conflict.outcome, 'CONFLICT');
  assert.equal(conflict.httpStatus, 409);
  assert.equal(gateway.getInbox().length, 1);
});
