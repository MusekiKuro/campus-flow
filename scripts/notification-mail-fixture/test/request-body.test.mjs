import assert from 'node:assert/strict';
import { Readable } from 'node:stream';
import test from 'node:test';
import { readJson } from '../src/request-body.mjs';

test('HTTP request JSON reader preserves Kazakh UTF-8 when a character is split across chunks', async () => {
  const expected = {
    to: 'student@example.invalid',
    subject: 'Сәлем, қазақша!',
    text: 'Қазақ тілі: ә, ө, ү.',
    html: '<p>Сәлем!</p>',
    locale: 'kk',
  };
  const payload = Buffer.from(JSON.stringify(expected));
  const splitCharacter = payload.indexOf(Buffer.from('ә'));
  assert.notEqual(splitCharacter, -1);

  const parsed = await readJson(Readable.from([payload.subarray(0, splitCharacter + 1), payload.subarray(splitCharacter + 1)]));

  assert.deepEqual(parsed, expected);
});

test('HTTP request JSON reader accepts exactly 32768 bytes', async () => {
  const prefix = Buffer.from('{"ok":true}');
  const payload = Buffer.concat([prefix, Buffer.alloc(32 * 1024 - prefix.length, 0x20)]);

  assert.deepEqual(await readJson(Readable.from([payload])), { ok: true });
});

test('HTTP request JSON reader rejects bodies larger than 32768 bytes with the existing error', async () => {
  const prefix = Buffer.from('{"ok":true}');
  const limit = Buffer.concat([prefix, Buffer.alloc(32 * 1024 - prefix.length, 0x20)]);
  const oversized = Buffer.concat([limit, Buffer.from(' ')]);

  await assert.rejects(readJson(Readable.from([oversized])), {
    name: 'RangeError',
    message: 'request body exceeds 32768 bytes',
  });
});
